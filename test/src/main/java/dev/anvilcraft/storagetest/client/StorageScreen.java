package dev.anvilcraft.storagetest.client;

import dev.anvilcraft.storage.StorageMode;
import dev.anvilcraft.storage.StorageOrder;
import dev.anvilcraft.storage.StoredItem;
import dev.anvilcraft.storagetest.AnvilStorageTest;
import dev.anvilcraft.storagetest.StorageMenu;
import dev.anvilcraft.storagetest.network.SearchStoragePacket;
import dev.anvilcraft.storagetest.network.StorageAction;
import dev.anvilcraft.storagetest.network.StorageClickPacket;
import dev.anvilcraft.storagetest.network.StorageView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.function.BiPredicate;

/// 物品区只绘制服务端发来的当前页。背包和鼠标持有物仍由原版菜单同步。
public final class StorageScreen extends AbstractContainerScreen<StorageMenu> {
    private static final int GRID_X = 8;
    private static final int GRID_Y = 43;
    private static final int COLUMNS = 9;
    private static final int CELL_WIDTH = 22;
    private static final int CELL_HEIGHT = 20;
    private static final List<String> SUFFIXES = List.of("", "k", "M", "G", "T", "P", "E");
    private static final int ACCENT = 0xff6de2c8;
    private static final int TEXT = 0xffeff4fa;
    private static final SequencedMap<Identifier, BiPredicate<MouseButtonEvent, ItemStack>> SHORTCUTS = new LinkedHashMap<>();

    static {
        bindShortcut(StorageAction.STORE_STACK, (event, held) -> !held.isEmpty() && event.isLeftMouse());
        bindShortcut(StorageAction.STORE_ONE, (event, held) -> !held.isEmpty() && event.isRightMouse());
        bindShortcut(StorageAction.TAKE_STACK, (event, held) -> held.isEmpty() && event.isLeftMouse());
        bindShortcut(StorageAction.TAKE_ONE, (event, held) -> held.isEmpty() && event.isRightMouse());
        bindShortcut(StorageAction.TAKE_TO_INVENTORY, (event, held) -> held.isEmpty() && event.hasShiftDown());
        bindShortcut(AnvilStorageTest.TAKE_HALF, (event, held) ->
            held.isEmpty() && event.isLeftMouse() && event.hasControlDown() && !event.hasShiftDown());
    }

    private String text = "";
    private StorageOrder order = StorageOrder.SLOT;
    private int searchDelay;
    private boolean pressedCell;

