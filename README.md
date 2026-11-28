# CoNest

面向大学宿舍的账本 App（Android）：邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种）→ 日/周/月/年/学期统计，成员与账单变更秒级同步。

- 包名：`com.kernixdev.conest` ／ 应用名：**CoNest**
- UI：Jetpack Compose + [Miuix](https://github.com/compose-miuix-ui/miuix)（HyperOS 设计语言，不用 Material3）
- 当前进度：**P0 完成**（工程改造 + 接口层 + Mock 可切换）；后续分期见 [`HANDOFF.md`](HANDOFF.md)

---

## 技术栈

所有版本都在 `gradle/libs.versions.toml`（Version Catalog）统一管理。

| 项目 | 版本 | 说明 |
| --- | --- | --- |
| 开发语言 | Kotlin 2.4.21 | 与 Miuix 构建所用 Kotlin 一致 |
| Android Gradle Plugin | 9.5.3 | AGP 9 内置 Kotlin 支持，不需要 `kotlin-android` 插件 |
| Gradle | 9.9.2 | 与 AGP 9.5.3 配套 |
| JDK | 21（JBR 25 亦可） | JVM target 17 |
| compileSdk | 37（minor 2） | Miuix 要求 `minCompileSdk=37` |
| targetSdk / minSdk | 37 / **26** | |
| Compose | Compose BOM 2026.11.01 | ui / foundation |
| Miuix | 0.9.5-rc02 | `miuix-ui` / `miuix-glass` / `miuix-icons` |
| Coroutines | 1.11.0 | |
| Lifecycle | 2.11.1 | ViewModel / collectAsStateWithLifecycle |
| **Retrofit** | **3.0.0** | 接口声明式定义 |
| **OkHttp** | **5.5.1** | 含 `logging-interceptor`（Debug 生效） |
| **kotlinx.serialization** | **1.13.0** | JSON + 自定义 Retrofit Converter |

### Miuix 兼容性结论

- Miuix 0.9.5-rc02 由 Compose Multiplatform + Kotlin 2.4.x 构建，AAR 元数据要求 `minCompileSdk=37`。
- 因此本项目用 Kotlin 2.4.21 + AGP 9.5.3 + compileSdk 37.2；AGP 8.x 无法编译 compileSdk 37 的次版本平台。
- Miuix 与 Compose 的版本冲突由 Gradle 解析为最高版本处理，不需要额外配置。

---

## 项目结构

```
.
├── settings.gradle.kts             # 仓库（国内镜像）+ rootProject.name = CoNest
├── build.gradle.kts                # 根脚本：只声明插件
├── gradle.properties               # JVM 参数 + conest.mockApi / conest.apiBaseUrl
├── gradle/libs.versions.toml       # 依赖与插件版本唯一入口
├── HANDOFF.md                      # 交接文档：决策、分期、验收记录
├── docs/
│   ├── api.md                      # 接口契约（响应包、错误码、认证、宿舍、学期、账单版本链、WS）
│   └── expense-versions.md         # 账单 commit / 哈希链规范
├── tools/expense_chain_ref.py      # 哈希链参考实现 + 测试向量
└── app/src/main/
    ├── AndroidManifest.xml         # INTERNET 权限、单 Activity
    ├── res/                        # MiSans 字体、主题、图标
    └── java/com/kernixdev/conest/
        ├── MainActivity.kt
        ├── core/                   # 配置 + 接口层基础设施 + 依赖装配
        ├── data/                   # Mock 数据源 / Repository
        └── ui/                     # 路由壳、导航栏、三个 Tab 页、主题
```

分层约定：

- `ui/` 只消费 ViewModel 的 `StateFlow`（`collectAsStateWithLifecycle()`），不直接碰网络。
- ViewModel 依赖 Repository；Repository 依赖 `ConestApi` 接口。
- Mock 与真实后端实现**同一个接口**，所以切换环境不改业务代码。

---

## 接口层

### 开关

```properties
# gradle.properties
conest.mockApi=true                                  # true = 本地 Mock（离线可跑）
conest.apiBaseUrl=https://api.example.com/api/v1/    # 必须以 / 结尾
```

`app/build.gradle.kts` 把它们注入 `BuildConfig.MOCK_API` / `BuildConfig.API_BASE_URL`，
`core/AppGraph.kt` 据此决定 `MockConestApi` 还是 `NetworkModule.createApi()`。

### 组成

| 文件 | 职责 |
| --- | --- |
| `core/net/ApiEnvelope.kt` | `{ code, message, data, requestId }` 统一响应包 |
| `core/net/ApiError.kt` | `Business` / `Http` / `Network` / `Unexpected`，每类都带可直接展示的中文 |
| `core/net/ApiResult.kt` | `Success` / `Failure` + `map()` / `dataOrNull()` |
| `core/net/ApiCall.kt` | `apiCall { api.xxx() }`：把 HTTP 异常、业务码、断网、解析失败统一收敛 |
| `core/net/JsonConverterFactory.kt` | 自定义 Retrofit 转换器（kotlinx.serialization，泛型由 `serializer(Type)` 解析） |
| `core/net/NetworkModule.kt` | OkHttp（超时、公共头、Debug 日志）+ Retrofit 装配 |
| `core/net/ConestApi.kt` | 接口声明；P0 只有 `GET /me`，P1 起按分期追加 |
| `data/mock/MockConestApi.kt` | 假数据源，带 350ms 延迟，验证码固定 `123456` |

### P0 自检

首页「接口层自检」卡片显示：当前环境、接口基地址、`GET /me` 的结果。
Mock 模式下应出现：

```
环境：Mock 数据源
接口地址：https://api.example.com/api/v1/
已连通：Kernix（kernix@conest.local）
```

接口契约见 [`docs/api.md`](docs/api.md)，账单版本链见 [`docs/expense-versions.md`](docs/expense-versions.md)。

---

## 构建与运行

```powershell
# 本机工具链
$env:JAVA_HOME = "C:\Users\Kernix\AppData\Local\android-toolchain\android-studio\jbr"

.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.kernixdev.conest/.MainActivity
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（约 19.6 MB，debug 签名）。

`local.properties` 已指向本机 SDK：`C:\Users\Kernix\AppData\Local\android-toolchain\sdk`（不入库）。
Gradle Wrapper 走腾讯云镜像，Maven 走阿里云镜像；要用官方源改 `settings.gradle.kts` 与
`gradle/wrapper/gradle-wrapper.properties` 即可。

---

## P0 验证记录（Pixel 10 Pro AVD · Android 17 / API 37）

- `:app:assembleDebug` → BUILD SUCCESSFUL。
- `adb install` + 启动 → 无 `FATAL EXCEPTION`；首页自检卡片显示 Mock `GET /me` 数据；
  底部玻璃导航栏在模拟器（SkSL 不支持玻璃着色器）上正确降级为纯色，未崩溃。
- 验证截图仅保存在本地 `.preview/`（已 gitignore，不入库）。

---

## 已知坑

1. **玻璃着色器降级**：`miuix-glass` 的 RuntimeShader 在某些 GPU/驱动（含 Pixel 10 Pro AVD 的 GL 翻译层）上
   编译 `const float2 kVogel[25] = float2[25](...)` 会抛 `IllegalArgumentException` 崩进程。
   `ui/theme/GlassSupport.kt` 启动时用同款写法探测一次，不可用则卡片/导航栏退回纯色表面。**不要删除**。
2. **TOML 的 BOM**：Windows PowerShell `Set-Content -Encoding utf8` 会写 BOM，Gradle 解析
   `libs.versions.toml` 时报 `Unexpected '\ufeff'`。改该文件请用无 BOM 的 UTF-8。
3. **`miuix-blur` 声明 minSdk 33**：清单里保留 `<uses-sdk tools:overrideLibrary="top.yukonga.miuix.kmp.blur" />`，
   Android 13 以下退化为不透明表面（库的既定行为）。

---

## 字体

MiSans（小米官方免费字体）已用 `pyftsubset` 子集化到 GB2312 常用字 + ASCII + 常用标点，
`app/src/main/res/font/mi_sans_regular.ttf` / `mi_sans_semibold.ttf`，单字重约 1.6 MB，
通过 `ui/theme/Type.kt` 的 `AppFontFamily` 提供。
字体许可：MiSans 字体知识产权许可协议（https://hyperos.mi.com/font/ ）。

---

## 文档索引

| 文件 | 内容 |
| --- | --- |
| [`HANDOFF.md`](HANDOFF.md) | 决策、业务规则、分期计划与验收记录（新对话先读这个） |
| [`docs/api.md`](docs/api.md) | 接口契约：响应包、错误码、认证、资料、宿舍、学期、账单（含编辑/历史/校验）、WebSocket |
| [`docs/expense-versions.md`](docs/expense-versions.md) | 账单 commit 结构、哈希算法（含测试向量）、服务端写入流程、前端校验职责 |
| [`tools/expense_chain_ref.py`](tools/expense_chain_ref.py) | 哈希链参考实现：`canonical()` / `commit_hash()` / `verify()` |
