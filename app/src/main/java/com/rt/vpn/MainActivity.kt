package com.rt.vpn

import android.app.Activity
import android.app.AlertDialog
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

private val BG = Color.parseColor("#070A0F")
private val PANEL = Color.parseColor("#0F141F")
private val PANEL_ALT = Color.parseColor("#0B0F17")
private val BORDER = Color.parseColor("#1E293B")
private val TEXT = Color.parseColor("#F8FAFC")
private val MUTED = Color.parseColor("#64748B")
private val EMERALD = Color.parseColor("#10B981")
private val CYAN = Color.parseColor("#38BDF8")
private val AMBER = Color.parseColor("#F59E0B")
private val RED = Color.parseColor("#EF4444")

class TacticalSwitch(context: Context) : View(context) {
    var isOn = false
        set(value) {
            field = value
            invalidate()
        }
    var isWaiting = false
        set(value) {
            field = value
            invalidate()
        }
    var onToggle: (() -> Unit)? = null

    private var knobProgress = 0f
    private var pulsePhase = 0f
    private var isDragging = false
    private var downX = 0f
    private var startProgress = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = height * 0.11f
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

                if (shouldSwitch) onToggle?.invoke()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val target = if (isWaiting) 0.5f else if (isOn) 1f else 0f
        if (!isDragging && kotlin.math.abs(knobProgress - target) > 0.005f) {
            knobProgress += (target - knobProgress) * 0.22f
            postInvalidateOnAnimation()
        } else if (!isDragging) {
            knobProgress = target
        }

