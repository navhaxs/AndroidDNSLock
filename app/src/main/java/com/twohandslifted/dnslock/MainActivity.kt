package com.twohandslifted.dnslock

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class MainActivity : AppCompatActivity() {

    private lateinit var lockRepository: LockRepository
    private lateinit var switchLock: SwitchCompat
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnEnableAccessibility: Button

    // Prevents the SwitchCompat listener from reacting to programmatic isChecked changes.
    private var suppressToggle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        lockRepository = LockRepository(this)
        switchLock = findViewById(R.id.switchLock)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnEnableAccessibility = findViewById(R.id.btnEnableAccessibility)

        btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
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
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { it.startsWith("$packageName/") }
    }
}
