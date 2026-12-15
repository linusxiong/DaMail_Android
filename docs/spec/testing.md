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

## 崩溃收集的手工验证（debug 包，见 ADR 0024）
诊断页底部「Crash now (debug)」有四个触发器；验证时用 `-Pdamail.crashDsn=http://k@127.0.0.1:<端口>/1` 把上传指到本机的桩（`adb reverse` 该端口），不要发到真实的 GlitchTip（额度有限）：
- **异常**：点一下，进程结束；重新打开应用（`am start`，若系统先弹「已停止运行」对话框，先点「Close app」）后弹提示。
- **ANR**：点「ANR」（主线程阻塞 45 秒）→ 再点一次屏幕 → 约 6 秒后出现「DaMail isn't responding」→ 点「Close app」（`uiautomator dump` 找控件）。系统记为 `REASON_ANR`，描述 `user request after error`，trace 可读。
  阻塞期间 `adb` 命令变慢，别用固定的 `sleep` 去数秒，轮询 logcat 里的 `Application Not Responding` 再截图。
- **原生崩溃**：点「native」→ `Process.sendSignal(SIGABRT)`，系统记为 `REASON_CRASH_NATIVE`（`dumpsys activity exit-info <包名>` 里 `trace=null` 不代表读不到，`getTraceInputStream()` 返回墓碑）。
- 发布包没有触发器：用 `adb shell am crash <包名>`（shell 用户可用）制造一次 JVM 崩溃。
- 验证清单：提示出现且「查看报告」里已脱敏；「不发送」不上传；「发送」后桩收到一个信封；勾选「记住我的选择」后下次不再弹窗；诊断页的分享、复制、GitHub、深浅色、中英文。

## 命令
```bash
./gradlew testDebugUnitTest          # 全部单元测试
./gradlew :feature:mail:testDebugUnitTest
./gradlew lint                       # Android Lint
./gradlew spotlessCheck              # 格式（spotlessApply 自动修复）
```
