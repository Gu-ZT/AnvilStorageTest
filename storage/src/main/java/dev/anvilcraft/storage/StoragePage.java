package dev.anvilcraft.storage;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/// 用于向查看者同步的单页结果，不保留对完整检索列表的引用。空结果也占一页。
///
/// @param index 从零开始的页码
/// @param size 每页最多显示的条目数
/// @param matches 符合条件的物品种类总数
/// @param items 当前页的非空条目
public record StoragePage(int index, int size, int matches, List<StoredItem> items) {
    /// 限制单页传输的条目数，和存储本身的种类上限无关。
    public static final int MAX_SIZE = 256;
    /// 只传输本页的物品、数量和翻页信息，解码前限制列表长度。
    public static final StreamCodec<RegistryFriendlyByteBuf, StoragePage> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, StoragePage::index,
        ByteBufCodecs.VAR_INT, StoragePage::size,
        ByteBufCodecs.VAR_INT, StoragePage::matches,
        StoredItem.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_SIZE)), StoragePage::items,
        StoragePage::new
    );

    /// 验证页码、条目数和匹配总数一致，并复制当前页。
    public StoragePage {
        checkSize(size);
        if (matches < 0 || index < 0 || index >= pages(matches, size)) {
            throw new IllegalArgumentException("无效页码或匹配总数");
        }
        if (items.size() != Math.min(size, matches - index * size) || items.stream().anyMatch(item -> item.amount() == 0)) {
            throw new IllegalArgumentException("当前页的条目不完整");
        }
        items = List.copyOf(items);
    }

    /// 从已过滤排序的结果中取出一页。翻页越界或取出最后一种物品时，自动回到最近的有效页。
    public static StoragePage of(List<StoredItem> results, int index, int size) {
        checkSize(size);
        int matches = results.size();
        int actual = Math.clamp(index, 0, pages(matches, size) - 1);
        int start = actual * size;
        int end = start + Math.min(size, matches - start);
        return new StoragePage(actual, size, matches, results.subList(start, end));
    }

    /// 返回当前检索结果的总页数，至少为一。
    public int pages() {
        return pages(this.matches, this.size);
    }

    private static int pages(int matches, int size) {
        return Math.max(1, Math.ceilDiv(matches, size));
    }

    private static void checkSize(int size) {
        if (size <= 0 || size > MAX_SIZE) {
            throw new IllegalArgumentException("每页的条目数必须在 1 到 " + MAX_SIZE + " 之间");
        }
    }
}
