package dev.anvilcraft.storage;

import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.transfer.item.ItemResource;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

/// 以物品注册名、所在端的显示名或自定义名称搜索。`@` 限定命名空间，`#` 匹配物品标签。
/// 可对单个库存快照和联合端口的合并结果应用同一查询。
///
/// @param text 查询文本，空字符串匹配所有非空物品
/// @param order 排列方式
public record StorageQuery(String text, StorageOrder order) implements Predicate<ItemResource> {
    /// 忽略首尾空白与大小写，不随操作系统的语言改变结果。
    public StorageQuery {
        text = text.strip().toLowerCase(Locale.ROOT);
        Objects.requireNonNull(order);
    }

    /// 判断单件物品是否命中查询，不依赖物品数量。
    @Override
    public boolean test(ItemResource resource) {
        if (resource.isEmpty()) {
            return false;
        }
        if (this.text.isEmpty()) {
            return true;
        }
        var id = BuiltInRegistries.ITEM.getKey(resource.getItem());
        if (this.text.startsWith("@")) {
            return id.getNamespace().contains(this.text.substring(1));
        }
        if (this.text.startsWith("#")) {
            String pattern = this.text.substring(1);
            return resource.typeHolder().tags().anyMatch(tag -> tag.location().toString().contains(pattern));
        }
        return id.toString().contains(this.text) || resource.getHoverName().getString().toLowerCase(Locale.ROOT).contains(this.text);
    }

    /// 返回匹配的非空条目列表。可缓存到库存的下一次提交，翻页时无需再次检索。
    public List<StoredItem> select(List<StoredItem> items) {
        return this.select(items, resource -> true);
    }

    /// 在搜索前叠加宿主提供的分类规则，例如方块、不可堆叠物品或带特定组件的物品。
    public List<StoredItem> select(List<StoredItem> items, Predicate<ItemResource> category) {
        var results = items.stream().filter(item -> item.amount() > 0 && category.test(item.resource()) && this.test(item.resource()));
        if (this.order != StorageOrder.SLOT) {
            results = results.sorted(this.order.comparator());
        }
        return results.toList();
    }
}