    /// 创建存储界面实例并设置窗口尺寸。
    ///
    /// @param menu 绑定的存储菜单
    /// @param inventory 玩家背包
    /// @param title 界面标题
    public StorageScreen(StorageMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 214, 230);
    }

    /// 在客户端初始化时为已注册的操作绑定左右键手势。后注册的手势优先，匹配器只读光标物品。
    ///
    /// @param action 已注册的存储点击操作
    /// @param matches 鼠标事件与当前光标物品的匹配条件
    public static synchronized void bindShortcut(StorageAction action, BiPredicate<MouseButtonEvent, ItemStack> matches) {
        var id = StorageAction.REGISTRY.id(action);
        if (SHORTCUTS.putIfAbsent(id, Objects.requireNonNull(matches)) != null) {
            throw new IllegalArgumentException("存储操作已绑定手势：" + id);
        }
    }

    private static synchronized @Nullable StorageAction actionFor(MouseButtonEvent event, ItemStack held) {
        for (var binding : SHORTCUTS.reversed().entrySet()) {
            if (binding.getValue().test(event, held)) {
                return StorageAction.REGISTRY.find(binding.getKey()).orElseThrow();
            }
        }
        return null;
    }

    @Override
    protected void init() {
        super.init();
        var hint = label("search");
        var search = new EditBox(this.font, this.leftPos + 9, this.topPos + 23, 133, 16, hint);
        search.setHint(hint);
        search.setMaxLength(SearchStoragePacket.MAX_LENGTH);
        search.setValue(this.text);
        search.setResponder(value -> {
            this.text = value;
            this.searchDelay = 4;
        });
        this.addRenderableWidget(search);
        this.addRenderableWidget(Button.builder(this.orderName(), button -> {
            var orders = StorageOrder.REGISTRY.values();
            int next = (orders.indexOf(this.order) + 1) % orders.size();
            this.order = orders.get(next);
            button.setMessage(this.orderName());
            this.request(0);
        }).bounds(this.leftPos + 146, this.topPos + 22, 59, 18).tooltip(label("order")).build());
        this.addRenderableWidget(Button.builder(Component.literal("<"), button -> this.turn(-1))
            .bounds(this.leftPos + 103, this.topPos + 126, 18, 17).tooltip(label("previous")).build());
        this.addRenderableWidget(Button.builder(Component.literal(">"), button -> this.turn(1))
            .bounds(this.leftPos + 187, this.topPos + 126, 18, 17).tooltip(label("next")).build());
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.anvilstoragetest." + key, args);
    }

    private Component orderName() {
        var id = StorageOrder.REGISTRY.id(this.order);
        return Component.translatableWithFallback(id.toLanguageKey("storage_order"), id.getPath());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (this.searchDelay > 0) {
            this.searchDelay--;
            if (this.searchDelay == 0) {
                this.request(0);
            }
        }
    }

    private void request(int page) {
        this.searchDelay = 0;
        ClientPacketDistributor.sendToServer(new SearchStoragePacket(this.menu.containerId, page, this.text, this.order));
    }

    private void turn(int delta) {
        var view = this.menu.view();
        if (view == null || this.searchDelay != 0) {
            return;
        }
        int next = view.page().index() + delta;
        if (next >= 0 && next < view.page().pages()) {
            this.request(next);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        super.extractBackground(graphics);
        graphics.pose().pushMatrix();
        graphics.pose().translate(this.leftPos, this.topPos);
        graphics.fill(0, 0, this.imageWidth, this.imageHeight, 0xff111720);
        graphics.fill(1, 1, this.imageWidth - 1, this.imageHeight - 1, 0xff384659);
        graphics.fill(2, 2, this.imageWidth - 2, this.imageHeight - 2, 0xff202936);
        graphics.fill(9, 18, 205, 19, 0xff465568);
        var view = this.menu.view();
        if (view != null) {
            double fullness = view.limits().fullness(view.usedSpace(), view.types());
            graphics.fill(9, 18, 9 + (int) (196 * fullness), 19, ACCENT);
        }
        int hovered = this.cellAt(graphics.mouseX(), graphics.mouseY());
        for (int index = 0; index < StorageMenu.PAGE_SIZE; index++) {
            int x = GRID_X + index % COLUMNS * CELL_WIDTH;
            int y = GRID_Y + index / COLUMNS * CELL_HEIGHT;
            int color = index == hovered ? 0xff42615f : 0xff111923;
            graphics.fill(x, y, x + CELL_WIDTH - 1, y + CELL_HEIGHT - 1, color);
        }
        for (var slot : this.menu.slots) {
            graphics.fill(slot.x - 1, slot.y - 1, slot.x + 16, slot.y + 16, 0xff111923);
        }
        graphics.pose().popMatrix();
    }

    private static Component capacity(StorageView view) {
        var limits = view.limits();
        if (limits.mode().sharesSpace()) {
            return label("space", view.usedSpace(), limits.space());
        }
        if (limits.types() != Integer.MAX_VALUE) {
            return label("types", view.types(), limits.types());
        }
        if (limits.mode().hasTypeLimit()) {
            return label("total", view.types());
        }
        return label("unlimited", view.types());
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics) {
        var view = this.menu.view();
        if (view == null) {
            graphics.centeredText(this.font, label("loading"), 107, 78, TEXT);
            return;
        }
        var capacity = capacity(view);
        int right = 205 - this.font.width(capacity);
        String title = this.font.plainSubstrByWidth(this.title.getString(), right - 13);
        graphics.text(this.font, title, 9, 7, TEXT, false);
        graphics.text(this.font, capacity, right, 7, ACCENT, false);
        var page = view.page();
        graphics.text(this.font, label("matches", page.matches()), 9, 131, TEXT, false);
        graphics.centeredText(this.font, (page.index() + 1) + " / " + page.pages(), 154, 131, TEXT);
        int hovered = this.cellAt(graphics.mouseX(), graphics.mouseY());
        for (int index = 0; index < page.items().size(); index++) {
            this.drawItem(graphics, page.items().get(index), index, index == hovered);
        }
        if (page.items().isEmpty()) {
            graphics.centeredText(this.font, label("empty"), 107, 78, TEXT);
        }
        if (hovered >= page.items().size() && hovered >= 0) {
            graphics.setTooltipForNextFrame(label("store"), graphics.mouseX(), graphics.mouseY());
        }
        int y = graphics.mouseY() - this.topPos;
        if (y >= 4 && y <= 19 && graphics.mouseX() >= this.leftPos + 8 && graphics.mouseX() < this.leftPos + 206) {
            var lines = new ArrayList<Component>();
            lines.add(this.title);
            lines.add(capacity);
            var limits = view.limits();
            if (limits.mode().sharesSpace() && limits.types() != Integer.MAX_VALUE) {
                lines.add(label("types", view.types(), limits.types()));
            }
            if (limits.mode().hasTypeLimit()) {
                var id = StorageMode.REGISTRY.id(limits.mode());
                lines.add(Component.translatableWithFallback(id.toLanguageKey("storage_mode"), id.toString(), limits.space()));
            }
            lines.add(label("filter"));
            graphics.setTooltipForNextFrame(this.font, lines, Optional.empty(), graphics.mouseX(), graphics.mouseY());
        }
    }

    private void drawItem(GuiGraphicsExtractor graphics, StoredItem item, int index, boolean hovered) {
        int x = GRID_X + index % COLUMNS * CELL_WIDTH;
        int y = GRID_Y + index / COLUMNS * CELL_HEIGHT;
        var stack = item.resource().toStack();
        graphics.item(stack, x + 2, y + 1);

        graphics.pose().pushMatrix();
        graphics.pose().translate(x + CELL_WIDTH - 2, y + 12);
        graphics.pose().scale(0.72f);
        var amount = compact(item.amount());
        graphics.text(this.font, amount, -this.font.width(amount), 0, TEXT);
        graphics.pose().popMatrix();
        if (hovered) {
            var lines = new ArrayList<>(Screen.getTooltipFromItem(this.minecraft, stack));
            lines.add(Component.translatable("screen.anvilstoragetest.count", item.amount()).withStyle(ChatFormatting.AQUA));
            lines.add(label("take"));
            graphics.setTooltipForNextFrame(this.font, lines, Optional.empty(), graphics.mouseX(), graphics.mouseY());
        }
    }

    private static String compact(long amount) {
        int unit = 0;
        while (amount >= 1000) {
            amount /= 1000;
            unit++;
        }
        return amount + SUFFIXES.get(unit);
    }

    private int cellAt(double mouseX, double mouseY) {
        double x = mouseX - this.leftPos - GRID_X;
        double y = mouseY - this.topPos - GRID_Y;
        if (x < 0 || x >= COLUMNS * CELL_WIDTH || y < 0 || y >= StorageMenu.PAGE_SIZE / COLUMNS * CELL_HEIGHT) {
            return -1;
        }
        return (int) y / CELL_HEIGHT * COLUMNS + (int) x / CELL_WIDTH;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (this.cellAt(x, y) >= 0 && scrollY != 0) {
            this.turn(scrollY < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int cell = this.cellAt(event.x(), event.y());
        var view = this.menu.view();
        if (cell < 0 || view == null || !event.isLeftMouse() && !event.isRightMouse()) {
            return super.mouseClicked(event, doubleClick);
        }
        var action = actionFor(event, this.menu.getCarried());
        if (action == null) {
            return super.mouseClicked(event, doubleClick);
        }
        this.setFocused(null);
        this.pressedCell = true;
        ClientPacketDistributor.sendToServer(new StorageClickPacket(this.menu.containerId, view.sequence(), cell, action));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.pressedCell) {
            this.pressedCell = false;
            return true;
        }
        return super.mouseReleased(event);
    }
}
