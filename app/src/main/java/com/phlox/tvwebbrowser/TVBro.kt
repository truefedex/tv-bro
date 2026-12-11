package com.phlox.tvwebbrowser

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import com.phlox.tvwebbrowser.browser.NetworkSetup
import com.phlox.tvwebbrowser.browser.sitefilter.AppSiteFilter
import com.phlox.tvwebbrowser.webengine.webview.WebViewProfiles
import com.phlox.tvwebbrowser.browser.adblock.AppEngineAdBlocker
import com.phlox.tvwebbrowser.browser.search.DefaultSearchEngine
import com.phlox.tvwebbrowser.webengine.EnginePageZooms
import com.phlox.tvwebbrowser.webengine.PageZoom
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import com.phlox.tvwebbrowser.activity.main.MainActivity
import com.phlox.tvwebbrowser.singleton.FaviconsPool
import com.phlox.tvwebbrowser.utils.UpdateChecker
import com.phlox.tvwebbrowser.utils.activemodel.ActiveModelsRepository
import com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.CookieHandler
import java.net.CookieManager
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Created by PDT on 09.09.2016.
 */
class TVBro : Application(), Application.ActivityLifecycleCallbacks {
    companion object {
        lateinit var instance: TVBro
            private set

        /** Application-wide objects of this process */
        val container: AppContainer
            get() = instance.container

        /**
         * Exits the process (after the pending tab writes) when MainActivity is destroyed next time,
         * and starts it again if [restartMainActivity].
         */
        fun exitProcessAfterMainActivityFinish(restartMainActivity: Boolean = false) {
            instance.needToExitProcessAfterMainActivityFinish = true
            instance.needRestartMainActivityAfterExitingProcess = restartMainActivity
        }

        /** The browser activity finishes to start again in a new process (settings that need a restart) */
        val restartsMainActivity: Boolean
            get() = instance.needToExitProcessAfterMainActivityFinish && instance.needRestartMainActivityAfterExitingProcess

        const val CHANNEL_ID_DOWNLOADS: String = "downloads"
        const val MAIN_PREFS_NAME = "main.xml"
        val TAG = TVBro::class.simpleName
    }

    lateinit var threadPool: ThreadPoolExecutor
        private set

    lateinit var container: AppContainer
        private set

    private var needToExitProcessAfterMainActivityFinish = false
    private var needRestartMainActivityAfterExitingProcess = false
    override fun onCreate() {
        Log.i(TAG, "onCreate")
        super.onCreate()

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            //we need this since when targetSdkVersion >= 33 then
            //deprecated WebSettingsCompat.setForceDark stops working on android 9 and below
            applicationInfo.targetSdkVersion = 32
        }

        instance = this
        if (AppProcesses.currentKind(this) == AppProcesses.Kind.OTHER) {
            //a process of GeckoView: nothing of the app runs there (an isolated one may not even read prefs),
            //and each of them would load its own ad blocker and update its lists
            Log.i(TAG, "onCreate: not a process of the app, nothing to initialize")
            return
        }
        container = AppContainer(this)

        AppContext.init(this, Config(getSharedPreferences(MAIN_PREFS_NAME, MODE_PRIVATE),
            getSharedPreferences(Config.CREDENTIALS_PREFS_NAME, MODE_PRIVATE)))

        NetworkSetup.start(AppContext.provideConfig())
        //before anything can load WebView (only files, also harmless in the GeckoView app)
        WebViewProfiles.deleteDataDirectoriesOfProcesses(this)

        DefaultSearchEngine.applyOnce(AppContext.provideConfig(), this)

        val maxThreadsInOfflineJobsPool =Runtime.getRuntime().availableProcessors()
        threadPool = ThreadPoolExecutor(0, maxThreadsInOfflineJobsPool, 20,
                TimeUnit.SECONDS, ArrayBlockingQueue(maxThreadsInOfflineJobsPool))

        initWebEngineStuff()
        initPageZooms()
        WebEngineFactory.visitedLinks = container.visitedLinks

        clearUpdateFilesAfterAppUpdate()

        initNotificationChannels()

        ActiveModelsRepository.init(this)

        when (AppContext.provideConfig().theme.value) {
            Config.Theme.BLACK -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            Config.Theme.WHITE -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }

