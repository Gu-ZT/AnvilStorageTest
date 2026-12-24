package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.lib.v2.network.packet.IPacket;
import dev.anvilcraft.lib.v2.network.packet.IServerboundPacket;
import dev.anvilcraft.storagetest.AnvilStorageTest;
import dev.anvilcraft.storagetest.StorageMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

/// 页面序号防止在网络延迟、自动化或其他玩家改变排序后误取另一种物品。
///
/// @param menuId 当前打开的菜单容器编号
/// @param sequence 服务端下发的页面序号
/// @param cell 页内点击格位索引
/// @param action 请求执行的存储操作
public record StorageClickPacket(int menuId, long sequence, int cell, StorageAction action) implements IServerboundPacket {
    /// 网络包类型标识。
    public static final Type<StorageClickPacket> TYPE = IPacket.type(Identifier.fromNamespaceAndPath(AnvilStorageTest.ID, "click"));
    /// 网络流编解码器。
    public static final StreamCodec<RegistryFriendlyByteBuf, StorageClickPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, StorageClickPacket::menuId,
        ByteBufCodecs.VAR_LONG, StorageClickPacket::sequence,
        ByteBufCodecs.VAR_INT, StorageClickPacket::cell,
        StorageAction.REGISTRY.streamCodec(), StorageClickPacket::action,
        StorageClickPacket::new
    );

    @Override
    public Type<StorageClickPacket> type() {
        return TYPE;
    }

    @Override
    public void handleOnServer(Player player) {
        if (player.containerMenu instanceof StorageMenu menu && menu.containerId == this.menuId) {
            menu.transfer(player, this.sequence, this.cell, this.action);
        }
    }
}
