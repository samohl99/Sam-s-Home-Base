package com.homebase.launcher.data

import android.content.ComponentName
import android.os.UserHandle
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

/** One launchable activity, for one user profile (personal or work). */
@Immutable
data class AppEntry(
    /** Stable id used for saving: "package/.Activity#userSerial". */
    val key: String,
    val component: ComponentName,
    val user: UserHandle,
    val label: String,
    val icon: ImageBitmap,
    /**
     * The app can't be opened right now: paused by Digital Wellbeing (app timer, Modes, "Pause
     * app") or its work profile is paused. Drawn grey; tapping it shows the system's explanation.
     */
    val paused: Boolean = false,
    /**
     * The app is in a work profile (a managed profile: Intune, Workspace ONE, Knox), so the Apps
     * screen lists it on its "Work" tab. Clones (Dual Messenger) and other profiles are personal.
     */
    val isWork: Boolean = false,
    /** The app's whole profile is paused ("Pause work apps"); [paused] is then true as well. */
    val profilePaused: Boolean = false,
) {
    val packageName: String get() = component.packageName

    /** Serial number of the app's user profile (0 = personal), as saved in [key]. */
    val userSerial: Long get() = key.substringAfterLast('#').toLongOrNull() ?: 0L

    /** Notification badges are counted per app package and profile: "package#userSerial". */
    val badgeKey: String get() = badgeKey(packageName, userSerial)

    companion object {
        fun badgeKey(packageName: String, userSerial: Long) = "$packageName#$userSerial"
    }
}
