package dev.anvilcraft.storage;

import net.neoforged.neoforge.transfer.DelegatingResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.function.Predicate;

/// 附加在存储入口的物品过滤与溢出规则。禁止存入的物品始终退回，已有物品仍可取出。
public final class StorageAccess extends DelegatingResourceHandler<ItemResource> {
    private final Predicate<ItemResource> allowed;
    private final Predicate<ItemResource> discardExcess;

    /// 让调用方按当前方块状态和物品组件决定是否允许存入、是否销毁超出容量的部分。
    public StorageAccess(ResourceHandler<ItemResource> storage, Predicate<ItemResource> allowed, Predicate<ItemResource> discardExcess) {
        super(storage);
        this.allowed = allowed;
        this.discardExcess = discardExcess;
    }

    /// 检查物品过滤器与底层槽位限制。
    @Override
    public boolean isValid(int index, ItemResource resource) {
        return (resource.isEmpty() || this.allowed.test(resource)) && this.getDelegate().isValid(index, resource);
    }

    /// 被过滤的物品没有可用容量。
    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        if (!this.isValid(index, resource)) {
            return 0;
        }
        return this.getDelegate().getCapacityAsLong(index, resource);
    }

    /// 只在整个库存已无法接收更多同类物品时，才按规则接受溢出部分。
    @Override
    public int insert(ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (!this.allowed.test(resource)) {
            return 0;
        }
        int stored = this.getDelegate().insert(resource, amount, transaction);
        if (stored < amount && this.discardExcess.test(resource)) {
            return amount;
        }
        return stored;
    }

    /// 指定错误槽位时绝不销毁物品；允许溢出时仅对匹配的槽或可用空槽生效。
    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
        if (!this.isValid(index, resource)) {
            return 0;
        }
        ItemResource current = this.getResource(index);
        if (!current.isEmpty() && !current.equals(resource)) {
            return 0;
        }
        int stored = this.getDelegate().insert(index, resource, amount, transaction);
        if (stored < amount && (stored > 0 || !current.isEmpty()) && this.discardExcess.test(resource)) {
            return amount;
        }
        return stored;
    }
}
