package com.personal.healthbridge

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.SystemClock
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal class PairOffer(val peer: String, val key: ByteArray, val until: Long)

class WatchReceiver : Service() {
    companion object {
        private const val CHANNEL = "local-watch"
        private const val STOP = "stop-watch"
        internal val listening = MutableStateFlow(false)
        internal val message = MutableStateFlow("")
        internal val offer = MutableStateFlow<PairOffer?>(null)

        fun stop(ctx: Context) {
            listening.value = false
            offer.value = null
            message.value = ""
            ctx.stopService(Intent(ctx, WatchReceiver::class.java))
        }
        internal fun approve(ctx: Context, item: PairOffer) {
            if (listening.value && item.until > SystemClock.elapsedRealtime() &&
                offer.compareAndSet(item, null)) {
                LinkPrefs(ctx).bind(item.peer, item.key)
                message.value = "已绑定 · 请在手表上确认并测一次"
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var client: BluetoothSocket? = null
    private var loop: Job? = null
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || Metric.HEART !in Options(this).selected()) {
            stop(this)
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "手表直连", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, WatchReceiver::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_heart).setOngoing(true).setContentIntent(open)
            .setContentTitle("HealthLink · 手表直连")
            .setContentText("正在等待蓝牙心率数据")
            .addAction(Notification.Action.Builder(null, "停止接收", stop).build()).build()
        try {
            startForeground(81, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            message.value = "无法启动接收 · ${e.javaClass.simpleName}"
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop == null) loop = scope.launch { listen() }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private suspend fun listen() {
        val prefs = LinkPrefs(this)
        val connect = Connect(this, BridgeDatabase.get(this).ledger())
        try {
            val adapter = getSystemService(BluetoothManager::class.java).adapter
            ensure(adapter != null && adapter.isEnabled, "BT_OFF", "请先打开蓝牙")
            adapter!!.listenUsingRfcommWithServiceRecord("HealthLink", PulseWire.service).use { socket ->
                server = socket
                currentCoroutineContext().ensureActive()
                listening.value = true
                message.value = "接收已开启"
                while (currentCoroutineContext().isActive && listening.value) {
                    socket.accept().use session@{ remote ->
                        client = remote
                        val device = remote.remoteDevice
                        val address = device.address
                        if (device.bondState != BluetoothDevice.BOND_BONDED ||
                            (prefs.address != null && address != prefs.address)) return@session
                        val timeout = scope.launch {
                            delay(40_000)
                            runCatching { remote.close() }
                        }
                        try {
                            val key = prefs.key
                            PulseWire.receive(DataInputStream(remote.inputStream),
                                DataOutputStream(remote.outputStream.buffered()), key, { secret ->
                                    val item = PairOffer(address, secret, SystemClock.elapsedRealtime() + 120_000)
                                    check(offer.compareAndSet(null, item))
                                    scope.launch {
                                        delay(120_000)
                                        offer.compareAndSet(item, null)
                                    }
                                }) { batch ->
                                val accepted = connect.acceptWatch(batch) {
                                    listening.value && address == prefs.address && key.contentEquals(prefs.key)
                                }
                                message.value = if (accepted == 0) "已忽略过期或清理前的样本"
                                    else "已核验 $accepted 个采样点 · 同秒去重"
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            if (listening.value) message.value = if (e is Problem) "${e.code} · ${e.help}"
                                else "直连未确认 · ${e.javaClass.simpleName}，请检查绑定或重试"
                        } finally {
                            timeout.cancel()
                            client = null
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (currentCoroutineContext().isActive) {
                message.value = if (e is Problem) e.help else "接收已中断 · ${e.javaClass.simpleName}，检查蓝牙后重新开启"
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        listening.value = false
        offer.value = null
        runCatching { server?.close() }
        runCatching { client?.close() }
        super.onDestroy()
    }
}
