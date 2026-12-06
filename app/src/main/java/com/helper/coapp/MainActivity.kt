package com.helper.coapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("bot_prefs", Context.MODE_PRIVATE)

        val etTarget = findViewById<EditText>(R.id.etTargetBarang)
        val etJam = findViewById<EditText>(R.id.etJamTarget)
        val etOffset = findViewById<EditText>(R.id.etOffsetMs)
        val etDelayMin = findViewById<EditText>(R.id.etDelayMin)
        val etDelayMax = findViewById<EditText>(R.id.etDelayMax)
        val etXCheckbox = findViewById<EditText>(R.id.etXCheckbox)
        val swModeTes = findViewById<Switch>(R.id.swModeTes)

        etTarget.setText(prefs.getString("target_barang", ""))
        etJam.setText(prefs.getString("jam_target", "23:59:59"))
        etOffset.setText(prefs.getInt("offset_ms", 725).toString())
        etDelayMin.setText(prefs.getInt("delay_min", 250).toString())
        etDelayMax.setText(prefs.getInt("delay_max", 650).toString())
        etXCheckbox.setText(prefs.getInt("x_checkbox", 78).toString())
        swModeTes.isChecked = prefs.getBoolean("mode_tes", true)

        findViewById<Button>(R.id.btnSimpan).setOnClickListener {
            prefs.edit().apply {
                putString("target_barang", etTarget.text.toString().trim())
                putString("jam_target", etJam.text.toString().trim().ifEmpty { "23:59:59" })
                putInt("offset_ms", etOffset.text.toString().toIntOrNull() ?: 725)
                putInt("delay_min", etDelayMin.text.toString().toIntOrNull() ?: 250)
                putInt("delay_max", etDelayMax.text.toString().toIntOrNull() ?: 650)
                putInt("x_checkbox", etXCheckbox.text.toString().toIntOrNull() ?: 78)
                putBoolean("mode_tes", swModeTes.isChecked)
                apply()
            }
            Toast.makeText(this, "Pengaturan berhasil disimpan", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "Floating Panel aktif di pojok kanan atas", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnTutupFloating).setOnClickListener {
            ShopeeAutoCheckoutService.instance?.stopBot()
            stopService(Intent(this, FloatingControlService::class.java))
            Toast.makeText(this, "Floating Panel ditutup", Toast.LENGTH_SHORT).show()
        }
    }
}
