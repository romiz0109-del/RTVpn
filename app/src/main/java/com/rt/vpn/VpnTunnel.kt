package com.rt.vpn

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.*
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.system.OsConstants
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import kotlin.concurrent.thread

class VpnTunnel : VpnService() {
    companion object {
        @Volatile var state = "off"
        @Volatile var error = ""
        @Volatile var delay = 0L
        @Volatile var since = 0L
        @Volatile var nodeName = ""
        @Volatile var rxBytes = 0L
        @Volatile var txBytes = 0L
        private var startRx = 0L
        private var startTx = 0L
        private var core: CoreController? = null
        private var tun: ParcelFileDescriptor? = null

        fun updateTraffic() {
            if (state == "on") {
                val curRx = TrafficStats.getTotalRxBytes()
                val curTx = TrafficStats.getTotalTxBytes()
                if (curRx >= startRx) rxBytes = curRx - startRx
                if (curTx >= startTx) txBytes = curTx - startTx
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            thread { shutdown("") }
        } else if (state == "off") {
            state = "wait"
            error = ""
            notifyUser()
            acquireLock()
            thread { connect() }
        }
        return START_STICKY
    }

    private fun acquireLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SEREN::VpnLock").apply {
                acquire(60 * 60 * 1000L)
            }
        } catch (_: Exception) {}
    }

    private fun bindToPhysicalNetwork() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork
                if (active != null) {
                    setUnderlyingNetworks(arrayOf(active))
                }
            }
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                        try { setUnderlyingNetworks(arrayOf(network)) } catch (_: Exception) {}
                    }
                }
            }
            netCallback = cb
            cm.registerNetworkCallback(req, cb)
        } catch (_: Exception) {}
    }

    private fun notifyUser() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("vpn", "SEREN.NET VPN", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, VpnTunnel::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(this, "vpn")
            .setSmallIcon(R.drawable.icon)
            .setContentTitle("SEREN.NET • Защита активна")
            .setContentText("Протокол XTLS-Reality (LTE / Wi-Fi)")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Отключить", stopIntent).build())
            .build()
        startForeground(1, notif)
    }
    @Synchronized
    private fun connect() {
        try {
            val prefs = getSharedPreferences("rt", MODE_PRIVATE)
            val key = prefs.getString("key", "")!!.trim()
            val smartMode = prefs.getString("mode", "global") == "smart"
            val uri = Uri.parse(key)
            nodeName = try {
                uri.fragment?.let { URLDecoder.decode(it, "UTF-8") }?.takeIf { it.isNotBlank() } ?: (uri.host ?: "VLESS Node")
            } catch (_: Exception) {
                uri.host ?: "VLESS Node"
            }

            val config = buildConfig(uri, smartMode)
            val builder = Builder()
                .setSession("SEREN.NET")
                .setMtu(1200)
                .addAddress("10.10.0.2", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .allowFamily(OsConstants.AF_INET)
                .addDisallowedApplication(packageName)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            tun = builder.establish() ?: throw IllegalStateException("Нет системного разрешения на VPN")
            bindToPhysicalNetwork()

            go.Seq.setContext(applicationContext)
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
            val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(code: Long, message: String?): Long = 0
            })
            core = controller
            controller.startLoop(config, tun!!.fd)
            startRx = TrafficStats.getTotalRxBytes()
            startTx = TrafficStats.getTotalTxBytes()
            rxBytes = 0L
            txBytes = 0L
            since = System.currentTimeMillis()
            state = "on"

            delay = try {
                controller.measureDelay("https://gstatic.com")
            } catch (_: Exception) {
                0L
            }
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            shutdown("Ошибка: $msg")
        }
    }

    private fun buildConfig(u: Uri, smartMode: Boolean): String {
        fun q(name: String, other: String = "") = u.getQueryParameter(name) ?: other
        val vlessSettings = JSONObject()
            .put("address", u.host)
            .put("port", u.port)
            .put("id", u.userInfo)
            .put("encryption", "none")
        val flow = q("flow")
        if (flow.isNotEmpty()) vlessSettings.put("flow", flow)

        val reality = JSONObject()
            .put("serverName", q("sni", u.host!!))
            .put("fingerprint", q("fp", "chrome"))
            .put("publicKey", q("pbk"))
            .put("shortId", q("sid"))
            .put("spiderX", q("spx", "/"))

        val stream = JSONObject()
            .put("network", q("type", "tcp"))
            .put("security", "reality")
            .put("realitySettings", reality)
            .put("sockopt", JSONObject().put("tcpFastOpen", false).put("tcpKeepAliveInterval", 10))

        if (q("type") == "ws") {
            stream.put("wsSettings", JSONObject().put("path", q("path", "/")))
        } else if (q("type") == "grpc") {
            stream.put("grpcSettings", JSONObject().put("serviceName", q("serviceName")))
        }

        val proxy = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", vlessSettings)
            .put("streamSettings", stream)

        val dnsOut = JSONObject().put("protocol", "dns").put("tag", "dns-out")
        val direct = JSONObject().put("protocol", "freedom").put("tag", "direct")
        val block = JSONObject().put("protocol", "blackhole").put("tag", "block")

        val inbound = JSONObject()
            .put("tag", "tun-in")
            .put("protocol", "tun")
            .put("port", 0)
            .put("settings", JSONObject().put("name", "xray0").put("MTU", 1200))
            .put("sniffing", JSONObject().put("enabled", true).put("destOverride", JSONArray().put("http").put("tls").put("quic")))

        val dnsConfig = JSONObject()
            .put("servers", JSONArray().put("https://1.1.1").put("8.8.8.8"))

        val rules = JSONArray()
        rules.put(JSONObject().put("type", "field").put("inboundTag", JSONArray().put("tun-in")).put("port", 53).put("outboundTag", "dns-out"))
        rules.put(JSONObject().put("type", "field").put("outboundTag", "block").put("ip", JSONArray().put("::/0")))
        rules.put(JSONObject().put("type", "field").put("outboundTag", "direct").put("ip", JSONArray().put("10.0.0.0/8").put("172.16.0.0/12").put("192.168.0.0/16")))

        if (smartMode) {
            rules.put(
                JSONObject().put("type", "field").put("outboundTag", "direct")
                    .put("domain", JSONArray().put("regexp:.*\\.ru$").put("regexp:.*\\.xn--p1ai$"))
            )
        }

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("dns", dnsConfig)
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(proxy).put(dnsOut).put(direct).put(block))
            .put("routing", JSONObject().put("domainStrategy", "IPIfNonMatch").put("rules", rules))
            .toString()
    }

    @Synchronized
    private fun shutdown(message: String) {
        try {
            netCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (_: Exception) {}
        netCallback = null
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        try { core?.stopLoop() } catch (_: Exception) {}
        try { tun?.close() } catch (_: Exception) {}
        core = null
        tun = null
        since = 0L
        error = message
        state = "off"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        thread { shutdown("Туннель остановлен системой") }
    }
}