        if (isOn || isWaiting) {
            pulsePhase = (pulsePhase + 0.025f) % 1f
            postInvalidateOnAnimation()
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        val pad = h * 0.11f
        val knobR = r - pad
        val travel = w - pad * 2f - knobR * 2f

        if (isOn || isWaiting) {
            val grow = pulsePhase * 18f
            val alpha = ((1f - pulsePhase) * 90).toInt().coerceIn(0, 255)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = if (isWaiting) Color.argb(alpha, 245, 158, 11) else Color.argb(alpha, 16, 185, 129)
            canvas.drawRoundRect(pad - grow * 0.5f, pad - grow * 0.5f, w - pad + grow * 0.5f, h - pad + grow * 0.5f, r + grow * 0.5f, r + grow * 0.5f, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = when {
            isWaiting -> Color.parseColor("#1F1808")
            isOn -> Color.parseColor("#0B261E")
            else -> PANEL_ALT
        }
        canvas.drawRoundRect(pad, pad, w - pad, h - pad, r - pad, r - pad, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = when {
            isWaiting -> AMBER
            isOn -> EMERALD
            else -> BORDER
        }
        canvas.drawRoundRect(pad, pad, w - pad, h - pad, r - pad, r - pad, paint)

        paint.style = Paint.Style.FILL
        paint.textSize = (h - pad * 2f) * 0.24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        if (isOn) {
            paint.color = EMERALD
            canvas.drawText("ACTIVE", w * 0.33f, h * 0.57f, paint)
        } else if (!isWaiting) {
            paint.color = MUTED
            canvas.drawText("OFFLINE", w * 0.67f, h * 0.57f, paint)
        }

        val cx = pad * 1.4f + knobR * 0.85f + knobProgress * (travel - pad * 0.8f)
        val cy = r
        val kr = knobR * 0.85f
        paint.color = when {
            isWaiting -> AMBER
            isOn -> EMERALD
            else -> Color.parseColor("#1E293B")
        }
        canvas.drawCircle(cx, cy, kr, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = kr * 0.14f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = if (isOn || isWaiting) Color.parseColor("#05130E") else TEXT
        val ir = kr * 0.36f
        canvas.drawArc(cx - ir, cy - ir, cx + ir, cy + ir, -55f, 290f, false, paint)
        canvas.drawLine(cx, cy - ir * 1.2f, cx, cy - ir * 0.1f, paint)
    }
}

class LiveGraphView(context: Context) : View(context) {
    private val dlPoints = FloatArray(36)
    private val ulPoints = FloatArray(36)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint().apply { color = Color.parseColor("#161F30"); strokeWidth = 2f }
    private val path = Path()

    fun pushSample(dl: Float, ul: Float) {
        for (i in 0 until dlPoints.size - 1) {
            dlPoints[i] = dlPoints[i + 1]
            ulPoints[i] = ulPoints[i + 1]
        }
        dlPoints[dlPoints.size - 1] = dl
        ulPoints[ulPoints.size - 1] = ul
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..3) {
            val y = h * i / 4f
            canvas.drawLine(0f, y, w, y, gridPaint)
        }
        val maxVal = maxOf(15f, dlPoints.maxOrNull() ?: 15f) * 1.25f
        drawSeries(canvas, dlPoints, maxVal, EMERALD, Color.argb(45, 16, 185, 129))
        drawSeries(canvas, ulPoints, maxVal, CYAN, Color.argb(25, 56, 189, 248))
    }

    private fun drawSeries(canvas: Canvas, data: FloatArray, maxVal: Float, strokeCol: Int, fillCol: Int) {
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        for (i in data.indices) {
            val x = w * i / (data.size - 1)
            val y = h - (data[i] / maxVal) * (h - 18f) - 8f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        linePaint.color = strokeCol
        canvas.drawPath(path, linePaint)

        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        fillPaint.color = fillCol
        canvas.drawPath(path, fillPaint)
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(20), dp(22), dp(20), dp(20))
            fitsSystemWindows = true
        }

        // 1. Шапка + кнопка ключа
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = txt("S", 16f, Color.parseColor("#05130E"), true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(EMERALD); cornerRadius = dp(10).toFloat() }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(txt("SEREN.NET", 18f, TEXT, true))
            addView(txt("XTLS-Reality • Mobile", 11f, MUTED))
        }
        val btnKeyDialog = txt("🔑 Ключ", 12f, TEXT, true).apply {
            background = box(PANEL, 12, BORDER)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        header.addView(badge, LinearLayout.LayoutParams(dp(36), dp(36)))
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(btnKeyDialog)
        root.addView(header)

        // 2. Главный блок с тумблером и импульсами
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = box(PANEL, 24)
            setPadding(dp(20), dp(24), dp(20), dp(22))
        }
        val nodeChip = txt("Узел готов", 11f, EMERALD, true).apply {
            background = box(PANEL_ALT, 99, BORDER)
            setPadding(dp(14), dp(5), dp(14), dp(5))
        }
        val toggle = TacticalSwitch(this)
        val stTitle = txt("Туннель отключён", 21f, TEXT, true).apply { gravity = Gravity.CENTER }
        val stSub = txt("Сдвиньте или нажмите переключатель", 12f, MUTED).apply { gravity = Gravity.CENTER }

        hero.addView(nodeChip)
        hero.addView(toggle, LinearLayout.LayoutParams(dp(226), dp(88)).apply { topMargin = dp(16) })
        hero.addView(stTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        hero.addView(stSub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        // 3. Живой график скорости
        val graphCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(PANEL, 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val graphTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val speedLbl = txt("↓ 0.0 КБ/с  •  ↑ 0.0 КБ/с", 11f, EMERALD, true)
        graphTop.addView(txt("ПРОПУСКНАЯ СПОСОБНОСТЬ", 10f, MUTED, true), LinearLayout.LayoutParams(0, -2, 1f))
        graphTop.addView(speedLbl)
        val graphView = LiveGraphView(this)
        graphCard.addView(graphTop)
        graphCard.addView(graphView, LinearLayout.LayoutParams(-1, dp(72)).apply { topMargin = dp(8) })
        root.addView(graphCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // 4. Компактная телеметрия (3 колонки в ряд)
        fun miniStat(label: String): Pair<LinearLayout, TextView> {
            val v = txt("—", 14f, TEXT, true).apply { setPadding(0, dp(2), 0, 0) }
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = box(PANEL, 16)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                addView(txt(label, 10f, MUTED))
                addView(v)
            }
            return c to v
        }
        val (cPing, vPing) = miniStat("ПИНГ")
        val (cTime, vTime) = miniStat("ВРЕМЯ")
        val (cTraf, vTraf) = miniStat("ТРАФИК")
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cPing, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
            addView(cTime, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
            addView(cTraf, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
        }
        root.addView(statsRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // 5. Политика маршрутизации (Split Tunneling)
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnGlobal = txt("Весь трафик\n100% через VPN", 12f, TEXT, true).apply { setPadding(dp(14), dp(11), dp(14), dp(11)) }
        val btnSmart = txt("Умный обход\nРФ и LAN напрямую", 12f, MUTED, true).apply { setPadding(dp(14), dp(11), dp(14), dp(11)) }
        fun refreshModes() {
            val g = splitMode == "global"
            btnGlobal.background = box(if (g) Color.parseColor("#0B261E") else PANEL, 14, if (g) EMERALD else BORDER)
            btnGlobal.setTextColor(if (g) TEXT else MUTED)
            btnSmart.background = box(if (!g) Color.parseColor("#0B261E") else PANEL, 14, if (!g) EMERALD else BORDER)
            btnSmart.setTextColor(if (!g) TEXT else MUTED)
        }
        refreshModes()
        btnGlobal.setOnClickListener { splitMode = "global"; prefs.edit().putString("mode", splitMode).apply(); refreshModes() }
        btnSmart.setOnClickListener { splitMode = "smart"; prefs.edit().putString("mode", splitMode).apply(); refreshModes() }
        modeRow.addView(btnGlobal, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(5) })
        modeRow.addView(btnSmart, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(5) })
        root.addView(modeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // Диалог управления ключом
        btnKeyDialog.setOnClickListener {
            val boxLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(16), dp(20), dp(8))
            }
            val inp = EditText(this).apply {
                hint = "vless://..."
                setText(prefs.getString("key", ""))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            var shown = false
            val eye = Button(this).apply {
                text = "Показать / Скрыть"
                setOnClickListener {
                    shown = !shown
                    inp.inputType = if (shown) InputType.TYPE_CLASS_TEXT else (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
                }
            }
            val paste = Button(this).apply {
                text = "Вставить из буфера"
                setOnClickListener {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                    if (!clip.isNullOrEmpty()) inp.setText(clip)
                }
            }
            boxLayout.addView(inp)
            boxLayout.addView(eye)
            boxLayout.addView(paste)
            AlertDialog.Builder(this)
                .setTitle("Ключ доступа VLESS Reality")
                .setView(boxLayout)
                .setPositiveButton("Сохранить") { _, _ ->
                    prefs.edit().putString("key", inp.text.toString().trim()).apply()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        toggle.onToggle = {
            if (VpnTunnel.state != "off") {
                startService(Intent(this, VpnTunnel::class.java).setAction("stop"))
            } else {
                val value = (prefs.getString("key", "") ?: "").trim()
                val uri = Uri.parse(value)
                if (uri.scheme != "vless" || uri.host == null || uri.port <= 0 || uri.getQueryParameter("security") != "reality") {
                    VpnTunnel.error = "Сначала добавьте ключ vless:// (кнопка сверху)"
                } else {
                    prefs.edit().putString("mode", splitMode).apply()
                    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)
                    val ask = VpnService.prepare(this)
                    if (ask != null) startActivityForResult(ask, 1) else startVpn()
                }
            }
        }

        var prevRx = 0L
        var prevTx = 0L
        val handler = Handler(Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                val s = VpnTunnel.state
                toggle.isOn = s == "on"
                toggle.isWaiting = s == "wait"
                VpnTunnel.updateTraffic()

                val rawKey = prefs.getString("key", "") ?: ""
                nodeChip.text = when {
                    VpnTunnel.nodeName.isNotEmpty() -> VpnTunnel.nodeName
                    rawKey.contains("#") -> try {
                        URLDecoder.decode(rawKey.substringAfter("#"), "UTF-8")
                    } catch (_: Exception) {
                        "VLESS Node"
                    }
                    else -> "Узел готов"
                }

                if (s == "on") {
                    val dRx = ((VpnTunnel.rxBytes - prevRx).coerceAtLeast(0L) * 2f) / 1024f
                    val dTx = ((VpnTunnel.txBytes - prevTx).coerceAtLeast(0L) * 2f) / 1024f
                    prevRx = VpnTunnel.rxBytes
                    prevTx = VpnTunnel.txBytes
                    graphView.pushSample(dRx, dTx)
                    speedLbl.text = String.format(Locale.US, "↓ %.1f КБ/с  •  ↑ %.1f КБ/с", dRx, dTx)

                    stTitle.text = "Защищённый туннель активен"
                    stSub.text = if (splitMode == "smart") "Маршрут: Умный обход (РФ напрямую)" else "Маршрут: Глобальный туннель"
                    stSub.setTextColor(EMERALD)
                    vPing.text = if (VpnTunnel.delay > 0) "${VpnTunnel.delay} мс" else "Онлайн"
                    val sec = ((System.currentTimeMillis() - VpnTunnel.since) / 1000L).coerceAtLeast(0L)
                    vTime.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
                    val totalMb = (VpnTunnel.rxBytes + VpnTunnel.txBytes) / (1024.0 * 1024.0)
                    vTraf.text = String.format(Locale.US, "%.1f МБ", totalMb)
                } else if (s == "wait") {
                    stTitle.text = "Инициализация..."
                    stSub.text = "Рукопожатие XTLS-Reality"
                    stSub.setTextColor(AMBER)
                } else {
                    prevRx = 0L
                    prevTx = 0L
                    graphView.pushSample(0f, 0f)
                    speedLbl.text = "↓ 0.0 КБ/с  •  ↑ 0.0 КБ/с"
                    stTitle.text = "Туннель отключён"
                    stSub.text = VpnTunnel.error.ifEmpty { "Сдвиньте или нажмите переключатель" }
                    stSub.setTextColor(if (VpnTunnel.error.isNotEmpty()) RED else MUTED)
                    vPing.text = "—"
                    vTime.text = "00:00"
                    vTraf.text = "0.0 МБ"
                }
                if (!isDestroyed) handler.postDelayed(this, 500)
            }
        })

        setContentView(root)
    }
}
