package com.twohandslifted.dnslock

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.annotation.StringRes

/**
 * One full-screen, translucent-black, touch-swallowing window saying why the screen is blocked.
 * Uses TYPE_ACCESSIBILITY_OVERLAY, so it needs no permission beyond the accessibility
 * service itself; [context] must be that service. Non-focusable so it neither steals
 * window focus (rootInActiveWindow must keep resolving to the browser underneath) nor the IME.
 *
 * Both calls are idempotent (a repeated [show] only updates the text) and never throw: a failure to add or remove the window must not
 * crash the service or stop BACK from being sent.
 */
class LockOverlay(private val context: Context) {

    private var view: TextView? = null
    private var attached = false

    fun show(@StringRes textRes: Int) {
        if (attached) {
            view?.setText(textRes)
            return
        }
        try {
            val windowManager = context.getSystemService(WindowManager::class.java)
            val overlay = view ?: TextView(context).apply {
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.argb(BACKGROUND_ALPHA, 0, 0, 0))
                gravity = Gravity.CENTER
                textSize = 24f
                isClickable = true
            }.also { view = it }
            overlay.setText(textRes)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT // OPAQUE would ignore the background alpha
            )
            windowManager.addView(overlay, params)
            attached = true
            Log.d(TAG, "overlay show")
        } catch (e: RuntimeException) {
            Log.w(TAG, "overlay show failed", e)
        }
    }

    fun hide() {
        if (!attached) return
        try {
            context.getSystemService(WindowManager::class.java).removeView(view)
            attached = false
            Log.d(TAG, "overlay hide")
        } catch (e: RuntimeException) {
            attached = false
            Log.w(TAG, "overlay hide failed", e)
        }
    }

    private companion object {
        const val TAG = "DnsLockService"
        const val BACKGROUND_ALPHA = 204 // 80% black; 255 = fully opaque
    }
}
