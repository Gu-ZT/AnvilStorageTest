package dev.anvilcraft.storagetest;

import dev.anvilcraft.lib.v2.network.register.NetworkRegistrar;
import dev.anvilcraft.lib.v2.registrum.Registrum;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntityEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.ItemEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.MenuEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.data.DataComponentEntry;
import dev.anvilcraft.storage.StorageLimits;
import dev.anvilcraft.storagetest.client.StorageScreen;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.UUID;

@Mod(AnvilStorageTest.ID)
public final class AnvilStorageTest {
    public static final String ID = "anvilstoragetest";
    private static final Registrum REGISTRUM = Registrum.create(ID).defaultCreativeTab(CreativeModeTabs.REDSTONE_BLOCKS);
    static final DataComponentEntry<UUID> STORAGE_ID = REGISTRUM.dataComponent("storage_id", UUID.class)
        .persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC).register();
    static final ItemEntry<StorageSamplerItem> SAMPLER = REGISTRUM.item("storage_sampler", StorageSamplerItem::new).register();
    static final BlockEntry<StorageBlock> CRATE = storage("crate", StorageLimits.shared(2048));
    static final BlockEntry<StorageBlock> LARGE_CRATE = storage("large_crate", StorageLimits.shared(65536));
    static final BlockEntry<StorageBlock> SHULKER_STORAGE = storage("shulker_storage", StorageLimits.perType(1024, 65536));
    static final BlockEntry<StorageBlock> STATION = storage("storage_station", StorageLimits.unlimited());
    static final BlockEntityEntry<StorageBlockEntity> STORAGE = REGISTRUM.blockEntity("storage", StorageBlockEntity::new)
        .validBlocks(CRATE, LARGE_CRATE, SHULKER_STORAGE, STATION).register();

    static final MenuEntry<StorageMenu> MENU = REGISTRUM.menu("storage", StorageMenu::client, () -> StorageScreen::new).register();

    public AnvilStorageTest(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> NetworkRegistrar.register(event.registrar("1"), ID));
        bus.addListener(AnvilStorageTest::registerCapabilities);
        StorageGameTests.register(REGISTRUM, bus);
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(ID, path);
    }

    private static BlockEntry<StorageBlock> storage(String name, StorageLimits limits) {
        return REGISTRUM.block(name, properties -> new StorageBlock(properties, limits)).simpleItem().register();
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.Item.BLOCK, STORAGE.get(), (entity, side) -> entity.access());
    }
}
