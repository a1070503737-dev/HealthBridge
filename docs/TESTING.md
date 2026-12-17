# 0.1.0 开发验证报告

## 结论

Debug 构建、静态检查和 JVM 单元测试通过。未在三星真机或模拟器运行。当前不能断言国行三星健康允许该签名读取，也不能断言国行 Android 17 固件具备 Health Connect。未取得任何真实健康数据。

| 检查 | 本次结果 |
| --- | --- |
| 构建环境 | Linux x86_64，Amazon Corretto 21.0.13，JVM 目标 17，Gradle 8.14.3，AGP 8.13.2，Kotlin 2.3.10，KSP 2.3.16 |
| Android | minSdk 29，compileSdk / targetSdk 36。没有使用 API 37 特有功能 |
| 依赖 | 官方 Samsung Health Data SDK 1.1.0 AAR，Health Connect Client 1.1.0，Room 2.8.5 |
| 最终命令 | `gradle assembleDebug testDebugUnitTest lintDebug`，BUILD SUCCESSFUL，57 个任务中 30 个执行，27 个已是最新 |
| Debug | HealthBridge-0.1.0-debug.apk，35,614,608 字节。已核对 APK 压缩内容、启动 Activity、三星 SDK、Health Connect Client 和 Room 实现的 DEX 引用 |
| 签名与对齐 | apksigner verify 通过，v2 签名有效。zipalign -c -P 16 4 通过 |
| 权限 | 健康权限只有 READ_STEPS、WRITE_STEPS。没有 INTERNET。WorkManager 依赖引入的网络状态查询、启动、唤醒与前台服务权限仍存在，未安排后台工作 |
| 单元测试 | StepsTest 共 11 项，失败 0，错误 0，跳过 0 |
| Android Lint | 0 错误，7 条依赖更新提示，涉及 Gradle、Compose BOM、两个 Lifecycle 依赖、WorkManager、Gson、Coroutines。保留本次已编译的版本组合 |
| ADB | 两次检查均未发现已授权设备。三星 SDK 官方不支持模拟器 |
| Release | 未提供正式签名材料，未构建已签名 Release。GitHub 中的测试附件仍是 Debug APK |

## 可复核的 SHA-256

| 文件或证书 | 摘要 |
| --- | --- |
| Debug APK | `64abc263e3ff5fcf6cc78a5bed8a286d0671ecdb338b2c7f9df11ee5d92ec3ba` |
| Debug 签名证书 | `52ea3d0d552eed1eb2c37bd8ec552281bf97e211a89c20d3b72e17196cd1b056` |
| 官方 AAR | `f5d3d83cf00b97d0bb1b1db4da076e861eb1c3e6e704d89a34e68909d2f38654` |

## 单元测试范围

测试使用仅存在于 test 源集的固定输入，未将任何测试值写入 Health Connect。覆盖时间排序、不同小时标识、相同快照重放、未结束小时步数未变、向下修正与新步数覆盖、写入后本地提交前中断、目标丢失后版本递增、空结果和缺口、重复或未来区间、同总数但分布不同的回读、跨夜时长、夏令时 23 与 25 小时日期。部分用例覆盖多个边界。

测试没有调用真实三星服务、系统授权界面、Room 设备数据库或 Health Connect。跨夜算法仅用于时间区间测试，本版不读写睡眠。原始 JVM 与 Lint 报告在重新构建后的 `app/build/reports/` 下。

## 仍需真机验证

请按[真机验收表](INSTALL.md)逐项检查。尤其要验证移除三星 AAR 带入的联网权限后官方身份校验是否可用、三星返回的分组时间及来源是否符合预期，以及 Health Connect 是否原样保存 ID、版本与时区。设备未提供能力、拒绝授权及回读不匹配时，不应报告同步完成。需在第一阶段通过后再开发长期后台同步及其他指标。
