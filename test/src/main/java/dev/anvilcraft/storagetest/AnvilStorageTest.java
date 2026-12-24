package dev.anvilcraft.storagetest;

import dev.anvilcraft.lib.v2.network.register.NetworkRegistrar;
import dev.anvilcraft.lib.v2.registrum.Registrum;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntityEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.BlockEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.ItemEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.MenuEntry;
import dev.anvilcraft.lib.v2.registrum.util.entry.data.DataComponentEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.storage.StorageLimits;
import dev.anvilcraft.storage.StorageOrder;
import dev.anvilcraft.storagetest.client.StorageScreen;
import dev.anvilcraft.storagetest.network.StorageAction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Comparator;
import java.util.UUID;

/// 测试模组入口，注册四种存储设备、库存样本生成器、菜单、网络协议与示例扩展。
@Mod(AnvilStorageTest.ID)
public final class AnvilStorageTest {
    /// 测试模组标识。
    public static final String ID = "anvilstoragetest";
    /// 取走选中物品半组的示例扩展操作。
    public static final StorageAction TAKE_HALF = StorageAction.REGISTRY.register(id("take_half"),
        click -> click.take(Math.ceilDiv(click.stackSize(), 2)));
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

    /// 初始化测试模组，注册示例排序规则、网络协议、方块实体能力与 GameTest。
    ///
    /// @param bus 模组事件总线
    public AnvilStorageTest(IEventBus bus) {
        var byStackSize = new StorageOrder(Comparator.comparingInt(item -> item.resource().getMaxStackSize()));
        StorageOrder.REGISTRY.register(id("stack_size"), byStackSize);
        bus.addListener((RegisterPayloadHandlersEvent event) -> NetworkRegistrar.register(event.registrar("4"), ID));
        bus.addListener(AnvilStorageTest::registerCapabilities);
        StorageGameTests.register(REGISTRUM, bus);
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(ID, path);
    }

    private static BlockEntry<StorageBlock> storage(String name, StorageLimits limits) {
        // 背包、掉落物和菜单共用方块译名，语言文件只由方块注册一次。
        return REGISTRUM.block(name, properties -> new StorageBlock(properties, limits))
            .item()
            .properties(Item.Properties::useBlockDescriptionPrefix)
            .setData(ProviderType.LANG, NonNullBiConsumer.noop())
            .build()
            .register();
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.Item.BLOCK, STORAGE.get(), (entity, side) -> entity.access());
    }
}
