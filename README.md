# AnvilStorageTest

本项目在 Minecraft 26.4.1 上独立实现铁砧工艺 26.1 分支的大容量物品存储规则。`storage` 是供其他模组嵌入的库，`test` 是 NeoForge 游戏测试模组。构建时不需要安装 AnvilCraft。

使用 JDK 25 和 Gradle Wrapper：`./gradlew.bat build`。Linux 和 macOS 使用 `./gradlew`。依赖版本见 [gradle.properties](gradle.properties)。

代码风格以 AnvilCraft `releases/26.1/1.6` 的 `e26b05837` 为准。将该版本的 `style.xml` 保存到 `.gradle/style.xml`，运行 `./gradlew.bat check -PanvilStyle=.gradle/style.xml` 执行严格检查。库的公开类型和方法使用 `///` Markdown Javadoc，每个类型独立成文件。

原创内容保留所有权利（ARR），详见 [LICENSE](LICENSE)。Gradle Wrapper、AnvilLib 等第三方依赖沿用各自许可证。

## 存储库

`ItemStorage` 实现 `ResourceHandler<ItemResource>`。以物品和全部数据组件为键，单次转移量为 `int`，累计数量为 `long`。共享和独立空间按 `ceil(64 / 最大堆叠数)` 计量；无限模式每种物品最多存 `Long.MAX_VALUE` 件。无限容量仍按实际存量扣除。需要无限供给时可以使用 NeoForge 的 `InfiniteResourceHandler`。

```java
var storage = new ItemStorage(StorageLimits.perType(1024, 65536), this::setChanged);
try (var transaction = Transaction.openRoot()) {
    int accepted = storage.insert(ItemResource.of(Items.STONE), 4096, transaction);
    if (accepted == 4096) {
        transaction.commit();
    }
}
```

在服务端线程访问库存。`expand`、槽位新增与复用、索引及容量变动支持嵌套事务；根事务提交后只通知一次。`StorageAccess` 可以逐物品过滤或销毁溢出，`LinkedStorage` 只向核心写入，按物品提取时依次使用核心和独立的端口库存。端口列表改变时重建视图。

`StorageSnapshot.CODEC` 可供自行持久化。跨区块引用可用 `StorageDirectory.type` 创建存档类型，在主世界 `getDataStorage().computeIfAbsent` 中获取目录。物品和方块只保存 UUID；释放最后一个引用前，先确认库存为空。槽号在重载后可能改变。

`./gradlew.bat :storage:test :storage:javadoc` 在 FML 测试环境中加载原版物品组件，验证库存行为并生成库文档。测试用的模组声明只存在于 `src/test`，不会打进库。
