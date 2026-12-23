package dev.anvilcraft.storage;

import io.netty.buffer.Unpooled;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.transfer.EmptyResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

class ItemStorageTest {
    private final AtomicInteger changes = new AtomicInteger();
    private final ItemResource stone = ItemResource.of(Items.STONE);
    private final ItemResource pearl = ItemResource.of(Items.ENDER_PEARL);
    private final ItemResource sword = ItemResource.of(Items.IRON_SWORD);

    @BeforeAll
    static void bindItemComponents() {
        // FML 的单元测试环境只注册物品，默认组件还需要真实的数据包和标签。
        var packs = List.of(ServerPacksSource.createVanillaPackSource().fullResources());
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA, packs)) {
            var registries = RegistryLayer.createRegistryAccess().getLayer(RegistryLayer.STATIC);
            var tags = TagLoader.loadTagsForExistingRegistries(resources, registries);
            var context = TagLoader.buildUpdatedLookups(registries, tags);
            var world = RegistryDataLoader.load(resources, context, RegistryDataLoader.WORLD_REGISTRIES, Runnable::run, tags).join();
            var lookup = HolderLookup.Provider.create(Stream.concat(context.stream(), world.listRegistries()));
            BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup).forEach(pending -> pending.apply());
        }
    }

    @Test
    void sharedSpaceRespectsStackSizeAndCommitsOnce() {
        var storage = new ItemStorage(StorageLimits.shared(80), this.changes::incrementAndGet);
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(1, storage.insert(this.sword, 3, transaction));
            Assertions.assertEquals(3, storage.insert(this.pearl, 3, transaction));
            Assertions.assertEquals(4, storage.insert(this.stone, 32, transaction));
            Assertions.assertEquals(0, storage.insert(this.pearl, 1, transaction));
            Assertions.assertEquals(0, this.changes.get());
            transaction.commit();
        }
        Assertions.assertEquals(1, this.changes.get());
        Assertions.assertEquals(1, storage.fullness());
        Assertions.assertEquals(4, storage.getCapacityAsLong(storage.findSlot(this.stone), this.stone));
    }

    @Test
    void nestedRollbackRestoresMovedEntriesAndNewSlots() {
        var storage = new ItemStorage(StorageLimits.shared(120), this.changes::incrementAndGet);
        try (var root = Transaction.openRoot()) {
            storage.insert(this.stone, 10, root);
            try (var child = Transaction.open(root)) {
                storage.extract(this.stone, 10, child);
                storage.insert(this.sword, 1, child);
                storage.insert(this.stone, 11, child);
                storage.expand(StorageLimits.shared(200), child);
                try (var deep = Transaction.open(child)) {
                    storage.insert(this.pearl, 12, deep);
                    deep.commit();
                }
            }
            Assertions.assertEquals(10, storage.usedSpace());
            Assertions.assertEquals(10, storage.count(this.stone));
            Assertions.assertEquals(0, storage.findSlot(this.stone));
            Assertions.assertEquals(-1, storage.findSlot(this.sword));
            Assertions.assertEquals(120, storage.limits().space());
            Assertions.assertEquals(2, storage.size());
        }
        Assertions.assertEquals(1, storage.size());
        Assertions.assertEquals(0, storage.types());
        Assertions.assertEquals(0, storage.revision());
        Assertions.assertEquals(0, this.changes.get());
    }

    @Test
    void perTypeKeepsComponentsSeparateAndReusesVacancies() {
        var storage = new ItemStorage(StorageLimits.perType(2, 64), this.changes::incrementAndGet);
        ItemStack stack = this.stone.toStack();
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("样本"));
        ItemResource named = ItemResource.of(stack);
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(64, storage.insert(this.stone, 90, transaction));
            Assertions.assertEquals(0, storage.insert(1, this.stone, 1, transaction));
            Assertions.assertEquals(64, storage.insert(named, 70, transaction));
            Assertions.assertEquals(0, storage.insert(this.pearl, 1, transaction));
            Assertions.assertEquals(64, storage.extract(this.stone, 70, transaction));
            Assertions.assertEquals(16, storage.insert(this.pearl, 32, transaction));
            Assertions.assertEquals(0, storage.findSlot(this.pearl));
            Assertions.assertEquals(64, storage.count(named));
            transaction.commit();
        }
        Assertions.assertEquals(storage.snapshot(), storage.snapshot().open(this.changes::incrementAndGet).snapshot());
    }

    @Test
    void longAmountsNeverWrapOrTruncate() {
        var storage = new ItemStorage(StorageLimits.unlimited(), this.changes::incrementAndGet);
        try (var transaction = Transaction.openRoot()) {
            storage.insert(this.sword, Integer.MAX_VALUE, transaction);
            storage.insert(this.sword, 2, transaction);
            transaction.commit();
        }
        Assertions.assertEquals(2L + Integer.MAX_VALUE, storage.count(this.sword));
        var entry = new StoredItem(this.sword, Long.MAX_VALUE - 1);
        var full = new StorageSnapshot(storage.limits(), List.of(entry)).open(this.changes::incrementAndGet);
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(1, full.insert(this.sword, 7, transaction));
            Assertions.assertEquals(0, full.insert(this.sword, 1, transaction));
            Assertions.assertEquals(Long.MAX_VALUE, full.count(this.sword));
            transaction.commit();
        }
    }

    @Test
    void linkedExtractionRespectsOwnershipAndRollsBackAcrossPorts() {
        var core = new ItemStorage(StorageLimits.unlimited(), this.changes::incrementAndGet);
        var port = new ItemStorage(StorageLimits.shared(128), this.changes::incrementAndGet);
        var link = new LinkedStorage(core, List.of(port, port, core));
        try (var transaction = Transaction.openRoot()) {
            link.insert(this.stone, 5, transaction);
            port.insert(this.stone, 8, transaction);
            transaction.commit();
        }
        Assertions.assertEquals(List.of(new StoredItem(this.stone, 13)), link.contents());
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(1, link.extract(core.size(), this.stone, 1, transaction));
            Assertions.assertEquals(5, core.count(this.stone));
            Assertions.assertEquals(9, link.extract(this.stone, 9, transaction));
            Assertions.assertEquals(0, core.count(this.stone));
            Assertions.assertEquals(3, port.count(this.stone));
        }
        Assertions.assertEquals(5, core.count(this.stone));
        Assertions.assertEquals(8, port.count(this.stone));
    }

    @Test
    void overflowNeverBypassesProtection() {
        var storage = new ItemStorage(StorageLimits.shared(3), this.changes::incrementAndGet);
        var access = new StorageAccess(storage, resource -> !resource.equals(this.sword), this.stone::equals);
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(7, access.insert(this.stone, 7, transaction));
            Assertions.assertEquals(3, storage.count(this.stone));
            Assertions.assertEquals(0, access.insert(this.pearl, 1, transaction));
            Assertions.assertEquals(0, access.insert(this.sword, 1, transaction));
            Assertions.assertEquals(0, access.insert(1, this.stone, 1, transaction));
        }
        Assertions.assertEquals(0, storage.usedSpace());
    }

    @Test
    void worldDirectoryRoundTripsAndRetainsDirtyTracking() {
        var type = StorageDirectory.type(Identifier.fromNamespaceAndPath("storagechecks", "test"));
        var directory = type.constructor().get();
        var id = directory.create(StorageLimits.unlimited());
        ItemStorage storage = directory.find(id).orElseThrow();
        ItemStack named = this.pearl.toStack();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("测试样本"));
        var sample = ItemResource.of(named);
        directory.setDirty(false);
        try (var transaction = Transaction.openRoot()) {
            storage.insert(sample, Integer.MAX_VALUE, transaction);
            storage.insert(sample, 15, transaction);
            Assertions.assertFalse(directory.isDirty());
            transaction.commit();
        }
        Assertions.assertTrue(directory.isDirty());
        var ops = RegistryLayer.createRegistryAccess().compositeAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag = type.codec().encodeStart(ops, directory).getOrThrow();
        var restored = type.codec().parse(ops, tag).getOrThrow();
        var loaded = restored.find(id).orElseThrow();
        Assertions.assertEquals(15L + Integer.MAX_VALUE, loaded.count(sample));
        Assertions.assertFalse(restored.removeEmpty(id));
        try (var transaction = Transaction.openRoot()) {
            loaded.extract(sample, 15, transaction);
            loaded.extract(sample, Integer.MAX_VALUE, transaction);
            Assertions.assertFalse(restored.removeEmpty(id));
            transaction.commit();
        }
        Assertions.assertTrue(restored.isDirty());
        Assertions.assertTrue(restored.removeEmpty(id));
        Assertions.assertTrue(restored.find(id).isEmpty());
    }

    @Test
    void indexedTransferRollsBackBothSidesAndHonorsRemainingSpace() {
        var source = new ItemStorage(StorageLimits.unlimited(), this.changes::incrementAndGet);
        var port = new ItemStorage(StorageLimits.shared(64), this.changes::incrementAndGet);
        var target = new ItemStorage(StorageLimits.shared(12), this.changes::incrementAndGet);
        var access = new StorageAccess(new LinkedStorage(source, List.of(port)), item -> true, item -> false);
        try (var setup = Transaction.openRoot()) {
            source.insert(this.stone, 3, setup);
            port.insert(this.stone, 20, setup);
            target.insert(this.stone, 2, setup);
            setup.commit();
        }
        try (var simulation = Transaction.openRoot()) {
            Assertions.assertEquals(10, access.moveTo(target, this.stone, 64, simulation));
            Assertions.assertEquals(0, source.types());
            Assertions.assertEquals(13, port.count(this.stone));
            Assertions.assertEquals(12, target.count(this.stone));
        }
        Assertions.assertEquals(3, source.count(this.stone));
        Assertions.assertEquals(20, port.count(this.stone));
        Assertions.assertEquals(2, target.count(this.stone));
        try (var transfer = Transaction.openRoot()) {
            Assertions.assertEquals(10, access.moveTo(target, this.stone, 64, transfer));
            Assertions.assertEquals(0, access.moveTo(target, this.stone, 64, transfer));
            transfer.commit();
        }
        Assertions.assertEquals(13, port.count(this.stone));
        Assertions.assertEquals(12, target.count(this.stone));
    }

    @Test
    void disconnectedAccessRejectsEvenDisposableItemsAndStaleIndices() {
        var access = new StorageAccess(EmptyResourceHandler::instance, item -> true, item -> true);
        Assertions.assertTrue(access.getResource(1).isEmpty());
        Assertions.assertEquals(0, access.getAmountAsLong(1));
        Assertions.assertEquals(0, access.getCapacityAsLong(1, this.stone));
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertEquals(0, access.insert(this.stone, 3, transaction));
            Assertions.assertEquals(0, access.insert(1, this.stone, 3, transaction));
            Assertions.assertEquals(0, access.extract(1, this.stone, 3, transaction));
        }
    }

    @Test
    void invalidSnapshotsCannotLoseItemsSilently() {
        var entry = new StoredItem(this.sword, Long.MAX_VALUE);
        var oversized = new StorageSnapshot(StorageLimits.shared(Long.MAX_VALUE), List.of(entry));
        var duplicate = new StorageSnapshot(StorageLimits.unlimited(), List.of(entry, entry));
        Assertions.assertThrows(IllegalArgumentException.class, () -> oversized.open(this.changes::incrementAndGet));
        Assertions.assertThrows(IllegalArgumentException.class, () -> duplicate.open(this.changes::incrementAndGet));
    }

    @Test
    void queryFiltersSortsAndClampsPages() {
        var named = this.stone.with(DataComponents.CUSTOM_NAME, Component.literal("样本 A"));
        var items = List.of(new StoredItem(this.stone, 7), new StoredItem(this.pearl, 42), new StoredItem(named, Long.MAX_VALUE));
        var query = new StorageQuery(" @Minecraft ", StorageOrder.AMOUNT);
        var results = query.select(items);
        Assertions.assertEquals(List.of(items.get(2), items.get(1), items.get(0)), results);
        Assertions.assertEquals(List.of(items.get(2)), new StorageQuery("样本 a", StorageOrder.ID).select(items));
        Assertions.assertEquals(List.of(items.get(0), items.get(2)), new StorageQuery("stone", StorageOrder.ID).select(items));
        Assertions.assertEquals(List.of(items.get(1)), query.select(items, resource -> resource.getMaxStackSize() < 64));
        var page = StoragePage.of(results, Integer.MAX_VALUE, 2);
        Assertions.assertEquals(2, page.pages());
        Assertions.assertEquals(1, page.index());
        Assertions.assertEquals(List.of(items.getFirst()), page.items());
        Assertions.assertEquals(0, StoragePage.of(List.of(), -1, 2).index());
        Assertions.assertThrows(IllegalArgumentException.class, () -> StoragePage.of(items, 0, StoragePage.MAX_SIZE + 1));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new StoragePage(0, 2, 1, List.of()));
    }

    @Test
    void pageCodecKeepsFullCountsAndComponents() {
        var named = this.pearl.with(DataComponents.CUSTOM_NAME, Component.literal("保留组件"));
        var page = StoragePage.of(List.of(new StoredItem(named, Long.MAX_VALUE)), 0, 36);
        var limits = StorageLimits.perType(1024, 65536);
        var registry = RegistryLayer.createRegistryAccess().compositeAccess();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registry, ConnectionType.NEOFORGE);
        try {
            StorageLimits.STREAM_CODEC.encode(buffer, limits);
            StoragePage.STREAM_CODEC.encode(buffer, page);
            Assertions.assertEquals(limits, StorageLimits.STREAM_CODEC.decode(buffer));
            Assertions.assertEquals(page, StoragePage.STREAM_CODEC.decode(buffer));
            Assertions.assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void customModeCombinesSharedSpaceAndPerTypeLimitsAcrossReloads() {
        var id = Identifier.fromNamespaceAndPath("example", "hybrid");
        var mode = StorageMode.REGISTRY.register(id, new StorageMode(item -> 3, (limits, item) -> 4));
        var limits = new StorageLimits(mode, 3, 17);
        var storage = new ItemStorage(limits, this.changes::incrementAndGet);
        try (var root = Transaction.openRoot()) {
            Assertions.assertEquals(4, storage.insert(this.stone, 9, root));
            Assertions.assertEquals(1, storage.insert(this.pearl, 9, root));
            Assertions.assertEquals(0, storage.insert(this.sword, 1, root));
            Assertions.assertEquals(4, storage.getCapacityAsLong(storage.findSlot(this.stone), this.stone));
            try (var nested = Transaction.open(root)) {
                storage.extract(this.stone, 3, nested);
                Assertions.assertEquals(3, storage.insert(this.pearl, 9, nested));
            }
            Assertions.assertEquals(1, storage.count(this.pearl));
            Assertions.assertEquals(15, storage.usedSpace());
            root.commit();
        }
        var registry = RegistryLayer.createRegistryAccess().compositeAccess();
        var ops = registry.createSerializationContext(NbtOps.INSTANCE);
        var tag = StorageSnapshot.CODEC.encodeStart(ops, storage.snapshot()).getOrThrow();
        var loaded = StorageSnapshot.CODEC.parse(ops, tag).getOrThrow().open(this.changes::incrementAndGet);
        Assertions.assertEquals(storage.snapshot(), loaded.snapshot());
        Assertions.assertEquals(storage.usedSpace(), loaded.usedSpace());
        Assertions.assertEquals(15d / 17, loaded.fullness());
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registry, ConnectionType.NEOFORGE);
        try {
            StorageLimits.STREAM_CODEC.encode(buffer, limits);
            Assertions.assertEquals(limits, StorageLimits.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        var tooMany = new StorageSnapshot(limits, List.of(new StoredItem(this.stone, 5)));
        var tooHeavy = new StorageSnapshot(limits, List.of(new StoredItem(this.stone, 3), new StoredItem(this.pearl, 3)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> tooMany.open(this.changes::incrementAndGet));
        Assertions.assertThrows(IllegalArgumentException.class, () -> tooHeavy.open(this.changes::incrementAndGet));
    }

    @Test
    void invalidCustomRulesCannotCorruptInventory() {
        var free = StorageMode.REGISTRY.register(Identifier.parse("example:free"), new StorageMode(item -> 0, null));
        var shrinking = StorageMode.REGISTRY.register(Identifier.parse("example:shrinking"),
            new StorageMode(null, (limits, item) -> 10 - limits.space()));
        var invalid = new ItemStorage(new StorageLimits(free, 2, 9), this.changes::incrementAndGet);
        var storage = new ItemStorage(new StorageLimits(shrinking, 2, 5), this.changes::incrementAndGet);
        try (var transaction = Transaction.openRoot()) {
            Assertions.assertThrows(IllegalArgumentException.class, () -> invalid.insert(this.stone, 1, transaction));
            Assertions.assertEquals(5, storage.insert(this.stone, 10, transaction));
            Assertions.assertThrows(IllegalArgumentException.class, () -> storage.expand(new StorageLimits(shrinking, 2, 6), transaction));
            Assertions.assertThrows(IllegalArgumentException.class, () -> storage.expand(new StorageLimits(shrinking, 2, 11), transaction));
            transaction.commit();
        }
        Assertions.assertEquals(0, invalid.types());
        Assertions.assertEquals(0, invalid.revision());
        Assertions.assertEquals(5, storage.limits().space());
        Assertions.assertEquals(5, storage.count(this.stone));
    }

    @Test
    void registeredOrderPreservesTiesAndComparesFullAmountsBeforePaging() {
        var order = new StorageOrder(Comparator.comparingLong(StoredItem::amount));
        StorageOrder.REGISTRY.register(Identifier.parse("example:ascending"), order);
        var named = this.stone.with(DataComponents.CUSTOM_NAME, Component.literal("第二种石头"));
        var items = List.of(new StoredItem(this.pearl, Long.MAX_VALUE), new StoredItem(this.stone, 3), new StoredItem(named, 3));
        var buffer = Unpooled.buffer();
        try {
            var codec = StorageOrder.REGISTRY.streamCodec();
            codec.encode(buffer, order);
            var results = new StorageQuery("", codec.decode(buffer)).select(items);
            Assertions.assertEquals(List.of(items.get(1), items.get(2)), StoragePage.of(results, 0, 2).items());
            Assertions.assertEquals(List.of(items.getFirst()), StoragePage.of(results, 1, 2).items());
            Assertions.assertEquals(items, new StorageQuery("", StorageOrder.SLOT).select(items));
        } finally {
            buffer.release();
        }
    }
}
