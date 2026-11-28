# STRUCTURE — 文件结构与职责

> 层级：实现 · 更新：2026-11-28 · 何时改：新增/移动/删除文件时（与 git ls-files 对齐）

> 与 `git ls-files` 对齐。**新增/移动/删除文件时同步更新本文件**（每个源文件单独一行，便于检索）。

## 根目录

```
CoNest/
├── PROJECT.md            项目状态与入口（新会话先读）
├── ARCHITECTURE.md       架构与实现要点
├── STRUCTURE.md          本文件
├── DECISIONS.md          技术决策记录
├── TODO.md               待办、缺陷、技术债
├── CHANGELOG.md          分期变更与验收记录
├── README.md             对外介绍（GitHub 首页）
├── build.gradle.kts      根脚本：只声明插件
├── settings.gradle.kts   仓库镜像 + rootProject.name = CoNest
├── gradle.properties     JVM 参数 + conest.mockApi / conest.apiBaseUrl
├── gradle/libs.versions.toml   依赖与插件版本唯一入口
├── gradle/wrapper/       Gradle Wrapper 9.9.2（jar + properties）
├── gradlew / gradlew.bat
├── .gitignore / .gitattributes  排除构建产物/IDE/签名；源码统一 LF
├── docs/api.md                   v1 接口契约
├── docs/expense-versions.md      账单 commit 与哈希链规范
├── tools/build_school_data.py    生成内置学校名单
├── tools/expense_chain_ref.py    哈希链参考实现 + 测试向量
└── app/
```

## app/src/main

```
AndroidManifest.xml            INTERNET/ACCESS_NETWORK_STATE、单 Activity、Application=CoNestApp
assets/universities.json       3 308 所高校（288 KB）
assets/schools_middle.json     25 862 所中学（2.4 MB）
res/font/mi_sans_regular.ttf   MiSans 常规（子集）
res/font/mi_sans_semibold.ttf  MiSans 半粗（子集）
res/values/strings.xml         全部中文文案
res/values/{colors,themes}.xml            日间配色与主题
res/values-night/{colors,themes}.xml      夜间配色与主题
res/mipmap-anydpi-v26/ic_launcher*.xml    启动图标
res/drawable/ic_launcher_foreground.xml   图标前景
```

## app/src/main/java/com/kernixdev/conest

### 入口

| 文件 | 职责 |
| --- | --- |
| `CoNestApp.kt` | Application：只做 `AppGraph.init(context)` |
| `MainActivity.kt` | 单 Activity，`setContent { AppTheme { AppRoot() } }` |

### core

| 文件 | 职责 |
| --- | --- |
| `core/AppGraph.kt` | 手工依赖装配；按 `AppConfig.useMockApi` 选 Mock/真实；提供 realtime |
| `core/config/AppConfig.kt` | BuildConfig 注入：`useMockApi` / `apiBaseUrl` / Mock 验证码 |
| `core/validation/AuthValidation.kt` | 邮箱/密码/验证码/昵称规则（UI 与 Mock 共用） |
| `core/validation/ExpenseValidation.kt` | 账单规则：金额「元↔分」解析/格式化、币种、说明长度（UI 与 Mock 共用） |
| `core/validation/ExpenseChain.kt` | 账单版本链：canonical JSON、commit hash、整链校验（服务端/客户端共用） |
| `core/validation/TermValidation.kt` | 学期区间校验 + 两个学期模板（UI 与 Mock 共用） |
| `core/net/ApiEnvelope.kt` | 统一响应包 `{code,message,data,requestId}` |
| `core/net/ApiError.kt` | `Business / Http / Network / Unexpected`，均带中文文案 |
| `core/net/ApiResult.kt` | `Success / Failure` + `map()` / `dataOrNull()` |
| `core/net/ApiCall.kt` | `apiCall {}` / `apiCallUnit {}`：异常与业务码收敛 |
| `core/net/AppJson.kt` | 全局 Json 配置（忽略未知字段） |
| `core/net/ConestApi.kt` | 业务接口：me / updateMe / presets / upload-ticket / dorms(+members/term) / expenses(list/detail/update/history/verify/summary) / schools |
| `core/net/AuthApi.kt` | 认证接口：email-code / register / login / refresh / logout |
| `core/net/TokenStore.kt` | DataStore 持久化 + 内存 StateFlow |
| `core/net/AuthInterceptor.kt` | 附加 `Authorization: Bearer` |
| `core/net/TokenAuthenticator.kt` | 401 → 刷新 → 重放（限一次），失败清令牌 |
| `core/net/JsonConverterFactory.kt` | kotlinx.serialization 的 Retrofit 转换器 |
| `core/net/NetworkModule.kt` | `authClient` / `apiClient` 两套 OkHttp + Retrofit |
| `core/net/dto/MeDto.kt` | 用户资料（id/email/nickname/avatarUrl/school） |
| `core/net/dto/MeDtos.kt` | PATCH /me 请求、头像预设、上传票据 DTO |
| `core/net/dto/AuthDtos.kt` | 验证码/注册/登录/刷新/会话 DTO |
| `core/net/dto/DormDtos.kt` | 创建/加入宿舍请求、宿舍 DTO |
| `core/net/dto/ExpenseDtos.kt` | 账单 DTO：列表/详情、新增、编辑、历史 commit、校验、统计 |
| `core/net/dto/TermDtos.kt` | 学期区间 DTO + `PUT` 请求 |
| `core/net/dto/MemberDtos.kt` | 成员与成员列表 DTO |
| `core/net/dto/SchoolDtos.kt` | 名单版本 DTO |

