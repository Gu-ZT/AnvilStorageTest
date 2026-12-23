package dev.anvilcraft.storage;

import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/// 按 UUID 管理世界库存。主世界的 `SavedDataStorage` 可供不同维度的方块与物品共享，
/// 容器只需持有标识，区块卸载不会清空库存。
public final class StorageDirectory extends SavedData {
    private static final Codec<StorageDirectory> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, StorageSnapshot.CODEC)
        .fieldOf("storages").codec().xmap(StorageDirectory::new, StorageDirectory::snapshots);
    private final Map<UUID, ItemStorage> storages = new HashMap<>();

    private StorageDirectory() {
    }

    private StorageDirectory(Map<UUID, StorageSnapshot> saved) {
        saved.forEach((id, snapshot) -> this.storages.put(id, snapshot.open(this::setDirty)));
    }

    /// 用宿主模组的标识创建存档类型。将返回值传给 `getDataStorage().computeIfAbsent(...)`。
    public static SavedDataType<StorageDirectory> type(Identifier id) {
        return new SavedDataType<>(id, StorageDirectory::new, CODEC);
    }

    /// 创建独立库存并返回供方块或物品保存的引用。
    public UUID create(StorageLimits limits) {
        UUID id = UUID.randomUUID();
        this.storages.put(id, new ItemStorage(limits, this::setDirty));
        this.setDirty();
        return id;
    }

    /// 查找已有库存。陈旧引用不会隐式创建新库存。
    public Optional<ItemStorage> find(UUID id) {
        return Optional.ofNullable(this.storages.get(id));
    }

    /// 由最后一个持有者释放空库存，禁止在转移事务中删除库存。
    public boolean removeEmpty(UUID id) {
        ItemStorage storage = this.storages.get(id);
        if (storage == null || storage.types() != 0 || storage.inTransaction()) {
            return false;
        }
        this.storages.remove(id);
        this.setDirty();
        return true;
    }

    private Map<UUID, StorageSnapshot> snapshots() {
        Map<UUID, StorageSnapshot> saved = new HashMap<>();
        this.storages.forEach((id, storage) -> saved.put(id, storage.snapshot()));
        return saved;
    }
}
