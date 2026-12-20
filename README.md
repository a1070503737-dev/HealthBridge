<img src="docs/HealthLink.svg" width="84" alt="HealthLink">

# HealthLink

国行三星健康 → HealthLink → Health Connect。个人开发项目 **0.8.4**，包名 `com.personal.healthbridge`。同步与看板在手机本地运行，不反向写入。AI 分析和版本更新是可选联网功能。

[安装与权限](docs/INSTALL.md) · [构建、真机状态及去重验证](docs/TESTING.md)

## 0.8.4 睡眠时长显示

看板和详情直接显示「7 小时 30 分钟」「8 小时」或「35 分钟」。统计页使用紧凑格式时只显示数字和冒号。睡眠仍按醒来日统计，保留会话中的清醒时间。

## 0.8.3 自定义健康卡片顺序

在看板「健康指标」下，长按一张卡片，等它浮起后拖到想放的位置。松手后本机自动保存。前六张卡片会在收起时显示。点「查看全部」可以把后面的指标拖到前面，拖到屏幕边缘可滚动看板。

第一次移动前，默认优先显示当天有记录的指标。自定义后，切换日期、刷新数据和重启应用都会沿用你的顺序。点「恢复默认」并确认即可恢复自动排序。这只影响看板布局。

## 0.8.2 一眼看懂 AI 建议

点开看板的 AI 简报，先看「运动」「饮食与补水」「恢复与睡眠」三条建议。有明确的安全提醒时，琥珀色卡片会放在最上面。点箭头查看具体做法，展开「观察与局限」了解数据依据。手动分析结果也使用相同的阅读界面。

旧简报在本机排版，阅读不额外调用模型。卡片依赖模型返回的标题和措辞，无法保证自动识别所有风险。点右上角「看原文」可查看和复制完整回复。AI 建议仅供参考。

## 0.8.1 只需安装手机版

已移除独立手表应用和蓝牙接收。心率、睡眠等指标仍由 Galaxy Watch 同步到手机三星健康，再由 HealthLink 读取并写入 Health Connect。原来安装过 0.8.0 手表版的用户，请在手表上单独卸载 HealthLink，保留三星健康与系统配对。

