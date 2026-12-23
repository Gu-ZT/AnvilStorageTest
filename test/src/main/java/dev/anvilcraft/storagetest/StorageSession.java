package dev.anvilcraft.storagetest;

import dev.anvilcraft.storage.ItemStorage;
import dev.anvilcraft.storage.StorageAccess;
import dev.anvilcraft.storage.StorageOrder;
import dev.anvilcraft.storage.StoragePage;
import dev.anvilcraft.storage.StorageQuery;
import dev.anvilcraft.storage.StoredItem;
import dev.anvilcraft.storagetest.network.StorageView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/// 每个查看者单独保存检索结果。翻页只截取一段列表，不重新扫描仓库。
final class StorageSession {
    private final StorageBlockEntity source;
    private final ItemStorage storage;
    private final StorageAccess access;
    private StorageQuery query = new StorageQuery("", StorageOrder.SLOT);
    private List<StoredItem> results = List.of();
    private long revision = -1;
    private @Nullable StorageView lastView;
    private int index;
    private boolean changed = true;

    StorageSession(StorageBlockEntity source, ServerLevel server) {
        this.source = source;
        this.storage = source.storage(server);
        this.access = Objects.requireNonNull(source.access());
    }

    boolean valid(Player player) {
        return player.level() instanceof ServerLevel server && this.source.getLevel() == server
            && !this.source.isRemoved() && Container.stillValidBlockEntity(this.source, player)
            && this.source.storage(server) == this.storage;
    }

    void search(StorageQuery query, int index) {
        if (!this.query.equals(query)) {
            this.query = query;
            this.revision = -1;
        }
        if (this.index != index) {
            this.index = index;
            this.changed = true;
        }
    }

    @Nullable StorageView refresh(int menuId) {
        if (this.revision != this.storage.revision()) {
            this.results = this.query.select(this.storage.snapshot().items());
            this.revision = this.storage.revision();
            this.changed = true;
        }
        if (!this.changed) {
            return null;
        }
        StoragePage page = StoragePage.of(this.results, this.index, StorageMenu.PAGE_SIZE);
        this.index = page.index();
        this.changed = false;
        var previous = this.lastView;
        long sequence = 1;
        if (previous != null) {
            sequence = previous.sequence();
            if (!sameCells(previous.page(), page)) {
                sequence++;
            }
        }
        var next = new StorageView(menuId, sequence, this.storage.limits(), this.storage.usedSpace(), this.storage.types(), page);
        if (next.equals(previous)) {
            return null;
        }
        this.lastView = next;
        return next;
    }

    // 漏斗不断改变数量时，物品位置不变的点击仍然有效。实际可取数量以提交前的库存为准。
    private static boolean sameCells(StoragePage previous, StoragePage next) {
        if (previous.index() != next.index() || previous.items().size() != next.items().size()) {
            return false;
        }
        for (int cell = 0; cell < next.items().size(); cell++) {
            if (!previous.items().get(cell).resource().equals(next.items().get(cell).resource())) {
                return false;
            }
        }
        return true;
    }

    int store(ResourceHandler<ItemResource> from, int amount) {
        return ResourceHandlerUtil.move(from, this.access, item -> true, amount, null);
    }

    void take(ResourceHandler<ItemResource> to, ItemResource resource, boolean single) {
        int limit = resource.getMaxStackSize();
        if (single) {
            limit = 1;
        }
        int amount = (int) Math.min(limit, this.storage.count(resource));
        if (amount == 0) {
            return;
        }
        // 先尝试放入目标，再从索引扣除完全相同的数量。目标放不下的部分留在原处。
        try (var transaction = Transaction.openRoot()) {
            int inserted = ResourceHandlerUtil.insertStacking(to, resource, amount, transaction);
            if (inserted > 0 && this.access.extract(resource, inserted, transaction) == inserted) {
                transaction.commit();
            }
        }
    }
}
