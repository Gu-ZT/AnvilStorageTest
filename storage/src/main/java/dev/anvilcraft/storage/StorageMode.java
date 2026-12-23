package dev.anvilcraft.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.jspecify.annotations.Nullable;

import java.util.function.ToIntFunction;
import java.util.function.ToLongBiFunction;

/// 可组合的容量规则。共享空间消耗和单种物品上限可以单独启用或同时生效。
///
/// 注册时使用宿主自己的命名空间，规则必须在两端一致。已有存档使用的 ID 不应改变含义。
public final class StorageMode {
    /// 容量模式注册表，读档前必须完成注册。
    public static final StorageRegistry<StorageMode> REGISTRY = new StorageRegistry<>();
    /// 所有物品共用一个按堆叠大小计费的空间池。
    public static final StorageMode SHARED = REGISTRY.register(id("shared"), new StorageMode(StorageLimits::weight, null));
    /// 每种物品各自享有一份空间，组件不同的物品分别计数。
    public static final StorageMode PER_TYPE = REGISTRY.register(id("per_type"),
        new StorageMode(null, (limits, item) -> limits.space() / StorageLimits.weight(item)));
    /// 每种物品可保存到 `Long.MAX_VALUE` 件，不占用共享空间。
    public static final StorageMode UNLIMITED = REGISTRY.register(id("unlimited"), new StorageMode(null, null));
    static final Codec<StorageMode> CODEC = Codec.STRING.comapFlatMap(StorageMode::decode, mode -> REGISTRY.id(mode).toString());

    private final @Nullable ToIntFunction<ItemResource> sharedWeight;
    private final @Nullable ToLongBiFunction<StorageLimits, ItemResource> typeLimit;

    /// 定义容量规则。两个函数应无副作用，相同输入必须得到相同结果，增加配额时不应减少单种上限。
    ///
    /// @param sharedWeight 每件物品的正整数空间成本；`null` 表示不占共享空间，空槽默认按一单位估算
    /// @param typeLimit 单种物品的非负数量上限，需接受用于查询空槽的空资源；`null` 表示不额外限量
    public StorageMode(
        @Nullable ToIntFunction<ItemResource> sharedWeight,
        @Nullable ToLongBiFunction<StorageLimits, ItemResource> typeLimit
    ) {
        this.sharedWeight = sharedWeight;
        this.typeLimit = typeLimit;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("anvilstorage", path);
    }

    private static DataResult<StorageMode> decode(String name) {
        // 旧世界用不带命名空间的枚举名保存三种内置模式。新存档始终写入完整 ID。
        if (name.equals("shared") || name.equals("per_type") || name.equals("unlimited")) {
            return lookup(id(name));
        }
        var key = Identifier.tryParse(name);
        if (key == null || !key.toString().equals(name)) {
            return DataResult.error(() -> "无效的存储模式 ID：" + name);
        }
        return lookup(key);
    }

    private static DataResult<StorageMode> lookup(Identifier id) {
        return REGISTRY.find(id).map(DataResult::success).orElseGet(() -> DataResult.error(() -> "未知存储模式：" + id));
    }

    /// 是否需要为物品维护共享空间占用统计。
    public boolean sharesSpace() {
        return this.sharedWeight != null;
    }

    /// 是否对每种物品施加独立数量上限。
    public boolean hasTypeLimit() {
        return this.typeLimit != null;
    }

    int cost(ItemResource resource) {
        if (this.sharedWeight == null) {
            return 0;
        }
        if (resource.isEmpty()) {
            return 1;
        }
        int cost = this.sharedWeight.applyAsInt(resource);
        if (cost <= 0) {
            throw new IllegalArgumentException("共享空间成本必须为正数：" + resource);
        }
        return cost;
    }

    long capacity(StorageLimits limits, ItemResource resource, long occupied) {
        long maximum = Long.MAX_VALUE;
        if (this.typeLimit != null) {
            maximum = this.typeLimit.applyAsLong(limits, resource);
            if (maximum < 0) {
                throw new IllegalArgumentException("物品数量上限不能为负数：" + resource);
            }
        }
        if (this.sharesSpace()) {
            maximum = Math.min(maximum, (limits.space() - occupied) / this.cost(resource));
        }
        return maximum;
    }
}
