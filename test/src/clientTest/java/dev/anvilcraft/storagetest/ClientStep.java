package dev.anvilcraft.storagetest;

import java.util.function.BooleanSupplier;

/// 每个操作只执行一次，后续客户端刻等待服务端回包或画面就绪。
record ClientStep(String name, Runnable action, BooleanSupplier complete) {
}
