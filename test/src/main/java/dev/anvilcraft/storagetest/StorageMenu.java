package dev.anvilcraft.storagetest;

import dev.anvilcraft.storage.StorageQuery;
import dev.anvilcraft.storagetest.network.StorageAction;
import dev.anvilcraft.storagetest.network.StorageSync;
import dev.anvilcraft.storagetest.network.StorageView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jspecify.annotations.Nullable;

/// 只有玩家背包使用原版槽位。仓库条目是只读页面，不把大数量塞进原版物品栈。
public final class StorageMenu extends AbstractContainerMenu {
    /// 每页展示的仓储条目格位数。
    public static final int PAGE_SIZE = 36;
    private final Player owner;
    private final @Nullable StorageSession session;
    private @Nullable StorageView view;
    private long lastRefresh = Long.MIN_VALUE;

    static StorageMenu client(MenuType<StorageMenu> type, int id, Inventory inventory) {
        return new StorageMenu(type, id, inventory, null);
    }

    StorageMenu(int id, Inventory inventory, StorageBlockEntity source) {
        this(AnvilStorageTest.MENU.get(), id, inventory, new StorageSession(source, (ServerLevel) inventory.player.level()));
    }

    private StorageMenu(MenuType<StorageMenu> type, int id, Inventory inventory, @Nullable StorageSession session) {
        super(type, id);
        this.owner = inventory.player;
        this.session = session;
        this.addStandardInventorySlots(inventory, 26, 148);
    }

    /// 返回当前菜单持有的只读页面视图，尚未收到服务端同步时返回 `null`。
    ///
    /// @return 当前页面视图，未同步时为 `null`
    public @Nullable StorageView view() {
        return this.view;
    }

    /// 在客户端接收服务端推送的页面视图，忽略菜单 ID 不匹配或序号过旧的更新。
    ///
    /// @param next 服务端下发的页面视图
    public void receive(StorageView next) {
        if (this.session == null && this.containerId == next.menuId() && (this.view == null || next.sequence() >= this.view.sequence())) {
            this.view = next;
        }
    }

    /// 在服务端更新当前会话的检索条件与目标页码，等待下一次刷新发送结果。
    ///
    /// @param query 检索条件与排序规则
    /// @param index 目标页码，从零开始
    public void search(StorageQuery query, int index) {
        if (this.session != null) {
            this.session.search(query, index);
        }
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (this.session == null || this.owner.containerMenu != this || Transaction.getLifecycle() != Transaction.Lifecycle.NONE) {
            return;
        }
        long tick = this.owner.level().getGameTime();
        if (this.lastRefresh == tick || !this.stillValid(this.owner)) {
            return;
        }
        // 合并同一游戏刻收到的查询与自动化变更，不为每个按键或漏斗重复排序。
        this.lastRefresh = tick;
        var next = this.session.refresh(this.containerId);
        if (next != null) {
            this.view = next;
            if (this.owner instanceof ServerPlayer player) {
                StorageSync.send(player, next);
            }
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (player != this.owner || !player.isAlive()) {
            return false;
        }
        if (this.session == null) {
            return player.level().isClientSide();
        }
        return this.session.valid(player);
    }

    private boolean canTransfer(Player player) {
        return player.containerMenu == this && !player.isSpectator() && this.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        if (this.session == null || !this.canTransfer(player) || slotIndex < 0 || slotIndex >= this.slots.size()) {
            return ItemStack.EMPTY;
        }
        var slot = this.getSlot(slotIndex);
        if (!slot.hasItem() || !slot.mayPickup(player)) {
            return ItemStack.EMPTY;
        }
        ItemStack before = slot.getItem().copy();
        var from = PlayerInventoryWrapper.of(player).getSlot(slot.getContainerSlot());
        if (this.session.store(from, before.getCount()) == 0) {
            return ItemStack.EMPTY;
        }
        return before;
    }

    /// 在服务端校验玩家状态、页面序号与格位范围后，执行指定的存储点击操作并同步变更。
    ///
    /// @param player 触发点击的玩家
    /// @param sequence 客户端提交的页面序号
    /// @param cell 页面内的格位索引
    /// @param action 本次点击对应的存储操作
    public void transfer(Player player, long sequence, int cell, StorageAction action) {
        if (this.session == null || !this.canTransfer(player) || this.view == null || sequence != this.view.sequence()
            || cell < 0 || cell >= PAGE_SIZE) {
            return;
        }
        var items = this.view.page().items();
        var selected = ItemResource.EMPTY;
        if (cell < items.size()) {
            selected = items.get(cell).resource();
        }
        var click = new StorageClick(selected, this.getCarried().getCount());
        action.apply(click);
        click.execute(this.session, player);
        this.broadcastChanges();
    }
}
