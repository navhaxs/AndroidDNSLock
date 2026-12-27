package com.twohandslifted.dnslock

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    private lateinit var lockRepository: LockRepository
    private lateinit var switchLock: SwitchCompat
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnEnableAccessibility: Button
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnDisableBatteryOpt: Button

    // Prevents the SwitchCompat listener from reacting to programmatic isChecked changes.
    private var suppressToggle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        keepContentClearOfSystemBars(findViewById(R.id.root))

        lockRepository = LockRepository(this)
        switchLock = findViewById(R.id.switchLock)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnEnableAccessibility = findViewById(R.id.btnEnableAccessibility)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnDisableBatteryOpt = findViewById(R.id.btnDisableBatteryOpt)

        btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnDisableBatteryOpt.setOnClickListener {
            try {
                startActivity(Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                ))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
            }
        }

        switchLock.setOnCheckedChangeListener { _, isChecked ->
            if (suppressToggle) return@setOnCheckedChangeListener
            if (isChecked) {
                // Revert switch — require fresh PIN setup before locking.
                suppressToggle = true
                switchLock.isChecked = false
                suppressToggle = false
                PinSetupDialog().show(supportFragmentManager, PinSetupDialog.TAG)
            } else {
                // Revert switch while waiting for PIN confirmation.
                suppressToggle = true
                switchLock.isChecked = true
                suppressToggle = false
                PinEntryDialog().show(supportFragmentManager, PinEntryDialog.TAG)
            }
        }

        // Register for PIN setup result (fired by PinSetupDialog on success).
        supportFragmentManager.setFragmentResultListener(
            PinSetupDialog.RESULT_KEY, this
        ) { _, _ -> onPinSetupComplete() }

        // Register for PIN entry result (fired by PinEntryDialog on success).
        supportFragmentManager.setFragmentResultListener(
            PinEntryDialog.RESULT_KEY, this
        ) { _, _ -> onPinVerifiedForUnlock() }
    }

    /**
     * From Android 15 the window draws edge to edge, so the top of the screen slid under the
     * action bar. AppCompat 1.7 and later passes the status and action bar heights down as
     * insets (1.6 does not), and they are added to the layout's own padding here.
     */
    private fun keepContentClearOfSystemBars(root: View) {
        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    fun onPinSetupComplete() {
        lockRepository.setLocked(true)
        suppressToggle = true
        switchLock.isChecked = true
        suppressToggle = false
    }

    fun onPinVerifiedForUnlock() {
        lockRepository.setLocked(false)
        suppressToggle = true
        switchLock.isChecked = false
        suppressToggle = false
    }

    private fun updateUi() {
        val accessibilityEnabled = isAccessibilityServiceEnabled()

        if (accessibilityEnabled) {
            tvAccessibilityStatus.text = "✓ Accessibility permission enabled"
            tvAccessibilityStatus.setBackgroundColor(0xFF2E7D32.toInt())
            btnEnableAccessibility.visibility = android.view.View.GONE
        } else {
            tvAccessibilityStatus.text = "⚠ Accessibility permission required — tap below to enable"
            tvAccessibilityStatus.setBackgroundColor(0xFFF57F17.toInt())
            btnEnableAccessibility.visibility = android.view.View.VISIBLE
        }

        switchLock.isEnabled = accessibilityEnabled

        suppressToggle = true
        switchLock.isChecked = lockRepository.isLocked()
        suppressToggle = false

        val pm = getSystemService(PowerManager::class.java)
        val ignoringBatteryOpt = pm.isIgnoringBatteryOptimizations(packageName)
        if (!ignoringBatteryOpt) {
            tvBatteryStatus.text = "⚠ Battery optimization may kill the service — disable it below"
            tvBatteryStatus.setBackgroundColor(0xFFF57F17.toInt())
            tvBatteryStatus.visibility = View.VISIBLE
            btnDisableBatteryOpt.visibility = View.VISIBLE
        } else {
            tvBatteryStatus.visibility = View.GONE
            btnDisableBatteryOpt.visibility = View.GONE
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.startsWith("$packageName/") }
    }
}
