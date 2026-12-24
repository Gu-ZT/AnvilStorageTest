package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.lib.v2.network.packet.IPacket;
import dev.anvilcraft.lib.v2.network.packet.IServerboundPacket;
import dev.anvilcraft.storage.StorageOrder;
import dev.anvilcraft.storage.StorageQuery;
import dev.anvilcraft.storagetest.AnvilStorageTest;
import dev.anvilcraft.storagetest.StorageMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

/// 客户端只能选择当前菜单的查询条件，不能指定库存或方块位置。
///
/// @param menuId 当前打开的菜单容器编号
/// @param index 目标页码索引
/// @param text 搜索过滤文本
/// @param order 排序规则
public record SearchStoragePacket(int menuId, int index, String text, StorageOrder order) implements IServerboundPacket {
    /// 搜索文本最大字符长度。
    public static final int MAX_LENGTH = 64;
    /// 网络包类型标识。
    public static final Type<SearchStoragePacket> TYPE = IPacket.type(Identifier.fromNamespaceAndPath(AnvilStorageTest.ID, "search"));
    /// 网络流编解码器。
    public static final StreamCodec<RegistryFriendlyByteBuf, SearchStoragePacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, SearchStoragePacket::menuId,
        ByteBufCodecs.VAR_INT, SearchStoragePacket::index,
        ByteBufCodecs.stringUtf8(MAX_LENGTH), SearchStoragePacket::text,
        StorageOrder.REGISTRY.streamCodec(), SearchStoragePacket::order,
        SearchStoragePacket::new
    );

    @Override
    public Type<SearchStoragePacket> type() {
        return TYPE;
    }

    @Override
    public void handleOnServer(Player player) {
        if (player.containerMenu instanceof StorageMenu menu && menu.containerId == this.menuId && menu.stillValid(player)) {
            menu.search(new StorageQuery(this.text, this.order), this.index);
        }
    }
}
