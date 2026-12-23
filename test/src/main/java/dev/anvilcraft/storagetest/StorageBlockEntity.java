package dev.anvilcraft.storagetest;

import dev.anvilcraft.storage.ItemStorage;
import dev.anvilcraft.storage.StorageAccess;
import dev.anvilcraft.storage.StorageDirectory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.EmptyResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/// 区块和掉落物只保留引用，不把所有物品复制到客户端或掉落物的组件里。
public final class StorageBlockEntity extends BlockEntity {
    private static final SavedDataType<StorageDirectory> DIRECTORY = StorageDirectory.type(AnvilStorageTest.id("inventories"));
    private static final String STORAGE_KEY = "storage_id";
    private @Nullable UUID storageId;

    StorageBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    static StorageDirectory directory(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(DIRECTORY);
    }

    ItemStorage storage(ServerLevel server) {
        StorageDirectory directory = directory(server);
        if (this.storageId != null) {
            ItemStorage existing = directory.find(this.storageId).orElse(null);
            if (existing != null) {
                return existing;
            }
        }
        var block = (StorageBlock) this.getBlockState().getBlock();
        this.storageId = directory.create(block.limits());
        this.setChanged();
        return directory.find(this.storageId).orElseThrow();
    }

    @Nullable StorageAccess access() {
        if (!(this.level instanceof ServerLevel) || this.isRemoved()) {
            return null;
        }
        // 禁止嵌入已绑定的存储设备，以免把唯一引用存进它自己。
        return new StorageAccess(this::currentTarget, item -> !item.has(AnvilStorageTest.STORAGE_ID.get()), item -> false);
    }

    private ResourceHandler<ItemResource> currentTarget() {
        if (this.isRemoved() || !(this.level instanceof ServerLevel server)) {
            return EmptyResourceHandler.instance();
        }
        return this.storage(server);
    }

    boolean references(ItemStorage storage) {
        return this.storageId != null && this.level instanceof ServerLevel server
            && directory(server).find(this.storageId).orElse(null) == storage;
    }

    boolean hasContents() {
        if (this.storageId == null || !(this.level instanceof ServerLevel server)) {
            return false;
        }
        return directory(server).find(this.storageId).map(storage -> storage.types() > 0).orElse(false);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (this.storageId != null && this.level instanceof ServerLevel server) {
            directory(server).removeEmpty(this.storageId);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (this.storageId != null) {
            output.store(STORAGE_KEY, UUIDUtil.CODEC, this.storageId);
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.storageId = input.read(STORAGE_KEY, UUIDUtil.CODEC).orElse(null);
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (this.storageId != null && this.hasContents()) {
            components.set(AnvilStorageTest.STORAGE_ID.get(), this.storageId);
        }
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter components) {
        super.applyImplicitComponents(components);
        UUID incoming = components.get(AnvilStorageTest.STORAGE_ID.get());
        if (incoming != null && !incoming.equals(this.storageId)) {
            if (this.storageId != null && this.level instanceof ServerLevel server) {
                directory(server).removeEmpty(this.storageId);
            }
            this.storageId = incoming;
            this.setChanged();
            this.invalidateCapabilities();
        }
    }
}
