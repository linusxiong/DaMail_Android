# 0003 依赖选择与手动依赖注入

- 状态：Accepted
- 日期：2026-12-14

## 原则
用广泛使用、有声誉的开源库，不重复造轮子；但库如果慢、臃肿、或功能远超所需，就不用。
所有依赖必须是开源的（F-Droid 要求），不引入 Google Play Services / Firebase。
**新增依赖要先在本文件登记**：用途、为什么不用现有依赖、体积影响。

## 采用
| 用途 | 库 | 说明 |
|---|---|---|
| UI | miuix-ui / miuix-preference / miuix-nav | 指定 UI 库；导航用 miuix-nav，与其转场和预测性返回一体 |
| HTTP | OkHttp 5 + okhttp-sse | SSE 实时事件也走同一个连接池 |
| REST | Retrofit 3 + kotlinx.serialization 转换器 | 接口按功能分文件声明 |
| JSON | kotlinx.serialization | 编译期生成，无反射，R8 友好 |
| 图片 | Coil 3（coil-compose + coil-network-okhttp） | 复用带 Cookie 的 OkHttp 客户端 |
| 本地缓存 | Room 2.8（KSP） | 见 ADR 0004 |
| 偏好设置 | DataStore Preferences | 会话与设置 |
| 后台任务 | WorkManager | 后台新邮件检查 |
| 浏览器 | androidx.browser（Custom Tabs） | 打开链接与网页端 |
| WebView 增强 | androidx.webkit | 邮件正文渲染的安全设置 |
| 富文本编辑 | compose-rich-editor | 见 ADR 0010 |
| 图表 | Vico（compose 模块） | 折线/柱状图；热力图用 Canvas 自绘 |
| Markdown | multiplatform-markdown-renderer（core） | AI 助手回复 |
| 测试 | JUnit4、kotlinx-coroutines-test、Turbine、MockWebServer、Robolectric、work-testing | work-testing 仅测试：验证周期任务的参数（ADR 0013）和推送触发的加急检查（ADR 0026） |
| 模糊与液态玻璃 | io.github.kyant0:backdrop 2.0.2（Apache-2.0） | 顶栏背景模糊、底部标签栏的折射胶囊；`drawBackdrop`/`layerBackdrop`/`lens`/`blur`。miuix 0.9.4 没有这些，0.9.5 才移植；用户要求直接用原库。间接依赖 `io.github.kyant0:shapes`（同作者，Apache-2.0）；Compose 依赖与 miuix 一样来自 JetBrains Compose 的 Android 变体（构建无重复类）；模糊 API 31+ 可用，API 33+ 才有透镜折射。参见「主题与液态玻璃」ADR |
| 实时推送 | org.unifiedpush.android:connector 3.3.6（Apache-2.0，Maven Central） | UnifiedPush 的应用端库：向分发器（ntfy 等）注册、用它生成的 Web Push 密钥解密消息、绑定 `PushService`；不含 Google 服务或 Firebase，所以满足 F-Droid。间接依赖 `com.google.crypto.tink:tink`（Apache-2.0，运行时，用于 RFC 8291 解密），它再带来 protobuf-java、gson、jsr305、error_prone_annotations（均开源）；R8 把它们的代码全部去掉，只有 protobuf 的 12 个 `.proto` 资源文件会留下，已在 `app/build.gradle.kts` 里排除。**包体积**：未签名 release APK 6 358 097 字节，1.0.1 基线（已签名）6 248 981 字节，差 +109 116（+1.7%）；基线含 8 192 字节签名块，同口径约 +117 308（+1.9%）。R8 把 Tink 里只用到的几个类内联进来；不排除 `.proto` 资源时是 +150 841。为什么不自己实现：要同时做分发器发现、令牌、Keystore 加密的密钥、`aes128gcm` 解密、重新注册与降级，规范（AND_3.1）细节多，官方库就是为此写的。见 [ADR 0026](0026-unifiedpush.md) |
| 实时推送（Play 服务） | org.unifiedpush.android:embedded-fcm-distributor 3.1.0（Apache-2.0，Maven Central） | App 内置的 UnifiedPush 分发器：向手机上的 Google Play 服务申请推送地址并接收广播，用户不用另装应用。**不含专有代码**：AAR 里只有 `org.unifiedpush.*` 的类，没有 Firebase 或 Play 服务的库（2.x 依赖 firebase-messaging 等，3.0 起去掉了），依赖只有 kotlin-stdlib 和 kotlinx-coroutines；没有 Play 服务的手机上它不起作用，App 照常工作。升级时要重新确认这一点。**包体积**：R8 压缩后的 perf 包从 6 784 945 到 6 801 685 字节，+16 740（+0.25%）。见 [ADR 0026](0026-unifiedpush.md) |
| 格式 | Spotless + ktlint | |

## 依赖注入：手动
`AppGraph`（core:data）持有所有单例，Application 创建一次，Compose 里通过 `LocalAppGraph` 取，
ViewModel 用 `graphViewModel { ... }` 构造。功能模块的仓库用 `graph.singleton { }` 懒注册，
不修改 `AppGraph` 本身。这是官方文档里的 manual DI 模式。

## 图标
不引入图标库：用 `tools/icons/fetch.sh <name>` 把需要的 Material Symbols 下载成矢量 XML，
在 `DamailIcons` 里加一个 getter。

## 放弃的方案
- **Hilt/Dagger**：注解处理拖慢构建，对一个手写几十个单例的应用收益小。
- **Koin**：运行时解析，出错在运行时才暴露；手动 DI 已经足够。
- **Ktor Client**：对纯安卓端没有优势，OkHttp 是 Coil、Retrofit 的共同基础。
- **Paging 3**：游标分页逻辑简单，手写加载更多比 Paging 3 + RemoteMediator 更轻。
- **material-icons-extended**：体积巨大且已弃用。
- **MPAndroidChart**：基于 View 体系。
- **kotlinx-collections-immutable / 稳定性配置文件**：android/skills 的 Compose 性能规则明确反对——强跳过模式下按实例比较，
  把含集合的模型标成稳定会引入 O(n) 的 equals。
- **jsoup**：compose-rich-editor 已带 ksoup，HTML 处理优先复用它；确实需要时再评估。

## 已知代价
compose-rich-editor 会间接引入 material / material3；R8 会移除未使用的代码，可以接受。
