# 本地开发环境

## 需要
- JDK 21+（CI 固定 21）
- Android SDK：`platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`；在 `local.properties` 写 `sdk.dir=`（不提交）
- Docker（测试实例）
- 可选：模拟器 `emulator` + `system-images;android-37.0;google_apis;x86_64`（需要 KVM）

## 测试实例
```bash
tools/testenv/up.sh          # 启动，首次生成随机 MASTER_KEY 到 tools/testenv/.env（已忽略）
python3 tools/testenv/seed.py          # 初始化管理员、添加两个 GreenMail 邮箱、投递 30 封测试邮件
python3 tools/testenv/seed.py --mail   # 再投递一批
python3 tools/testenv/seed_reader.py   # 阅读页测试邮件：附件、内嵌图、远程图、风险链接、退订头、三封的会话（再同步一次邮箱）
docker compose -f tools/testenv/docker-compose.yml down -v   # 清空
```
| 项 | 值 |
|---|---|
| 地址（本机 / 模拟器） | `http://127.0.0.1:18787`；模拟器先执行 `adb reverse tcp:18787 tcp:18787`，再填同一地址 |
| 管理员 | `admin` / `admin-pass-123`（仅本地测试） |
| 邮箱 | `alice@local.test`、`bob@local.test`（GreenMail） |

GreenMail 与 DaMail 共享网络命名空间：DaMail 只允许对回环地址使用明文 IMAP/SMTP。

## 模拟器
```bash
avdmanager create avd -n damail37 -k "system-images;android-37.0;google_apis;x86_64" -d pixel_7
emulator -avd damail37 -no-window -no-audio -gpu swiftshader_indirect -memory 2048 -cores 2
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb exec-out screencap -p > screen.png
```
机器负载高时减少 `-cores`、`-memory`，并先 `./gradlew --stop` 释放 Gradle 守护进程。

## 并行构建
多个 worktree 同时开发时用 `tools/gradlew-locked <tasks>`：通过 `flock` 让构建串行执行，并复用同一个 Gradle 守护进程。
内存紧张的机器上不要同时起多个守护进程。

## 图标
`tools/icons/fetch.sh <material-symbol-name>...`，然后在 `DamailIcons` 加 getter。
