package dev.anvilcraft.storagetest;

import dev.anvilcraft.storage.StorageLimits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

/// 四种设备共用实体，容量由新放置的方块决定。
public final class StorageBlock extends Block implements EntityBlock {
    private final StorageLimits limits;

    StorageBlock(Properties properties, StorageLimits limits) {
        super(properties.strength(1.5f, 1200).pushReaction(PushReaction.IMMOVEABLE));
        this.limits = limits;
    }

    StorageLimits limits() {
        return this.limits;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StorageBlockEntity(AnvilStorageTest.STORAGE.get(), pos, state);
    }

    @Override
    protected InteractionResult useItemOn(
        ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit
    ) {
        if (stack.is(AnvilStorageTest.SAMPLER.get())) {
            return InteractionResult.PASS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof StorageBlockEntity entity) {
            serverPlayer.openMenu(new SimpleMenuProvider((id, inventory, owner) -> new StorageMenu(id, inventory, entity), this.getName()));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        // 创造模式跳过战利品表，非空容器仍须掉落库存引用。
        if (level instanceof ServerLevel && player.preventsBlockDrops()
            && level.getBlockEntity(pos) instanceof StorageBlockEntity entity && entity.hasContents()) {
            ItemStack stack = new ItemStack(this);
            stack.applyComponents(entity.collectComponents());
            Block.popResource(level, pos, stack);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
