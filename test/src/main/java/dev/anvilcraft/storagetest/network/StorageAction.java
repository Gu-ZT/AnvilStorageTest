package dev.anvilcraft.storagetest.network;

import dev.anvilcraft.storage.StorageRegistry;
import dev.anvilcraft.storagetest.AnvilStorageTest;
import dev.anvilcraft.storagetest.StorageClick;
import net.minecraft.resources.Identifier;

/// 在服务端选择本次点击的转移方式。客户端只发送操作 ID，不提供物品、目标容器或数量。
@FunctionalInterface
public interface StorageAction {
    /// 存储操作注册表。
    StorageRegistry<StorageAction> REGISTRY = new StorageRegistry<>();
    /// 将光标持有的整组物品存入仓库。
    StorageAction STORE_STACK = register("store_stack", click -> click.store(click.carriedCount()));
    /// 将光标持有的单个物品存入仓库。
    StorageAction STORE_ONE = register("store_one", click -> click.store(1));
    /// 从仓库取出选中物品的一组到光标。
    StorageAction TAKE_STACK = register("take_stack", click -> click.take(click.stackSize()));
    /// 从仓库取出选中物品的单个到光标。
    StorageAction TAKE_ONE = register("take_one", click -> click.take(1));
    /// 从仓库取出选中物品的一组直接进入玩家背包。
    StorageAction TAKE_TO_INVENTORY = register("take_to_inventory", click -> click.takeToInventory(click.stackSize()));

    private static StorageAction register(String name, StorageAction action) {
        return REGISTRY.register(Identifier.fromNamespaceAndPath(AnvilStorageTest.ID, name), action);
    }

    /// 菜单完成玩家、距离、页序号和格位校验后才会调用处理器。
    ///
    /// @param click 本次点击上下文
    void apply(StorageClick click);
}
