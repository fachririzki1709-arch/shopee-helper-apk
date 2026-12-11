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
import android.util.DisplayMetrics
import android.view.WindowManager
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
    private var paymentConfirmed = false
    private var spayOptionTapped = false
    private var checkoutScrollCount = 0
    private var paymentListScrollCount = 0
    private var usePinButtonTapped = false
    private var usingCoordinateFallback = false
    private var pinDigitIndex = 0
    private var pinWaitAttempts = 0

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
        paymentConfirmed = false
        spayOptionTapped = false
        checkoutScrollCount = 0
        paymentListScrollCount = 0
        usePinButtonTapped = false
        usingCoordinateFallback = false
        pinDigitIndex = 0
        pinWaitAttempts = 0
        handler.post { executePipeline(isImmediateTest) }
    }

    fun stopBot() {
        isRunning = false
        stepStage = 0
        paymentConfirmed = false
        spayOptionTapped = false
        checkoutScrollCount = 0
        paymentListScrollCount = 0
        usePinButtonTapped = false
        usingCoordinateFallback = false
        pinDigitIndex = 0
        pinWaitAttempts = 0
        handler.removeCallbacksAndMessages(null)
    }

    private fun executePipeline(isImmediateTest: Boolean) {
        if (!isRunning) return

        val prefs = MainActivity.getSecurePrefs(this)
        val targetBarang = prefs.getString("target_barang", "") ?: ""
        val jamTarget = prefs.getString("jam_target", "23:59:59") ?: "23:59:59"
        val pinCode = prefs.getString("shopeepay_pin", "") ?: ""
        val offsetMs = prefs.getInt("offset_ms", 725).toLong()
        val delayMin = prefs.getInt("delay_min", 350).coerceAtLeast(200)
        val delayMax = prefs.getInt("delay_max", 750).coerceAtLeast(delayMin + 80)
        val xCheckbox = prefs.getInt("x_checkbox", 54).toFloat()
        val yCheckbox = prefs.getInt("y_checkbox", 0).toFloat()
        val useVisualXY = prefs.getBoolean("use_visual_xy", false)
        val autoShopeePay = prefs.getBoolean("auto_shopeepay", true)
        val modeTes = prefs.getBoolean("mode_tes", true)

        when (stepStage) {
            1 -> {
                // Prioritas Utama: Gunakan titik koordinat X & Y hasil bidikan visual
                if (useVisualXY && yCheckbox > 0f) {
                    if (targetBarang.isNotEmpty() && findNodeInAllWindows(targetBarang) == null) {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 160L)
                        return
                    }
                    val jitterDelay = Random.nextInt(delayMin, delayMax).toLong()
                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        preciseTap(xCheckbox, yCheckbox)
                        stepStage = 2
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 350L)
                    }, jitterDelay)
                    return
                }

                // Fallback: Cari kata kunci barang lalu ketuk X horizontal sejajar teks
                if (targetBarang.isNotEmpty()) {
                    val node = findNodeInAllWindows(targetBarang)
                    if (node != null) {
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        if (isValidScreenRect(rect)) {
                            val jitterDelay = Random.nextInt(delayMin, delayMax).toLong()
                            handler.postDelayed({
                                if (!isRunning) return@postDelayed
                                preciseTap(xCheckbox, rect.centerY().toFloat())
                                stepStage = 2
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 350L)
                            }, jitterDelay)
                            return
                        }
                    }
                }

                stepStage = 2
                handler.post { executePipeline(isImmediateTest) }
            }

            2 -> {
                val nowStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                if (isImmediateTest || nowStr == jamTarget) {
                    val jitterCheckout = Random.nextInt(220, 420).toLong()
                    val totalWait = if (isImmediateTest) jitterCheckout else (offsetMs + jitterCheckout)

                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        val coNode = findNodeInAllWindows("Checkout")
                        if (coNode != null) {
                            val rect = Rect()
                            coNode.getBoundsInScreen(rect)
                            if (isValidScreenRect(rect)) {
                                humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                                stepStage = 3
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 850L)
                            } else {
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                            }
                        } else {
                            Toast.makeText(this, "Tombol Checkout tidak ditemukan di layar", Toast.LENGTH_SHORT).show()
                            stopBot()
                        }
                    }, totalWait)
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 160L)
                }
            }

            3 -> {
                if (!autoShopeePay) {
                    stepStage = 4
                    handler.post { executePipeline(isImmediateTest) }
                    return
                }

                val orderNode = findNodeInAllWindows("Buat Pesanan")
                val confirmPayNode = findNodeInAllWindows("Konfirmasi", exact = true)

                if (confirmPayNode != null && orderNode == null) {
                    if (!spayOptionTapped) {
                        val spayNode = findNodeInAllWindows("Saldo ShopeePay")
                            ?: findNodeInAllWindows("ShopeePay")

                        if (spayNode != null) {
                            val spRect = Rect()
                            spayNode.getBoundsInScreen(spRect)
                            if (isValidScreenRect(spRect)) {
                                humanTap(spRect.centerX().toFloat(), spRect.centerY().toFloat())
                                spayOptionTapped = true
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 480L)
                                return
                            }
                        }

                        if (paymentListScrollCount < 1) {
                            paymentListScrollCount++
                            scrollCheckoutDown()
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 500L)
                            return
                        }
                    }

                    val cfRect = Rect()
                    confirmPayNode.getBoundsInScreen(cfRect)
                    if (isValidScreenRect(cfRect)) {
                        humanTap(cfRect.centerX().toFloat(), cfRect.centerY().toFloat())
                        paymentConfirmed = true
                        spayOptionTapped = false
                        paymentListScrollCount = 0
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 650L)
                    } else {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 250L)
                    }
                    return
                }

                if (orderNode != null) {
                    if (paymentConfirmed) {
                        stepStage = 4
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 300L)
                        return
                    }

                    val payMethodLabel = findNodeInAllWindows("Metode Pembayaran")
                        ?: findNodeInAllWindows("Opsi Pembayaran")

                    if (payMethodLabel != null) {
                        val pmRect = Rect()
                        payMethodLabel.getBoundsInScreen(pmRect)
                        if (isValidScreenRect(pmRect)) {
                            humanTap((pmRect.centerX() + 120f).coerceAtMost(640f), pmRect.centerY().toFloat())
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 700L)
                            return
                        }
                    }

                    if (checkoutScrollCount < 3) {
                        checkoutScrollCount++
                        scrollCheckoutDown()
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 520L)
                        return
                    }

                    paymentConfirmed = true
                    stepStage = 4
                    handler.post { executePipeline(isImmediateTest) }
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 260L)
                }
            }

            4 -> {
                val orderNode = findNodeInAllWindows("Buat Pesanan")
                if (orderNode != null) {
                    val rect = Rect()
                    orderNode.getBoundsInScreen(rect)
                    if (!isValidScreenRect(rect)) {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                        return
                    }

                    val finalHumanDelay = Random.nextInt(420, 750).toLong()
                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        if (modeTes) {
                            Toast.makeText(this, "Tes Aman Berhasil! ShopeePay terpilih, berhenti sebelum Buat Pesanan.", Toast.LENGTH_LONG).show()
                            triggerShortBuzz()
                            stopBot()
                        } else {
                            humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                            if (autoShopeePay && pinCode.length == 6) {
                                stepStage = 5
                                usePinButtonTapped = false
                                usingCoordinateFallback = false
                                pinDigitIndex = 0
                                pinWaitAttempts = 0
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 850L)
                            } else {
                                triggerShortBuzz()
                                stopBot()
                            }
                        }
                    }, finalHumanDelay)
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 240L)
                }
            }

            5 -> {
                if (pinDigitIndex >= pinCode.length) {
                    stopBot()
                    return
                }

                if (!usePinButtonTapped) {
                    val switchToPinNode = findNodeInAllWindows("Gunakan PIN")
                        ?: findNodeInAllWindows("Pakai PIN")
                    if (switchToPinNode != null) {
                        val rect = Rect()
                        switchToPinNode.getBoundsInScreen(rect)
                        if (isValidScreenRect(rect)) {
                            humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                            usePinButtonTapped = true
                            pinWaitAttempts = 0
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 650L)
                            return
                        }
                    }
                }

                val currentDigit = pinCode[pinDigitIndex]

                if (!usingCoordinateFallback) {
                    val digitNode = findNodeInAllWindows(currentDigit.toString(), exact = true)
                    if (digitNode != null) {
                        val rect = Rect()
                        digitNode.getBoundsInScreen(rect)
                        if (isValidScreenRect(rect)) {
                            humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                            pinDigitIndex++

                            if (pinDigitIndex >= pinCode.length) {
                                Toast.makeText(this, "PIN ShopeePay selesai diinput", Toast.LENGTH_SHORT).show()
                                triggerShortBuzz()
                                stopBot()
                            } else {
                                val keyInterval = Random.nextInt(180, 310).toLong()
                                handler.postDelayed({ executePipeline(isImmediateTest) }, keyInterval)
                            }
                            return
                        }
                    }
                }

                val pinHeaderDetected = findNodeInAllWindows("PIN ShopeePay") != null ||
                    findNodeInAllWindows("Masukkan PIN") != null ||
                    findNodeInAllWindows("Lupa PIN") != null

                if (usingCoordinateFallback || (pinHeaderDetected && pinWaitAttempts >= 2) || pinWaitAttempts >= 6) {
                    usingCoordinateFallback = true
                    val (fbX, fbY) = getTecnoPova4PinCoordinate(currentDigit)
                    humanTap(fbX, fbY)
                    pinDigitIndex++

                    if (pinDigitIndex >= pinCode.length) {
                        Toast.makeText(this, "PIN ShopeePay selesai diinput (Fallback 720p)", Toast.LENGTH_SHORT).show()
                        triggerShortBuzz()
                        stopBot()
                    } else {
                        val keyInterval = Random.nextInt(180, 310).toLong()
                        handler.postDelayed({ executePipeline(isImmediateTest) }, keyInterval)
                    }
                } else {
                    pinWaitAttempts++
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 240L)
                }
            }
        }
    }

    private fun isValidScreenRect(rect: Rect): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        return rect.width() > 4 &&
            rect.height() > 4 &&
            rect.centerX() in 10 until (screenW - 5) &&
            rect.centerY() in 40 until (screenH - 10)
    }

    private fun getTecnoPova4PinCoordinate(digit: Char): Pair<Float, Float> {
        val (realWidth, realHeight) = getRealScreenSize()
        val scaleX = realWidth / 720f
        val scaleY = realHeight / 1600f

        val (baseX, baseY) = when (digit) {
            '1' -> 120f to 1040f
            '2' -> 360f to 1040f
            '3' -> 600f to 1040f
            '4' -> 120f to 1185f
            '5' -> 360f to 1185f
            '6' -> 600f to 1185f
            '7' -> 120f to 1330f
            '8' -> 360f to 1330f
            '9' -> 600f to 1330f
            '0' -> 360f to 1475f
            else -> 360f to 1475f
        }
        return (baseX * scaleX) to (baseY * scaleY)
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

    private fun findNodeInAllWindows(query: String, exact: Boolean = false): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val fromActive = if (exact) {
            findExactNodeByText(activeRoot, query)
        } else {
            findNodeByText(activeRoot, query)
        }
        if (fromActive != null) return fromActive

        try {
            val allWindows = windows
            if (allWindows != null) {
                for (i in allWindows.indices.reversed()) {
                    val winRoot = allWindows[i]?.root ?: continue
                    val found = if (exact) {
                        findExactNodeByText(winRoot, query)
                    } else {
                        findNodeByText(winRoot, query)
                    }
                    if (found != null) return found
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findNodeByText(root: AccessibilityNodeInfo?, query: String): AccessibilityNodeInfo? {
        if (root == null) return null
        val text = root.text?.toString() ?: ""
        val desc = root.contentDescription?.toString() ?: ""
        if (text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)) {
            val rect = Rect()
            root.getBoundsInScreen(rect)
            if (root.isVisibleToUser && isValidScreenRect(rect)) {
                return root
            }
        }
        for (i in 0 until root.childCount) {
            val found = findNodeByText(root.getChild(i), query)
            if (found != null) return found
        }
        return null
    }

    private fun findExactNodeByText(root: AccessibilityNodeInfo?, exactQuery: String): AccessibilityNodeInfo? {
        if (root == null) return null
        val text = root.text?.toString()?.trim() ?: ""
        val desc = root.contentDescription?.toString()?.trim() ?: ""
        if (text == exactQuery || desc == exactQuery) {
            val rect = Rect()
            root.getBoundsInScreen(rect)
            if (root.isVisibleToUser && isValidScreenRect(rect)) {
                return root
            }
        }
        for (i in 0 until root.childCount) {
            val found = findExactNodeByText(root.getChild(i), exactQuery)
            if (found != null) return found
        }
        return null
    }

    private fun scrollCheckoutDown() {
        val startX = 360f + Random.nextInt(-18, 19)
        val path = Path().apply {
            moveTo(startX, 1140f)
            lineTo(startX + Random.nextInt(-8, 9), 480f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, Random.nextLong(280L, 360L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun preciseTap(x: Float, y: Float) {
        val jitterX = (x + Random.nextInt(-2, 3)).coerceAtLeast(1f)
        val jitterY = (y + Random.nextInt(-2, 3)).coerceAtLeast(1f)
        val pressDuration = Random.nextLong(80L, 130L)

        val path = Path().apply {
            moveTo(jitterX, jitterY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, pressDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun humanTap(x: Float, y: Float) {
        val jitterX = (x + Random.nextInt(-5, 6)).coerceAtLeast(10f)
        val jitterY = (y + Random.nextInt(-5, 6)).coerceAtLeast(40f)
        val pressDuration = Random.nextLong(85L, 145L)

        val path = Path().apply {
            moveTo(jitterX, jitterY)
            lineTo(jitterX + Random.nextInt(-1, 2), jitterY + Random.nextInt(-1, 2))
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
