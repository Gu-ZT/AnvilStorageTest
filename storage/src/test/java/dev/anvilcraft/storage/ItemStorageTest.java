package dev.anvilcraft.storage;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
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
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
    void invalidSnapshotsCannotLoseItemsSilently() {
        var entry = new StoredItem(this.sword, Long.MAX_VALUE);
        var oversized = new StorageSnapshot(StorageLimits.shared(Long.MAX_VALUE), List.of(entry));
        var duplicate = new StorageSnapshot(StorageLimits.unlimited(), List.of(entry, entry));
        Assertions.assertThrows(IllegalArgumentException.class, () -> oversized.open(this.changes::incrementAndGet));
        Assertions.assertThrows(IllegalArgumentException.class, () -> duplicate.open(this.changes::incrementAndGet));
    }
}
