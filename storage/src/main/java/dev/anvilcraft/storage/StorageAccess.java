package dev.anvilcraft.storage;

import net.neoforged.neoforge.transfer.DelegatingResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.function.Predicate;
import java.util.function.Supplier;

/// 附加在存储入口的物品过滤与溢出规则。禁止存入的物品始终退回，已有物品仍可取出。
public final class StorageAccess extends DelegatingResourceHandler<ItemResource> {
    private final Predicate<ItemResource> allowed;
    private final Predicate<ItemResource> discardExcess;

    /// 让调用方按当前方块状态和物品组件决定是否允许存入、是否销毁超出容量的部分。
    public StorageAccess(ResourceHandler<ItemResource> storage, Predicate<ItemResource> allowed, Predicate<ItemResource> discardExcess) {
        this(() -> storage, allowed, discardExcess);
    }

    /// 供自动化缓存使用的动态入口。每次操作重新解析目标，断开时返回 `EmptyResourceHandler.instance()`。
    /// 解析器应在同一次事务内保持稳定。
    public StorageAccess(
        Supplier<ResourceHandler<ItemResource>> storage, Predicate<ItemResource> allowed, Predicate<ItemResource> discardExcess
    ) {
        super(storage);
        this.allowed = allowed;
        this.discardExcess = discardExcess;
    }

    private static boolean hasSlot(ResourceHandler<ItemResource> storage, int index) {
        return index >= 0 && index < storage.size();
    }

    /// 返回当前物品。断开连接或底层缩容后，旧槽位按空槽处理。
    @Override
    public ItemResource getResource(int index) {
        var storage = this.getDelegate();
        return hasSlot(storage, index) ? storage.getResource(index) : ItemResource.EMPTY;
    }

    /// 读取当前数量，失效的槽位返回零。
    @Override
    public long getAmountAsLong(int index) {
        var storage = this.getDelegate();
        return hasSlot(storage, index) ? storage.getAmountAsLong(index) : 0;
    }

    private boolean accepts(ResourceHandler<ItemResource> storage, int index, ItemResource resource) {
        return hasSlot(storage, index) && (resource.isEmpty() || this.allowed.test(resource)) && storage.isValid(index, resource);
    }

    /// 检查物品过滤器与底层槽位限制。
    @Override
    public boolean isValid(int index, ItemResource resource) {
        return this.accepts(this.getDelegate(), index, resource);
    }

    /// 被过滤的物品没有可用容量。
    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        var storage = this.getDelegate();
        if (!this.accepts(storage, index, resource)) {
            return 0;
        }
        return storage.getCapacityAsLong(index, resource);
    }

    /// 只在已连接的库存无法接收更多同类物品时，才按规则接受溢出部分。
    @Override
    public int insert(ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        var storage = this.getDelegate();
        if (storage.size() == 0 || !this.allowed.test(resource)) {
            return 0;
        }
        int stored = storage.insert(resource, amount, transaction);
        if (stored < amount && this.discardExcess.test(resource)) {
            return amount;
        }
        return stored;
    }

    /// 指定错误槽位时绝不销毁物品；允许溢出时仅对匹配的槽或可用空槽生效。
    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        var storage = this.getDelegate();
        if (!this.accepts(storage, index, resource)) {
            return 0;
        }
        ItemResource current = storage.getResource(index);
        if (!current.isEmpty() && !current.equals(resource)) {
            return 0;
        }
        int stored = storage.insert(index, resource, amount, transaction);
        if (stored < amount && (stored > 0 || !current.isEmpty()) && this.discardExcess.test(resource)) {
            return amount;
        }
        return stored;
    }

    /// 指定槽位提取时不受入口过滤器影响，槽位已失效则拒绝提取。
    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        var storage = this.getDelegate();
        if (!hasSlot(storage, index)) {
            return 0;
        }
        return storage.extract(index, resource, amount, transaction);
    }

    /// 按物品索引转入另一个处理器，优先合并已有堆叠。目标仅接收部分时，剩余物品仍在原库存中。
    /// 源与目标应相互独立；外层事务回滚时两端一起恢复。
    public int moveTo(ResourceHandler<ItemResource> target, ItemResource resource, int limit, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, limit);
        var storage = this.getDelegate();
        if (target == this || target == storage || limit == 0) {
            return 0;
        }
        // 使用按物品提取的重载，避免为一次点击遍历大容量库存的所有槽位。
        int available;
        try (var simulation = Transaction.open(transaction)) {
            available = storage.extract(resource, limit, simulation);
        }
        if (available == 0) {
            return 0;
        }
        try (var transfer = Transaction.open(transaction)) {
            int inserted = ResourceHandlerUtil.insertStacking(target, resource, available, transfer);
            if (inserted == 0 || storage.extract(resource, inserted, transfer) != inserted) {
                return 0;
            }
            transfer.commit();
            return inserted;
        }
    }
}
