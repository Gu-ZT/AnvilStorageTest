package dev.anvilcraft.storagetest.network;

/// 每次操作的物品和数量都由服务端从光标或已发送的页面取得。
public enum StorageAction {
    STORE_STACK,
    STORE_ONE,
    TAKE_STACK,
    TAKE_ONE,
    TAKE_TO_INVENTORY
}
