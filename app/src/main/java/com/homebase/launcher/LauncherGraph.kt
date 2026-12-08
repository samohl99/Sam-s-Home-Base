package com.homebase.launcher

import android.annotation.SuppressLint
import android.content.Context
import com.homebase.launcher.data.AppRepository
import com.homebase.launcher.data.BadgeRepository
import com.homebase.launcher.data.LayoutStore
import com.homebase.launcher.data.MoveJournal
import com.homebase.launcher.data.NewAppsToHome
import com.homebase.launcher.data.RingStore
import com.homebase.launcher.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The launcher's long-lived data, shared by the home screen, the settings screen and the
 * notification listener. One per process: a launcher's data outlives any one screen.
 */
class LauncherGraph private constructor(context: Context) {

    val context: Context = context.applicationContext

    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val apps: AppRepository by lazy { AppRepository(this.context, scope) }
    val rings: RingStore by lazy {
        // A drag and drop cut short by the process dying is finished before anyone reads the rings.
        RingStore(this.context, HomePages.rings.map { it.id }).also { MoveJournal.recover(layout, it) }
    }
    val layout: LayoutStore by lazy { LayoutStore(this.context) }
    val settings: SettingsStore by lazy { SettingsStore(this.context) }
    val badges: BadgeRepository by lazy { BadgeRepository() }

    /** "Add new apps to Home screen"; started by the home screen (see MainActivity). */
    val newApps: NewAppsToHome by lazy { NewAppsToHome(this.context, apps.apps, layout, rings, settings) }

    companion object {
        // Holds only the application context, which lives as long as the process anyway.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: LauncherGraph? = null

        /**
         * The graph of [context]'s application. A different Application object (only in tests,
         * where each test gets its own) gets a fresh graph, like WidgetHostManager.getInstance.
         */
        fun get(context: Context): LauncherGraph {
            val app = context.applicationContext
            return instance?.takeIf { it.context === app } ?: synchronized(this) {
                instance?.takeIf { it.context === app } ?: LauncherGraph(app).also { instance = it }
            }
        }
    }
}
