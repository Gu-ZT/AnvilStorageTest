package dev.anvilcraft.storage;

import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.TreeSet;

/// 供服务端线程使用的索引库存。物品和组件相同的条目共用一个槽，数量查询无需遍历。
///
/// 单次转移遵循 NeoForge 的 `int` 接口，累计数量使用 `long`。模拟和嵌套回滚会同时还原
/// 物品、空槽、容量和索引。只有根事务提交后才通知持有者保存数据。
public final class ItemStorage implements ResourceHandler<ItemResource> {
    private final List<StoredItem> slots = new ArrayList<>();
    private final Map<ItemResource, Integer> positions = new HashMap<>();
    private final NavigableSet<Integer> vacant = new TreeSet<>();
    private final StorageJournal journal;
    private StorageLimits limits;
    private long usedSpace;

    /// 创建空库存。`onChange` 可用于将方块实体或世界存档标记为需要保存。
    public ItemStorage(StorageLimits limits, Runnable onChange) {
        this.limits = Objects.requireNonNull(limits);
        this.journal = new StorageJournal(this, Objects.requireNonNull(onChange));
    }

    ItemStorage(StorageSnapshot snapshot, Runnable onChange) {
        this(snapshot.limits(), onChange);
        for (StoredItem entry : snapshot.items()) {
            this.positions.put(entry.resource(), this.slots.size());
            this.slots.add(entry);
            if (this.limits.mode() == StorageMode.SHARED) {
                this.usedSpace += entry.amount() * StorageLimits.weight(entry.resource());
            }
        }
    }

    /// 获取当前容量参数，包含当前事务中的扩容结果。
    public StorageLimits limits() {
        return this.limits;
    }

    /// 获取共享空间的占用量。独立限额与无限模式不使用共享空间，返回零。
    public long usedSpace() {
        return this.usedSpace;
    }

    /// 获取非空物品种类数，组件不同的同名物品分别计数。
    public int types() {
        return this.positions.size();
    }

    /// 获取当前实例的提交版本，用于界面判断是否需要重新查询。
    public long revision() {
        return this.journal.revision();
    }

    /// 返回共享空间或种类配额的占用比例。无限且不限种类时返回零。
    public double fullness() {
        if (this.limits.mode() == StorageMode.SHARED && this.limits.space() > 0) {
            return (double) this.usedSpace / this.limits.space();
        }
        if (this.limits.types() == 0 || this.limits.types() == Integer.MAX_VALUE) {
            return 0;
        }
        return (double) this.types() / this.limits.types();
    }

    /// 在当前事务中增加容量。拒绝改变计量模式或缩小已有配额。
    public void expand(StorageLimits next, TransactionContext transaction) {
        if (next.mode() != this.limits.mode() || next.types() < this.limits.types() || next.space() < this.limits.space()) {
            throw new IllegalArgumentException("扩容必须保留模式且不能缩减配额");
        }
        if (!next.equals(this.limits)) {
            this.journal.updateSnapshots(transaction);
            this.limits = next;
        }
    }

    /// 返回独立的只读快照。事务内可以看到尚未提交的修改，持久化应在提交后执行。
    public StorageSnapshot snapshot() {
        return new StorageSnapshot(this.limits, this.slots.stream().filter(entry -> entry.amount() > 0).toList());
    }

    /// 按物品与组件查找槽位，查不到时返回 `-1`。重载后槽号可能改变。
    public int findSlot(ItemResource resource) {
        return this.positions.getOrDefault(resource, -1);
    }

    /// 精确查询该物品及其组件对应的数量。
    public long count(ItemResource resource) {
        return this.entry(this.findSlot(resource)).amount();
    }

    /// 返回自动化可见的槽数。没有可用空槽且种类未满时，额外提供一个按需分配的入口。
    @Override
    public int size() {
        if (this.vacant.isEmpty() && this.slots.size() < this.limits.types()) {
            return this.slots.size() + 1;
        }
        return this.slots.size();
    }

    /// 获取槽内物品；空槽、预留入口和已失效的槽号均返回空资源。
    @Override
    public ItemResource getResource(int index) {
        return this.entry(index).resource();
    }

