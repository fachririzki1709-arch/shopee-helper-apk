package com.helper.coapp

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class ShopeeAutoCheckoutService : AccessibilityService() {

    companion object {
        var instance: ShopeeAutoCheckoutService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false
    private var stepStage = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
        stopBot()
    }

    fun startStandby(isImmediateTest: Boolean) {
        stopBot()
        isRunning = true
        stepStage = 1
        handler.post { executePipeline(isImmediateTest) }
    }

    fun stopBot() {
        isRunning = false
        stepStage = 0
        handler.removeCallbacksAndMessages(null)
    }

    private fun executePipeline(isImmediateTest: Boolean) {
        if (!isRunning) return

        val prefs = getSharedPreferences("bot_prefs", Context.MODE_PRIVATE)
        val targetBarang = prefs.getString("target_barang", "") ?: ""
        val jamTarget = prefs.getString("jam_target", "23:59:59") ?: "23:59:59"
        val offsetMs = prefs.getInt("offset_ms", 725).toLong()
        val delayMin = prefs.getInt("delay_min", 250)
        val delayMax = prefs.getInt("delay_max", 650).coerceAtLeast(delayMin + 50)
        val xCheckbox = prefs.getInt("x_checkbox", 78).toFloat()
        val modeTes = prefs.getBoolean("mode_tes", true)

        when (stepStage) {
            1 -> {
                if (targetBarang.isNotEmpty()) {
                    val node = findNodeByText(rootInActiveWindow, targetBarang)
                    if (node != null) {
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        val jitterDelay = Random.nextInt(delayMin, delayMax).toLong()
                        handler.postDelayed({
                            if (!isRunning) return@postDelayed
                            humanTap(xCheckbox, rect.centerY().toFloat())
                            stepStage = 2
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                        }, jitterDelay)
                        return
                    }
                }
                stepStage = 2
                handler.post { executePipeline(isImmediateTest) }
            }

            2 -> {
                val nowStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                if (isImmediateTest || nowStr == jamTarget) {
                    val jitterCheckout = Random.nextInt(150, 320).toLong()
                    val totalWait = if (isImmediateTest) jitterCheckout else (offsetMs + jitterCheckout)

                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        val coNode = findNodeByText(rootInActiveWindow, "Checkout")
                        if (coNode != null) {
                            val rect = Rect()
                            coNode.getBoundsInScreen(rect)
                            humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                            stepStage = 3
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 350L)
                        } else {
                            Toast.makeText(this, "Tombol Checkout tidak ditemukan di layar", Toast.LENGTH_SHORT).show()
                            stopBot()
                        }
                    }, totalWait)
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 120L)
                }
            }

            3 -> {
                val orderNode = findNodeByText(rootInActiveWindow, "Buat Pesanan")
                if (orderNode != null) {
                    val finalHumanDelay = Random.nextInt(450, 850).toLong()
                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        if (modeTes) {
                            Toast.makeText(this, "Tes Aman Berhasil! Berhenti sebelum Buat Pesanan.", Toast.LENGTH_LONG).show()
                            triggerShortBuzz()
                            stopBot()
                        } else {
                            val rect = Rect()
                            orderNode.getBoundsInScreen(rect)
                            humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                            triggerShortBuzz()
                            stopBot()
                        }
                    }, finalHumanDelay)
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 150L)
                }
            }
        }
    }

    private fun findNodeByText(root: AccessibilityNodeInfo?, query: String): AccessibilityNodeInfo? {
        if (root == null) return null
        val text = root.text?.toString() ?: ""
        if (text.contains(query, ignoreCase = true)) {
            return root
        }
        for (i in 0 until root.childCount) {
            val found = findNodeByText(root.getChild(i), query)
            if (found != null) return found
        }
        return null
    }

    private fun humanTap(x: Float, y: Float) {
        val jitterX = x + Random.nextInt(-4, 5)
        val jitterY = y + Random.nextInt(-4, 5)
        val pressDuration = Random.nextLong(65L, 115L)

        val path = Path().apply {
            moveTo(jitterX.coerceAtLeast(1f), jitterY.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, pressDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun triggerShortBuzz() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }
}
