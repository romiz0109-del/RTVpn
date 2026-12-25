package com.rt.vpn

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import java.net.URLDecoder
import java.util.Locale

private val BG = Color.parseColor("#080B11")
private val PANEL = Color.parseColor("#101520")
private val PANEL_ALT = Color.parseColor("#0C1018")
private val BORDER = Color.parseColor("#1E293B")
private val TEXT = Color.parseColor("#F1F5F9")
private val MUTED = Color.parseColor("#8492A6")
private val EMERALD = Color.parseColor("#10B981")
private val AMBER = Color.parseColor("#F59E0B")
private val RED = Color.parseColor("#EF4444")

class TacticalSwitch(context: Context) : View(context) {
    var isOn = false
        set(value) {
            field = value
            if (!isDragging) knobProgress = if (value) 1f else 0f
            invalidate()
        }
    var isWaiting = false
        set(value) {
            field = value
            invalidate()
        }
    var onToggle: (() -> Unit)? = null

    private var knobProgress = 0f
    private var isDragging = false
    private var downX = 0f
    private var startProgress = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = height * 0.1f
        val knobR = (height - pad * 2f) / 2f
        val travel = width - pad * 2f - knobR * 2f

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (isWaiting) return true
                isDragging = true
                downX = event.x
                startProgress = knobProgress
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isDragging) return false
                val dx = event.x - downX
                knobProgress = (startProgress + dx / travel).coerceIn(0f, 1f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDragging) return false
                isDragging = false
                val moved = kotlin.math.abs(event.x - downX)
                val shouldSwitch = if (moved < 18f) true
                else if (!isOn && knobProgress > 0.45f) true
                else if (isOn && knobProgress < 0.55f) true
                else false

                if (shouldSwitch) {
                    onToggle?.invoke()
                } else {
                    knobProgress = if (isOn) 1f else 0f
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        val pad = h * 0.1f
        val knobR = r - pad
        val travel = w - pad * 2f - knobR * 2f

        paint.style = Paint.Style.FILL
        paint.color = when {
            isWaiting -> Color.parseColor("#241B08")
            isOn -> Color.parseColor("#0D2B22")
            else -> PANEL_ALT
        }
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = when {
            isWaiting -> AMBER
            isOn -> EMERALD
            else -> BORDER
        }
        canvas.drawRoundRect(1.5f, 1.5f, w - 1.5f, h - 1.5f, r, r, paint)

        paint.style = Paint.Style.FILL
        paint.textSize = h * 0.22f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        if (isOn) {
            paint.color = EMERALD
            canvas.drawText("ON", w * 0.30f, h * 0.58f, paint)
        } else {
            paint.color = MUTED
            canvas.drawText("OFF", w * 0.70f, h * 0.58f, paint)
        }

        val cx = pad + knobR + knobProgress * travel
        val cy = r
        paint.color = when {
            isWaiting -> AMBER
            isOn -> EMERALD
            else -> Color.parseColor("#1E2636")
        }
        canvas.drawCircle(cx, cy, knobR, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = knobR * 0.13f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = if (isOn || isWaiting) Color.parseColor("#05130E") else MUTED
        val ir = knobR * 0.36f
        canvas.drawArc(cx - ir, cy - ir, cx + ir, cy + ir, -55f, 290f, false, paint)
        canvas.drawLine(cx, cy - ir * 1.2f, cx, cy - ir * 0.1f, paint)
    }
}
class MainActivity : Activity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(bgColor: Int, radius: Int = 16, strokeColor: Int = BORDER) = GradientDrawable().apply {
        setColor(bgColor)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), strokeColor)
    }

    private fun txt(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun startVpn() {
        startForegroundService(Intent(this, VpnTunnel::class.java))
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == 1 && result == RESULT_OK) startVpn()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("rt", MODE_PRIVATE)
        var splitMode = prefs.getString("mode", "global") ?: "global"

        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            fitsSystemWindows = true
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = txt("S", 16f, Color.parseColor("#05130E"), true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(EMERALD)
                cornerRadius = dp(10).toFloat()
            }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(txt("SEREN.NET", 18f, TEXT, true))
            addView(txt("Enterprise Core v1.0", 11f, MUTED))
        }
        val nodeChip = txt("Узел готов", 11f, EMERALD, true).apply {
            background = box(PANEL, 99, BORDER)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        header.addView(badge, LinearLayout.LayoutParams(dp(36), dp(36)))
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(nodeChip)
        root.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = box(PANEL, 22)
            setPadding(dp(22), dp(26), dp(22), dp(24))
        }
        val toggle = TacticalSwitch(this)
        val stTitle = txt("Туннель отключён", 22f, TEXT, true).apply { gravity = Gravity.CENTER }
        val stSub = txt("Нажмите или сдвиньте переключатель", 13f, MUTED).apply { gravity = Gravity.CENTER }

        hero.addView(toggle, LinearLayout.LayoutParams(dp(210), dp(78)))
        hero.addView(stTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        hero.addView(stSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        fun metricCard(label: String): Pair<LinearLayout, TextView> {
            val v = txt("—", 15f, TEXT, true).apply { setPadding(0, dp(3), 0, 0) }
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = box(PANEL, 16)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(txt(label, 11f, MUTED))
                addView(v)
            }
            return c to v
        }

        val (cPing, vPing) = metricCard("ЗАДЕРЖКА (RTT)")
        val (cTime, vTime) = metricCard("ВРЕМЯ СЕССИИ")
        val (cTraf, vTraf) = metricCard("ТРАФИК (DL / UL)")
        val (cProto, vProto) = metricCard("ПРОТОКОЛ")
        vProto.text = "XTLS-Reality"

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cPing, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            addView(cTime, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cTraf, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            addView(cProto, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        }
        root.addView(row1, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        root.addView(row2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val modeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(PANEL, 18)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(txt("ПОЛИТИКА МАРШРУТИЗАЦИИ", 11f, MUTED, true))
        }
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnGlobal = txt("Весь трафик\n100% через VPN", 12f, TEXT, true).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val btnSmart = txt("Умный обход\nРФ и LAN напрямую", 12f, MUTED, true).apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        fun refreshModes() {
            val g = splitMode == "global"
            btnGlobal.background = box(if (g) Color.parseColor("#0D2B22") else PANEL_ALT, 12, if (g) EMERALD else BORDER)
            btnGlobal.setTextColor(if (g) TEXT else MUTED)
            btnSmart.background = box(if (!g) Color.parseColor("#0D2B22") else PANEL_ALT, 12, if (!g) EMERALD else BORDER)
            btnSmart.setTextColor(if (!g) TEXT else MUTED)
        }
        refreshModes()
        btnGlobal.setOnClickListener {
            splitMode = "global"
            prefs.edit().putString("mode", splitMode).apply()
            refreshModes()
        }
        btnSmart.setOnClickListener {
            splitMode = "smart"
            prefs.edit().putString("mode", splitMode).apply()
            refreshModes()
        }
        modeRow.addView(btnGlobal, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        modeRow.addView(btnSmart, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        modeCard.addView(modeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        root.addView(modeCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        val keyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(PANEL, 18)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(txt("КЛЮЧ ДОСТУПА (VLESS REALITY)", 11f, MUTED, true))
        }
        val keyInput = EditText(this).apply {
            hint = "vless://..."
            setHintTextColor(MUTED)
            setTextColor(TEXT)
            textSize = 13f
            background = box(PANEL_ALT, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        var keyVisible = false
        val btnEye = txt("Показать", 12f, TEXT, true).apply {
            gravity = Gravity.CENTER
            background = box(PANEL_ALT, 10)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener {
                keyVisible = !keyVisible
                keyInput.inputType = if (keyVisible) InputType.TYPE_CLASS_TEXT
                else (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
                text = if (keyVisible) "Скрыть" else "Показать"
            }
        }
        val btnPaste = txt("Вставить из буфера", 12f, Color.parseColor("#05130E"), true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(EMERALD)
                cornerRadius = dp(10).toFloat()
            }
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setOnClickListener {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                if (!clip.isNullOrEmpty()) keyInput.setText(clip)
            }
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnEye, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            addView(btnPaste, LinearLayout.LayoutParams(0, -2, 1.4f).apply { leftMargin = dp(6) })
        }
        keyCard.addView(keyInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        keyCard.addView(btnRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        root.addView(keyCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        toggle.onToggle = {
            if (VpnTunnel.state != "off") {
                startService(Intent(this, VpnTunnel::class.java).setAction("stop"))
            } else {
                val value = keyInput.text.toString().trim()
                val uri = Uri.parse(value)
                if (uri.scheme != "vless" || uri.host == null || uri.port <= 0 ||
                    uri.getQueryParameter("security") != "reality") {
                    VpnTunnel.error = "Нужна ссылка vless:// с параметром security=reality"
                } else {
                    prefs.edit().putString("key", value).putString("mode", splitMode).apply()
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)
                    }
                    val ask = VpnService.prepare(this)
                    if (ask != null) startActivityForResult(ask, 1) else startVpn()
                }
            }
        }

        val handler = Handler(Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                val s = VpnTunnel.state
                toggle.isOn = s == "on"
                toggle.isWaiting = s == "wait"
                VpnTunnel.updateTraffic()

                val rawKey = keyInput.text.toString().trim()
                if (VpnTunnel.nodeName.isNotEmpty()) {
                    nodeChip.text = VpnTunnel.nodeName
                } else if (rawKey.contains("#")) {
                    nodeChip.text = try {
                        URLDecoder.decode(rawKey.substringAfter("#"), "UTF-8")
                    } catch (_: Exception) {
                        "VLESS Node"
                    }
                } else {
                    nodeChip.text = "Узел готов"
                }

                when (s) {
                    "on" -> {
                        stTitle.text = "Защищённый туннель активен"
                        stSub.text = if (splitMode == "smart") "Маршрут: Умный обход (РФ напрямую)" else "Маршрут: Глобальный туннель"
                        stSub.setTextColor(EMERALD)
                        vPing.text = if (VpnTunnel.delay > 0) "${VpnTunnel.delay} мс" else "Активен"
                        val sec = ((System.currentTimeMillis() - VpnTunnel.since) / 1000L).coerceAtLeast(0L)
                        vTime.text = String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60)
                        val dl = VpnTunnel.rxBytes / (1024.0 * 1024.0)
                        val ul = VpnTunnel.txBytes / (1024.0 * 1024.0)
                        vTraf.text = String.format(Locale.US, "%.1f / %.1f МБ", dl, ul)
                    }
                    "wait" -> {
                        stTitle.text = "Инициализация туннеля..."
                        stSub.text = "Рукопожатие XTLS-Reality"
                        stSub.setTextColor(AMBER)
                    }
                    else -> {
                        stTitle.text = "Туннель отключён"
                        if (VpnTunnel.error.isNotEmpty()) {
                            stSub.text = VpnTunnel.error
                            stSub.setTextColor(RED)
                        } else {
                            stSub.text = "Нажмите или сдвиньте переключатель"
                            stSub.setTextColor(MUTED)
                        }
                        vPing.text = "—"
                        vTime.text = "00:00:00"
                        vTraf.text = "0.0 / 0.0 МБ"
                    }
                }
                if (!isDestroyed) handler.postDelayed(this, 500)
            }
        })

        scroll.addView(root)
        setContentView(scroll)
    }
}