        registerActivityLifecycleCallbacks(this)
    }

    private fun clearUpdateFilesAfterAppUpdate() {
        val config = AppContext.provideConfig()
        if (config.appVersionCodeMark == BuildConfig.VERSION_CODE) return
        Log.i(TAG, "App version code changed from ${config.appVersionCodeMark} to ${BuildConfig.VERSION_CODE}")
        config.appVersionCodeMark = BuildConfig.VERSION_CODE
        container.appScope.launch(Dispatchers.IO) {
            UpdateChecker.clearTempFilesIfAny(this@TVBro)
        }
    }

    /**
     * Starts what only the browser needs, when its activity is created first: the ad blocker (its engine file,
     * the updates of its lists) and the site filter, which the engines of all tabs ask. Not when the app starts: the launcher reads the
     * posters of the home screen channels, a download tile opens a file, the download service runs, without the
     * browser. The lists are not updated in unit tests (Robolectric).
     */
    fun startBrowser() {
        if (WebEngineFactory.adBlocker != null) return
        val config = AppContext.provideConfig()
        container.adBlock.start(scheduleUpdates = Build.FINGERPRINT != "robolectric")
        //the site settings of the profile shown
        WebEngineFactory.adBlocker = AppEngineAdBlocker(container.adBlock, { container.data.hostConfigs }, config)
        //the lists of sites of the kids profile, downloaded only while it is on
        container.siteFilter.start(scheduleUpdates = Build.FINGERPRINT != "robolectric")
        val lists = container.siteFilter
        val siteFilter = AppSiteFilter({ lists.filter }, { lists.mask }, { lists.allowedOnly }, { container.data.hostConfigs },
            { container.publicSuffixList })
        WebEngineFactory.siteFilter = siteFilter
        //the app itself does not ask a site of the lists for its icon (one only not allowed yet keeps its icon on the
        //home page)
        FaviconsPool.isBlocked = { host -> siteFilter.check(Uri.parse("https://$host/"), true, null)?.category != null }
    }

    /**
     * The scripts of pages ask for the zoom of their host (see PageZoom), once per page: the repository is taken
     * each time, it is made again when tests replace the database
     */
    private fun initPageZooms() {
        WebEngineFactory.pageZooms = EnginePageZooms { url ->
            val uri = Uri.parse(url)
            val host = uri.host
            if ((uri.scheme != "http" && uri.scheme != "https") || host.isNullOrEmpty()) PageZoom.DEFAULT
            else container.data.hostConfigs.pageZoomSetting(host) ?: PageZoom.DEFAULT
        }
    }

    private fun initWebEngineStuff() {
        Log.i(TAG, "initWebEngineStuff")

        //the engine of this variant of the app registers itself in WebEngineFactory
        try {
            Class.forName(BuildConfig.WEB_ENGINE_CLASS)
        } catch (e: ClassNotFoundException) {
            throw AssertionError(e)
        }

        val cookieManager = CookieManager()
        CookieHandler.setDefault(cookieManager)
        FaviconsPool.databaseDelegate = object : FaviconsPool.DatabaseDelegate {
            override suspend fun findFavicon(host: String): String? =
                container.data.hostConfigs.find(host)?.favicon

            override suspend fun setFavicon(host: String, fileName: String) {
                container.data.hostConfigs.setFavicon(host, fileName)
            }
        }
    }

    private fun initNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = getString(R.string.downloads)
            val descriptionText = getString(R.string.downloads_notifications_description)
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID_DOWNLOADS, name, importance)
            channel.description = descriptionText
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {
        Log.i(TAG, "onActivityDestroyed: " + activity.javaClass.simpleName)
        if (needToExitProcessAfterMainActivityFinish && activity is MainActivity) {
            container.appScope.launch {
                //tabs state saved on activity pause should not be lost
                container.tabWrites.awaitPending()
                Log.i(TAG, "onActivityDestroyed: exiting process")
                if (needRestartMainActivityAfterExitingProcess) {
                    Log.i(TAG, "onActivityDestroyed: restarting main activity")
                    val intent = Intent(this@TVBro, MainActivity::class.java)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    startActivity(MainActivity.markSameSession(intent))
                }
                exitProcess(0)
            }
        }
    }
}
