package dev.anvilcraft.storagetest;

import com.mojang.authlib.GameProfile;
import dev.anvilcraft.storage.StorageOrder;
import dev.anvilcraft.storagetest.network.SearchStoragePacket;
import dev.anvilcraft.storagetest.network.StorageAction;
import dev.anvilcraft.storagetest.network.StorageClickPacket;
import dev.anvilcraft.storagetest.network.StorageView;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

import java.util.Objects;
import java.util.UUID;

/// 用真实菜单、玩家背包与光标运行网络请求处理逻辑，不依赖图形窗口。
final class StorageMenuTests {
    private static final BlockPos POS = new BlockPos(2, 2, 2);

    private StorageMenuTests() {
    }

    private static Player open(GameTestHelper test, StorageBlockEntity source) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "StorageTester"));
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(POS.north())));
        // FakePlayer 禁用了 openMenu，直接安装同一服务端菜单，仍经实际 RPC 注册表编码并发往模拟连接。
        player.containerMenu = new StorageMenu(7, player.getInventory(), source);
        player.containerMenu.broadcastChanges();
        return player;
    }

    static void transfer(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.LARGE_CRATE.get());
        var source = test.getBlockEntity(POS, StorageBlockEntity.class);
        var storage = source.storage(test.getLevel());
        var iron = ItemResource.of(Items.IRON_INGOT);
        try (var transaction = Transaction.openRoot()) {
            storage.insert(iron, 65534, transaction);
            transaction.commit();
        }
        var player = open(test, source);
        var menu = (StorageMenu) player.containerMenu;
        final long sequence = Objects.requireNonNull(menu.view(), "未收到首屏库存").sequence();
        player.getInventory().setItem(9, iron.toStack(32));
        menu.quickMoveStack(player, 0);
        test.assertTrue(storage.count(iron) == 65536 && player.getInventory().getItem(9).getCount() == 30, "部分存入丢失余量");
        new StorageClickPacket(menu.containerId + 1, sequence, 0, StorageAction.TAKE_ONE).handleOnServer(player);
        new StorageClickPacket(menu.containerId, sequence, -1, StorageAction.TAKE_ONE).handleOnServer(player);
        new StorageClickPacket(menu.containerId, sequence - 1, 0, StorageAction.TAKE_ONE).handleOnServer(player);
        test.assertTrue(menu.getCarried().isEmpty(), "错误容器、槽位或过期请求不应取出物品");
        new StorageClickPacket(menu.containerId, sequence, 0, StorageAction.TAKE_ONE).handleOnServer(player);
        test.assertTrue(menu.getCarried().getCount() == 1 && storage.count(iron) == 65535, "右键提取未同步光标");
        new StorageClickPacket(menu.containerId, sequence, 0, StorageAction.STORE_ONE).handleOnServer(player);
        test.assertTrue(menu.getCarried().isEmpty() && storage.count(iron) == 65536, "光标存入错误");
        for (int index = 0; index < 36; index++) {
            player.getInventory().setItem(index, new ItemStack(Items.DIRT, 64));
        }
        var quickTake = new StorageClickPacket(menu.containerId, sequence, 0, StorageAction.TAKE_TO_INVENTORY);
        quickTake.handleOnServer(player);
        test.assertTrue(storage.count(iron) == 65536, "背包满时不应扣除库存");
        player.getInventory().setItem(15, iron.toStack(59));
        quickTake.handleOnServer(player);
        test.assertTrue(storage.count(iron) == 65531 && player.getInventory().getItem(15).getCount() == 64, "背包余量没有被正确利用");
        player.setPos(Vec3.atCenterOf(test.absolutePos(POS.above(20))));
        new StorageClickPacket(menu.containerId, sequence, 0, StorageAction.TAKE_STACK).handleOnServer(player);
        test.assertTrue(menu.getCarried().isEmpty() && !menu.stillValid(player), "距离过远时必须拒绝交互");
        player.setPos(Vec3.atCenterOf(test.absolutePos(POS.north())));
        test.setBlock(POS, Blocks.AIR);
        test.assertTrue(!menu.stillValid(player), "方块移除后菜单仍有效");
        test.succeed();
    }

    static void actions(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.STATION.get());
        var source = test.getBlockEntity(POS, StorageBlockEntity.class);
        var storage = source.storage(test.getLevel());
        var pearl = ItemResource.of(Items.ENDER_PEARL);
        try (var transaction = Transaction.openRoot()) {
            storage.insert(pearl, 40, transaction);
            transaction.commit();
        }
        var player = open(test, source);
        var menu = (StorageMenu) player.containerMenu;
        final long sequence = Objects.requireNonNull(menu.view()).sequence();
        new StorageClickPacket(menu.containerId, sequence - 1, 0, AnvilStorageTest.TAKE_HALF).handleOnServer(player);
        new StorageClickPacket(menu.containerId, sequence, 1, AnvilStorageTest.TAKE_HALF).handleOnServer(player);
        test.assertTrue(menu.getCarried().isEmpty() && storage.count(pearl) == 40, "扩展操作不能从旧页面或空格取物");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        try {
            var packet = new StorageClickPacket(menu.containerId, sequence, 0, AnvilStorageTest.TAKE_HALF);
            StorageClickPacket.STREAM_CODEC.encode(buffer, packet);
            StorageClickPacket.STREAM_CODEC.decode(buffer).handleOnServer(player);
            test.assertTrue(menu.getCarried().getCount() == 8 && storage.count(pearl) == 32, "未按所选物品的堆叠上限取半组");
            packet.handleOnServer(player);
            test.assertTrue(menu.getCarried().getCount() == 8 && storage.count(pearl) == 32, "光标非空时不得继续取出");
        } finally {
            buffer.release();
        }
        new StorageClickPacket(menu.containerId, sequence, 1, StorageAction.STORE_STACK).handleOnServer(player);
        test.assertTrue(menu.getCarried().isEmpty() && storage.count(pearl) == 40, "点击空格存入失败");
        menu.transfer(player, sequence, 0, click -> {
            click.take(-1);
            click.take(Integer.MAX_VALUE);
            click.takeToInventory(1);
        });
        test.assertTrue(menu.getCarried().getCount() == 16 && storage.count(pearl) == 24, "每次操作只能转移一次且最多一组");
        test.succeed();
    }

    static void pages(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.STATION.get());
        var source = test.getBlockEntity(POS, StorageBlockEntity.class);
        var storage = source.storage(test.getLevel());
        try (var transaction = Transaction.openRoot()) {
            for (int index = 1; index <= 38; index++) {
                var named = ItemResource.of(Items.PAPER).with(DataComponents.CUSTOM_NAME, Component.literal("样本" + index));
                storage.insert(named, index, transaction);
            }
            transaction.commit();
        }
        var player = open(test, source);
        var menu = (StorageMenu) player.containerMenu;
        var first = Objects.requireNonNull(menu.view(), "未收到首屏库存");
        test.assertTrue(first.page().items().size() == 36 && first.page().pages() == 2, "首屏数量错误");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        try {
            StorageView.STREAM_CODEC.encode(buffer, first);
            test.assertTrue(StorageView.STREAM_CODEC.decode(buffer).equals(first), "页面 RPC 参数编解码不一致");
            SearchStoragePacket.STREAM_CODEC.encode(buffer, new SearchStoragePacket(menu.containerId, 1, "paper", StorageOrder.AMOUNT));
            SearchStoragePacket.STREAM_CODEC.decode(buffer).handleOnServer(player);
        } finally {
            buffer.release();
        }
        test.runAfterDelay(2, () -> {
            menu.broadcastChanges();
            var second = Objects.requireNonNull(menu.view(), "未收到第二页");
            test.assertTrue(second.page().items().size() == 2 && second.page().items().getFirst().amount() == 2, "末页排序错误");
            new StorageClickPacket(menu.containerId, first.sequence(), 0, StorageAction.TAKE_STACK).handleOnServer(player);
            test.assertTrue(menu.getCarried().isEmpty(), "翻页后不能按旧页索引取出");
            new StorageClickPacket(menu.containerId, second.sequence(), 0, StorageAction.TAKE_STACK).handleOnServer(player);
            test.assertTrue(menu.getCarried().getCount() == 2 && storage.types() == 37, "第二页未按服务器物品标识提取");
            test.succeed();
        });
    }
}
