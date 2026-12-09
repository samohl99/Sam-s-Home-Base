package com.homebase.launcher.testing

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.homebase.launcher.HomeViewModel
import com.homebase.launcher.LauncherGraph
import com.homebase.launcher.data.HomeLayout
import com.homebase.launcher.data.StoreWriter
import java.time.Duration
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowUserManager.UserState
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The real [HomeViewModel] over a real [LauncherGraph] and apps installed through Robolectric's
 * LauncherApps, as HomeViewModelTest sets them up: [start] it in a test's set-up, [stop] it in its
 * tear-down. Every store write runs at once ([StoreWriter.runOn]), so what's saved can be read back.
 */
class InstalledApps {

    val app = RuntimeEnvironment.getApplication()
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val me: UserHandle = Process.myUserHandle()
    private val viewModels = ViewModelStore()

    val graph: LauncherGraph get() = LauncherGraph.get(app)
    val layout: HomeLayout get() = graph.layout.state.value

    fun start() {
        // Robolectric starts the phone's user in no state at all: unlocked, as on the phone.
        shadowOf(app.getSystemService(UserManager::class.java)).setUserState(me, UserState.STATE_RUNNING_UNLOCKED)
        StoreWriter.runOn(Runnable::run)
    }

    fun stop() {
        viewModels.clear()
        StoreWriter.runOn(null)
    }

    /** [pkg]'s app key, as AppRepository saves it: "package/.Activity#serial" (the phone's user is serial 0). */
    fun key(pkg: String, name: String = "Main") = "$pkg/.$name#0"

    /**
     * A view model over [packages] (each with one launcher activity labelled with its package
     * name), installed before the home screen starts, once their first-run set-up is done.
     */
    fun startedWith(vararg packages: String): HomeViewModel {
        packages.forEach { shadowOf(launcherApps).addActivity(me, activity(it)) }
        val vm = ViewModelProvider(viewModels, ViewModelProvider.AndroidViewModelFactory(app))[HomeViewModel::class.java]
        until("the first-run set-up") {
            val l = layout
            l.initialized && packages.all { pkg ->
                key(pkg) in l.drawerOrder || l.drawerFolderIds.any { id -> l.folders[id]?.keys?.contains(key(pkg)) == true }
            }
        }
        return vm
    }

    /**
     * Runs the main looper (callbacks, reload delays) and lets the background loads finish until
     * [done], or fails after 10 s.
     */
    fun until(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            if (done()) return
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for: $what (layout $layout)")
            Thread.sleep(5)
        }
    }

    /** A launcher activity of [pkg] as LauncherApps returns it (its constructor is hidden). */
    private fun activity(pkg: String, name: String = "Main"): LauncherActivityInfo {
        val appInfo = ApplicationInfo().apply {
            packageName = pkg
            enabled = true
        }
        val info = ActivityInfo().apply {
            packageName = pkg
            this.name = "$pkg.$name"
            nonLocalizedLabel = pkg
            applicationInfo = appInfo
            enabled = true
        }
        val states = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.IncrementalStatesInfo"),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            ClassParameter.from(Float::class.javaPrimitiveType, 1f),
            ClassParameter.from(Long::class.javaPrimitiveType, 0L),
        )
        val internal = ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.LauncherActivityInfoInternal"),
            ClassParameter.from(ActivityInfo::class.java, info),
            ClassParameter.from(states.javaClass, states),
            ClassParameter.from(UserHandle::class.java, me),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        return ReflectionHelpers.callConstructor(
            LauncherActivityInfo::class.java,
            ClassParameter.from(Context::class.java, app),
            ClassParameter.from(internal.javaClass, internal),
        )
    }
}
