package com.homebase.launcher

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homebase.launcher.badges.BadgeAccess
import com.homebase.launcher.ui.HomeScreen
import com.homebase.launcher.widgets.WidgetHostManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val widgetHost by lazy { WidgetHostManager.getInstance(this) }
    private val wallpaperManager by lazy { WallpaperManager.getInstance(this) }
    private val wallpaperColorsListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) applySystemBarIcons(colors)
    }

    /** Light or dark (Configuration.UI_MODE_NIGHT_*) as this activity was created. */
    private var nightMode = Configuration.UI_MODE_NIGHT_UNDEFINED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        applySystemBarIcons(wallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))
        wallpaperManager.addOnColorsChangedListener(wallpaperColorsListener, Handler(Looper.getMainLooper()))

        // Back does nothing on the home screen.
        onBackPressedDispatcher.addCallback(this) { }

        HomePages.preloadPlanets(this)
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = colors) {
                HomeScreen(viewModel = viewModel(), homePresses = homePresses)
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
        LauncherGraph.get(app).scope.launch(Dispatchers.IO) { BadgeAccess.rebindIfNeeded(app) }
    }

    override fun onStop() {
        widgetHost.stopListening()
        super.onStop()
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

    /** Dark status-bar icons on light wallpapers, light icons otherwise. */
    private fun applySystemBarIcons(colors: WallpaperColors?) {
        val darkIcons = colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
}
