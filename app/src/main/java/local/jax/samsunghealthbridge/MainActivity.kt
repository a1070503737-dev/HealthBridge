package local.jax.samsunghealthbridge

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.Ordering
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Personal, read-only compatibility probe.
 * It never writes to Samsung Health or Health Connect in this first stage.
 * Each type is isolated so a regional/permission failure is visible per type.
 */
class MainActivity : Activity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            text = "先确认三星健康 Data SDK Developer mode 已开。点按钮后只申请四类只读权限。"
            textSize = 16f
            setPadding(32, 32, 32, 32)
            setTextIsSelectable(true)
        }
        val button = Button(this).apply {
            text = "测试读取步数 / 心率 / 睡眠 / 体重"
            setOnClickListener { runProbe() }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(button)
            addView(ScrollView(this@MainActivity).apply { addView(output) })
        }
        setContentView(root)
    }

    private fun runProbe() {
        output.text = "正在连接三星健康…"
        CoroutineScope(Dispatchers.Main).launch {
            val lines = mutableListOf<String>()
            try {
                val store = HealthDataService.getStore(applicationContext)
                val wanted = setOf(
                    Permission.of(DataTypes.STEPS, AccessType.READ),
                    Permission.of(DataTypes.HEART_RATE, AccessType.READ),
                    Permission.of(DataTypes.SLEEP, AccessType.READ),
                    Permission.of(DataTypes.BODY_COMPOSITION, AccessType.READ)
                )
                var granted = store.getGrantedPermissions(wanted)
                if (!granted.containsAll(wanted)) {
                    granted = store.requestPermissions(wanted - granted, this@MainActivity)
                }
                lines += "权限返回：$granted"
                lines += probe("步数") { readSteps(store) }
                lines += probe("心率") { readHeartRate(store) }
                lines += probe("睡眠") { readSleep(store) }
                lines += probe("体重") { readWeight(store) }
            } catch (t: Throwable) {
                lines += "连接/权限失败：${t.javaClass.name}: ${t.message}"
            }
            output.text = lines.joinToString("\n\n")
        }
    }

    private suspend fun probe(name: String, block: suspend () -> String): String =
        try { "$name：${block()}" }
        catch (t: Throwable) { "$name失败：${t.javaClass.name}: ${t.message}" }

    private suspend fun readSteps(store: HealthDataStore): String {
        val filter = LocalTimeFilter.of(LocalDate.now().atStartOfDay(), LocalDateTime.now())
        val request = DataType.StepsType.TOTAL.requestBuilder.setLocalTimeFilter(filter).build()
        val values = withContext(Dispatchers.IO) { store.aggregateData(request).dataList }
        return if (values.isEmpty()) "请求成功，但今天无聚合记录"
        else values.joinToString { "${it.startTime}..${it.endTime} = ${it.value}" }
    }

    private suspend fun readHeartRate(store: HealthDataStore): String {
        val end = LocalDateTime.now()
        val filter = LocalTimeFilter.of(end.minusDays(7), end)
        val request = DataTypes.HEART_RATE.readDataRequestBuilder
            .setLocalTimeFilter(filter).setOrdering(Ordering.DESC).setLimit(5).build()
        val values = withContext(Dispatchers.IO) { store.readData(request).dataList }
        return if (values.isEmpty()) "请求成功，但近7天无记录"
        else values.joinToString("\n") {
            "${it.startTime}..${it.endTime} HR=${it.getValue(DataType.HeartRateType.HEART_RATE)}"
        }
    }

    private suspend fun readSleep(store: HealthDataStore): String {
        val request = DataTypes.SLEEP.readDataRequestBuilder
            .setOrdering(Ordering.DESC).setLimit(3).build()
        val values = withContext(Dispatchers.IO) { store.readData(request).dataList }
        return if (values.isEmpty()) "请求成功，但无睡眠记录"
        else values.joinToString("\n") {
            "${it.startTime}..${it.endTime} sessions=${it.getValue(DataType.SleepType.SESSIONS)}"
        }
    }

    private suspend fun readWeight(store: HealthDataStore): String {
        val request = DataTypes.BODY_COMPOSITION.readDataRequestBuilder
            .setOrdering(Ordering.DESC).setLimit(3).build()
        val values = withContext(Dispatchers.IO) { store.readData(request).dataList }
        return if (values.isEmpty()) "请求成功，但无身体成分记录"
        else values.joinToString("\n") {
            "${it.startTime} weight=${it.getValue(DataType.BodyCompositionType.WEIGHT)} " +
                "bodyFat=${it.getValue(DataType.BodyCompositionType.BODY_FAT)}"
        }
    }
}
