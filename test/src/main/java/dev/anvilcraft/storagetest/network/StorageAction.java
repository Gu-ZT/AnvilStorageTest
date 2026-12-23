package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.storage.StorageRegistry;
import dev.anvilcraft.storagetest.AnvilStorageTest;
import dev.anvilcraft.storagetest.StorageClick;
import net.minecraft.resources.Identifier;

/// 在服务端选择本次点击的转移方式。客户端只发送操作 ID，不提供物品、目标容器或数量。
@FunctionalInterface
public interface StorageAction {
    StorageRegistry<StorageAction> REGISTRY = new StorageRegistry<>();
    StorageAction STORE_STACK = register("store_stack", click -> click.store(click.carriedCount()));
    StorageAction STORE_ONE = register("store_one", click -> click.store(1));
    StorageAction TAKE_STACK = register("take_stack", click -> click.take(click.stackSize()));
    StorageAction TAKE_ONE = register("take_one", click -> click.take(1));
    StorageAction TAKE_TO_INVENTORY = register("take_to_inventory", click -> click.takeToInventory(click.stackSize()));

    private static StorageAction register(String name, StorageAction action) {
        return REGISTRY.register(Identifier.fromNamespaceAndPath(AnvilStorageTest.ID, name), action);
    }

    /// 菜单完成玩家、距离、页序号和格位校验后才会调用处理器。
    void apply(StorageClick click);
}
