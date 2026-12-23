package dev.anvilcraft.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.anvilcraft.lib.v2.codec.CodecUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// 一份独立于事务和方块生命周期的库存快照。存档只写入非空条目，重载时重建索引。
///
/// @param limits 保存时的容量限制
/// @param items 按槽位顺序排列的非空物品，每种物品只出现一次
public record StorageSnapshot(StorageLimits limits, List<StoredItem> items) {
    /// 读取存档时拒绝重复物品和超限数据，避免截断库存。
    public static final Codec<StorageSnapshot> CODEC = CodecUtil.mapCodec(
        StorageLimits.CODEC.fieldOf("limits").forGetter(StorageSnapshot::limits),
        StoredItem.CODEC.listOf().fieldOf("items").forGetter(StorageSnapshot::items),
        StorageSnapshot::new
    ).codec().validate(StorageSnapshot::validate);

    /// 固定条目顺序，隔离调用方后续对列表的修改。
    public StorageSnapshot {
        items = List.copyOf(items);
    }

    private DataResult<StorageSnapshot> validate() {
        if (this.items.size() > this.limits.types()) {
            return DataResult.error(() -> "库存种类超出上限");
        }
        long remaining = this.limits.space();
        Set<ItemResource> seen = new HashSet<>();
        for (StoredItem entry : this.items) {
            ItemResource resource = entry.resource();
            if (resource.isEmpty() || !seen.add(resource)) {
                return DataResult.error(() -> "库存存在空物品或重复物品：" + resource);
            }
            if (this.limits.mode() == StorageMode.SHARED) {
                int weight = StorageLimits.weight(resource);
                if (entry.amount() > remaining / weight) {
                    return DataResult.error(() -> "物品超出共享空间：" + resource);
                }
                remaining -= entry.amount() * weight;
            } else if (entry.amount() > this.limits.capacity(resource)) {
                return DataResult.error(() -> "物品超出独立容量：" + resource);
            }
        }
        return DataResult.success(this);
    }

    /// 重建库存并绑定根事务提交后的通知。传入的条目不合法时抛出异常。
    public ItemStorage open(Runnable onChange) {
        this.validate().getOrThrow(IllegalArgumentException::new);
        return new ItemStorage(this, onChange);
    }
}
