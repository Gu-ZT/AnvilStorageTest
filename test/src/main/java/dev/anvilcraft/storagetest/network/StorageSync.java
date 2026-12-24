package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.lib.v2.rpc.CallableParam;
import dev.anvilcraft.lib.v2.rpc.RPC;
import dev.anvilcraft.lib.v2.rpc.RemoteCallable;
import dev.anvilcraft.lib.v2.rpc.RpcTarget;
import dev.anvilcraft.storagetest.StorageMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;

/// 存储页面同步 RPC，负责将服务端生成的只读视图发送给正在查看菜单的玩家。
public final class StorageSync {
    private StorageSync() {
    }

    /// 向指定服务端玩家推送当前存储页面视图。
    ///
    /// @param player 目标玩家
    /// @param view 待发送的只读页面视图
    public static void send(ServerPlayer player, StorageView view) {
        RPC.call(RpcTarget.player(player), StorageSync::display, view);
    }

    /// 在客户端接收页面视图并更新当前打开的存储菜单。
    ///
    /// @param view 服务端下发的页面视图
    @RemoteCallable(validator = StorageViewValidator.class)
    public static void display(@CallableParam(clazz = StorageView.class, field = "STREAM_CODEC") StorageView view) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu instanceof StorageMenu menu) {
            menu.receive(view);
        }
    }
}
