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
import net.neoforged.neoforge.transfer.item.CarriedSlotWrapper;
import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jspecify.annotations.Nullable;

/// 只有玩家背包使用原版槽位。仓库条目是只读页面，不把大数量塞进原版物品栈。
public final class StorageMenu extends AbstractContainerMenu {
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

    public @Nullable StorageView view() {
        return this.view;
    }

    public void receive(StorageView next) {
        if (this.session == null && this.containerId == next.menuId() && (this.view == null || next.sequence() >= this.view.sequence())) {
            this.view = next;
        }
    }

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

    public void transfer(Player player, long sequence, int cell, StorageAction action) {
        if (this.session == null || !this.canTransfer(player) || this.view == null || sequence != this.view.sequence()
            || cell < 0 || cell >= PAGE_SIZE) {
            return;
        }
        var cursor = CarriedSlotWrapper.of(this);
        if (action == StorageAction.STORE_STACK || action == StorageAction.STORE_ONE) {
            int count = this.getCarried().getCount();
            if (action == StorageAction.STORE_ONE) {
                count = Math.min(count, 1);
            }
            this.session.store(cursor, count);
        } else if (this.getCarried().isEmpty() && cell < this.view.page().items().size()) {
            var target = cursor;
            if (action == StorageAction.TAKE_TO_INVENTORY) {
                target = PlayerInventoryWrapper.of(player).getMainSlots();
            }
            var resource = this.view.page().items().get(cell).resource();
            this.session.take(target, resource, action == StorageAction.TAKE_ONE);
        }
        this.broadcastChanges();
    }
}