晚间可以打开手机三星健康，在首页下拉刷新，确认当天数据已到齐。若已开启 HealthLink 自动同步并允许后台读取，可等下一轮任务。需要马上查看时请打开 HealthLink 点「立即同步」。每天首次同步并不局限于最后一条数据，每次常规同步都会重查今天及前两个上海自然日，按原始时间补写可读取的记录。未上传到手机、未授权或尚未生成的记录需等待下一轮。详见[晚间补同步](docs/INSTALL.md#晚间补同步)。

## 第一次使用

1. 打开看板，按引导连接三星健康和 Health Connect。请在两端勾选相同的指标。首次仅同步两端均授权的数据，保持前台直到同步完成。
2. 看板上方的四色活动环显示所选日期的步数、活动消耗、运动和睡眠进度。点卡片进入统计，点日期左右箭头切换天数。下方默认优先列出当天有记录的指标，长按可调整顺序，点「查看全部」展开其余项目。
3. 日常目标默认是 8,000 步、400 千卡、运动 30 分钟和睡眠 7 小时 30 分钟。不需要调整就可以使用。想换节奏时，打开「设置 → 活动目标」选轻松、日常或活跃。已有目标会保留，只有保存才会修改。
4. 按需在「同步」开启自动同步，默认间隔一小时。AI 晨报独立授权，未配置模型时也能正常同步和查看看板。

## 应用内更新

从 [GitHub 正式发行页](https://github.com/a1070503737-dev/HealthBridge/releases/latest) 获取 APK。0.4.3 及以上可在应用内更新，早期版本可直接下载 APK 覆盖安装，保留原应用与本地数据。GitHub 正式版标记仅表示版本通道，三星开发测试及合作伙伴要求仍适用。

在「设置 → 应用更新」检查更新、查看变更并下载。当 `api.github.com` 因共享代理或限流返回 `403 / 429` 时，自动回退至 `github.com/.../releases/latest` 重定向检测最新版本，下载仍严格校验 SHA-256 与签名。可选的自动检查默认关闭，开启后回到前台每 24 小时最多检查一次，有新版时看板显示入口。不会自动下载或静默安装。若 GitHub 暂时无法访问，可以选择已下载的本地 APK。详见[升级步骤](docs/INSTALL.md#覆盖升级)。

## 活动目标、打分与日 / 周 / 月统计看板

- 底部悬浮导航独立提供 **「统计」** 分栏，顶部可切换 **日统计 / 周统计 / 月统计**；健康看板首页用活动环展示进度，点按即可进入统计，点击即可跳转完整统计。纯本机读取 Health Connect 计算，不新增联网传输或权限，也不改变 AI 分析发送内容。
- **活动目标与综合打分**：涵盖步数（默认 8,000 步，权重 30%）、活动消耗（默认 400 千卡，25%）、运动时长（默认 30 分钟，25%）与睡眠时长（默认 7 小时 30 分，20%），每项均可独立开关与调整目标值；按已启用目标自动归一至 0–100 分，单项目标超过 100% 不溢出，支持自定义达标分数线（默认 80 分）并统计连续达标天数、近 7 天评分条与各项得分拆解。
- **周统计与月统计**：按上海时间统计周期均分、达标天数、最长连胜、最佳表现日及较上周/上月对比；周视图提供 7 日评分柱状图，月视图提供月历评分热力图，点击任意日期可查看当日四项达成并一键跳转至该日看板；内置可切换指标的每日趋势图（含目标参考线）、四项目标汇总、运动项目分布与其他健康指标周期汇总。

## AI 运动与饮食分析

「设置 → AI 建议与晨报」提供腾讯 TokenHub 地址与 DeepSeek Flash 模型名的快填按钮。仅在点按后填入，密钥仍需由本人在手机上输入。请核对地址及账号可用模型。已有服务配置保持不变。也可以使用自己的 OpenAI 兼容接口。

HealthLink 沿用原健康桥包名与数据。可在看板右上角点星光图标，填写自选服务商的 HTTPS 基础地址、模型 ID 和 API 密钥。支持 OpenAI 兼容 Chat Completions 接口，不需要自建中转服务器。详见[配置与发送范围](docs/INSTALL.md#ai-分析)。

- 每日晨报用前一个上海自然日的记录生成当天的运动、饮食和恢复建议。点「AI 分析 → 设置每日晨报」，默认每天 08:00，可更改。只在你授权后开启。看板标题显示建议适用日期，点开可核对数据日期。
- 选择昨天、今天或过去七个完整日、分析目标和指标。按日汇总，缺测不补零。饮食、过敏及运动限制可手动补充。应用没有读取饮食日志的权限。
- 看板展示最新的 AI 简报和生成时间。模型按要求回复时分为运动、饮食、恢复三行，否则保留原文摘要。点击查看全文、生成方式和分析日期，也可以单独清除。
- 手动分析逐次确认。测试连接使用固定语句。定时分析默认关闭，需单独确认服务地址、模型、目标、时间及指标。开启后按计划自动发送当时的所选日汇总，不包括手填补充。定时分析与健康数据同步分别管理。
- 在「AI 分析」选择目标、时间范围和指标，再点「自定义计划」或「修改计划」。支持每天或每周，采用上海时间。需要 Health Connect 后台读取和联网，系统可能推迟执行。无数据时跳过。最新回复和定时计划使用 Android Keystore 加密保存在本机。
- API 密钥用 Android Keystore 的 AES-GCM 密钥加密，绑定服务地址及模型。App 不把预览、模型回复或 API 密钥写入同步记录、诊断导出或源代码。服务方可能计费或保留请求，发送前请核实隐私条款。
- 建议仅作生活方式参考。临床问题、疾病相关饮食或运动风险需咨询专业人士。

## 界面

底部悬浮导航包含「看板」「统计」「同步」「设置」四个分栏。选中时高亮随页面移动。Android 12 及以上在硬件加速下对导航背后的局部内容做模糊，较早系统使用静态半透明底色。卡片、文字和图表不做实时模糊。跟随系统深色模式，支持系统动态颜色。

## 本地健康看板与同步整合

- **看板**：聚焦日常概览，包含顶栏快捷同步与 AI 分析入口、活动环、当天视图的 AI 简报，以及按日期切换的健康指标网格。
- **同步**：整合同步总览（核对圆环与立即同步）、「同步配置」（定时同步、数据源权限、同步指标开关）与「记录与诊断」（可筛选展开的指标同步状态、最近操作及折叠收纳的步数核验/心率诊断/日志导出工具）。
- 点日期选择今天或历史日期。看板直接回读本机 Health Connect，刷新和切换日期都不写数据，不另存一份数值。已有 0.2.0 记录且权限有效时可直接查看。
- 点卡片看采样时间、分时数据、睡眠分期、运动区间及最近同步的写入与跳过条数。心率和血氧卡片显示最新测量，柱图按小时取采样均值。明细最多展示最近 50 个采样点，统计使用当天全部有效点。
- 当天没有测量显示「—」。核对覆盖的同步时间范围可能超过一天。已核对不代表所选日期一定有记录，单日空白也不会覆盖同步状态。读取失败与未授权单列。
- 应用已移除截图限制，截图、录屏或系统任务缩略图可能包含健康数据。分享前请遮挡敏感信息。系统权限页面由系统控制。

## 读写范围

| 三星官方来源 | Health Connect 目标 | 处理方式 |
| --- | --- | --- |
| HEART_RATE | HeartRateRecord | 优先 SERIES_DATA，单点读取 HEART_RATE。按小时打包原始采样时间，BPM 取最近整数，相同时间保留最新更新值 |
| SLEEP | SleepSessionRecord | 保留完整跨日会话和原始分期，支持深、浅、REM、清醒。缺失分期不推算 |
| STEPS | StepsRecord | 官方 TOTAL 小时聚合，限定三星平台来源，沿用旧版 ID |
| ACTIVITY_SUMMARY | DistanceRecord、ActiveCaloriesBurnedRecord | 分别读取活动总距离（米）和活动消耗（千卡），不额外累加运动明细 |
| BODY_COMPOSITION | BasalMetabolicRateRecord | 只用源字段 BASAL_METABOLIC_RATE，按千卡每天换算成功率 |
| BLOOD_OXYGEN | OxygenSaturationRecord | 序列或单次血氧百分比 |
| EXERCISE | ExerciseSessionRecord | 多运动拆为原始子会话。按运动种类映射，无法对应时用其他运动并保留原类型名。通过同一来源的时间区间匹配心率 |
| BODY_COMPOSITION | WeightRecord、BodyFatRecord | 体重使用 kg，体脂使用百分比。检查包含 Fitdays 的其他来源 |
| BLOOD_PRESSURE | BloodPressureRecord | 收缩压、舒张压，单位 mmHg |
| BLOOD_GLUCOSE | BloodGlucoseRecord | 单次或连续监测的 mmol/L 与原始时间戳 |

未将肌肉量替代瘦体重，也未将体水分升数转换为质量。三星 SDK 1.1.0 的该类型没有对应骨量字段。未实现对这些额外体成分的搬运。未读取定位、运动路线或联系人。

## 同步与隐私

- 日期使用 Asia/Shanghai。第一次从 30 天前零点至查询时刻分段读取。后续按每类最近成功时间重叠两天，补查迟到记录，最大回看 30 天前零点。手动补写忽略检查点。没有历史读取权限时，体重体脂窗口限制为最近 30×24 小时，以免看不到更早的其他来源。
- 只使用三星数据作为写入输入。所有目标均用稳定 clientRecordId，先查询真实目标再判断跳过、补写或升版覆盖。步数保留 `hb.steps.v1.<起始毫秒>` 与 Room 映射。其余按类型及三星 UID、序列时间或聚合小时起点派生。已写记录按来源、标识、版本和内容回读。
- Fitdays 比对采用相同指标、Unix 毫秒、三星 Float 精度的同单位值。对方先写则跳过，对方后写则在下次覆盖该日期的同步中删除 HealthLink 自己的重复项。两个应用同时写入没有跨应用事务，可能短暂出现两份。时间相差一毫秒或数值不同不会合并。
- 不自动镜像三星删除。步数已写小时后来消失或降为零时保留旧记录并提示异常。原始三星记录更换 UID 可能需要手动清理和重建，不能保证不同来源或不同 ID 的记录全局唯一。
- 手动和后台同步串行，每类独立检查权限并保存状态。WorkManager 默认周期为 1 小时，自动同步由使用者开启，可选 15、30 分钟和 1、3、6、12、24 小时。系统可推迟任务。短暂连接与回读错误使用指数退避，周期任务由 WorkManager 负责重启恢复。
- Room 保存步数映射、各指标同步状态、最近诊断和 50 条操作记录。原始错误只在本机查看，导出文件不含原始异常、采样值、时间戳或记录 ID。应用关闭备份、排除数据库迁移，AI 接口和更新使用 INTERNET 权限，禁用明文 HTTP。三星健康、Health Connect 和其他已授权应用有独立的数据策略。

## 在 Android Studio 打开

1. 安装 Android SDK Platform 36、Build Tools 35.0.0，选用 JDK 17 或 21。工程使用 Kotlin DSL、Gradle Wrapper、Kotlin、Compose Material 3、ViewModel、Coroutines、StateFlow、Room 与 KSP。
2. 在[三星官方流程页](https://developer.samsung.com/health/data/process.html)取得并按协议使用 Samsung Health Data SDK 1.1.0。Git 不保存独立 AAR。将 ZIP 内的 `1.1.0/libs/samsung-health-data-api-1.1.0.aar` 放入 `app/libs/`，或运行下方第一条命令。已含 AAR 的个人工程包可跳过此步。
3. 打开工程根目录并执行 Gradle Sync。命令行可用以下命令，Windows 使用 gradlew.bat。

```sh
python3 tools/import_sdk.py /path/to/samsung-health-data-sdk-1.1.0.zip
./gradlew assembleDebug testDebugUnitTest lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

包名为 `com.personal.healthbridge`，应用名称为 HealthLink。最低 API 29，目标 API 36。在 Android 17 上仍须实测。没有提交任何签名私钥。本机重新构建的 Debug 签名可能不同，无法直接覆盖另一密钥签名的安装。


运行 `python3 tools/check_migration.py` 可用 SQLite 核对初版到 0.2.0 的 Room 迁移 SQL 及旧映射保留情况。

## 开发依据

- 三星 [介绍](https://developer.samsung.com/health/data/guide/introduction.html) · [开发测试](https://developer.samsung.com/health/data/guide/developer-mode.html) · [HealthDiary](https://developer.samsung.com/health/data/sample/health-diary.html) · [接入流程](https://developer.samsung.com/health/data/process.html) · [聚合读取](https://developer.samsung.com/health/data/guide/hello-sdk/aggregate-data.html) · [步数聚合类型](https://developer.samsung.com/health/data/api-reference/-shd/com.samsung.android.sdk.health.data.request/-data-type/-steps-type/-companion/-t-o-t-a-l.html)
- Android [Health Connect](https://developer.android.com/health-and-fitness/health-connect) · [写入、更新和版本规则](https://developer.android.com/health-and-fitness/health-connect/write-data)

仅供个人开发调试。公开发布前需按三星合作流程登记应用、签名与数据范围，并遵守 Health Connect 的权限政策。

- 三星 [心率字段与连续测量说明](https://developer.samsung.com/health/data/api-reference/-shd/com.samsung.android.sdk.health.data.request/-data-type/-heart-rate-type/index.html) · [明细读取](https://developer.samsung.com/health/data/guide/hello-sdk/read-data.html) · [身体成分单位](https://developer.samsung.com/health/data/api-reference/-shd/com.samsung.android.sdk.health.data.request/-data-type/-body-composition-type/-companion/index.html) · [活动汇总](https://developer.samsung.com/health/data/api-reference/-shd/com.samsung.android.sdk.health.data.request/-data-type/-activity-summary-type/index.html)
