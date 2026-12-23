package dev.anvilcraft.storagetest;

import dev.anvilcraft.lib.v2.registrum.Registrum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/// 在服务端世界中验证战利品表、库存引用与自动化接口。
public final class StorageGameTests {
    private static final BlockPos POS = new BlockPos(2, 2, 2);

    private StorageGameTests() {
    }

    static void register(Registrum registrum, IEventBus bus) {
        Map<String, Consumer<GameTestHelper>> tests = Map.of(
            "relocate", StorageGameTests::relocate,
            "automation", StorageGameTests::automation,
            "hopper", StorageGameTests::hopper,
            "sampler", StorageGameTests::sampler,
            "cached_access", StorageGameTests::cachedAccess,
            "menu_transfer", StorageMenuTests::transfer,
            "menu_actions", StorageMenuTests::actions,
            "menu_pages", StorageMenuTests::pages
        );
        tests.forEach((name, function) -> registrum.simple(name, Registries.TEST_FUNCTION, () -> function));
        bus.addListener((RegisterGameTestsEvent event) -> {
            var environment = event.registerEnvironment(AnvilStorageTest.id("storage"));
            var data = new TestData<>(environment, AnvilStorageTest.id("empty"), 80, 0, true);
            for (String name : tests.keySet()) {
                var id = AnvilStorageTest.id(name);
                var function = ResourceKey.create(Registries.TEST_FUNCTION, id);
                event.registerTest(id, new FunctionGameTestInstance(function, data));
            }
        });
    }

