# Health Bridge · 健康桥

Bridge mainland Samsung Health data to Android Health Connect

个人开发验证版 0.1.0，仅实现 **三星健康 → 健康桥 → Health Connect** 的今日步数通路。国行设备能否完成授权和实际写入需要真机验证。首次使用请先看[安装、开发测试与验收](docs/INSTALL.md)和[构建测试报告](docs/TESTING.md)。

## 功能边界

| 状态 | 内容 |
| --- | --- |
| 已实现 | 安装与版本检查、三星 SDK 权限查询、两端授权、读取今日聚合步数、单次同步、写后逐条回读、独立核验、二次确认清理 |
| 已实现 | 中文 Compose 单页、跟随系统深色模式、可选动态色、最近操作与脱敏日志导出、Room 映射 |
| 需本人确认 | 三星健康允许测试读取、系统存在 Health Connect、授权读写步数、核对结果与二次同步 |
| 官方限制 | 三星 StepsType 只支持聚合读取，不能获取原始逐步记录 ID。测试模式、地区和实际可用性由设备及官方服务决定 |
| 暂未实现 | 后台自动同步、重启恢复、历史补同步、重试、完整同步记录和四栏界面。WorkManager 已声明依赖，未注册周期任务 |
| 暂未实现 | 距离、热量、心率、静息心率、HRV、血氧、睡眠与分期、运动、体重、BMI、体脂和身体成分、饮水及独立开关。跨日区间只有算法测试，尚未接入睡眠数据 |
| 不在本版范围 | 反向同步、跨应用写入和远程服务 |

## 在 Android Studio 打开

1. 安装 Android SDK Platform 36、Build Tools 35.0.0，选用 JDK 17 或 21。工程使用 Kotlin DSL、Gradle Wrapper、Kotlin、Compose Material 3、ViewModel、Coroutines、StateFlow、Room 与 KSP。
2. 在[三星官方流程页](https://developer.samsung.com/health/data/process.html)取得并按协议使用 Samsung Health Data SDK 1.1.0。Git 不保存独立 AAR。将 ZIP 内的 `1.1.0/libs/samsung-health-data-api-1.1.0.aar` 放入 `app/libs/`，或运行下方第一条命令。已含 AAR 的个人工程包可跳过此步。
3. 打开工程根目录并执行 Gradle Sync。命令行可用以下命令，Windows 使用 gradlew.bat。

```sh
python3 tools/import_sdk.py /path/to/samsung-health-data-sdk-1.1.0.zip
./gradlew assembleDebug testDebugUnitTest lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

包名为 `com.personal.healthbridge`，中文名为健康桥，默认名称为 Health Bridge。最低 API 29，目标 API 36。在 Android 17 上仍须实测。没有提交任何签名私钥。本机重新构建的 Debug 签名可能不同，无法直接覆盖另一密钥签名的安装。

## 同步约定

- 三星端只申请 STEPS 的 READ。使用 StepsType.TOTAL、AggregateSourceFilter.fromPlatform() 和本地小时分组，时间从手机本地零点到查询时刻，以 SDK 返回的时间区间为准。小时内的分布未知，不插值，不直接读取手表。
- 仅把正步数写入 StepsRecord。clientRecordId 由固定前缀和小时起点的 Unix 毫秒数构成。目标原记录与 Room 版本取较大值后加一。不变区间跳过，当前小时读到相同步数也跳过。修正步数用同一 ID 覆盖，不把累计值作为增量。
- 同步前后均按应用包名查询原始记录并处理分页。写入后逐条核对来源、ID、起止时间、时区偏移、步数和版本。全部一致才提交本地映射。若写入后中断，下一次重读目标决定跳过或修复。核验只针对健康桥写入的记录，系统展示的多来源总计可能不同。
- 原有时段变空、修正为零、存在异常区间或发现同一日映射的时区变化时暂停。三星只能按本地时间过滤步数，夏令时切换日整日暂停。暂不自动删除无法确认的记录。下一天不会自动补齐昨天最后一小时。
- 若已开启三星原生同步或另一个中转工具，请停止并行写入，避免多来源重复。系统对第三方导入记录的来源归属无法逐条审计，需在真机检查三星来源过滤结果。

## 本地隐私

应用清单去除依赖引入的 INTERNET，关闭备份，排除数据库的云备份和设备迁移。Room 在应用私有目录保存已验证的小时步数、时区、版本、同步时间和最多 50 条操作状态。导出仅包含版本、权限状态、操作及结果代码，无步数、时间、账号、设备标识、原始异常或堆栈。请保存到本地目录。应用不控制三星健康、系统服务或其他获得授权的应用如何处理数据。

## 开发依据

- 三星 [介绍](https://developer.samsung.com/health/data/guide/introduction.html) · [开发测试](https://developer.samsung.com/health/data/guide/developer-mode.html) · [HealthDiary](https://developer.samsung.com/health/data/sample/health-diary.html) · [接入流程](https://developer.samsung.com/health/data/process.html) · [聚合读取](https://developer.samsung.com/health/data/guide/hello-sdk/aggregate-data.html) · [步数聚合类型](https://developer.samsung.com/health/data/api-reference/-shd/com.samsung.android.sdk.health.data.request/-data-type/-steps-type/-companion/-t-o-t-a-l.html)
- Android [Health Connect](https://developer.android.com/health-and-fitness/health-connect) · [写入、更新和版本规则](https://developer.android.com/health-and-fitness/health-connect/write-data)

仅供个人开发调试。公开发布前需按三星合作流程登记应用、签名与数据范围，并遵守 Health Connect 的权限政策。