    /// 获取指定槽的完整数量，空槽和已失效的槽号返回零。
    @Override
    public long getAmountAsLong(int index) {
        return this.entry(index).amount();
    }

    /// 返回该槽可容纳的总数。共享模式先扣除其他槽位的占用。
    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        if (index < 0 || index >= this.size()) {
            return 0;
        }
        if (this.limits.mode() != StorageMode.SHARED) {
            return this.limits.capacity(resource);
        }
        StoredItem current = this.entry(index);
        long released = current.amount() * StorageLimits.weight(current.resource());
        return (this.limits.space() - this.usedSpace + released) / StorageLimits.weight(resource);
    }

    /// 判断槽位能否容纳至少一件该类物品，不考虑当前占用。
    @Override
    public boolean isValid(int index, ItemResource resource) {
        return index >= 0 && index < this.size() && this.limits.capacity(resource) > 0;
    }

    /// 优先合并已有条目，再复用空槽。返回实际存入的数量。
    @Override
    public int insert(ItemResource resource, int amount, TransactionContext transaction) {
        int index = this.findSlot(resource);
        if (index < 0) {
            index = this.vacant.isEmpty() ? this.slots.size() : this.vacant.first();
        }
        return this.insert(index, resource, amount, transaction);
    }

    /// 按槽存入，拒绝覆盖其他物品或把同一种物品拆到两个槽。
    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (amount == 0 || !this.isValid(index, resource)) {
            return 0;
        }
        StoredItem current = this.entry(index);
        if (current.amount() == 0) {
            if (this.positions.containsKey(resource)) {
                return 0;
            }
        } else if (!current.resource().equals(resource)) {
            return 0;
        }
        long available = this.getCapacityAsLong(index, resource) - current.amount();
        int inserted = (int) Math.min(available, amount);
        if (inserted > 0) {
            this.change(index, resource, inserted, transaction);
        }
        return inserted;
    }

    /// 按完整物品标识取出，返回实际扣除量。
    @Override
    public int extract(ItemResource resource, int amount, TransactionContext transaction) {
        return this.extract(this.findSlot(resource), resource, amount, transaction);
    }

    /// 按槽取出；若调用方持有过期的物品或槽号，返回零。
    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        StoredItem current = this.entry(index);
        if (!current.resource().equals(resource)) {
            return 0;
        }
        int extracted = (int) Math.min(current.amount(), amount);
        if (extracted > 0) {
            this.change(index, resource, -extracted, transaction);
        }
        return extracted;
    }

    private StoredItem entry(int index) {
        if (index < 0 || index >= this.slots.size()) {
            return StoredItem.EMPTY;
        }
        return this.slots.get(index);
    }

    private void change(int index, ItemResource resource, int delta, TransactionContext transaction) {
        StoredItem previous = this.entry(index);
        this.journal.record(index, previous, transaction);
        if (index == this.slots.size()) {
            this.slots.add(StoredItem.EMPTY);
        }
        if (this.limits.mode() == StorageMode.SHARED) {
            this.usedSpace += (long) delta * StorageLimits.weight(resource);
        }
        long amount = previous.amount() + delta;
        this.replace(index, amount == 0 ? StoredItem.EMPTY : new StoredItem(resource, amount));
    }

    void replace(int index, StoredItem next) {
        StoredItem previous = this.slots.set(index, next);
        if (previous.resource().equals(next.resource())) {
            return;
        }
        this.positions.remove(previous.resource());
        if (next.amount() == 0) {
            this.vacant.add(index);
        } else {
            this.positions.put(next.resource(), index);
            this.vacant.remove(index);
        }
    }

    boolean inTransaction() {
        return this.journal.isInTransaction();
    }

    StorageCheckpoint checkpoint(int offset) {
        return new StorageCheckpoint(offset, this.slots.size(), this.limits, this.usedSpace);
    }

    void restore(StorageCheckpoint snapshot) {
        this.limits = snapshot.limits();
        this.usedSpace = snapshot.usedSpace();
        this.vacant.tailSet(snapshot.size()).clear();
        this.slots.subList(snapshot.size(), this.slots.size()).clear();
    }
}
