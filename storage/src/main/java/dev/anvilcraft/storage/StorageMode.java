package dev.anvilcraft.storage;

import net.minecraft.util.StringRepresentable;

import java.util.Locale;

/// 容量的计量范围。`UNLIMITED` 保存真实数量，不会凭空生成物品。
public enum StorageMode implements StringRepresentable {
    /// 所有物品共用一个空间池。
    SHARED,
    /// 每种物品各有一份空间，物品组件不同也单独计量。
    PER_TYPE,
    /// 不计堆叠权重，每种物品最多保存 `Long.MAX_VALUE` 件。
    UNLIMITED;

    /// 用稳定的小写标识写入存档，枚举的声明顺序不影响读档。
    @Override
    public String getSerializedName() {
        return this.name().toLowerCase(Locale.ROOT);
    }
}
