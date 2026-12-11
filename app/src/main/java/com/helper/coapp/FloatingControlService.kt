package com.helper.coapp

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class FloatingControlService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: View
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var tvStatus: TextView
    private lateinit var tvInfoBarang: TextView
    private lateinit var layoutEditForm: LinearLayout
    private lateinit var etFloatBarang: EditText
    private lateinit var etFloatJam: EditText
    private lateinit var btnBidik: Button
    private lateinit var btnPinGrid: Button

    private val uiHandler = Handler(Looper.getMainLooper())
    private var crosshairView: VisualCrosshairView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null
    private var pinGridView: PinGridOverlayView? = null
    private var pinGridParams: WindowManager.LayoutParams? = null
    private var currentStateLabel = "IDLE"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = LayoutInflater.from(this).inflate(R.layout.layout_floating_panel, null)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 16
            y = 140
        }

        windowManager.addView(floatingView, params)

        tvStatus = floatingView.findViewById(R.id.tvStatusFloating)
        tvInfoBarang = floatingView.findViewById(R.id.tvInfoBarang)
        layoutEditForm = floatingView.findViewById(R.id.layoutEditForm)
        etFloatBarang = floatingView.findViewById(R.id.etFloatBarang)
        etFloatJam = floatingView.findViewById(R.id.etFloatJam)
        btnBidik = floatingView.findViewById(R.id.btnFloatBidik)
        btnPinGrid = floatingView.findViewById(R.id.btnFloatPinGrid)

        val prefs = MainActivity.getSecurePrefs(this)
        refreshHeaderLabels(prefs)
        setupDragHeader()

        ShopeeAutoCheckoutService.statusListener = object : ShopeeAutoCheckoutService.BotStatusListener {
            override fun onStatusChanged(statusText: String) {
                uiHandler.post {
                    currentStateLabel = statusText
                    refreshHeaderLabels(prefs)
                }
            }
        }

        btnBidik.setOnClickListener {
            if (pinGridView != null) lockAndClosePinGrid(prefs)
            if (crosshairView == null) {
                showVisualCrosshair(prefs)
            } else {
                lockAndCloseVisualCrosshair(prefs)
            }
        }

        btnPinGrid.setOnClickListener {
            if (crosshairView != null) lockAndCloseVisualCrosshair(prefs)
            if (pinGridView == null) {
                showPinGridOverlay(prefs)
            } else {
                lockAndClosePinGrid(prefs)
            }
        }

        floatingView.findViewById<Button>(R.id.btnFloatEdit).setOnClickListener {
            if (layoutEditForm.visibility == View.VISIBLE) {
                closeEditForm()
            } else {
                openEditForm(prefs)
            }
        }

        floatingView.findViewById<Button>(R.id.btnFloatSimpan).setOnClickListener {
            saveQuickEdit(prefs)
            closeEditForm()
            val savedJam = prefs.getString("jam_target", "23:59:59")
            Toast.makeText(this, "Target disimpan (Jam: $savedJam)", Toast.LENGTH_SHORT).show()
        }

        floatingView.findViewById<Button>(R.id.btnFloatBatal).setOnClickListener {
            closeEditForm()
        }

        floatingView.findViewById<Button>(R.id.btnFloatSiaga).setOnClickListener {
            if (crosshairView != null) lockAndCloseVisualCrosshair(prefs)
            if (pinGridView != null) lockAndClosePinGrid(prefs)
            if (layoutEditForm.visibility == View.VISIBLE) {
                saveQuickEdit(prefs)
                closeEditForm()
            }
            if (ShopeeAutoCheckoutService.instance == null) {
                Toast.makeText(this, "Aktifkan Accessibility Service dulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putBoolean("mode_tes", false).apply()
            ShopeeAutoCheckoutService.instance?.startStandby(isImmediateTest = false)
        }

        floatingView.findViewById<Button>(R.id.btnFloatTes).setOnClickListener {
            if (crosshairView != null) lockAndCloseVisualCrosshair(prefs)
            if (pinGridView != null) lockAndClosePinGrid(prefs)
            if (layoutEditForm.visibility == View.VISIBLE) {
                saveQuickEdit(prefs)
                closeEditForm()
            }
            if (ShopeeAutoCheckoutService.instance == null) {
                Toast.makeText(this, "Aktifkan Accessibility Service dulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putBoolean("mode_tes", true).apply()
            ShopeeAutoCheckoutService.instance?.startStandby(isImmediateTest = true)
        }

        floatingView.findViewById<Button>(R.id.btnFloatStop).setOnClickListener {
            ShopeeAutoCheckoutService.instance?.stopBot()
            currentStateLabel = "STOP"
            refreshHeaderLabels(prefs)
        }
    }

    private fun showVisualCrosshair(prefs: SharedPreferences) {
        val boxSize = 150
        val savedX = prefs.getInt("x_checkbox", 54)
        val savedY = prefs.getInt("y_checkbox", 495).let { if (it > 0) it else 495 }

        val targetView = VisualCrosshairView(this, savedX, savedY)
        val lp = WindowManager.LayoutParams(
            boxSize,
            boxSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX - boxSize / 2
            y = savedY - boxSize / 2
        }

        var initX = 0
        var initY = 0
        var initTouchX = 0f
        var initTouchY = 0f
        val (screenW, screenH) = getRealScreenSize()

        targetView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    initTouchX = event.rawX
                    initTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newX = (initX + (event.rawX - initTouchX).toInt())
                        .coerceIn(-boxSize / 2, screenW - boxSize / 2)
                    val newY = (initY + (event.rawY - initTouchY).toInt())
                        .coerceIn(-boxSize / 2, screenH - boxSize / 2)
                    lp.x = newX
                    lp.y = newY
                    targetView.updateCoords(newX + boxSize / 2, newY + boxSize / 2)
                    windowManager.updateViewLayout(targetView, lp)
                    true
                }
                else -> false
            }
        }

        crosshairView = targetView
        crosshairParams = lp
        windowManager.addView(targetView, lp)

        btnBidik.text = "KUNCI"
        btnBidik.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E11D48"))
        Toast.makeText(this, "Geser tanda + ke lingkaran centang, lalu tekan KUNCI", Toast.LENGTH_LONG).show()
    }

    private fun lockAndCloseVisualCrosshair(prefs: SharedPreferences) {
        val view = crosshairView ?: return
        val lockedX = view.centerCoordX.coerceAtLeast(1)
        val lockedY = view.centerCoordY.coerceAtLeast(1)

        prefs.edit().apply {
            putInt("x_checkbox", lockedX)
            putInt("y_checkbox", lockedY)
            putBoolean("use_visual_xy", true)
            apply()
        }

        windowManager.removeView(view)
        crosshairView = null
        crosshairParams = null

        btnBidik.text = "BIDIK"
        btnBidik.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0284C7"))
        refreshHeaderLabels(prefs)
        Toast.makeText(this, "Titik Keranjang dikunci: X=$lockedX, Y=$lockedY", Toast.LENGTH_SHORT).show()
    }

    private fun showPinGridOverlay(prefs: SharedPreferences) {
        val (screenW, screenH) = getRealScreenSize()
        val scaleX = screenW / 720f
        val scaleY = screenH / 1600f

        val savedRow1Y = prefs.getInt("pin_row1_y", 1055)
        val savedRowGap = prefs.getInt("pin_row_gap", 135)
        val row1OffsetPx = (115f * scaleY).toInt()
        val overlayHeight = (640f * scaleY).toInt()

        val gridView = PinGridOverlayView(
            context = this,
            row1Y = savedRow1Y,
            rowGap = savedRowGap,
            scaleX = scaleX,
            scaleY = scaleY,
            row1LocalY = row1OffsetPx.toFloat()
        )

        val lp = WindowManager.LayoutParams(
            screenW,
            overlayHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = ((savedRow1Y * scaleY).toInt() - row1OffsetPx).coerceIn(220, screenH - 250)
        }

        var initY = 0
        var initTouchY = 0f

        gridView.setOnTouchListener { _, event ->
            val topBarHeight = 68f * scaleY
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    // Cek apakah pengguna mengetuk tombol "- Rapat" atau "+ Renggang" di bar atas grid
                    if (event.y <= topBarHeight) {
                        if (event.x < screenW * 0.30f) {
                            gridView.adjustRowGap(-4)
                            return@setOnTouchListener true
                        } else if (event.x > screenW * 0.70f) {
                            gridView.adjustRowGap(+4)
                            return@setOnTouchListener true
                        }
                    }
                    initY = lp.y
                    initTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newY = (initY + (event.rawY - initTouchY).toInt())
                        .coerceIn(240, screenH - 220)
                    lp.y = newY
                    val computedBaseRow1Y = ((newY + row1OffsetPx) / scaleY).toInt().coerceIn(500, 1400)
                    gridView.updateRow1Y(computedBaseRow1Y)
                    windowManager.updateViewLayout(gridView, lp)
                    true
                }
                else -> false
            }
        }

        pinGridView = gridView
        pinGridParams = lp
        windowManager.addView(gridView, lp)

        btnPinGrid.text = "KUNCI PIN"
        btnPinGrid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E11D48"))
        Toast.makeText(
            this,
            "Geser grid vertikal hingga angka 1-0 pas di keypad ShopeePay, lalu tekan KUNCI PIN",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun lockAndClosePinGrid(prefs: SharedPreferences) {
        val view = pinGridView ?: return
        val lockedRow1Y = view.row1Y
        val lockedRowGap = view.rowGap

        prefs.edit().apply {
            putInt("pin_row1_y", lockedRow1Y)
            putInt("pin_row_gap", lockedRowGap)
            putBoolean("use_custom_pin_grid", true)
            apply()
        }

        windowManager.removeView(view)
        pinGridView = null
        pinGridParams = null

        btnPinGrid.text = "PIN"
        btnPinGrid.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#7C3AED"))
        refreshHeaderLabels(prefs)
        Toast.makeText(
            this,
            "Grid PIN dikunci: Y1=$lockedRow1Y, Jarak=$lockedRowGap",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun openEditForm(prefs: SharedPreferences) {
        etFloatBarang.setText(prefs.getString("target_barang", ""))
        etFloatJam.setText(prefs.getString("jam_target", "23:59:59"))
        layoutEditForm.visibility = View.VISIBLE

        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        windowManager.updateViewLayout(floatingView, params)

        etFloatBarang.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etFloatBarang, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeEditForm() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(floatingView.windowToken, 0)
        etFloatBarang.clearFocus()
        etFloatJam.clearFocus()
        layoutEditForm.visibility = View.GONE

        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        windowManager.updateViewLayout(floatingView, params)
    }

    private fun saveQuickEdit(prefs: SharedPreferences) {
        val newBarang = etFloatBarang.text.toString().trim()
        val rawJam = etFloatJam.text.toString().trim()
        val normalizedJam = ShopeeAutoCheckoutService.normalizeTargetTime(rawJam)

        prefs.edit().apply {
            putString("target_barang", newBarang)
            putString("jam_target", normalizedJam)
            apply()
        }
        refreshHeaderLabels(prefs)
    }

    private fun refreshHeaderLabels(prefs: SharedPreferences) {
        val barang = prefs.getString("target_barang", "") ?: ""
        val jam = ShopeeAutoCheckoutService.normalizeTargetTime(
            prefs.getString("jam_target", "23:59:59") ?: "23:59:59"
        )
        val useVisual = prefs.getBoolean("use_visual_xy", false)
        val xVal = prefs.getInt("x_checkbox", 54)
        val yVal = prefs.getInt("y_checkbox", 0)
        val pinY1 = prefs.getInt("pin_row1_y", 1055)

        tvStatus.text = "$currentStateLabel | $jam"
        tvInfoBarang.text = when {
            useVisual && yVal > 0 -> "Titik: ($xVal,$yVal) | PIN Y1:$pinY1"
            barang.isNotEmpty() -> "$barang | PIN Y1:$pinY1"
            else -> "Target: Auto | PIN Y1:$pinY1"
        }
    }

    private fun setupDragHeader() {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        tvStatus.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (initialTouchX - event.rawX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(floatingView, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ShopeeAutoCheckoutService.statusListener = null
        uiHandler.removeCallbacksAndMessages(null)
        if (crosshairView != null) {
            windowManager.removeView(crosshairView)
            crosshairView = null
        }
        if (pinGridView != null) {
            windowManager.removeView(pinGridView)
            pinGridView = null
        }
        if (::floatingView.isInitialized) {
            windowManager.removeView(floatingView)
        }
    }

    private class VisualCrosshairView(
        context: Context,
        var centerCoordX: Int,
        var centerCoordY: Int
    ) : View(context) {

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF1744")
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3300E5FF")
            style = Paint.Style.FILL
        }

        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }

        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DD0F172A")
            style = Paint.Style.FILL
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        fun updateCoords(newX: Int, newY: Int) {
            centerCoordX = newX
            centerCoordY = newY
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = 34f

            canvas.drawCircle(cx, cy, radius, fillPaint)
            canvas.drawCircle(cx, cy, radius, ringPaint)

            canvas.drawLine(cx - 46f, cy, cx + 46f, cy, crossPaint)
            canvas.drawLine(cx, cy - 46f, cx, cy + 46f, crossPaint)

            val label = "$centerCoordX,$centerCoordY"
            canvas.drawRoundRect(cx - 56f, 4f, cx + 56f, 34f, 8f, 8f, badgePaint)
            canvas.drawText(label, cx, 26f, textPaint)
        }
    }

    private class PinGridOverlayView(
        context: Context,
        var row1Y: Int,
        var rowGap: Int,
        private val scaleX: Float,
        private val scaleY: Float,
        private val row1LocalY: Float
    ) : View(context) {

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#331E1B4B")
            style = Paint.Style.FILL
        }

        private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E60F172A")
            style = Paint.Style.FILL
        }

        private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7C3AED")
            style = Paint.Style.FILL
        }

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A855F7")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }

        private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#557C3AED")
            style = Paint.Style.FILL
        }

        private val digitTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f * scaleY
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        private val barTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 21f * scaleY
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        fun updateRow1Y(newRow1Y: Int) {
            row1Y = newRow1Y
            invalidate()
        }

        fun adjustRowGap(delta: Int) {
            rowGap = (rowGap + delta).coerceIn(75, 210)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val barH = 68f * scaleY

            // Latar area geser grid PIN
            canvas.drawRect(0f, barH, w, h, bgPaint)

            // Bar kontrol atas: [- Rapat]   [Y1 & Jarak]   [+ Renggang]
            canvas.drawRect(0f, 0f, w, barH, headerPaint)
            canvas.drawRoundRect(12f * scaleX, 10f * scaleY, 195f * scaleX, barH - 10f * scaleY, 10f, 10f, btnPaint)
            canvas.drawRoundRect(w - 195f * scaleX, 10f * scaleY, w - 12f * scaleX, barH - 10f * scaleY, 10f, 10f, btnPaint)

            val textCenterY = barH / 2f + 7f * scaleY
            canvas.drawText("- Rapat", 103f * scaleX, textCenterY, barTextPaint)
            canvas.drawText("Y1:$row1Y | Jarak:$rowGap", w / 2f, textCenterY, barTextPaint)
            canvas.drawText("+ Renggang", w - 103f * scaleX, textCenterY, barTextPaint)

            // Gambar 10 lingkaran target angka 1-9 dan 0
            val cols = floatArrayOf(120f * scaleX, 360f * scaleX, 600f * scaleX)
            val labels = arrayOf(
                arrayOf("1", "2", "3"),
                arrayOf("4", "5", "6"),
                arrayOf("7", "8", "9")
            )
            val radius = 36f * scaleY

            for (r in 0..2) {
                val cy = row1LocalY + (r * rowGap * scaleY)
                for (c in 0..2) {
                    val cx = cols[c]
                    canvas.drawCircle(cx, cy, radius, dotFillPaint)
                    canvas.drawCircle(cx, cy, radius, ringPaint)
                    canvas.drawText(labels[r][c], cx, cy + 10f * scaleY, digitTextPaint)
                }
            }

            // Angka 0 di tengah baris ke-4
            val zeroCx = cols[1]
            val zeroCy = row1LocalY + (3 * rowGap * scaleY) + (5f * scaleY)
            canvas.drawCircle(zeroCx, zeroCy, radius, dotFillPaint)
            canvas.drawCircle(zeroCx, zeroCy, radius, ringPaint)
            canvas.drawText("0", zeroCx, zeroCy + 10f * scaleY, digitTextPaint)
        }
    }
}
