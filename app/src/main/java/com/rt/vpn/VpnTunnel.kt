package com.rt.vpn

import android.app.*
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.ParcelFileDescriptor
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class VpnTunnel : VpnService() {
    companion object {
        @Volatile var state = "off"
        @Volatile var error = ""
        @Volatile var delay = 0L
        private var core: CoreController? = null
        private var tun: ParcelFileDescriptor? = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            thread { shutdown("") }
        } else if (state == "off") {
            state = "wait"
            error = ""
            notifyUser()
            thread { connect() }
        }
        return START_NOT_STICKY
    }

    private fun notifyUser() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "vpn")
            .setSmallIcon(R.drawable.icon).setContentTitle("RT-Vpn работает")
            .setContentIntent(open).build())
    }

    @Synchronized
    private fun connect() {
        try {
            val key = getSharedPreferences("rt", MODE_PRIVATE).getString("key", "")!!
            val config = buildConfig(Uri.parse(key))
            tun = Builder().setSession("RT-Vpn").setMtu(1500)
                .addAddress("10.10.0.2", 30).addRoute("0.0.0.0", 0)
                .addAddress("fd00::2", 126).addRoute("::", 0)
                .addDnsServer("1.1.1.1")
                .addDisallowedApplication(packageName)
                .establish() ?: throw IllegalStateException("Нет разрешения на VPN")
            go.Seq.setContext(applicationContext)
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
            val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(code: Long, message: String?): Long = 0
            })
            core = controller
            controller.startLoop(config, tun!!.fd)
            delay = try {
                controller.measureDelay("https://gstatic.com")
            } catch (_: Exception) {
                0L
            }
            state = "on"
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            shutdown("Ошибка: $msg")
        }
    }

    private fun buildConfig(u: Uri): String {
        fun q(name: String, other: String = "") = u.getQueryParameter(name) ?: other
        val user = JSONObject()
            .put("id", u.userInfo)
            .put("encryption", "none")
        val flow = q("flow")
        if (flow.isNotEmpty()) user.put("flow", flow)

        val server = JSONObject()
            .put("address", u.host)
            .put("port", u.port)
            .put("users", JSONArray().put(user))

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

        if (q("type") == "ws") {
            stream.put("wsSettings", JSONObject().put("path", q("path", "/")))
        } else if (q("type") == "grpc") {
            stream.put("grpcSettings", JSONObject().put("serviceName", q("serviceName")))
        }

        val proxy = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(server)))
            .put("streamSettings", stream)

        val inbound = JSONObject()
            .put("tag", "tun-in")
            .put("protocol", "tun")
            .put("port", 0)
            .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500))

        val block = JSONObject().put("protocol", "blackhole").put("tag", "block")
        val rule = JSONObject().put("type", "field").put("outboundTag", "block")
            .put("ip", JSONArray().put("::/0"))

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(proxy).put(block))
            .put("routing", JSONObject().put("rules", JSONArray().put(rule)))
            .toString()
    }

    @Synchronized
    private fun shutdown(message: String) {
        try { core?.stopLoop() } catch (_: Exception) {}
        try { tun?.close() } catch (_: Exception) {}
        core = null
        tun = null
        error = message
        state = "off"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        thread { shutdown("VPN отключён системой") }
    }
}
