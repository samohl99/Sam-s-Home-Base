package com.homebase.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Turns the screen off for "Double tap to turn off screen" on the home screen, the way One UI
 * Home does it. A launcher can't turn the screen off by itself; an accessibility service can lock
 * the phone like the power key does ([GLOBAL_ACTION_LOCK_SCREEN]), so fingerprint and face unlock
 * keep working (DevicePolicyManager.lockNow would ask for the PIN next time).
 *
 * It asks for no accessibility events and can't read the screen (see res/xml/screen_lock_service.xml).
 * The user switches it on in Settings > Accessibility; until then [lock] returns false.
 */
class ScreenLockService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: ScreenLockService? = null

        /** Whether the service is switched on (and connected), so [lock] can work. */
        val isRunning: Boolean get() = instance != null

        /** Turns the screen off and locks the phone; false when the service isn't switched on. */
        fun lock(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true
    }
}
