package dev.anvilcraft.storage;

import com.mojang.serialization.Codec;
import dev.anvilcraft.lib.v2.codec.CodecUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import net.neoforged.neoforge.transfer.item.ItemResource;

/// 将不可变物品及其数据组件与 `long` 数量分开保存，避免制造超出原版堆叠上限的物品栈。
///
/// @param resource 含数据组件的物品标识
/// @param amount 数量，只有空槽的数量为零
public record StoredItem(ItemResource resource, long amount) {
    static final StoredItem EMPTY = new StoredItem(ItemResource.EMPTY, 0);
    static final Codec<StoredItem> CODEC = CodecUtil.mapCodec(
        ItemResource.CODEC.fieldOf("resource").forGetter(StoredItem::resource),
        ExtraCodecs.POSITIVE_LONG.fieldOf("amount").forGetter(StoredItem::amount),
        StoredItem::new
    ).codec();
    /// 网络传输保留组件和完整数量，空槽可用零数量表示。
    public static final StreamCodec<RegistryFriendlyByteBuf, StoredItem> STREAM_CODEC = StreamCodec.composite(
        ItemResource.STREAM_CODEC, StoredItem::resource,
        ByteBufCodecs.VAR_LONG, StoredItem::amount,
        StoredItem::new
    );

    /// 校验物品与数量的一致性，防止负库存或有数量的空物品进入索引。
    public StoredItem {
        if (amount < 0 || resource.isEmpty() != (amount == 0)) {
            throw new IllegalArgumentException("物品和数量不匹配：" + resource + " × " + amount);
        }
    }
}
