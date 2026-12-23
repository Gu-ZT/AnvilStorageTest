package dev.anvilcraft.storage;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.Objects;
import java.util.stream.Stream;

/// 检索结果的排列规则。排序键相同时保留原槽位顺序，避免组件变体在翻页时跳动。
public final class StorageOrder {
    private static final Comparator<StoredItem> BY_ID = Comparator.comparing(
        item -> BuiltInRegistries.ITEM.getKey(item.resource().getItem())
    );
    /// 需要在界面提供或经网络请求的排序规则必须在两端以相同 ID 注册。
    public static final StorageRegistry<StorageOrder> REGISTRY = new StorageRegistry<>();
    /// 按库存或联合端口中的原始顺序排列，省略排序步骤。
    public static final StorageOrder SLOT = REGISTRY.register(id("slot"), new StorageOrder());
    /// 按物品注册名升序排列。
    public static final StorageOrder ID = REGISTRY.register(id("id"), new StorageOrder(BY_ID));
    /// 数量从多到少，同数量按注册名排列。
    public static final StorageOrder AMOUNT = REGISTRY.register(id("amount"),
        new StorageOrder(Comparator.comparingLong(StoredItem::amount).reversed().thenComparing(BY_ID)));

    private final @Nullable Comparator<StoredItem> comparator;

    private StorageOrder() {
        this.comparator = null;
    }

    /// 通过比较器定义稳定排序。比较器只收到经过检索和分类筛选的非空条目。
    public StorageOrder(Comparator<StoredItem> comparator) {
        this.comparator = Objects.requireNonNull(comparator);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("anvilstorage", path);
    }

    Stream<StoredItem> sort(Stream<StoredItem> items) {
        if (this.comparator == null) {
            return items;
        }
        return items.sorted(this.comparator);
    }
}
