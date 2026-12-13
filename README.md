# UniversalArmory

TaCZ 军械库模组，按 SighsTemple 框架（基线：`D:\work\reference\SighsTemple`）组织为共享源码树与独立版本工程。

```text
common/
  src/main/java/                  共享业务、Minecraft 基线实现与 SPI
  src/main/resources/             共享 assets/data
  build.gradle                    Forge 1.20.1 类路径下的独立编译
 targets/forge-1.20.1/
  src/main/java/                  Forge 入口、注册、事件、配置和网络传输
  src/main/resources/             Forge metadata、Mixin 与 pack metadata
  libs/                           TaCZ 本地生产 jar
  gradle.properties               版本参数与 debug_* 坐标
  gradlew.bat / gradle/           独立 wrapper
 gradle/target-conventions/        共享源码、热调试、本地 jar 重映射与发布约定
 scripts/                         target 发现、构建与初始化脚本
 build.gradle                     自动发现 target 的聚合入口
 gradle.properties                共享 mod_* 信息
```

## 平台边界

`Universalarmory` 只保留公共模组标识。`ArmoryPlatform` 提供注册结果与配置持久化能力，`ArmoryNetworkBridge` 提供网络传输能力，均由 target 入口安装。Forge DeferredRegister、FML 事件和 SimpleChannel 不再藏在共享入口里。

网络操作与分页业务仍在 common：`ArmoryRequestHandler` 负责权限校验、库存操作和快照组装；Forge target 负责数据包注册、编解码和主线程投递。

common 不是 target 的项目依赖。target 通过 `gradle/target-conventions/shared.gradle` 的 `commonJava` 源码集直接编译 `common/src/main/java` 原文件，IDE 与编译器使用同一目录。需要 target 替换的 common 文件在 `commonJava { exclude }` 中登记，当前没有同名覆盖实现。

## 构建与开发

当前已实现的 target 只有 **Forge 1.20.1 / Forge 47.3.0**。SighsTemple 中其他加载器与版本的模板不代表本模组已移植。

使用 JDK 21 运行 Gradle（源码编译为 Java 17）：

```powershell
.\gradlew.bat build
.\gradlew.bat -p common clean build
.\gradlew.bat -p targets/forge-1.20.1 clean build
```

IDE 直接打开 `targets/forge-1.20.1/`。生产 jar 在 `targets/forge-1.20.1/build/libs/`，不要分发 `build/devlibs/` 或 common 的独立编译 jar。

AUI 使用 `com.sighs:ApricityUI-forge-1.20.1:1.3.1`。本地 TaCZ 生产 jar 由 `local-dependencies.gradle` 通过 `modImplementation` 自动重映射，不嵌入发布 jar。所有传递模组依赖均需显式提供。

## AutoJS 热调试

`forge-1.20.1` 应用 `hot-debug.gradle`，AutoJS 从 Sighs Maven 解析，版本固定在 target 的 `gradle.properties`：

```properties
debug_autojs_version=1.0.2
```

先执行 `verifyHotDebug` 确认依赖可解析，再启动 `runClient` / `runServer`。默认端点为 `http://127.0.0.1:25585/mcp`，`/health` 用于探活；多实例用 `AUTOJS_PORT` 区分端口。热执行后检查 `isError`、`ok` 与 `diagnostics`，并回读真实状态。AutoJS 只加入开发运行环境，不作为编译依赖，也不会进入发布 jar。

运行验证尚未全部完成；构建成功和客户端页面首帧不等于专用服务端、多人存取和全部界面流程验收。
