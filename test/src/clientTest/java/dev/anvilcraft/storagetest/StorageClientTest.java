package dev.anvilcraft.storagetest;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.anvilcraft.storage.StorageLimits;
import dev.anvilcraft.storagetest.client.StorageScreen;
import dev.anvilcraft.storagetest.network.StorageView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/// 仅在 `runClientTest` 中驱动真实客户端和集成服务器。每次只创建并重开本次生成的世界。
@Mod(value = AnvilStorageTest.ID, dist = Dist.CLIENT)
public final class StorageClientTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long IRON = 2_147_484_159L;
    private final String world = "Storage-" + UUID.randomUUID();
    private final Queue<ClientStep> steps = new ArrayDeque<>();
    private BlockPos origin = BlockPos.ZERO;
    private int ticks;
    private int frames;
    private volatile boolean captured;

    /// 当启用 `anvilstoragetest.clientTest` 系统属性时，注册客户端刻与渲染帧监听器以驱动测试步骤。
    public StorageClientTest() {
        if (Boolean.getBoolean("anvilstoragetest.clientTest")) {
            NeoForge.EVENT_BUS.addListener(this::tick);
            NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post event) -> this.frames++);
        }
    }

    private void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (this.steps.isEmpty()) {
            if (!client.isRunning() || client.gui.overlay() != null || !client.isGameLoadFinished()) {
                return;
            }
            this.plan(client);
        }
        ClientStep step = this.steps.element();
        if (this.ticks++ == 0) {
            LOGGER.info("[StorageTest] 开始：{}", step.name());
            step.action().run();
        } else if (this.ticks >= 4 && step.complete().getAsBoolean()) {
            LOGGER.info("[StorageTest] 通过：{}", step.name());
            this.steps.remove();
            this.ticks = 0;
            if (this.steps.isEmpty()) {
                LOGGER.info("STORAGE_CLIENT_TEST_PASS {}", this.world);
                client.stop();
            }
        } else if (this.ticks > 600) {
            LOGGER.error("[StorageTest] 超时：{}，界面：{}，位置：{}", step.name(), client.gui.screen(), this.origin);
            if (client.gui.screen() instanceof StorageScreen screen) {
                LOGGER.error("[StorageTest] 当前页：{}，光标：{}", screen.getMenu().view(), screen.getMenu().getCarried());
            }
            client.stop();
        }
    }

    private void plan(Minecraft client) {
        this.step("创建独立超平坦世界", () -> {
            client.options.pauseOnLostFocus = false;
            var difficulty = new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false);
            var settings = new LevelSettings(this.world, GameType.CREATIVE, difficulty, true, WorldDataConfiguration.DEFAULT);
            client.createWorldOpenFlows().createFreshLevel(this.world, settings, new WorldOptions(26, false, false),
                registries -> registries.lookupOrThrow(Registries.WORLD_PRESET)
                    .getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
        }, this::inWorld);
        this.step("执行测试物品函数", () -> {
            this.origin = player().blockPosition();
            command("function anvilstoragetest:kit");
        }, () -> player().getInventory().getItem(4).is(AnvilStorageTest.SAMPLER.get()) && this.ironInInventory() == 64);
        this.device(Direction.SOUTH, 3, StorageLimits.unlimited(), "station");
        this.capture("station-item", 88, 214);
        this.testQueries();
        this.testTransfer();
        this.testRelocation(client);
        this.device(Direction.EAST, 0, StorageLimits.shared(2048), "crate");
        this.closeMenu();
        this.device(Direction.WEST, 1, StorageLimits.shared(65536), "large-crate");
        this.closeMenu();
        this.device(Direction.NORTH, 2, StorageLimits.perType(1024, 65536), "shulker-storage");
        this.closeMenu();
        this.saveAndQuit(client);
    }

    private void step(String name, Runnable action, BooleanSupplier complete) {
        this.steps.add(new ClientStep(name, action, complete));
    }

    private void menuStep(String name, Runnable action, Predicate<StorageView> complete) {
        this.step(name, action, () -> {
            if (Minecraft.getInstance().gui.screen() instanceof StorageScreen screen) {
                var view = screen.getMenu().view();
                return view != null && complete.test(view);
            }
            return false;
        });
    }

    private static LocalPlayer player() {
        return Objects.requireNonNull(Minecraft.getInstance().player);
    }

    private static MultiPlayerGameMode gameMode() {
        return Objects.requireNonNull(Minecraft.getInstance().gameMode);
    }

    private static StorageScreenInput input() {
        return new StorageScreenInput(Minecraft.getInstance());
    }

    private boolean inWorld() {
        var client = Minecraft.getInstance();
        return client.hasSingleplayerServer() && client.player != null && client.level != null && client.gameMode != null
            && client.gui.screen() == null && player().isCreative() && player().onGround();
    }

    private static void command(String text) {
        player().connection.sendCommand(text);
    }

    private static void use(int slot, BlockPos pos) {
        player().getInventory().setSelectedSlot(slot);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos.above()), Direction.UP, pos, false);
        gameMode().useItemOn(player(), InteractionHand.MAIN_HAND, hit);
    }

    private void device(Direction direction, int slot, StorageLimits limits, String name) {
        this.step("放置并核对物品译名 " + name, () -> use(slot, this.origin.relative(direction).below()),
            () -> this.hasLocalizedDevice(direction, slot));
        this.menuStep("生成样本并打开 " + name, () -> {
            var pos = this.origin.relative(direction);
            use(4, pos);
            use(8, pos);
        }, view -> view.limits().equals(limits) && view.types() == 48 && view.page().items().size() == 36
            && view.page().pages() == 2 && (!limits.mode().sharesSpace() || view.usedSpace() == 1707));
        this.capture(name, 5, 52);
    }

    private boolean hasLocalizedDevice(Direction direction, int slot) {
        var pos = this.origin.relative(direction);
        if (!(player().level().getBlockEntity(pos) instanceof StorageBlockEntity entity)) {
            return false;
        }
        var block = entity.getBlockState().getBlock();
        var stack = player().getInventory().getItem(slot);
        String title = block.getName().getString();
        return stack.is(block.asItem()) && !title.equals(block.getDescriptionId()) && title.equals(stack.getHoverName().getString());
    }

    private void capture(String name, int x, int y) {
        // 客户端刻和渲染帧不一一对应，等新页面和悬浮提示都完成绘制后再读取帧缓冲。
        this.step("等待渲染 " + name, () -> {
            var client = Minecraft.getInstance();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            input().hover(x, y);
            this.frames = 0;
        }, () -> this.frames >= 4);
        this.step("渲染截图 " + name, () -> {
            this.captured = false;
            var client = Minecraft.getInstance();
            Screenshot.grab(client.gameDirectory, name + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> {
                LOGGER.info("[StorageTest] {}", message.getString());
                this.captured = message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success");
            });
        }, () -> this.captured);
    }

    private void testQueries() {
        this.menuStep("下一页", () -> input().click(196, 134), StorageClientTest::secondPage);
        this.menuStep("上一页", () -> input().click(112, 134), view -> view.page().index() == 0);
        this.menuStep("滚轮下翻", () -> input().scroll(-1), StorageClientTest::secondPage);
        this.menuStep("滚轮上翻", () -> input().scroll(1), view -> view.page().index() == 0);
        this.menuStep("自定义名称 S-45", () -> input().search("S-45"), StorageClientTest::namedPaper);
        this.capture("search", 18, 52);
        this.menuStep("ID 搜索 paper", () -> input().search("paper"), view -> view.page().matches() == 45);
        this.menuStep("命名空间 @minecraft", () -> input().search("@minecraft"), view -> view.page().matches() == 48);
        this.menuStep("标签 #pickaxes", () -> input().search("#pickaxes"), view -> view.page().matches() == 1
            && view.page().items().getFirst().resource().is(Items.IRON_PICKAXE));
        this.menuStep("清空搜索", () -> input().search(""), view -> view.page().matches() == 48);
        this.menuStep("物品 ID 排序", () -> input().click(176, 30), view -> view.page().items().getFirst().resource().is(Items.ENDER_PEARL));
        this.menuStep("数量排序", () -> input().click(176, 30), view -> hasIron(view, IRON));
        this.capture("iron", 18, 52);
    }

    private static boolean secondPage(StorageView view) {
        return view.page().index() == 1 && view.page().items().size() == 12 && view.page().items().getLast().amount() == IRON;
    }

    private static boolean namedPaper(StorageView view) {
        if (view.page().matches() != 1) {
            return false;
        }
        var item = view.page().items().getFirst();
        return item.amount() == 45 && item.resource().is(Items.PAPER) && item.resource().getHoverName().getString().equals("S-45");
    }

    private static boolean hasIron(StorageView view, long amount) {
        var items = view.page().items();
        return !items.isEmpty() && items.getFirst().resource().is(Items.IRON_INGOT) && items.getFirst().amount() == amount;
    }

    private int ironInInventory() {
        return player().getInventory().getNonEquipmentItems().stream().filter(stack -> stack.is(Items.IRON_INGOT))
            .mapToInt(stack -> stack.getCount()).sum();
    }

    private boolean cursor(StorageView view, int amount) {
        var stack = player().containerMenu.getCarried();
        return hasIron(view, IRON - amount) && stack.getCount() == amount && (amount == 0 || stack.is(Items.IRON_INGOT));
    }

    private void testTransfer() {
        this.menuStep("Ctrl 左键取半组", () -> input().click(18, 52, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_CONTROL),
            view -> this.cursor(view, 32));
        this.capture("half-stack", 83, 134);
        this.menuStep("放回半组", () -> input().click(18, 52), view -> this.cursor(view, 0));
        this.menuStep("左键取整组", () -> input().click(18, 52), view -> this.cursor(view, 64));
        this.menuStep("右键存一件", () -> input().click(18, 52, InputConstants.MOUSE_BUTTON_RIGHT, 0), view -> this.cursor(view, 63));
        this.menuStep("左键存剩余", () -> input().click(18, 52), view -> this.cursor(view, 0));
        this.menuStep("右键取一件", () -> input().click(18, 52, InputConstants.MOUSE_BUTTON_RIGHT, 0), view -> this.cursor(view, 1));
        this.menuStep("还原铁锭", () -> input().click(18, 52), view -> this.cursor(view, 0));
        this.menuStep("Shift 点击背包存入", () -> input().click(142, 214, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT),
            view -> hasIron(view, IRON + 64) && this.ironInInventory() == 0);
        this.menuStep("Shift 点击库存取出", () -> input().click(18, 52, InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT),
            view -> hasIron(view, IRON) && this.ironInInventory() == 64);
        this.menuStep("漏斗投入三件并刷新已打开的菜单", () -> {
            var pos = this.origin.south().above();
            String hopper = pos.getX() + " " + pos.getY() + " " + pos.getZ();
            command("setblock " + hopper + " minecraft:hopper[facing=down]");
            command("item replace block " + hopper + " container.0 with minecraft:iron_ingot 3");
        }, view -> hasIron(view, IRON + 3));
        this.menuStep("按测试模组注册的堆叠上限排序", () -> input().click(176, 30), view -> {
            var items = view.page().items();
            return items.getFirst().resource().is(Items.IRON_PICKAXE) && items.get(1).resource().is(Items.ENDER_PEARL)
                && items.get(2).amount() == 1;
        });
        this.capture("stack-size", 5, 52);
        this.menuStep("恢复槽位排序", () -> input().click(176, 30), view -> view.page().items().getFirst().amount() == 1);
        this.closeMenu();
    }

    private int carriedStation() {
        var inventory = player().getInventory();
        for (int slot = 0; slot < 9; slot++) {
            var stack = inventory.getItem(slot);
            if (stack.is(AnvilStorageTest.STATION.get().asItem()) && stack.has(AnvilStorageTest.STORAGE_ID.get())) {
                return slot;
            }
        }
        return -1;
    }

    private void testRelocation(Minecraft client) {
        this.step("创造模式拆除非空设备", () -> gameMode().startDestroyBlock(this.origin.south(), Direction.UP),
            () -> player().level().getBlockState(this.origin.south()).isAir());
        this.step("拾取带库存引用的掉落物", () -> command("tp @e[type=item,distance=..4] @s"), () -> this.carriedStation() >= 0);
        this.step("重新放置掉落物", () -> use(this.carriedStation(), this.origin.south().below()),
            () -> player().level().getBlockEntity(this.origin.south()) instanceof StorageBlockEntity);
        this.verifyStation("重新放置后");
        this.closeMenu();
        this.saveAndQuit(client);
        this.step("重进测试世界", () -> client.createWorldOpenFlows().openWorld(this.world, client::stop), this::inWorld);
        this.verifyStation("重进世界后");
        this.capture("reloaded-iron", 18, 52);
        this.closeMenu();
    }

    private void verifyStation(String stage) {
        this.menuStep(stage + "打开站点", () -> use(7, this.origin.south()), view -> view.types() == 48);
        this.menuStep(stage + "保留组件", () -> input().search("S-45"), StorageClientTest::namedPaper);
        this.menuStep(stage + "铁锭数量", () -> input().search("iron_ingot"), view -> hasIron(view, IRON + 3));
    }

    private void closeMenu() {
        this.step("关闭菜单", () -> player().closeContainer(), this::inWorld);
    }

    private void saveAndQuit(Minecraft client) {
        this.step("保存并退出世界", () -> client.disconnectFromWorld(Component.literal(this.world)),
            () -> client.level == null && client.gui.screen() instanceof TitleScreen);
    }
}
