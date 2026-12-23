package dev.anvilcraft.storage;

import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/// 核心库存与已连接端口的联合视图。只向核心写入，按物品提取时先扣核心，再按连接顺序扣端口。
/// 各库存独立保存。连接变化后重建视图，槽位数量变化则自动生效。
public final class LinkedStorage implements ResourceHandler<ItemResource> {
    private final ItemStorage core;
    private final List<ItemStorage> sources;

    /// 按首次出现顺序连接端口。重复引用同一库存不会导致重复计数。
    public LinkedStorage(ItemStorage core, List<ItemStorage> ports) {
        this.core = core;
        var unique = new LinkedHashSet<ItemStorage>();
        unique.add(core);
        unique.addAll(ports);
        this.sources = List.copyOf(unique);
    }

    /// 合并相同物品及组件的总数。超过 `long` 范围时仅显示上限，底层物品数量保持不变。
    public List<StoredItem> contents() {
        Map<ItemResource, Long> amounts = new LinkedHashMap<>();
        for (ItemStorage source : this.sources) {
            for (StoredItem item : source.snapshot().items()) {
                amounts.merge(item.resource(), item.amount(), LinkedStorage::sum);
            }
        }
        return amounts.entrySet().stream().map(entry -> new StoredItem(entry.getKey(), entry.getValue())).toList();
    }

    private static long sum(long first, long second) {
        return first + Math.min(Long.MAX_VALUE - first, second);
    }

    /// 返回动态拼接后的槽位数，包含各库存当前预留的入口。
    @Override
    public int size() {
        int total = 0;
        for (ItemStorage source : this.sources) {
            total = Math.addExact(total, source.size());
        }
        return total;
    }

    private @Nullable StorageSlot locate(int index) {
        if (index < 0) {
            return null;
        }
        for (ItemStorage source : this.sources) {
            if (index < source.size()) {
                return new StorageSlot(source, index);
            }
            index -= source.size();
        }
        return null;
    }

    /// 读取对应核心或端口槽位的物品。
    @Override
    public ItemResource getResource(int index) {
        StorageSlot slot = this.locate(index);
        return slot == null ? ItemResource.EMPTY : slot.storage().getResource(slot.index());
    }

    /// 读取指定槽的独立数量，不合并其他库存。
    @Override
    public long getAmountAsLong(int index) {
        StorageSlot slot = this.locate(index);
        return slot == null ? 0 : slot.storage().getAmountAsLong(slot.index());
    }

    /// 仅核心槽接受插入，端口槽在联合视图中可用的写入容量为零。
    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        return this.core.getCapacityAsLong(index, resource);
    }

    /// 仅允许写入有效的核心槽。
    @Override
    public boolean isValid(int index, ItemResource resource) {
        return this.core.isValid(index, resource);
    }

    /// 直接向核心库存插入，端口不会接收核心溢出的物品。
    @Override
    public int insert(ItemResource resource, int amount, TransactionContext transaction) {
        return this.core.insert(resource, amount, transaction);
    }

    /// 向指定的核心槽插入，指定端口槽时返回零。
    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        return this.core.insert(index, resource, amount, transaction);
    }

    /// 在同一事务中按核心、端口的顺序提取，允许跨库存回滚。
    @Override
    public int extract(ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        int extracted = 0;
        for (ItemStorage source : this.sources) {
            extracted += source.extract(resource, amount - extracted, transaction);
            if (extracted == amount) {
                break;
            }
        }
        return extracted;
    }

    /// 指定槽位后只扣该槽的物品，避免自动化设备误取其他端口的库存。
    @Override
    public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        StorageSlot slot = this.locate(index);
        if (slot == null) {
            return 0;
        }
        return slot.storage().extract(slot.index(), resource, amount, transaction);
    }
}
