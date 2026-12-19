# UniversalArmory 架构约定

本项目按 SighsTemple 的 `common + targets/<loader>-<minecraft-version>` 结构维护，框架基线为 `D:\work\reference\SighsTemple`。仓库内遗留的 `SighsTemple/` 目录不参与构建，也不代表本项目的发布 target。

- 根工程通过 `targets/*/ci.properties` 自动发现 target；默认构建通过 composite build 构建 `common`，`-Ptarget=<name>` 调用对应 target 自己的 wrapper。
- `common/` 是共享源码树，也以 Forge 1.20.1 基线类路径独立编译。target 应用 `gradle/target-conventions/shared.gradle`，通过 `commonJava` 这一 SourceDirectorySet 直接编译 `common/src/main/java` 原文件；target 的 `settings.gradle` 不 `includeBuild` common，也不使用 `project(':common')` 或复制共享源码。
- 无确证版本差异的源码与资源默认放 common，可以引用 Minecraft 和 loader 类型。仅凭 import 平台类型不能拆分文件。
- 已确认加载器差异的入口、DeferredRegister 注册、FML 生命周期、配置持久化和 SimpleChannel 传输放 `targets/forge-1.20.1/`。common 的 `spi/` 定义平台能力，由 target 入口显式安装；不得按版本判断或反射选择平台实现。
- 网络业务处理与快照组装保留 `common/.../armory/ArmoryRequestHandler.java`，target 只处理加载器注册、传输、编解码和线程投递。
- 某个 target 替换 common 文件时，必须在 `commonJava { exclude '...' }` 中登记；不得依赖同名 class 的覆盖顺序。
- 共享 assets/data 放 common；加载器 metadata、Mixin 配置、pack metadata 放 target。禁止共享和 target 同路径资源隐式覆盖。
- 版本、加载器范围与 `debug_*` 坐标放 target 的 `gradle.properties`。
- `shared.gradle` 会把 `libs/*.jar` 以裸 `implementation` 加入。TaCZ 使用 SRG 生产命名，因此 `forge-1.20.1` 移除该裸 fileTree 依赖，改由 `gradle/target-conventions/local-dependencies.gradle` 通过 Legacy Forge 的 `modImplementation` 做 SRG 到 official 重映射。不要绕过这一步。
- 发布逻辑仅放 `gradle/target-conventions/publish.gradle`，不要执行发布任务，除非用户要求。
- 当前实现与支持矩阵只有 `forge-1.20.1`，不要把框架里的空 target 或未经构建的端口宣称为支持。

## TaCZ 配件

- 编译基线为 `targets/forge-1.20.1/libs/tacz-forge-1.20.1-1.2.0-hotfix2.jar`，不要同时放两份 TaCZ。`TaczFittings` 按 API 能力启用转接座、变体和虚拟原厂件。原厂件按枪型和槽位校验，不作为库存解锁、占用或转移来源。普通配置继续使用 UAT2/UAT3；含上述扩展时用 UAT4，先应用转接座，再验证和安装配件。

## TaCZ 武器模组准入

- `common/.../armory/PerkRules.java` 负责准入，`TaczPerks` 的运行时代理不再独自决定白名单。候选取同枪种 SBW 枪械的原生 `availablePerks` 并集；原生 SBW 枪械不应用 TaCZ 规则。军械库和便携武装共用 `SbwPerks`，服务端重新校验。旧配置允许保留原件和等级、拆卸或替换，不得把旧权限复制给新枪。
- 规则在 `data/<命名空间>/universalarmory/perk_rules/*.json`。默认文件 `common/src/main/resources/data/universalarmory/universalarmory/perk_rules/defaults.json` 优先级 -100。按 `priority` 升序（省略为 0）、资源 ID、文件内顺序执行；同路径按数据包优先级替换。`aliases` 从 TaCZ 枪种映射到 SBW 枚举。`rules` 每条指定 `perks` 物品 ID 数组、`action`、可选的 `when`。`allow`/`deny` 在匹配时添加/移除；`require` 仅排除不匹配的候选；`select` 匹配则加入、不匹配则移除。条件间为且，数组内为或。支持 `guns`、`types`、`ammo`、`modes`、`bolts`、`feeds` 数组，`min_projectiles`、`max_projectiles`、`min_capacity`、`max_capacity`（含边界）及 `heat`、`energy`、`explosive`、`melee` 布尔条件。能量与热量按枪械自身能力判断，不使用代理附带的能力。
- Forge 在登录和 `/reload` 后下发服务端规则，通道版本 4；不从客户端请求中读取准入规则。修改规则或同步协议时验证双端列表、改枪码、旧件拆卸和拒绝时库存不变。

## AutoJS 热调试

- 运行时行为验证必须通过 AutoJS MCP 的热执行/热调试完成：先 `status` 确认可用 side 与引擎，再用 `eval_js` 注入短脚本、回读真实状态并形成可重复断言。
- `forge-1.20.1` 在加载器配置后应用 `gradle/target-conventions/hot-debug.gradle`，AutoJS 从 Sighs Maven 解析，当前固定 `debug_autojs_version=1.0.2`；Rhino、KubeJS 与支持模组坐标同样只放该 target 的 `gradle.properties`。
- 启动前执行 `verifyHotDebug`，再用 `runClient` / `runServer` 启动。默认探活 `http://127.0.0.1:25585/health`，MCP 地址为 `/mcp`。Legacy Forge 需要通过 `runtimeClasspath` 发现热调试模组；TaCZ 已带 MixinExtras，不重复加入旧版。若本机 `run/mods` 已有相同模组，使用 `-Parmory.isolatedRun` 在 target 的 `build/portable-run/<client|server>` 启动，`clean` 会清理这些临时存档，不要在其中存放正式世界。
- 每次热执行检查 `isError`、`ok` 与 `diagnostics`，成功后还须回读状态。改变权威世界数据使用 server side；界面、输入和后台调试使用 client side，结束后恢复后台状态。
- Java、Mixin 和启动期注册内容不支持靠脚本热替换，仍需构建重启后再用 AutoJS 验证。端点只允许本机使用，不提交 token。

## 验证

使用 JDK 21 运行 Gradle，源码目标为 Java 17：

```powershell
.\gradlew.bat build
.\gradlew.bat -p common clean build
.\gradlew.bat -p targets/forge-1.20.1 clean build
.\gradlew.bat -p targets/forge-1.20.1 verifyHotDebug
```

涉及注册、网络、资源与客户端渲染时必须进行实际运行验证。检查最终 reobfuscated jar 的 metadata、共享类和 target 类。构建通过不等于运行测试通过。