    private static void relocate(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.STATION.get());
        var level = test.getLevel();
        var source = test.getBlockEntity(POS, StorageBlockEntity.class);
        var storage = source.storage(level);
        var iron = ItemResource.of(Items.IRON_INGOT);
        try (var transaction = Transaction.openRoot()) {
            storage.insert(iron, Integer.MAX_VALUE, transaction);
            storage.insert(iron, 123, transaction);
            transaction.commit();
        }
        var drops = Block.getDrops(source.getBlockState(), level, source.getBlockPos(), source, null, ItemStack.EMPTY);
        test.assertTrue(drops.size() == 1, "非空存储站必须掉落一件物品");
        var stack = drops.getFirst();
        final var id = Objects.requireNonNull(stack.get(AnvilStorageTest.STORAGE_ID.get()), "掉落物缺少库存引用");
        test.setBlock(POS, Blocks.AIR);
        test.setBlock(POS.above(), AnvilStorageTest.STATION.get());
        var target = test.getBlockEntity(POS.above(), StorageBlockEntity.class);
        target.applyComponentsFromItemStack(stack);
        test.assertTrue(target.storage(level) == storage, "重新放置后应继续使用原库存");
        test.assertTrue(storage.count(iron) == Integer.MAX_VALUE + 123L, "大数量在搬运时溢出");
        try (var transaction = Transaction.openRoot()) {
            var access = Objects.requireNonNull(target.access());
            test.assertTrue(access.insert(ItemResource.of(stack), 1, transaction) == 0, "不允许存入自身");
            storage.extract(iron, Integer.MAX_VALUE, transaction);
            storage.extract(iron, 123, transaction);
            transaction.commit();
        }
        test.setBlock(POS.above(), Blocks.AIR);
        test.assertTrue(StorageBlockEntity.directory(level).find(id).isEmpty(), "拆除空设备后应释放目录记录");
        test.succeed();
    }

    private static void automation(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.CRATE.get());
        var handler = Objects.requireNonNull(test.getLevel().getCapability(Capabilities.Item.BLOCK, test.absolutePos(POS), Direction.UP));
        var pickaxe = ItemResource.of(Items.IRON_PICKAXE);
        try (var simulation = Transaction.openRoot()) {
            test.assertTrue(handler.insert(pickaxe, 64, simulation) == 32, "货箱应按最大堆叠折算空间");
        }
        try (var transaction = Transaction.openRoot()) {
            test.assertTrue(handler.insert(pickaxe, 64, transaction) == 32, "模拟传输不应占用容量");
            transaction.commit();
        }
        var storage = test.getBlockEntity(POS, StorageBlockEntity.class).storage(test.getLevel());
        test.assertTrue(storage.count(pickaxe) == 32 && storage.usedSpace() == 2048, "能力与方块库存不一致");
        test.succeed();
    }

    private static void cachedAccess(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.CRATE.get());
        test.setBlock(POS.above(), AnvilStorageTest.CRATE.get());
        var first = test.getBlockEntity(POS, StorageBlockEntity.class);
        var original = first.storage(test.getLevel());
        var iron = ItemResource.of(Items.IRON_INGOT);
        try (var setup = Transaction.openRoot()) {
            original.insert(iron, 4, setup);
            setup.commit();
        }
        // 创造模式复制设备只复制引用。清空并拆掉一个方块后，另一个方块仍可能持有缓存入口。
        var copy = new ItemStack(AnvilStorageTest.CRATE.get());
        copy.applyComponents(first.collectComponents());
        var second = test.getBlockEntity(POS.above(), StorageBlockEntity.class);
        second.applyComponentsFromItemStack(copy);
        var access = Objects.requireNonNull(second.access());
        try (var drain = Transaction.openRoot()) {
            test.assertTrue(access.extract(iron, 4, drain) == 4, "复制的引用无法访问原库存");
            drain.commit();
        }
        test.assertTrue(original.types() == 0, "复制引用不能复制物品");
        test.setBlock(POS, Blocks.AIR);
        try (var refill = Transaction.openRoot()) {
            test.assertTrue(access.insert(iron, 6, refill) == 6, "缓存入口应能重新绑定空库存");
            refill.commit();
        }
        test.assertTrue(second.storage(test.getLevel()).count(iron) == 6, "物品被写进已释放的库存");
        test.setBlock(POS.above(), Blocks.AIR);
        try (var detached = Transaction.openRoot()) {
            test.assertTrue(access.insert(iron, 1, detached) == 0, "拆除后的缓存入口不应继续写入");
            test.assertTrue(access.extract(0, iron, 1, detached) == 0, "拆除后的缓存入口不应继续取出");
        }
        test.succeed();
    }

    private static void sampler(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.STATION.get());
        var source = test.getBlockEntity(POS, StorageBlockEntity.class);
        var storage = source.storage(test.getLevel());
        var survival = test.makeMockPlayer(GameType.SURVIVAL);
        survival.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AnvilStorageTest.SAMPLER.get()));
        test.useBlock(POS, survival);
        test.assertTrue(storage.types() == 0, "生存模式不可生成样本");
        var creative = test.makeMockPlayer(GameType.CREATIVE);
        creative.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AnvilStorageTest.SAMPLER.get()));
        test.useBlock(POS, creative);
        test.useBlock(POS, creative);
        test.assertTrue(storage.types() == 48 && storage.revision() == 1, "样本应一次提交且不能覆盖已有库存");
        test.assertTrue(storage.count(ItemResource.of(Items.IRON_INGOT)) == Integer.MAX_VALUE + 512L, "超维存储站的样本数量被截断");
        test.setBlock(POS.above(), AnvilStorageTest.CRATE.get());
        test.useBlock(POS.above(), creative);
        var crate = test.getBlockEntity(POS.above(), StorageBlockEntity.class).storage(test.getLevel());
        test.assertTrue(crate.usedSpace() == 1707 && crate.types() == 48, "普通货箱的样本空间不正确");
        test.succeed();
    }

    private static void hopper(GameTestHelper test) {
        test.setBlock(POS, AnvilStorageTest.SHULKER_STORAGE.get());
        test.setBlock(POS.above(), Blocks.HOPPER);
        var hopper = test.getBlockEntity(POS.above(), HopperBlockEntity.class);
        hopper.setItem(0, new ItemStack(Items.DIAMOND, 3));
        var storage = test.getBlockEntity(POS, StorageBlockEntity.class).storage(test.getLevel());
        test.succeedWhen(() -> {
            test.assertTrue(hopper.isEmpty(), "漏斗尚未完成传输");
            test.assertTrue(storage.count(ItemResource.of(Items.DIAMOND)) == 3, "漏斗输入数量不一致");
        });
    }
}
