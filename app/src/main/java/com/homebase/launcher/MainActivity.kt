package com.homebase.launcher

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homebase.launcher.badges.BadgeAccess
import com.homebase.launcher.data.HomeSettings
import com.homebase.launcher.ui.HomeScreen
import com.homebase.launcher.widgets.WidgetHostManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val graph by lazy { LauncherGraph.get(this) }
    private val widgetHost by lazy { WidgetHostManager.getInstance(this) }
    private val wallpaperManager by lazy { WallpaperManager.getInstance(this) }
    private val wallpaperColorsListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) wallpaperDarkIcons = darkIconsFor(colors)
    }

    /** The wallpaper asks for dark system bar icons (it's light); the home screen applies them (see SystemBars). */
    private var wallpaperDarkIcons by mutableStateOf(false)

    /** Badges are on but notification access isn't allowed: the home screen asks, once (see [shouldAskBadgeAccess]). */
    private var askBadgeAccess by mutableStateOf(false)

    /** Light or dark (Configuration.UI_MODE_NIGHT_*) as this activity was created. */
    private var nightMode = Configuration.UI_MODE_NIGHT_UNDEFINED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        wallpaperDarkIcons = darkIconsFor(wallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))
        // Right from the first frame; from then on the home screen keeps them right (SystemBars).
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = wallpaperDarkIcons
            isAppearanceLightNavigationBars = wallpaperDarkIcons
        }
        wallpaperManager.addOnColorsChangedListener(wallpaperColorsListener, Handler(Looper.getMainLooper()))

        // Back does nothing on the home screen.
        onBackPressedDispatcher.addCallback(this) { }

        // Newly installed apps go on the Home screen too ("Add new apps to Home screen"); once per process.
        graph.newApps.start(graph.scope)

        HomePages.preloadPlanets(this)
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = colors) {
                HomeScreen(
                    viewModel = viewModel(),
                    homePresses = homePresses,
                    wallpaperDarkIcons = { wallpaperDarkIcons },
                    askBadgeAccess = askBadgeAccess,
                    onAllowBadgeAccess = ::allowBadgeAccess,
                    onDismissBadgeAccess = ::dismissBadgeAccess,
                )
            }
        }
    }

    /**
     * The activity handles uiMode changes itself (the manifest's configChanges), so it isn't
     * recreated when dark mode turns on or off. Compose follows by itself, but widget views keep
     * the colours they were inflated with (layout XML, values-night, theme attributes). Like
     * Launcher3, start over with a new activity: its context makes the widget host inflate them
     * again, so widgets switch with the system as they do on One UI Home.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val newNightMode = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (newNightMode != nightMode) {
            nightMode = newNightMode
            recreate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already on the home screen returns to page 1; coming home from an app doesn't.
        val isHome = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        val broughtToFront = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT != 0
        if (isHome && hasWindowFocus() && !broughtToFront) {
            homePresses.tryEmit(Unit)
        }
    }

    override fun onStart() {
        super.onStart()
        // Widgets update only while the home screen is visible, like One UI Home.
        widgetHost.startListening()
    }

    override fun onResume() {
        super.onResume()
        // Android sometimes unbinds notification listeners (after an update, for example); ask for
        // the badge listener back whenever the home screen shows.
        val app = applicationContext
        graph.scope.launch(Dispatchers.IO) { BadgeAccess.rebindIfNeeded(app) }
        // Badges are on by default but need notification access, which only the user can allow:
        // the home screen asks, once. Checked again each time (allowed in Settings meanwhile?).
        lifecycleScope.launch {
            val granted = withContext(Dispatchers.IO) { BadgeAccess.isGranted(app) }
            askBadgeAccess = shouldAskBadgeAccess(graph.settings.state.value, granted, graph.settings.badgeAccessAsked)
            badgeAccessChecks++
        }
    }

    /** Notification access checks finished so far (see [onResume]); tests wait for them. Main thread only. */
    @VisibleForTesting
    internal var badgeAccessChecks = 0
        private set

    override fun onStop() {
        widgetHost.stopListening()
        super.onStop()
        // What the home screen still has to save reaches the disk before Home Base sits in the
        // background, where it can be killed at any time (the system waits the same way for
        // SharedPreferences writes when an activity stops). Bounded, so a slow disk can't hang it.
        com.homebase.launcher.data.StoreWriter.flush(timeoutMillis = 1_000L)
    }

    /**
     * Results of the widget bind dialog and widgets' setup screens. AppWidgetHost only offers a
     * request-code API for setup screens (startAppWidgetConfigureActivityForResult), so results
     * arrive here rather than through the Activity Result API.
     */
    @Deprecated("Forwards AppWidgetHost results, which have no Activity Result API equivalent")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!widgetHost.onActivityResult(this, requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onDestroy() {
        wallpaperManager.removeOnColorsChangedListener(wallpaperColorsListener)
        widgetHost.releaseViews(this)
        super.onDestroy()
    }

    /** "Go to Settings" in the notification access prompt: Home Base's own page there, else the list. */
    private fun allowBadgeAccess() {
        graph.settings.badgeAccessAsked = true
        askBadgeAccess = false
        if (!start(BadgeAccess.detailSettingsIntent(this))) start(BadgeAccess.listSettingsIntent())
    }

    /** "Cancel": not asked again here; settings show a card for it while badges are on without access. */
    private fun dismissBadgeAccess() {
        graph.settings.badgeAccessAsked = true
        askBadgeAccess = false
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

    internal companion object {
        private const val TAG = "MainActivity"

        /** Dark system bar icons on light wallpapers, light icons otherwise. */
        fun darkIconsFor(colors: WallpaperColors?): Boolean =
            colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0

        /**
         * Whether the home screen asks for notification access: badges are on, access isn't
         * [granted], and it hasn't [asked] before.
         */
        fun shouldAskBadgeAccess(settings: HomeSettings, granted: Boolean, asked: Boolean): Boolean =
            settings.badgesOn && !granted && !asked
    }
}
