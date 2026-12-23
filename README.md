# AnvilStorageTest

本项目在 Minecraft 26.4.1 上独立实现铁砧工艺 26.1 分支的大容量物品存储规则。`storage` 是供其他模组嵌入的库，`test` 是 NeoForge 游戏测试模组。构建时不需要安装 AnvilCraft。

使用 JDK 25 和 Gradle Wrapper：`./gradlew.bat build`。Linux 和 macOS 使用 `./gradlew`。依赖版本见 [gradle.properties](gradle.properties)。

代码风格以 AnvilCraft `releases/26.1/1.6` 的 `e26b05837` 为准。将该版本的 `style.xml` 保存到 `.gradle/style.xml`，运行 `./gradlew.bat check -PanvilStyle=.gradle/style.xml` 执行严格检查。库的公开类型和方法使用 `///` Markdown Javadoc，每个类型独立成文件。

原创内容保留所有权利（ARR），详见 [LICENSE](LICENSE)。Gradle Wrapper、AnvilLib 等第三方依赖沿用各自许可证。
