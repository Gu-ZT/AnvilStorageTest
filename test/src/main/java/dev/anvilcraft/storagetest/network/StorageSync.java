package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.lib.v2.rpc.CallableParam;
import dev.anvilcraft.lib.v2.rpc.RPC;
import dev.anvilcraft.lib.v2.rpc.RemoteCallable;
import dev.anvilcraft.lib.v2.rpc.RpcTarget;
import dev.anvilcraft.storagetest.StorageMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;

public final class StorageSync {
    private StorageSync() {
    }

    public static void send(ServerPlayer player, StorageView view) {
        RPC.call(RpcTarget.player(player), StorageSync::display, view);
    }

    @RemoteCallable(validator = StorageViewValidator.class)
    public static void display(@CallableParam(clazz = StorageView.class, field = "STREAM_CODEC") StorageView view) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu instanceof StorageMenu menu) {
            menu.receive(view);
        }
    }
}
