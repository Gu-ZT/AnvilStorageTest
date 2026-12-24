# AnvilStorageTest

AnvilStorageTest 在 Minecraft **26.4.1** 上独立实现铁砧工艺 26.1 的大容量物品存储规则。`storage` 是可嵌入的 Java 库，`test` 是可运行的 NeoForge 测试模组，不需要安装 AnvilCraft。

参考版本：AnvilCraft `releases/26.1/1.6` 的 `e26b05837`。本实验不读取原模组存档，也没有移植合成、切石、远程终端等外围玩法。请使用测试世界。

## 在游戏里试用

使用 JDK 25，在仓库根目录运行以下命令。Linux 和 macOS 将 `./gradlew.bat` 换成 `./gradlew`。NeoForge 和 AnvilLib 的版本见 [gradle.properties](gradle.properties)。

```powershell
./gradlew.bat :test:runClient
```

1. 新建允许命令的创造模式世界，执行 `/function anvilstoragetest:kit` 领取四种设备、库存样本生成器、漏斗和测试物品。也可从创造模式的红石物品栏取得测试设备。
2. 放置超维存储站，用库存样本生成器右键空设备，切换到空手后再次右键。应看到 **48 种物品、共 2 页**。按数量排序后，悬停铁锭应显示 **2,147,484,159** 件。生成器不会改写非空设备，生存模式下无效。
3. 搜索 `S-45` 找到特定名称的纸，搜索 `paper` 查看全部 45 种纸。也可输入 `@minecraft` 或 `#pickaxes`，分别按命名空间、标签筛选。名称匹配采用服务端语言，客户端翻译不同时可用物品 ID。
4. 用漏斗输入或取出物品，观察已打开的菜单刷新。拆掉非空设备后，将掉落物重新放置，检查数量与组件是否保留。

| 操作 | 结果 |
| --- | --- |
| 空光标左键 / 右键点击库存 | 取一组 / 取一件，最多取实际可用数量 |
| 空光标 Ctrl 左键点击库存 | 取所选物品的半组，向上取整。例如铁锭取 32 件，末影珍珠取 8 件 |
| 光标持有物品时左键 / 右键点击库存区域 | 存入整组 / 一件，放不下的留在光标上 |
| Shift 点击背包 / 库存 | 快速存入 / 取到背包，优先合并已有堆叠 |
| 点击排序按钮 | 依次切换槽位顺序、物品 ID、数量降序和测试模组注册的堆叠上限升序 |
| 在库存区域滚轮或点击左右箭头 | 翻页，每页 36 种；悬停物品查看完整数量 |

## 设备容量

| 设备 | 注册名（命名空间 `anvilstoragetest`） | 规则 |
| --- | --- | --- |
| 货箱 | `crate` | 共享 2,048 单位 |
| 大型货箱 | `large_crate` | 共享 65,536 单位 |
| 潜影容器 | `shulker_storage` | 最多 1,024 种，每种独享 65,536 单位 |
| 超维存储站 | `storage_station` | 动态槽位，每种最多 `Long.MAX_VALUE` 件 |

共享和独立空间的单件成本为 `ceil(64 / 最大堆叠数)`，例如铁锭占 1、末影珍珠占 4、铁镐占 64。组件不同的同名物品分别计数。超维存储站保留真实库存，取出后会扣减，不是无限供给设备。

## 复用存储库

[storage](storage/src/main/java/dev/anvilcraft/storage) 只依赖 Minecraft、NeoForge 和 AnvilLib Codec，不注册游戏内容。库不是可直接安装的模组，宿主需要提供依赖并在服务端线程使用。参见 [测试模组的构建配置](test/build.gradle) 中的源码集和打包方式。

```java
var storage = new ItemStorage(StorageLimits.perType(1024, 65536), this::setChanged);
try (var transaction = Transaction.openRoot()) {
    int accepted = storage.insert(ItemResource.of(Items.STONE), 4096, transaction);
    if (accepted == 4096) {
        transaction.commit();
    }
}
```

- `ItemStorage` 实现 `ResourceHandler<ItemResource>`，单次转移量为 `int`，累计数量为 `long`。物品与组件作为索引键。插入、取出和 `expand` 扩容可在同一事务中撤销；只有根事务提交后才通知持有者。
- `StorageAccess` 提供入口过滤、可选的溢出销毁和按索引原子转移 `moveTo`。测试方块默认不销毁溢出物品，也不接受携带库存引用的设备。`LinkedStorage` 只向核心写入，按物品取出时先扣核心再扣独立端口。端口列表变化时重建视图。
- `StorageSnapshot.CODEC` 用于独立持久化。跨区块或跨维度引用可使用 `StorageDirectory.type` 创建存档类型，在主世界 `getDataStorage().computeIfAbsent` 中读取。方块和掉落物只保存 UUID，复制引用不会复制库存。重载后槽号可能变化，持久引用不要使用槽号。
- `StorageQuery` 可对快照或联合库存进行检索和分类。`StoragePage` 只编码一页数据，保留完整组件和 `long` 数量，不把超量物品塞进原版 `ItemStack`。

