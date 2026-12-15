# 测试

## 分层
| 层 | 工具 | 位置 | 覆盖 |
|---|---|---|---|
| 单元 | JUnit4、coroutines-test、Turbine | 各模块 `src/test` | ViewModel、仓库、解析、工具函数（有逻辑的都要测） |
| 接口契约 | MockWebServer + `DamailJson` | `core/network`、各仓库 | 请求路径/参数/请求头、响应解析、错误映射 |
| Compose UI | Robolectric + compose-ui-test | 功能模块 `src/test` | 关键交互（登录表单、列表多选、发送确认） |
| 端到端（手动/脚本） | 模拟器 + 本地测试实例 | — | 每个功能完成后跑一遍主流程并截图 |

不为 Activity、纯布局、DI 配置写单元测试。依赖 Android 框架或网络的类先抽接口、在测试里用 Fake。

## 测试数据
- **只用合成数据**。fixture 里的地址用 `example.com` / `local.test`，主题和正文自拟。
- 禁止把真实实例返回的任何内容（主题、地址、正文、ID 对应关系）写进仓库。

## 测试环境
1. **本地测试实例（可读写）**：`tools/testenv/up.sh` 启动 DaMail + PostgreSQL + GreenMail，地址
   `http://127.0.0.1:18787`（模拟器需先 `adb reverse tcp:18787 tcp:18787`），`tools/testenv/seed.py` 创建测试管理员和两个
   GreenMail 邮箱并投递测试邮件。账号见 [dev/setup.md](../dev/setup.md)。所有写操作只在这里验证。
   访问网关（Cloudflare Access 等）用 `tools/testenv/access_stub.py` 套在本地实例前面，见 [dev/setup.md](../dev/setup.md)；端到端要覆盖：
   普通实例的向导、经网关 + 浏览器登录、经网关 + 服务令牌、会话中过期 → 重新验证 → 恢复。
2. **真实实例（只读）**：仓库根目录 `.env` 里的 `DAMAIL_REAL_URL` / `DAMAIL_REAL_KEY`（API Key，只能访问 `/api/v1`）。
   只允许 GET；只用来核对接口返回结构（打印字段和类型，不打印内容）。不得写入任何文件。

## 命令
```bash
./gradlew testDebugUnitTest          # 全部单元测试
./gradlew :feature:mail:testDebugUnitTest
./gradlew lint                       # Android Lint
./gradlew spotlessCheck              # 格式（spotlessApply 自动修复）
```
