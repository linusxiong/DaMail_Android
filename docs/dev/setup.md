# 本地开发环境

## 需要
- JDK 21+（CI 固定 21）
- Android SDK：`platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`；在 `local.properties` 写 `sdk.dir=`（不提交）
- Docker（测试实例）
- 模拟器 `emulator` + `system-images;android-33;google_apis;x86_64`（Android 13，需要 KVM；见下文「模拟器」）

## 测试实例
```bash
tools/testenv/up.sh          # 启动，首次生成随机 MASTER_KEY 到 tools/testenv/.env（已忽略）
python3 tools/testenv/seed.py          # 初始化管理员、添加两个 GreenMail 邮箱、投递 30 封测试邮件
python3 tools/testenv/seed.py --mail   # 再投递一批
python3 tools/testenv/seed_reader.py   # 阅读页测试邮件：附件、内嵌图、远程图、风险链接、退订头、三封的会话、各种版式（再同步一次邮箱）
python3 tools/testenv/seed_drawer.py   # 邮件页抽屉：二十多个标签（含长名）、分类计数、多个邮箱（含一个失败的）、自定义文件夹；可只跑 --accounts/--folders/--labels/--categories
python3 tools/testenv/seed_outbox.py   # 发件箱每种状态各一封（草稿带附件、待审批、定时、失败、已拒绝、已发送）和 alice 的签名；失败的那封需要先跑 seed_drawer.py --accounts
python3 tools/testenv/seed_summaries.py   # 给几封邮件写入 AI 摘要和提取的信息（直接写库，测试实例没有 AI）；先跑 seed_reader.py 并同步
python3 tools/testenv/seed_showcase.py     # 商店和 README 截图用的邮件；同步后加 --insights 再跑一次，写入分类和摘要
docker compose -f tools/testenv/docker-compose.yml down -v   # 清空
```
| 项 | 值 |
|---|---|
| 地址（本机 / 模拟器） | `http://127.0.0.1:18787`；模拟器先执行 `adb reverse tcp:18787 tcp:18787`，再填同一地址 |
| 管理员 | `admin` / `admin-pass-123`（仅本地测试） |
| 邮箱 | `alice@local.test`、`bob@local.test`（GreenMail） |

GreenMail 与 DaMail 共享网络命名空间：DaMail 只允许对回环地址使用明文 IMAP/SMTP。

## 访问网关测试桩（Cloudflare Access）
`tools/testenv/access_stub.py`（只用 Python 标准库，数据全是合成的）在测试实例前面模拟 Cloudflare Access，用来试向导的网关步骤与会话中过期：
```bash
python3 tools/testenv/access_stub.py                 # 应用源 :18788（网关 + 反向代理），登录源 http://localhost:18789
adb -s emulator-5554 reverse tcp:18788 tcp:18788 && adb -s emulator-5554 reverse tcp:18789 tcp:18789   # 模拟器重启后要重新执行
# App 里服务器填 http://127.0.0.1:18788
curl http://localhost:18789/__stub/expire            # 让已发的 Cookie 全部失效（会话中过期）
curl http://localhost:18789/__stub/revoke-token      # 服务令牌失效；restore-token 恢复；state 看计数
```
| 项 | 值 |
|---|---|
| 登录页 | 邮箱 → 一次性 PIN（预填 `424242`），按钮靠 JS 启用（没开 JS 点不了） |
| 服务令牌 | Client ID `stub-client-id.access`，Secret `stub-client-secret-0123456789abcdef`（`--token-id/--token-secret` 可改） |
| 选项 | `--strict` 无效请求回 403 HTML（strict 模式）；`--binding` 同时要求 `CF_Binding`；`--lifetime 60` 让 Cookie 60 秒后自然过期 |

两个源用不同的主机名（`127.0.0.1` 与 `localhost`），Cookie 不会串。SSE 原样透传（分块转发，不缓冲）。用完 Ctrl-C，不要常驻。

## 模拟器
接着专用调试机时直接用真机（见下文「真机」），不开模拟器；没有真机、要测最低版本、要做商店截图时用模拟器。标准模拟器是 **Android 13（API 33）**：它是 RuntimeShader（液态玻璃折射）的最低版本，
也是 minSdk 31 之上最接近低端的常见版本。屏幕尺寸和密度设成与参考真机一致。

