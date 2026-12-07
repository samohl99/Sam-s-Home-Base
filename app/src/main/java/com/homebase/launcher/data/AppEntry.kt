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
