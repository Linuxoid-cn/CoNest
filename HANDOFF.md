# HANDOFF — 已迁移到项目记忆体系

> 本文件不再维护细节，避免与记忆文件重复。
> **新会话入口：[PROJECT.md](PROJECT.md)**（先读它，再按需读其他记忆文件）。

## 旧内容去向

| 原内容 | 现在位置 |
| --- | --- |
| 项目现状、技术栈、约束、开工步骤 | [PROJECT.md](PROJECT.md) |
| 后端规划、接口清单、统一响应包、业务规则 12 条 | [PROJECT.md](PROJECT.md)（摘要）+ [docs/api.md](docs/api.md)（契约全文） |
| 分层、Mock 切换、认证令牌链路、实时通道、名单三级读取 | [ARCHITECTURE.md](ARCHITECTURE.md) |
| 文件树与每个文件职责 | [STRUCTURE.md](STRUCTURE.md) |
| 技术决策（含用户拍板的业务规则、踩坑后的 UI 决定） | [DECISIONS.md](DECISIONS.md) |
| 分期计划、待办、已知缺陷、待用户决策 | [TODO.md](TODO.md) |
| 各期做了什么、验收结论、commit | [CHANGELOG.md](CHANGELOG.md) |
| 环境工具链、BOM / 块注释 / 玻璃着色器等坑 | [ARCHITECTURE.md](ARCHITECTURE.md) §8 |

## 维护约定

1. 完成一期 → 更新 `PROJECT.md` 阶段表、`TODO.md`、`CHANGELOG.md`（必要时 `ARCHITECTURE.md` / `STRUCTURE.md` / `DECISIONS.md`）。
2. 不把聊天记录写进这些文件；只写结论、契约与验证方式。
3. 记忆文件必须与代码一致：改了接口/结构/依赖，同步改对应文件。
