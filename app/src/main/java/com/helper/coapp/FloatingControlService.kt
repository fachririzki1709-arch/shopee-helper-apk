package com.helper.coapp

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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

    private val uiHandler = Handler(Looper.getMainLooper())
    private var crosshairView: VisualCrosshairView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null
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
            if (crosshairView == null) {
                showVisualCrosshair(prefs)
            } else {
                lockAndCloseVisualCrosshair(prefs)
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
        btnBidik.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#E11D48"))
        Toast.makeText(this, "Geser tanda + ke tengah lingkaran centang, lalu tekan KUNCI", Toast.LENGTH_LONG).show()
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
        btnBidik.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#0284C7"))
        refreshHeaderLabels(prefs)
        Toast.makeText(this, "Titik Visual dikunci di X=$lockedX, Y=$lockedY", Toast.LENGTH_SHORT).show()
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

        tvStatus.text = "$currentStateLabel | $jam"
        tvInfoBarang.text = when {
            useVisual && yVal > 0 -> "Titik Visual: ($xVal, $yVal)"
            barang.isNotEmpty() -> "Target: $barang"
            else -> "Target: (Manual/Semua)"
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
                    params.y = initialY + (event.rawY - event.rawY + (event.rawY - initialTouchY)).toInt()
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
}
