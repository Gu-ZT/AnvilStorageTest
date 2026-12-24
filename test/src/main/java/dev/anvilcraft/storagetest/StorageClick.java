package dev.anvilcraft.storagetest;

import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.CarriedSlotWrapper;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
import org.jspecify.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.Function;

/// 只向操作处理器提供本次点击的信息。菜单在处理器返回后执行第一项有效请求，处理器不持有库存或玩家引用。
public final class StorageClick {
    private final ItemResource selected;
    private final int carriedCount;
    private @Nullable BiConsumer<StorageSession, Player> transfer;

    StorageClick(ItemResource selected, int carriedCount) {
        this.selected = selected;
        this.carriedCount = carriedCount;
    }

    /// 服务端页面中点击的物品，空格返回空资源。
    ///
    /// @return 被点击格位对应的物品资源
    public ItemResource selected() {
        return this.selected;
    }

    /// 所选物品的一组数量，空格返回零。
    ///
    /// @return 所选物品的最大堆叠数，空格为 `0`
    public int stackSize() {
        if (this.selected.isEmpty()) {
            return 0;
        }
        return this.selected.getMaxStackSize();
    }

    /// 服务端光标实际持有的数量。
    ///
    /// @return 光标持有的物品数量
    public int carriedCount() {
        return this.carriedCount;
    }

    /// 从光标存入最多指定数量的物品，允许点击空格存入。
    ///
    /// @param limit 本次最多存入的数量上限
    public void store(int limit) {
        if (this.transfer == null && limit > 0 && this.carriedCount > 0) {
            int amount = Math.min(limit, this.carriedCount);
            this.transfer = (session, player) -> session.store(CarriedSlotWrapper.of(player.containerMenu), amount);
        }
    }

    /// 光标为空时将选中的物品取到背包，最多一组。
    ///
    /// @param limit 本次最多取出的数量上限
    public void takeToInventory(int limit) {
        this.take(limit, player -> PlayerInventoryWrapper.of(player).getMainSlots());
    }

    /// 将选中的物品取到空光标，最多一组。
    ///
    /// @param limit 本次最多取出的数量上限
    public void take(int limit) {
        this.take(limit, player -> CarriedSlotWrapper.of(player.containerMenu));
    }

    private void take(int limit, Function<Player, ResourceHandler<ItemResource>> destination) {
        if (this.transfer == null && limit > 0 && this.carriedCount == 0 && !this.selected.isEmpty()) {
            this.transfer = (session, player) -> session.take(destination.apply(player), this.selected, limit);
        }
    }

    void execute(StorageSession session, Player player) {
        if (this.transfer != null) {
            this.transfer.accept(session, player);
        }
    }
}
