package com.saikou.sozo_tv.app

import com.saikou.sozo_tv.components.RemoteKeys
import com.saikou.sozo_tv.utils.initSozoUserAgent
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import com.bugsnag.android.Bugsnag
import com.bugsnag.android.performance.BugsnagPerformance
import com.google.firebase.FirebaseApp
import com.jakewharton.threetenabp.AndroidThreeTen
import com.lagradost.cloudstream3.CloudStreamApp
import com.saikou.sozo_tv.di.NetworkModule
import com.saikou.sozo_tv.di.firebaseModule
import com.saikou.sozo_tv.di.koinModule
import com.saikou.sozo_tv.engine.cloudstream.PluginCrashGuard
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import com.saikou.sozo_tv.data.repository.AnilistRepository
import com.saikou.sozo_tv.data.repository.DeviceAuthRepository
import com.saikou.sozo_tv.data.repository.MalRepository
import com.saikou.sozo_tv.data.repository.RemoteControlManager
import com.saikou.sozo_tv.data.repository.UserListsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.get
import org.koin.core.context.startKoin
import java.lang.ref.WeakReference

/**
 * Main activity for SozoTv app.
 * @author Azamov
 * @version 2.3
 */

class MyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Before the first screen: set from inside one, it creates that screen, and its video, twice.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)

        initSozoUserAgent(this)
        com.saikou.sozo_tv.engine.network.ExtensionDns.initialize(this)
        Bugsnag.start(this)
        AndroidThreeTen.init(this)
        FirebaseApp.initializeApp(this)
        BugsnagPerformance.start(this)
        PluginCrashGuard.install()
        CloudStreamApp.attach(this)
        com.lagradost.api.setContext(java.lang.ref.WeakReference(this))
        trackForegroundActivity()
        startKoin {
            androidContext(this@MyApp)
            androidLogger()
            modules(NetworkModule, koinModule, firebaseModule)
        }
        warmTrackerLinks()
        followAccountLists()
        followPhoneKeys()
    }

    private fun followPhoneKeys() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Made here: the session behind it opens the key store, which is too slow for the main thread.
            val commands = get<RemoteControlManager>().commands
            withContext(Dispatchers.Main) { RemoteKeys.ofThisApp().follow(commands) }
        }
    }

    private fun followAccountLists() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                get<UserListsRepository>()
                    .follow(get<DeviceAuthRepository>().session.map { it?.sessionId })
            }
        }
    }

    /**
     * Pulls both tracker links from the account at launch.
     *
     * For MyAnimeList this is also what renews the token — the backend refreshes
     * on read, so a TV that has been unplugged for a month comes back able to
     * write rather than failing on the first episode.
     */
    private fun warmTrackerLinks() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { get<AnilistRepository>().refresh() }
            runCatching { get<MalRepository>().refresh() }
        }
    }

    /**
     * CloudStream hands a `.cs3`'s `load()` the foreground activity, and several plugins cast
     * that argument straight to `AppCompatActivity`. We load plugins from background work with
     * no activity in hand, so keep track of the resumed one for [PluginHost] to pass along.
     */
    private fun trackForegroundActivity() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                current = WeakReference(activity)
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (current?.get() === activity) current = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    companion object {
        @JvmStatic
        lateinit var instance: MyApp
            private set

        @JvmStatic
        val context: Context
            get() = instance

        @Volatile
        private var current: WeakReference<Activity>? = null

        /** The resumed activity, or null while no screen is in the foreground. */
        @JvmStatic
        val currentActivity: Activity?
            get() = current?.get()
    }
}