选型：twoyi 只能在安卓手机上运行；Redroid、Waydroid 这类容器方案需要宿主内核开启 binder，
而 WSL2 内核没有（`CONFIG_ANDROID_BINDER_IPC` 未设置）。所以用官方 AVD。

```bash
sdkmanager "system-images;android-33;google_apis;x86_64"
avdmanager create avd -n damail33 -k "system-images;android-33;google_apis;x86_64" -d pixel_7
nice -n -5 emulator -avd damail33 -no-window -no-audio -no-boot-anim -gpu guest -memory 3072 -cores 4 -no-snapshot-save
adb -s emulator-5554 shell wm size 1216x2640 && adb -s emulator-5554 shell wm density 560
adb -s emulator-5554 reverse tcp:18787 tcp:18787
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb exec-out screencap -p > screen.png
```
`-gpu guest` 是必须的：宿主端的 `swiftshader_indirect` 遇到顶栏的「模糊 + 渐变」会整个段错误（错题本）。
机器负载高时减少 `-cores`、`-memory`。宿主内存紧张（没有 swap）时，模拟器会被自己的卡死检测结束：
用一个循环检查 `pgrep -f qemu-system.*damail33`，消失就按上面的命令重启，并重新执行 `wm` 和 `adb reverse`。

## 并行构建
多个 worktree 同时开发时用 `tools/gradlew-locked <tasks>`：通过 `flock` 让构建串行执行，并复用同一个 Gradle 守护进程。
内存紧张的机器上不要同时起多个守护进程。

多个 worktree 共用一台设备（真机或模拟器）时：
- 每个 worktree 装自己的包：`tools/gradlew-locked :app:assembleDebug -Pdamail.idSuffix=.<名字>`，
  包名变成 `app.damail.android.debug.<名字>`，各自的登录状态和缓存互不影响。
- 操作屏幕前 `tools/emu-lock acquire <名字>`，截完图立刻 `tools/emu-lock release <名字>`。超过 20 分钟的锁视为失效。

## 真机
- 无线调试走 Tailscale：`adb pair <手机 Tailscale IP>:<配对端口> <配对码>`，再 `adb connect <IP>:<连接端口>`。
- 专用调试机连本地测试实例：`adb -s <设备> reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`（无线调试同样可用），
  合成数据随便写。登录真实账号的手机只做只读操作（切页面、滚动、截图），不打开未读邮件、不发信、不改服务器设置。
- 调试机也是别人的手机，脚本操作屏幕时：
  - 点击前确认前台是自己的测试包（`dumpsys window` 的 `mCurrentFocus`）且通知栏没有拉开，否则停下；不点状态栏和手势条区域。长按、下拉可能拉出通知栏。
  - 不打开、不清除、不截图其他应用（包括用户自己装的 DaMail）；截图里带出通知内容的立即删除。真机截图不进仓库。
  - 改过的系统设置当场恢复：深色模式（`cmd uimode night`）、字号（`settings put system font_scale`）、键盘布局。
    界面语言只改自己的包：`cmd locale set-app-locales <包名> --locales en-US`。
  - 中文键盘会把 `adb shell input text` 的内容变成全角或拼音，先切到英文布局；空格写成 `%s`。
- 配对端口和连接端口都会变：手机重新打开无线调试后，对手机 IP 做一次 TCP 端口扫描（30000–65535）就能找到，
  不用让用户抄端口；两个端口里能 `adb pair` 成功的是配对端口，另一个用来 `adb connect`。
- **USB 调试在 WSL 里看不到设备**：WSL 的 Linux adb 服务监听 127.0.0.1:5037，Windows 侧由 `wslrelay.exe` 占住同一端口，
  所以 Windows 的 `adb.exe` 连到的也是 Linux 服务，而 Linux 服务看不到插在 Windows 上的 USB 设备。要用 USB，
  装 usbipd-win，把手机 `usbipd bind`（管理员，一次）后 `usbipd attach --wsl --busid <id> --auto-attach`，
  手机就出现在 WSL 的 `adb devices` 里；不想装就继续用无线调试。

## 图标
`tools/icons/fetch.sh <material-symbol-name>...`，然后在 `DamailIcons` 加 getter。
