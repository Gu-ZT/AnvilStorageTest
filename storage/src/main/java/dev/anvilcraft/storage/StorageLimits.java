package dev.anvilcraft.storage;

import com.mojang.serialization.Codec;
import dev.anvilcraft.lib.v2.codec.CodecUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import net.neoforged.neoforge.transfer.item.ItemResource;

import java.util.Objects;

/// 描述存储容量。内置的有限容量模式以 64 件一组为基准，不可堆叠物品每件占 64 单位。
///
/// @param mode 在 [StorageMode#REGISTRY] 注册的容量规则
/// @param types 最多同时保存的物品种类数
/// @param space 由模式解释的空间配额，`UNLIMITED` 模式不使用此值
public record StorageLimits(StorageMode mode, int types, long space) {
    static final Codec<StorageLimits> CODEC = CodecUtil.mapCodec(
        StorageMode.CODEC.fieldOf("mode").forGetter(StorageLimits::mode),
        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("types").forGetter(StorageLimits::types),
        ExtraCodecs.NON_NEGATIVE_LONG.fieldOf("space").forGetter(StorageLimits::space),
        StorageLimits::new
    ).codec();
    /// 界面只需同步容量参数和当前页，不必传输整份库存。
    public static final StreamCodec<RegistryFriendlyByteBuf, StorageLimits> STREAM_CODEC = StreamCodec.composite(
        StorageMode.REGISTRY.streamCodec(), StorageLimits::mode,
        ByteBufCodecs.VAR_INT, StorageLimits::types,
        ByteBufCodecs.VAR_LONG, StorageLimits::space,
        StorageLimits::new
    );

    /// 创建容量限制。任一限制为零时，受该限制约束的新增物品无法存入。
    public StorageLimits {
        StorageMode.REGISTRY.id(Objects.requireNonNull(mode));
        if (types < 0 || space < 0) {
            throw new IllegalArgumentException("种类数和空间不能为负数");
        }
    }

    /// 创建所有种类共用 `space` 个空间单位的货箱。
    public static StorageLimits shared(long space) {
        return new StorageLimits(StorageMode.SHARED, Integer.MAX_VALUE, space);
    }

    /// 创建最多容纳 `types` 种物品、每种独享 `space` 个单位的仓库。
    public static StorageLimits perType(int types, long space) {
        return new StorageLimits(StorageMode.PER_TYPE, types, space);
    }

    /// 创建只受槽位索引和 `long` 计数范围约束的存储。
    public static StorageLimits unlimited() {
        return new StorageLimits(StorageMode.UNLIMITED, Integer.MAX_VALUE, Long.MAX_VALUE);
    }

    /// 返回单件物品的空间成本。空资源用于查询通用容量，按每件一个单位计算。
    public static int weight(ItemResource resource) {
        if (resource.isEmpty()) {
            return 1;
        }
        return Math.ceilDiv(64, resource.getMaxStackSize());
    }

    /// 计算不考虑其他物品占用时该物品的数量上限。
    public long capacity(ItemResource resource) {
        return this.mode.capacity(this, resource, 0);
    }

    /// 用共享空间计算进度；不使用共享空间时显示种类配额的进度。无配额或配额为零时返回零。
    public double fullness(long usedSpace, int usedTypes) {
        if (this.mode.sharesSpace() && this.space > 0) {
            return (double) usedSpace / this.space;
        }
        if (this.types == 0 || this.types == Integer.MAX_VALUE) {
            return 0;
        }
        return (double) usedTypes / this.types;
    }
}
