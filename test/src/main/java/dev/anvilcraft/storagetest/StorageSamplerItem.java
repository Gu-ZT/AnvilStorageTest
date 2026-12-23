package dev.anvilcraft.storagetest;

import dev.anvilcraft.storage.ItemStorage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/// 在创造模式下一次性填充空设备，用少量操作复现跨页、组件变体、堆叠权重和超大计数。
public final class StorageSamplerItem extends Item {
    StorageSamplerItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var level = context.getLevel();
        if (player == null || !(level.getBlockEntity(context.getClickedPos()) instanceof StorageBlockEntity entity)) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel server) {
            if (!player.isCreative()) {
                player.sendOverlayMessage(Component.translatable("message.anvilstoragetest.creative_only"));
            } else if (entity.hasContents()) {
                player.sendOverlayMessage(Component.translatable("message.anvilstoragetest.not_empty"));
            } else if (populate(entity.storage(server))) {
                player.sendOverlayMessage(Component.translatable("message.anvilstoragetest.filled"));
            } else {
                player.sendOverlayMessage(Component.translatable("message.anvilstoragetest.no_space"));
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static boolean populate(ItemStorage storage) {
        try (var transaction = Transaction.openRoot()) {
            for (int index = 1; index <= 45; index++) {
                var paper = ItemResource.of(Items.PAPER).with(DataComponents.CUSTOM_NAME, Component.literal("S-" + index));
                if (storage.insert(paper, index, transaction) != index) {
                    return false;
                }
            }
            if (storage.insert(ItemResource.of(Items.ENDER_PEARL), 8, transaction) != 8
                || storage.insert(ItemResource.of(Items.IRON_PICKAXE), 2, transaction) != 2) {
                return false;
            }
            var iron = ItemResource.of(Items.IRON_INGOT);
            if (storage.insert(iron, 512, transaction) != 512) {
                return false;
            }
            long capacity = storage.getCapacityAsLong(storage.findSlot(iron), iron);
            if (capacity - storage.count(iron) >= Integer.MAX_VALUE
                && storage.insert(iron, Integer.MAX_VALUE, transaction) != Integer.MAX_VALUE) {
                return false;
            }
            transaction.commit();
            return true;
        }
    }
}
