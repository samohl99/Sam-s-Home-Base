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
)