### data

| 文件 | 职责 |
| --- | --- |
| `data/mock/MockConestApi.kt` | 同时实现 `ConestApi` + `AuthApi` 的假数据源（含限制与错误码模拟） |
| `data/mock/MockProfileStore.kt` | Mock 用户表 → `filesDir/mock_profiles.json` |
| `data/mock/MockDormStore.kt` | Mock 宿舍表 + 邮箱→宿舍 + `joinedAt` + 学期区间 → `mock_dorms.json` |
| `data/mock/MockExpenseStore.kt` | Mock 账单表 + commit 链（排序/迁移/追加）→ `mock_expenses.json` |
| `data/mock/MockUserIds.kt` | 邮箱 → `u_mock_<hash>` 单一映射（会话/成员/账单共用） |
| `data/realtime/RealtimeClient.kt` | 实时通道接口 + `RealtimeEvent` + 事件类型常量 |
| `data/realtime/MockRealtimeClient.kt` | 每 15s 真的加一个室友并发 `member.joined`（上限 4） |
| `data/realtime/OkHttpRealtimeClient.kt` | 真实 WebSocket：Bearer、ping 30s、退避重连、`?since=` 续传 |
| `data/local/AvatarStore.kt` | 相册图复制到 `filesDir/avatars`，本地 URI ↔ 路径 |
| `data/local/SchoolAssetSource.kt` | 内置名单读取（assets）+ 下载缓存 `filesDir/schools` |
| `data/model/School.kt` | `School` 条目 + `SchoolType`（含 assets 文件名） |
| `data/model/SummaryPeriod.kt` | 统计周期枚举（`day/week/month/year/term` ↔ API 值） |
| `data/repository/MeRepository.kt` | 资料读改（含 school）/ 头像预设 / 上传票据 |
| `data/repository/DormRepository.kt` | 当前宿舍 / 创建 / 加入 / 成员列表 / 学期（2003 → 空态） |
| `data/repository/ExpenseRepository.kt` | 账单列表（分页）/ 详情 / 新增（幂等）/ 编辑 / 历史 / 校验 / 统计 |
| `data/repository/SchoolRepository.kt` | 三级读取 + `syncIfNeeded()` 版本比对下载 |
| `data/repository/AuthRepository.kt` | 注册/登录/验证码/登出/启动恢复/会话同步 |
| `data/session/SessionState.kt` | `Loading / LoggedOut / LoggedIn(user)` |

### ui

