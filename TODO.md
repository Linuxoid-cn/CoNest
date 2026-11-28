# TODO — 待办、缺陷与技术债

> 层级：计划 · 更新：2026-11-28 · 何时改：每期开始与结束、或发现新缺陷时

> 按「下一期 / 之后 / 已知缺陷 / 待用户决策」分类。完成一项就删掉，别留已完成条目（历史在 CHANGELOG）。

## 下一期：P5 记账

- [ ] 新增账单页：金额（两位小数输入、整数分提交）+ 币种切换（CNY/USD/HKD）+ 说明 + 付款人（必须从本宿舍成员中选择）。
- [ ] 账单列表：`GET /expenses`，按 `occurredAt` 倒序，支持时区（默认设备时区）。
- [ ] Mock：账单表落盘（同 `mock_profiles/mock_dorms` 的做法），`POST /expenses` + `GET /expenses`。
- [ ] 空态：还没记过账时的引导。
- [ ] 接入点：`MainTab.Bills` 目前只显示占位卡片，`ui/bills/BillsScreen.kt` 待重写；列表与新建页放进 `MainScreen` 的页面栈。

## 之后

- [ ] **P6**：统计（日/周/月/年/学期，`period=term` 用宿舍学期配置）、账单详情、**编辑**（`PATCH /expenses/{id}` + `expectedVersion`）、历史只读列表 + 本地哈希链校验。
- [ ] **P7**：空态/错误态/弱网提示统一、API 37 回归、关键路径性能检查。
- [ ] 学期配置 UI：`GET/PUT /dorms/current/term`（接口已定，界面未做，P6 需要）。
- [ ] 头像预设展示：`GET /avatars/presets` 已打通，界面未展示（等后端给真实图片地址）。

## 已知缺陷 / 技术债

- [ ] **网络头像无法显示**：`AvatarBadge` 只解码 `file://`；https 头像会退回字母头像。需要引入图片库（Coil 3 等），引入前要先说明理由并登记版本。
- [ ] **无测试与 CI**：`app/src/test`、`androidTest`、`.github/workflows` 都不存在，回归靠手动构建 + 模拟器 adb 验证。
- [ ] **Miuix TextField 用旧重载**：密码遮罩依赖 `VisualTransformation`（库的新 API 未暴露 SecureTextField），文件已 `@Suppress("DEPRECATION")`，等库升级再迁。
- [ ] **Mock 实时加人有上限（4 人）**：达到后不再推送，想重复演示需要新建宿舍或清应用数据。
- [ ] **宿舍名不能改**：`PATCH /dorms/current` 在 P3.6 随 school 一起删了；若需要改名要重新设计接口（先问用户）。
- [ ] `HomeScreen` 的「接口层自检」卡片是 P0 的联调产物，P7 应考虑换成真实首页内容（先确认再做）。

## 待用户决策

- [ ] 仓库名是否最终定为 CoNest（曾提 DormHub）；改名命令：`gh repo rename DormHub --repo Linuxoid-cn/CoNest --yes`。
- [ ] 统计是否需要跨币种换算（当前按币种分开返回，不做汇率）。
- [ ] 学校是否需要支持「按省筛选」或「拼音全拼搜索」（当前按校名/省/市子串匹配）。
- [ ] 账单编辑权限：所有成员都能改，还是只允许创建者/宿舍长（当前接口未限制，`role` 字段恒为 null）。
