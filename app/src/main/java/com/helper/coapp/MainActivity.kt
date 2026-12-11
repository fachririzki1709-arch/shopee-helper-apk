package com.helper.coapp

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class MainActivity : AppCompatActivity() {

    companion object {
        fun getSecurePrefs(context: Context): SharedPreferences {
            return try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    "secure_bot_prefs",
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                context.getSharedPreferences("bot_prefs", Context.MODE_PRIVATE)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSecurePrefs(this)

        val etTarget = findViewById<EditText>(R.id.etTargetBarang)
        val etJam = findViewById<EditText>(R.id.etJamTarget)
        val etPin = findViewById<EditText>(R.id.etPinShopeePay)
        val etOffset = findViewById<EditText>(R.id.etOffsetMs)
        val etDelayMin = findViewById<EditText>(R.id.etDelayMin)
        val etDelayMax = findViewById<EditText>(R.id.etDelayMax)
        val etXCheckbox = findViewById<EditText>(R.id.etXCheckbox)
        val etYCheckbox = findViewById<EditText>(R.id.etYCheckbox)
        val etPinRow1Y = findViewById<EditText>(R.id.etPinRow1Y)
        val etPinRowGap = findViewById<EditText>(R.id.etPinRowGap)
        val swUseVisualXY = findViewById<Switch>(R.id.swUseVisualXY)
        val swUseCustomPinGrid = findViewById<Switch>(R.id.swUseCustomPinGrid)
        val swAutoShopeePay = findViewById<Switch>(R.id.swAutoShopeePay)
        val swModeTes = findViewById<Switch>(R.id.swModeTes)

        etTarget.setText(prefs.getString("target_barang", ""))
        etJam.setText(prefs.getString("jam_target", "23:59:59"))
        etPin.setText(prefs.getString("shopeepay_pin", ""))
        etOffset.setText(prefs.getInt("offset_ms", 450).toString())
        etDelayMin.setText(prefs.getInt("delay_min", 200).toString())
        etDelayMax.setText(prefs.getInt("delay_max", 350).toString())
        etXCheckbox.setText(prefs.getInt("x_checkbox", 54).toString())
        etYCheckbox.setText(prefs.getInt("y_checkbox", 0).toString())
        etPinRow1Y.setText(prefs.getInt("pin_row1_y", 1055).toString())
        etPinRowGap.setText(prefs.getInt("pin_row_gap", 135).toString())
        swUseVisualXY.isChecked = prefs.getBoolean("use_visual_xy", false)
        swUseCustomPinGrid.isChecked = prefs.getBoolean("use_custom_pin_grid", false)
        swAutoShopeePay.isChecked = prefs.getBoolean("auto_shopeepay", true)
        swModeTes.isChecked = prefs.getBoolean("mode_tes", true)

        findViewById<Button>(R.id.btnSimpan).setOnClickListener {
            val pinInput = etPin.text.toString().trim()
            if (pinInput.isNotEmpty() && pinInput.length != 6) {
                Toast.makeText(this, "PIN ShopeePay harus 6 digit angka", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val normalizedJam = ShopeeAutoCheckoutService.normalizeTargetTime(etJam.text.toString())
            etJam.setText(normalizedJam)

            val yVal = etYCheckbox.text.toString().toIntOrNull() ?: 0
            val pinRow1Y = (etPinRow1Y.text.toString().toIntOrNull() ?: 1055).coerceIn(500, 1400)
            val pinRowGap = (etPinRowGap.text.toString().toIntOrNull() ?: 135).coerceIn(70, 220)

            prefs.edit().apply {
                putString("target_barang", etTarget.text.toString().trim())
                putString("jam_target", normalizedJam)
                putString("shopeepay_pin", pinInput)
                putInt("offset_ms", etOffset.text.toString().toIntOrNull() ?: 450)
                putInt("delay_min", etDelayMin.text.toString().toIntOrNull() ?: 200)
                putInt("delay_max", etDelayMax.text.toString().toIntOrNull() ?: 350)
                putInt("x_checkbox", etXCheckbox.text.toString().toIntOrNull() ?: 54)
                putInt("y_checkbox", yVal)
                putInt("pin_row1_y", pinRow1Y)
                putInt("pin_row_gap", pinRowGap)
                putBoolean("use_visual_xy", swUseVisualXY.isChecked && yVal > 0)
                putBoolean("use_custom_pin_grid", swUseCustomPinGrid.isChecked)
                putBoolean("auto_shopeepay", swAutoShopeePay.isChecked)
                putBoolean("mode_tes", swModeTes.isChecked)
                apply()
            }
            Toast.makeText(this, "Tersimpan! Jam: $normalizedJam | PIN Y1: $pinRow1Y", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnIzinOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Izin Overlay sudah aktif", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnIzinAksesibilitas).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnMulaiFloating).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin overlay terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startService(Intent(this, FloatingControlService::class.java))
            Toast.makeText(this, "Floating Panel aktif", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnTutupFloating).setOnClickListener {
            ShopeeAutoCheckoutService.instance?.stopBot()
            stopService(Intent(this, FloatingControlService::class.java))
            Toast.makeText(this, "Floating Panel ditutup", Toast.LENGTH_SHORT).show()
        }
    }
}
