package com.homebase.launcher

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.compose.ui.geometry.Rect
import com.homebase.launcher.data.AppEntry
import kotlin.math.roundToInt

/** Starting apps and the system screens a launcher opens for them. */
object AppActions {

    /** Opens [app], zooming its window out of the icon at [bounds] (window coordinates). */
    fun launch(context: Context, view: View, app: AppEntry, bounds: Rect) {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val source = bounds.toAndroidRect()
        val options = if (bounds.isEmpty) {
            null
        } else {
            ActivityOptions.makeScaleUpAnimation(
                view,
                bounds.left.roundToInt(),
                bounds.top.roundToInt(),
                bounds.width.roundToInt(),
                bounds.height.roundToInt(),
            ).toBundle()
        }
        try {
            launcherApps.startMainActivity(app.component, app.user, source, options)
        } catch (e: Exception) {
            Log.w(TAG, "Can't start ${app.component}", e)
            Toast.makeText(context, context.getString(R.string.cant_open_app, app.label), Toast.LENGTH_SHORT).show()
        }
    }

    fun openAppInfo(context: Context, app: AppEntry) {
        context.getSystemService(LauncherApps::class.java).startAppDetailsActivity(app.component, app.user, null, null)
    }

    fun uninstall(context: Context, app: AppEntry) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No uninstaller for ${app.component}", e)
        }
    }

    private fun Rect.toAndroidRect() =
        android.graphics.Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

    private const val TAG = "AppActions"
}
