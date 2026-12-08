package com.homebase.launcher.settings

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.ScreenLockService
import com.homebase.launcher.badges.BadgeAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home screen settings, styled like One UI's. Opened from edit mode, the apps screen menu and
 * Settings > Apps > Home Base (APPLICATION_PREFERENCES). Reads and writes the launcher's
 * SettingsStore directly; the home screen follows every change at once.
 */
class HomeSettingsActivity : ComponentActivity() {

    private val status = MutableStateFlow(SettingsStatus())

    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshStatus() }

    private val system = object : SettingsSystem {
        override fun close() = finish()

        override fun requestDefaultHome() {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                try {
                    roleRequest.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    return
                } catch (e: ActivityNotFoundException) {
                    Log.w(TAG, "No role request screen", e)
                }
            }
            start(Intent(Settings.ACTION_HOME_SETTINGS))
        }

        override fun openNotificationAccess() {
            if (!start(BadgeAccess.detailSettingsIntent(this@HomeSettingsActivity))) start(BadgeAccess.listSettingsIntent())
        }

        override fun screenLockOn(): Boolean = ScreenLockService.isRunning

        override fun openAccessibilitySettings() {
            start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        window.setBackgroundDrawable((if (dark) OneUiColors.Dark else OneUiColors.Light).background.toArgb().toDrawable())

        val graph = LauncherGraph.get(this)
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            val current by status.collectAsStateWithLifecycle()
            // Back from Settings (notification access, default apps): show what changed there.
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshStatus() }
            OneUiTheme {
                HomeSettingsApp(
                    settings = settings,
                    status = current,
                    apps = { graph.apps.apps },
                    onUpdate = graph.settings::update,
                    system = system,
                )
            }
        }
    }

    /** Reads the default-home role, notification access and version off the main thread (binder calls). */
    private fun refreshStatus() {
        lifecycleScope.launch {
            status.value = withContext(Dispatchers.IO) {
                val app = applicationContext
                val access = BadgeAccess.isGranted(app)
                if (access) BadgeAccess.rebindIfNeeded(app)
                SettingsStatus(
                    isDefaultHome = getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) ?: true,
                    notificationAccess = access,
                    versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty(),
                )
            }
        }
    }

    private fun start(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "Nothing handles $intent", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to start $intent", e)
        false
    }

    private companion object {
        const val TAG = "HomeSettings"
    }
}
