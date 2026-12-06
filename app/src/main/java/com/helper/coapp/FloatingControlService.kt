package com.helper.coapp

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.IBinder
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

        val prefs = getSharedPreferences("bot_prefs", Context.MODE_PRIVATE)
        refreshHeaderLabels(prefs)
        setupDragHeader()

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
            Toast.makeText(this, "Target disimpan", Toast.LENGTH_SHORT).show()
        }

        floatingView.findViewById<Button>(R.id.btnFloatBatal).setOnClickListener {
            closeEditForm()
        }

        floatingView.findViewById<Button>(R.id.btnFloatSiaga).setOnClickListener {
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
            currentStateLabel = "SIAGA"
            refreshHeaderLabels(prefs)
        }

        floatingView.findViewById<Button>(R.id.btnFloatTes).setOnClickListener {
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
            currentStateLabel = "TES AMAN"
            refreshHeaderLabels(prefs)
        }

        floatingView.findViewById<Button>(R.id.btnFloatStop).setOnClickListener {
            ShopeeAutoCheckoutService.instance?.stopBot()
            currentStateLabel = "STOP"
            refreshHeaderLabels(prefs)
        }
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
        val newJam = etFloatJam.text.toString().trim().ifEmpty { "23:59:59" }

        prefs.edit().apply {
            putString("target_barang", newBarang)
            putString("jam_target", newJam)
            apply()
        }
        refreshHeaderLabels(prefs)
    }

    private fun refreshHeaderLabels(prefs: SharedPreferences) {
        val barang = prefs.getString("target_barang", "") ?: ""
        val jam = prefs.getString("jam_target", "23:59:59") ?: "23:59:59"

        tvStatus.text = "$currentStateLabel | $jam"
        tvInfoBarang.text = if (barang.isNotEmpty()) "Target: $barang" else "Target: (Manual/Semua)"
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

    override fun onDestroy() {
        super.onDestroy()
        if (::floatingView.isInitialized) {
            windowManager.removeView(floatingView)
        }
    }
}