[test](test/src/main/java/dev/anvilcraft/storagetest) 使用 AnvilLib Registrum 注册设备和菜单，Network 接收翻页、检索和点击请求，RPC 仅向查看者推送当前页。客户端不提供库存 UUID、物品内容或提取数量。服务端校验玩家、容器、距离、方块实体和页面序号，再通过 NeoForge 事务同步转移库存、背包与光标物品。

## 注册扩展

在宿主模组的双端初始化代码中注册容量和排序规则，早于读档及打开菜单。每个注册表只允许追加，同一 ID 和同一实例都只能注册一次。下例让所有物品共享 16,384 单位，每种最多 4,096 件，并增加按数量升序排列的选项：

```java
var hybrid = StorageMode.REGISTRY.register(Identifier.parse("example:hybrid"),
    new StorageMode(StorageLimits::weight, (limits, item) -> 4096));
var limits = new StorageLimits(hybrid, 128, 16384);
StorageOrder.REGISTRY.register(Identifier.parse("example:ascending"),
    new StorageOrder(Comparator.comparingLong(StoredItem::amount)));
```

- 容量规则的第一个函数返回每件物品的共享空间成本，必须为正；第二个函数返回单种数量上限，必须非负。将任一函数设为 `null` 可关闭对应限制。两者均应无副作用，扩容时已有物品的上限不能降低。物品种类数由 `StorageLimits.types()` 单独限制。
- 排序按钮按本地注册顺序循环，排序键相同的条目保留槽位顺序。示例对应的译名键为 `storage_order.example.ascending`。含单种上限的规则可通过 `storage_mode.example.hybrid` 定义容量提示，首个占位参数为 `limits.space()`。
- `StorageAction` 和 `StorageScreen` 仅属于测试模组。下面两段分别在双端初始化时注册操作、在客户端初始化时绑定手势。示例用 Alt 左键将最多三件物品取到光标。后绑定的手势优先匹配。

```java
StorageAction.REGISTRY.register(Identifier.parse("example:take_three"), click -> click.take(3));
```

```java
var action = StorageAction.REGISTRY.find(Identifier.parse("example:take_three")).orElseThrow();
StorageScreen.bindShortcut(action, (event, held) -> held.isEmpty() && event.isLeftMouse() && event.hasAltDown());
```

服务端只执行处理器提出的第一项有效请求：`store` 从光标存入，`take` 取到光标，`takeToInventory` 取到背包。提取量受实际库存、目标余量和一组物品的堆叠上限约束。

测试模组网络协议现为 `4`。容量、排序、操作均传输完整 ID，客户端与服务端须安装匹配的版本并注册含义相同的 ID，顺序可以不同。接收端拒绝未知 ID。26.4.1 实验存档仍可读取旧的 `shared`、`per_type`、`unlimited`，重新保存后写入 `anvilstorage:` 命名空间。这三项读取映射仅在后续版本不再支持 26.4.1 存档格式时移除。

## 构建与验证

```powershell
./gradlew.bat build :test:prepareClientRun
./gradlew.bat :test:runGameTestServer
./gradlew.bat :test:runClientTest
./gradlew.bat :test:runData
```

- `build` 编译库与测试模组、生成库 Javadoc 并运行 `src/test` 中的纯算法单元测试（游戏逻辑、序列化、网络与界面行为由 `runGameTestServer` 和 `runClientTest` 验证）。`storage/build/libs/` 包含库、源码和文档；`test/build/libs/anvil-storage-test-0.1.0.jar` 已包含库及 JarJar 依赖。
- `runGameTestServer` 单独启动无图形界面的测试服务端，覆盖掉落与重新放置、漏斗、模拟传输、缓存入口、样本生成、菜单转移、扩展操作和分页。模拟连接会执行 RPC 注册和发送端编码，不代替真实客户端的界面验证。
- `runClientTest` 启动有图形界面的 26.4.1 客户端，在 `test/build/client-test/` 创建独立的创造模式超平坦世界。通过客户端输入处理器操作菜单，检查四种设备、按名称和标签搜索、扩展排序、双向翻页、取半组、光标与背包转移、漏斗刷新、拆放与重进世界。运行期间请勿操作这个游戏窗口。
- 客户端回归结束后自动退出。`test/build/client-test/logs/latest.log` 记录每步结果，全部通过时输出 `STORAGE_CLIENT_TEST_PASS`；截图保存在 `test/build/client-test/screenshots/` 中。每轮创建新世界，测试世界和截图均可由 `:test:clean` 清理。普通 `runClient` 使用独立的 `test/run-26.4.1/`，不会执行回归用例。
- `runData` 将 Registrum 的生成结果输出到 `test/build/generated-data/`，不会覆盖 `src/main/resources` 中实际使用的模型、语言和掉落表。

代码风格以参考版本的 `style.xml` 为准。将该文件保存到 `.gradle/style.xml`，执行以下命令启用零警告 Checkstyle 检查。所有公开类型、构造器与非 `@Override` 方法使用 `///` Markdown Javadoc，类型独立成文件。开发规范见 [AGENTS.md](AGENTS.md)。

```powershell
./gradlew.bat check '-PanvilStyle=.gradle/style.xml'
```

原创内容保留所有权利（ARR），详见 [LICENSE](LICENSE)。Gradle Wrapper、AnvilLib 等第三方依赖沿用各自许可证。
