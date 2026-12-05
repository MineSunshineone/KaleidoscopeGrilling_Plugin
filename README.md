# 森罗物语 · 烟火（服务端插件）

将烟火附属的烤制设备、烤串与料理迁移到 Minecraft Java 服务端。面向 26.3 Paper/Folia，使用 CraftEngine 26.10；需要联装森罗厨房，构建时也从测试服 `plugins/` 读取厨房 JAR。客户端不需要安装原版附属 Mod。

使用 Java 25 构建：`./gradlew build -PserverDir=/path/to/initialized-server`。Windows 使用 `gradlew.bat`。将 `build/libs/` 下生成的插件 JAR 放入测试服 `plugins/`。

原项目代码和素材的许可与来源见 `pack/licenses/` 和 JAR 内 `licenses/`。