| 文件 | 职责 |
| --- | --- |
| `ui/AppRoot.kt` | 会话 → 页面路由（Splash / 认证 / 主界面） |
| `ui/MainScreen.kt` | 三 Tab 外壳 + 玻璃导航 + 页内页面栈（宿舍/选校/账单详情/账单编辑）+ 实时连接与事件分发 + 按 `user.id` 重载 |
| `ui/navigation/MainTab.kt` | 主页 / 账单 / 我的（含图标） |
| `ui/session/SessionViewModel.kt` | 全局会话 + 登出 |
| `ui/auth/AuthScreen.kt` | 登录/注册一页双态、倒计时、密码可见 |
| `ui/auth/AuthViewModel.kt` | 表单状态与提交、验证码冷却 |
| `ui/auth/AuthFormState.kt` | 认证表单状态模型 |
| `ui/home/HomeScreen.kt` | 接口自检卡 + 宿舍卡 |
| `ui/home/HomeUiState.kt` | `Loading / Ready / Failed` |
| `ui/home/HomeViewModel.kt` | 拉 `GET /me` |
| `ui/dorm/DormSetupScreen.kt` | 创建 / 邀请码加入（同屏两卡） |
| `ui/dorm/DormDetailScreen.kt` | 宿舍名、成员数、邀请码复制、成员列表、学期区间设置 |
| `ui/dorm/DormUiState.kt` | 宿舍 + 成员列表 + 学期状态 |
| `ui/dorm/DormViewModel.kt` | 拉宿舍 / 创建 / 加入 / 成员加载与静默刷新 / 学期读写 |
| `ui/school/SchoolTypeScreen.kt` | 选中学 / 大学 |
| `ui/school/SchoolListScreen.kt` | 名单：搜索 + 分组 + 索引条 + 来源提示 + 触发同步 + 加载失败重试 |
| `ui/common/AlphabetIndexBar.kt` | 字母索引条（按下即跳转） |
| `ui/common/StatusCards.kt` | 加载 / 空 / 错误三态的统一卡片（`StatusHintCard` / `StatusErrorCard` / `StatusEmptyCard`） |
| `ui/common/Pieces.kt` | 设计小件：`SectionLabel` / `Pill` / `KeyValueRow` / `SettingsRow`（P8 视觉统一） |
| `ui/common/AvatarBadge.kt` | 圆形头像（本地图 / 首字母），资料页与成员列表共用 |
| `ui/profile/ProfileScreen.kt` | 头像、昵称弹窗、学校入口、退出登录 |
| `ui/profile/ProfileViewModel.kt` | 昵称/头像/学校保存与会话同步 |
| `ui/bills/BillsScreen.kt` | 统计卡（周期切换）+ 账单列表（倒序 / 触底自动翻页 / 空态 / 无宿舍引导 / 错误态 / 点击进详情） |
| `ui/bills/BillsUiState.kt` | 列表 + 统计 + 新增/编辑页状态 + `ExpenseDraft` |
| `ui/bills/BillsViewModel.kt` | 列表分页、统计周期、静默刷新、`bindUser()`、新增提交、编辑（只传变化字段） |
| `ui/bills/BillFormat.kt` | `occurredAt` → 设备时区的短格式 |
| `ui/bills/ExpenseEditorScreen.kt` | 新增 / 编辑账单页：金额 / 币种 / 说明 / 付款人 |
| `ui/bills/ExpenseDetailScreen.kt` | 账单详情：金额卡 + 只读版本历史 + 链校验结论 + 编辑入口 |
| `ui/bills/ExpenseDetailViewModel.kt` | 拉详情/历史 + 本地 `ExpenseChain` 校验 + 实时静默重拉 |
| `ui/theme/Theme.kt` | Miuix 主题（跟随系统深浅色） |
| `ui/theme/Type.kt` | MiSans 字体族 |
| `ui/theme/GlassSupport.kt` | 玻璃着色器运行时探测 + 降级（**勿删**） |
| `ui/theme/Colors.kt` | 语义色（错误红） |

## 不存在的目录（避免误判）

- 没有 `domain/` 层、没有多 module，全部在 `:app`。
- 没有 `androidTest`（设备端 UI 测试）与 `.github/workflows`（CI）；纯 JVM 用例在 `app/src/test`（见下）。

## app/src/test（纯 JVM 单元测试）

| 文件 | 职责 |
| --- | --- |
| `core/validation/ExpenseChainTest.kt` | 版本链：文档 §3.2 三条向量、整链校验、篡改与断链定位、canonical 转义 |
| `core/validation/ExpenseValidationTest.kt` | 金额「元↔分」解析/格式化、金额/说明/币种规则 |
| `core/validation/TermValidationTest.kt` | 学期日期解析、区间校验（顺序 / 400 天）、两个学期模板 |

跑法：`gradlew.bat :app:testDebugUnitTest`（不需要模拟器）。
