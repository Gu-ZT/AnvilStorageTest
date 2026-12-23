package dev.anvilcraft.storage;

import net.minecraft.core.registries.BuiltInRegistries;

import java.util.Comparator;

/// 检索结果的排列方式。相同排序键保留原槽位顺序，避免组件变体在翻页时跳动。
public enum StorageOrder {
    /// 按库存或联合端口中的原始顺序排列。
    SLOT,
    /// 按物品注册名升序排列。
    ID,
    /// 数量从多到少，同数量按注册名排列。
    AMOUNT;

    Comparator<StoredItem> comparator() {
        Comparator<StoredItem> byId = Comparator.comparing(entry -> BuiltInRegistries.ITEM.getKey(entry.resource().getItem()));
        return switch (this) {
            case SLOT -> (first, second) -> 0;
            case ID -> byId;
            case AMOUNT -> Comparator.comparingLong(StoredItem::amount).reversed().thenComparing(byId);
        };
    }
}
