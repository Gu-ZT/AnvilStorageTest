package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.storage.StorageLimits;
import dev.anvilcraft.storage.StoragePage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/// 显示页与容量统计来自同一次读取，客户端不根据已加载的条目推算库存总量。
///
/// @param menuId 对应的菜单容器编号
/// @param sequence 服务端分配的页面序号
/// @param limits 库存容量限制规则
/// @param usedSpace 当前已占用空间总量
/// @param types 当前存储的物品种类数
/// @param page 当前展示的分页条目
public record StorageView(int menuId, long sequence, StorageLimits limits, long usedSpace, int types, StoragePage page) {
    /// 网络流编解码器。
    public static final StreamCodec<RegistryFriendlyByteBuf, StorageView> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, StorageView::menuId,
        ByteBufCodecs.VAR_LONG, StorageView::sequence,
        StorageLimits.STREAM_CODEC, StorageView::limits,
        ByteBufCodecs.VAR_LONG, StorageView::usedSpace,
        ByteBufCodecs.VAR_INT, StorageView::types,
        StoragePage.STREAM_CODEC, StorageView::page,
        StorageView::new
    );
}
