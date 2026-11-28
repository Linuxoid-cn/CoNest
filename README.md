# CoNest

面向大学宿舍的账本 App（Android）：邮箱登录 → 建/加宿舍（6 位邀请码）→ 宿舍记账（多币种）→ 日/周/月/年/学期统计，成员与账单变更秒级同步。

- 包名：`com.kernixdev.conest` ／ 应用名：**CoNest**
- UI：Jetpack Compose + [Miuix](https://github.com/compose-miuix-ui/miuix)（HyperOS 设计语言，不用 Material3）
- 当前进度：**P0–P4 完成**（工程 + 接口层 + Mock 切换；认证；个人资料；宿舍；选校 + 名单更新；成员 + 实时）；后续分期见 [`HANDOFF.md`](HANDOFF.md)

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
| **DataStore** | **1.3.0** | token 持久化（Preferences DataStore） |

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
        ├── CoNestApp.kt            # Application：装配 AppGraph
        ├── MainActivity.kt
        ├── core/                   # 配置 + 校验 + 接口层（含 token 存储/拦截器/自动刷新）
        ├── data/                   # Mock 数据源 / Repository / 会话 / 离线名单
        └── ui/                     # 路由壳、认证页、宿舍/选校页、导航栏、三个 Tab 页、主题
```

离线学校名单在 `app/src/main/assets/`（`universities.json` 288 KB、`schools_middle.json` 2.4 MB），由
`tools/build_school_data.py` 生成，详见下方「选校（P3.5）」。

| 工具脚本 | 用途 |
| --- | --- |
| `tools/build_school_data.py` | 下载 → 清洗 → 生成两份学校名单（需 `pypinyin`） |
| `tools/expense_chain_ref.py` | 账单哈希链参考实现与测试向量 |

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
| `core/net/NetworkModule.kt` | 两套 OkHttp/Retrofit：`authClient`（无令牌）+ `apiClient`（带令牌与 401 刷新） |
| `core/net/ConestApi.kt` | 业务接口声明；P0 只有 `GET /me`，P1 起按分期追加 |
| `core/net/AuthApi.kt` | 认证接口：验证码 / 注册 / 登录 / 刷新 / 登出 |
| `data/mock/MockConestApi.kt` | 假数据源，同时实现 `ConestApi` + `AuthApi`，验证码固定 `123456` |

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

## 认证（P1）

- **入口**：`ui/AppRoot.kt` 按会话状态路由 —— `Loading`（启动占位）→ `LoggedOut`（登录/注册页）→ `LoggedIn`（主界面）。
- **登录**：邮箱 + 密码；服务端若返回 `code = 1010`，页面会展开验证码输入框让用户补验证码。
- **注册**：邮箱 + 验证码（`发送验证码` 后 60s 倒计时）+ 密码 + 昵称，成功即自动登录。
- **校验**：`core/validation/AuthValidation.kt` 统一规则（邮箱格式；密码 8–64 位且含字母与数字；验证码 6 位数字；昵称 ≤ 20 字），**UI 与 Mock 共用**，本地先拦、服务端再校验。
- **持久化**：`core/net/TokenStore.kt` 用 Preferences DataStore 只存 `accessToken` / `refreshToken` / `expiresAt`（不存密码、不存用户资料），杀进程重开仍登录。
- **自动刷新**：`AuthInterceptor` 附 `Bearer`；`TokenAuthenticator` 收到 401 时用 refreshToken 换新会话并重放原请求（只重试一次），刷新失败则清空令牌 → 自动回登录页。
- **登出**：`AuthRepository.logout()` 先通知服务端吊销，再清本地令牌（服务端失败也照样退出，避免卡住）。
- **Mock 约定**：验证码固定 `123456`；任意合法邮箱 + 合法密码可直接登录；用 `error@conest.local` 登录可复现「邮箱或密码错误（1004）」；令牌为 `mock.<base64(用户 JSON)>.<过期戳>`，`GET /me` 直接从令牌还原用户。

---

## 个人资料（P2）

- **昵称**：`我的 → 修改` 弹窗编辑，`PATCH /me` 保存；成功后同步全局会话，首页自检卡与「我的」页立即用新昵称。
- **头像**：点头像或「更换头像」→ 系统 **Photo Picker**（无需存储权限）→ 图片复制到 `filesDir/avatars/`（相册 URI 只有临时权限，复制后重启仍可显示）。
- **上传链路**：选图后先 `POST /files/upload-ticket` 申请 OpenList 直传票据，再 `PATCH /me` 回填头像地址。
  Mock 阶段回填的是本地 `file://` 路径（保证离线可预览）；接真实 OpenList 后改成票据返回的 https 地址，届时需要引入图片加载库来显示网络头像。
- **字母头像**：没有图片时显示昵称首字母（圆形、主题主色底）。
- **预设头像**：`GET /avatars/presets` 已打通（Mock 返回 4 条占位），界面暂不展示——等后端给出真实图片地址再上。
- **落盘**：`files/mock_profiles.json`（Mock 的「服务端用户表」）+ `files/avatars/avatar_*.jpg`（只保留最新一张）。

---

## 宿舍（P3）

- **入口**：主页宿舍卡。未加入时显示「创建 / 加入宿舍」，已加入时显示宿舍名、邀请码、成员数与「查看宿舍」。
- **创建**：输入宿舍名 → `POST /dorms` → 后端生成 **6 位邀请码**（大写字母 + 数字，永久有效），跳宿舍信息页。
- **加入**：输入 6 位邀请码 → `POST /dorms/join`；邀请码无效 `2002`、已在宿舍 `2001`，错误文案直接展示。
- **一人一宿舍**：服务端拒绝重复创建/加入，客户端不额外做本地拦截。
- **宿舍信息页**：宿舍名、成员数、大字邀请码 + 「复制邀请码」（写入系统剪贴板并提示已复制）。
- **页面栈**：宿舍设置/详情覆盖在 Tab 之上（不显示底部导航栏），系统返回键逐级退回。
- **Mock 落盘**：`files/mock_dorms.json`（`dorms[]` + `assignments{email → dormId}`），重启后宿舍与成员关系保留；同一 AVD 上可用两个账号演示「A 建宿舍 → B 用码加入」。
- 成员列表与实时同步是 P4 的内容。

---

## 选校（P3.5 / P3.6）

- **入口**：「我的」→「学校」行 → 「选择」→ 先选类型（中学 / 大学）→ 再进名单。学校是**个人资料**字段（`MeDto.school`），不属于宿舍。
- **离线名单**（`app/src/main/assets/`，无网络也能用）：
  | 文件 | 条数 | 体积 | 来源 |
  | --- | --- | --- | --- |
  | `schools_middle.json` | 25 862 所中学 | 2.4 MB | [DaoSword/China-Education-Data](https://github.com/DaoSword/China-Education-Data) 中学宽表（14 854）+ [baisheng 学校 POI](https://github.com/baisheng/The-Location-Data-of-Schools-in-China) 筛出中学（11 008） |
  | `universities.json` | 3 308 所高校 | 288 KB | [fjw345/Universities-in-China-Mainland](https://github.com/fjw345/Universities-in-China-Mainland)（教育部全国高校名单） |
  每条含 `name` / `province` / `city` / `initial`（首字拼音首字母，非汉字归 `#`）。
- **交互**：LazyColumn 首字母分组；右侧字母索引条**按下即跳转**、按住上下滑动连续换字母；顶部搜索框按校名/省/市实时过滤。
- **保存**：选中学校 → `PATCH /me { school }` → 「我的」显示学校，重启后仍保留。
- **名单在线更新（P3.6）**：进名单页先 `GET /schools/catalog` 比对版本；
  服务端更新就下载 `GET /schools/middle` + `GET /schools/university` 全量，落盘到 `filesDir/schools/`（含 `meta.json` 版本）。
  读取顺序：内存 → 下载缓存 → **内置 assets 兜底**；离线或下载失败不阻塞选校。
  名单页顶部会显示「内置名单 · N 所」或「在线名单 v2 · N 所」。
- **重新生成内置名单**：`python tools/build_school_data.py`（首次下载原始数据；需要 `pip install pypinyin`），
  清洗、去重、排序、首字母规则都在脚本里，可复现。
- **体积说明**：两份 JSON 合计约 2.7 MB，随仓库一起走；服务端下发文件只存在设备上，不进仓库。

---

## 成员与实时（P4）

- **成员列表**：宿舍信息页的「成员」卡片，字母头像 + 昵称 + 加入日期；进入详情页即拉 `GET /dorms/current/members`。
- **顺序稳定**：`joinedAt` 升序，同一时间按 `id` 兜底（服务端与 Mock 同一规则）。
- **实时通道**：抽象成 `RealtimeClient`
  | 实现 | 说明 |
  | --- | --- |
  | `MockRealtimeClient` | 每 15s 真的给当前宿舍加一个 `roommateN`（上限 4 人）并发 `member.joined`，用来验证「推送触发刷新」 |
  | `OkHttpRealtimeClient` | 连 `wss://<host>/api/v1/realtime`，握手带 `Bearer`，`pingInterval 30s`，断线 1→2→4→…→30s 退避，重连带 `?since=<lastSeq>` |
- **连接生命周期**：`MainScreen` 的 `DisposableEffect` —— 进主界面连接，登出或销毁断开。
- **收到事件后的动作**：`member.joined` → 刷新宿舍（成员数）+ 成员列表；`member.updated` → 只刷成员列表；`dorm.updated` → 刷宿舍。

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

## 验证记录（Pixel 10 Pro AVD · Android 17 / API 37）

**P0**

- `:app:assembleDebug` → BUILD SUCCESSFUL。
- `adb install` + 启动 → 无 `FATAL EXCEPTION`；首页自检卡片显示 Mock `GET /me` 数据；
  底部玻璃导航栏在模拟器（SkSL 不支持玻璃着色器）上正确降级为纯色，未崩溃。

**P1**

- 登录 `kernix@conest.local` → 进主界面；错误账号 → 红字「邮箱或密码错误」。
- `发送验证码` → 倒计时 60→56→39→31s + 提示「验证码已发送（Mock 固定 123456）」；
  填 `123456` + 密码 + 昵称 → 注册成功并自动登录（主页昵称 = 填的昵称）。
- `am force-stop` 后重启 → 直接进主界面（令牌持久化生效）。
- 「我的」→ 退出登录 → 回登录页，表单（含密码）已清空。

**P2**

- 改昵称：`我的 → 修改 → Ame → 保存` → 提示「昵称已更新」，字母头像变 `A`，首页自检卡同步显示 `Ame`。
- 换头像：Photo Picker 选图 → 提示「头像已更新」，圆形头像显示所选图片。
- `am force-stop` 后重启 → 昵称与图片头像仍在。
- `run-as` 检查：`files/mock_profiles.json` 记录了昵称与头像地址，`files/avatars/` 只留最新一张。

**P3**

- 账号 A 创建宿舍 `3hao-512` → 邀请码 `LP69BL`，`1 位成员`；点「复制邀请码」提示「已复制到剪贴板」。
- 重启后主页宿舍卡仍显示该宿舍（`mock_dorms.json` 落盘）。
- 账号 B 登录后输入 `LP69BL` 加入 → 宿舍信息页显示 `2 位成员`；`mock_dorms.json` 里两个邮箱指向同一 `dorm_*`。

**P3.5**

- 类型页 → 中学名单 25 862 条（A 组：阿巴嘎旗蒙古族中学…）。
- 右侧索引条点 **H** → 精确跳到 H 组（Harrow International School Shanghai / 哈巴河县初级中学…）。
- 搜索 `Harrow` → 命中唯一结果；搜不存在的英文 → 「没有匹配的学校」。
- 该期的「学校写宿舍」在 P3.6 已迁移到个人资料（见下）。

**P3.6**

- 「我的 → 学校 → 选择」→ 中学名单顶部显示 **在线名单 v2 · 25862 所**（Mock 的 `catalog.version = 2` 触发下载）。
- 选中「哈巴河县初级中学」→ 回「我的」显示该中学；`mock_profiles.json` 里 `school` 字段已写入。
- 重启后学校仍在；`files/schools/` 下有 `middle.json`（2.44 MB）、`university.json`（288 KB）、`meta.json`（`2`）。

**P4**

- 宿舍信息页出现「成员」卡片：`ame / 3891955863`，字母头像 + 加入日期。
- 停留在该页 20 秒：列表自动多出 `roommate1`、`roommate2`（Mock 推送 `member.joined`，无需手动刷新）。
- 到 4 人后停止推送；宿舍「N 位成员」与列表一致（`member.joined` 时同时刷新宿舍与成员）。

验证截图仅保存在本地 `.preview/`（已 gitignore，不入库）。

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
