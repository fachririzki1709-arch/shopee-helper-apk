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
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

class ShopeeAutoCheckoutService : AccessibilityService() {

    interface BotStatusListener {
        fun onStatusChanged(statusText: String)
    }

    companion object {
        var instance: ShopeeAutoCheckoutService? = null
        var statusListener: BotStatusListener? = null

        fun normalizeTargetTime(raw: String): String {
            val cleaned = raw.trim().replace('.', ':')
            val parts = cleaned.split(":")
            return try {
                when (parts.size) {
                    2 -> {
                        val h = parts[0].toInt().coerceIn(0, 23)
                        val m = parts[1].toInt().coerceIn(0, 59)
                        String.format(Locale.US, "%02d:%02d:00", h, m)
                    }
                    3 -> {
                        val h = parts[0].toInt().coerceIn(0, 23)
                        val m = parts[1].toInt().coerceIn(0, 59)
                        val s = parts[2].toInt().coerceIn(0, 59)
                        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
                    }
                    else -> "23:59:59"
                }
            } catch (_: Exception) {
                "23:59:59"
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false
    private var stepStage = 0
    private var targetTriggerMillis = 0L
    private var lastDisplayedSecond = -1L

    private var paymentConfirmed = false
    private var spayOptionTapped = false
    private var checkoutScrollCount = 0
    private var paymentListScrollCount = 0
    private var usePinButtonTapped = false
    private var pinModalSettled = false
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
        paymentConfirmed = false
        spayOptionTapped = false
        checkoutScrollCount = 0
        paymentListScrollCount = 0
        usePinButtonTapped = false
        pinModalSettled = false
        usingCoordinateFallback = false
        pinDigitIndex = 0
        pinWaitAttempts = 0
        lastDisplayedSecond = -1L

        val prefs = MainActivity.getSecurePrefs(this)
        val rawJamTarget = prefs.getString("jam_target", "23:59:59") ?: "23:59:59"
        val normalizedJam = normalizeTargetTime(rawJamTarget)
        val offsetMs = prefs.getInt("offset_ms", 450).toLong().coerceAtLeast(0L)

        if (isImmediateTest) {
            targetTriggerMillis = System.currentTimeMillis()
            stepStage = 1
            statusListener?.onStatusChanged("TES AMAN")
            handler.post { executePipeline(isImmediateTest = true) }
        } else {
            val targetBaseMillis = computeNextTargetMillis(normalizedJam)
            targetTriggerMillis = targetBaseMillis + offsetMs
            stepStage = 0
            val sisaDetik = ((targetTriggerMillis - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            Toast.makeText(
                this,
                "SIAGA Aktif! Menunggu pukul $normalizedJam (+${offsetMs}ms) — ${sisaDetik}d lagi",
                Toast.LENGTH_SHORT
            ).show()
            handler.post { executePipeline(isImmediateTest = false) }
        }
    }

    fun stopBot() {
        isRunning = false
        stepStage = 0
        targetTriggerMillis = 0L
        lastDisplayedSecond = -1L
        paymentConfirmed = false
        spayOptionTapped = false
        checkoutScrollCount = 0
        paymentListScrollCount = 0
        usePinButtonTapped = false
        pinModalSettled = false
        usingCoordinateFallback = false
        pinDigitIndex = 0
        pinWaitAttempts = 0
        handler.removeCallbacksAndMessages(null)
        statusListener?.onStatusChanged("IDLE")
    }

    private fun computeNextTargetMillis(normalizedJam: String): Long {
        val parts = normalizedJam.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 23
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 59
        val second = parts.getOrNull(2)?.toIntOrNull() ?: 59

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }

        if (cal.timeInMillis <= now) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun formatRemaining(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    private fun executePipeline(isImmediateTest: Boolean) {
        if (!isRunning) return

        val prefs = MainActivity.getSecurePrefs(this)
        val targetBarang = prefs.getString("target_barang", "") ?: ""
        val pinCode = prefs.getString("shopeepay_pin", "") ?: ""
        val delayMin = prefs.getInt("delay_min", 200).coerceAtLeast(160)
        val delayMax = prefs.getInt("delay_max", 350).coerceAtLeast(delayMin + 60)
        val xCheckbox = prefs.getInt("x_checkbox", 54).toFloat()
        val yCheckbox = prefs.getInt("y_checkbox", 0).toFloat()
        val useVisualXY = prefs.getBoolean("use_visual_xy", false)
        val useCustomPinGrid = prefs.getBoolean("use_custom_pin_grid", false)
        val pinRow1Y = prefs.getInt("pin_row1_y", 1055)
        val pinRowGap = prefs.getInt("pin_row_gap", 135)
        val autoShopeePay = prefs.getBoolean("auto_shopeepay", true)
        val modeTes = prefs.getBoolean("mode_tes", true)

        when (stepStage) {
            0 -> {
                val now = System.currentTimeMillis()
                val remainingMs = targetTriggerMillis - now

                if (remainingMs <= 0L) {
                    statusListener?.onStatusChanged("EKSEKUSI!")
                    stepStage = 1
                    handler.post { executePipeline(isImmediateTest) }
                    return
                }

                val remainingSec = remainingMs / 1000L
                if (remainingSec != lastDisplayedSecond) {
                    lastDisplayedSecond = remainingSec
                    statusListener?.onStatusChanged("SIAGA -${formatRemaining(remainingMs)}")
                }

                val nextCheckDelay = if (remainingMs <= 2000L) 35L else 120L
                handler.postDelayed({ executePipeline(isImmediateTest) }, nextCheckDelay)
            }

            1 -> {
                val isCartEmptySelection = findNodeInAllWindows("Checkout (0)") != null
                val hasActiveSelection = !isCartEmptySelection && findNodeInAllWindows("Checkout (") != null

                if (hasActiveSelection) {
                    stepStage = 2
                    handler.post { executePipeline(isImmediateTest) }
                    return
                }

                val jitterDelay = if (isImmediateTest) {
                    Random.nextInt(delayMin, delayMax).toLong()
                } else {
                    Random.nextInt(30, 90).toLong()
                }

                if (useVisualXY && yCheckbox > 0f) {
                    handler.postDelayed({
                        if (!isRunning) return@postDelayed
                        preciseTap(xCheckbox, yCheckbox)
                        stepStage = 2
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 280L)
                    }, jitterDelay)
                    return
                }

                if (targetBarang.isNotEmpty()) {
                    val node = findNodeInAllWindows(targetBarang)
                    if (node != null) {
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        if (isValidScreenRect(rect)) {
                            handler.postDelayed({
                                if (!isRunning) return@postDelayed
                                preciseTap(xCheckbox, rect.centerY().toFloat())
                                stepStage = 2
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 280L)
                            }, jitterDelay)
                            return
                        }
                    }
                }

                stepStage = 2
                handler.post { executePipeline(isImmediateTest) }
            }

            2 -> {
                val coNode = findNodeInAllWindows("Checkout")
                if (coNode != null) {
                    val rect = Rect()
                    coNode.getBoundsInScreen(rect)
                    if (isValidScreenRect(rect)) {
                        humanTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                        stepStage = 3
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 800L)
                    } else {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 180L)
                    }
                } else {
                    Toast.makeText(this, "Tombol Checkout tidak ditemukan di layar", Toast.LENGTH_SHORT).show()
                    stopBot()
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
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 450L)
                                return
                            }
                        }

                        if (paymentListScrollCount < 1) {
                            paymentListScrollCount++
                            scrollCheckoutDown()
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 480L)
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
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 620L)
                    } else {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                    }
                    return
                }

                if (orderNode != null) {
                    if (paymentConfirmed) {
                        stepStage = 4
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 260L)
                        return
                    }

                    val payMethodLabel = findNodeInAllWindows("Metode Pembayaran")
                        ?: findNodeInAllWindows("Opsi Pembayaran")

                    if (payMethodLabel != null) {
                        val pmRect = Rect()
                        payMethodLabel.getBoundsInScreen(pmRect)
                        if (isValidScreenRect(pmRect)) {
                            humanTap((pmRect.centerX() + 120f).coerceAtMost(640f), pmRect.centerY().toFloat())
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 680L)
                            return
                        }
                    }

                    if (checkoutScrollCount < 3) {
                        checkoutScrollCount++
                        scrollCheckoutDown()
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 500L)
                        return
                    }

                    paymentConfirmed = true
                    stepStage = 4
                    handler.post { executePipeline(isImmediateTest) }
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                }
            }

            4 -> {
                val orderNode = findNodeInAllWindows("Buat Pesanan")
                if (orderNode != null) {
                    val rect = Rect()
                    orderNode.getBoundsInScreen(rect)
                    if (!isValidScreenRect(rect)) {
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 200L)
                        return
                    }

                    val finalHumanDelay = Random.nextInt(delayMin, delayMax).toLong()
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
                                pinModalSettled = false
                                usingCoordinateFallback = false
                                pinDigitIndex = 0
                                pinWaitAttempts = 0
                                handler.postDelayed({ executePipeline(isImmediateTest) }, 750L)
                            } else {
                                triggerShortBuzz()
                                stopBot()
                            }
                        }
                    }, finalHumanDelay)
                } else {
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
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
                            pinModalSettled = false
                            pinWaitAttempts = 0
                            handler.postDelayed({ executePipeline(isImmediateTest) }, 700L)
                            return
                        }
                    }
                }

                if (!pinModalSettled) {
                    val pinHeaderVisible = findNodeInAllWindows("PIN ShopeePay") != null ||
                        findNodeInAllWindows("Masukkan PIN") != null ||
                        findNodeInAllWindows("Lupa PIN") != null

                    if (pinHeaderVisible || pinWaitAttempts >= 8) {
                        pinModalSettled = true
                        statusListener?.onStatusChanged("INPUT PIN...")
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 550L)
                    } else {
                        pinWaitAttempts++
                        handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                    }
                    return
                }

                val currentDigit = pinCode[pinDigitIndex]

                // Jika kalibrasi visual Grid PIN aktif, langsung gunakan koordinat hasil kalibrasi
                if (!useCustomPinGrid && !usingCoordinateFallback) {
                    val digitNode = findKeypadDigitNode(currentDigit)
                    if (digitNode != null) {
                        val rect = Rect()
                        digitNode.getBoundsInScreen(rect)
                        tapPinDigitAndAdvance(
                            x = rect.centerX().toFloat(),
                            y = rect.centerY().toFloat(),
                            totalDigits = pinCode.length,
                            isImmediateTest = isImmediateTest
                        )
                        return
                    } else {
                        usingCoordinateFallback = true
                    }
                }

                val (fbX, fbY) = getCalibratedPinCoordinate(currentDigit, pinRow1Y, pinRowGap)
                tapPinDigitAndAdvance(
                    x = fbX,
                    y = fbY,
                    totalDigits = pinCode.length,
                    isImmediateTest = isImmediateTest
                )
            }
        }
    }

    private fun tapPinDigitAndAdvance(
        x: Float,
        y: Float,
        totalDigits: Int,
        isImmediateTest: Boolean
    ) {
        val jitterX = (x + Random.nextInt(-3, 4)).coerceAtLeast(10f)
        val jitterY = (y + Random.nextInt(-3, 4)).coerceAtLeast(40f)
        val pressDuration = Random.nextLong(75L, 115L)

        val path = Path().apply {
            moveTo(jitterX, jitterY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, pressDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (!isRunning) return
                    pinDigitIndex++
                    if (pinDigitIndex >= totalDigits) {
                        Toast.makeText(
                            this@ShopeeAutoCheckoutService,
                            "6 digit PIN ShopeePay selesai diinput",
                            Toast.LENGTH_SHORT
                        ).show()
                        triggerShortBuzz()
                        stopBot()
                    } else {
                        val keyInterval = Random.nextInt(220, 320).toLong()
                        handler.postDelayed({ executePipeline(isImmediateTest) }, keyInterval)
                    }
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (!isRunning) return
                    handler.postDelayed({ executePipeline(isImmediateTest) }, 220L)
                }
            },
            handler
        )

        if (!dispatched) {
            handler.postDelayed({ executePipeline(isImmediateTest) }, 240L)
        }
    }

    private fun findKeypadDigitNode(digit: Char): AccessibilityNodeInfo? {
        val (_, screenH) = getRealScreenSize()
        val keypadTopY = (screenH * 0.56f).toInt()
        val targetStr = digit.toString()

        val activeRoot = rootInActiveWindow
        val fromActive = findKeypadNodeRecursive(activeRoot, targetStr, keypadTopY)
        if (fromActive != null) return fromActive

        try {
            val allWindows = windows
            if (allWindows != null) {
                for (i in allWindows.indices.reversed()) {
                    val winRoot = allWindows[i]?.root ?: continue
                    val found = findKeypadNodeRecursive(winRoot, targetStr, keypadTopY)
                    if (found != null) return found
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun findKeypadNodeRecursive(
        root: AccessibilityNodeInfo?,
        exactDigit: String,
        keypadTopY: Int
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val text = root.text?.toString()?.trim() ?: ""
        val desc = root.contentDescription?.toString()?.trim() ?: ""
        if (text == exactDigit || desc == exactDigit) {
            val rect = Rect()
            root.getBoundsInScreen(rect)
            if (root.isVisibleToUser &&
                isValidScreenRect(rect) &&
                rect.centerY() >= keypadTopY &&
                rect.width() in 36..320 &&
                rect.height() in 36..240
            ) {
                return root
            }
        }
        for (i in 0 until root.childCount) {
            val found = findKeypadNodeRecursive(root.getChild(i), exactDigit, keypadTopY)
            if (found != null) return found
        }
        return null
    }

    private fun isValidScreenRect(rect: Rect): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        return rect.width() > 4 &&
            rect.height() > 4 &&
            rect.centerX() in 10 until (screenW - 5) &&
            rect.centerY() in 40 until (screenH - 10)
    }

    private fun getCalibratedPinCoordinate(
        digit: Char,
        row1Y: Int,
        rowGap: Int
    ): Pair<Float, Float> {
        val (realWidth, realHeight) = getRealScreenSize()
        val scaleX = realWidth / 720f
        val scaleY = realHeight / 1600f

        val r1 = row1Y.toFloat()
        val r2 = (row1Y + rowGap).toFloat()
        val r3 = (row1Y + 2 * rowGap).toFloat()
        val r4 = (row1Y + 3 * rowGap + 5).toFloat()

        val (baseX, baseY) = when (digit) {
            '1' -> 120f to r1
            '2' -> 360f to r1
            '3' -> 600f to r1
            '4' -> 120f to r2
            '5' -> 360f to r2
            '6' -> 600f to r2
            '7' -> 120f to r3
            '8' -> 360f to r3
            '9' -> 600f to r3
            '0' -> 360f to r4
            else -> 360f to r4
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
