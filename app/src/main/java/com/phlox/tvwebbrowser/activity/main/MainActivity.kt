package com.phlox.tvwebbrowser.activity.main

import android.Manifest
import android.app.ActivityOptions
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.TVBro
import com.phlox.tvwebbrowser.send.LegacySync
import com.phlox.tvwebbrowser.send.SendSettings
import com.phlox.tvwebbrowser.channels.HomeChannels
import com.phlox.tvwebbrowser.profile.KidsProfileData
import com.phlox.tvwebbrowser.profile.PinDialog
import com.phlox.tvwebbrowser.profile.ProfileChooserDialog
import com.phlox.tvwebbrowser.profile.kidsTitle
import com.phlox.tvwebbrowser.profile.ProfileLock
import com.phlox.tvwebbrowser.profile.ProfilePolicy
import com.phlox.tvwebbrowser.utils.ActivityResults
import com.phlox.tvwebbrowser.browser.sitefilter.AppSiteFilter
import com.phlox.tvwebbrowser.browser.ActionOrigin
import com.phlox.tvwebbrowser.browser.BackgroundTabs
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.browser.BrowserCommands
import com.phlox.tvwebbrowser.browser.BrowserController
import com.phlox.tvwebbrowser.browser.BrowserUiEvent
import com.phlox.tvwebbrowser.browser.BrowsingDataChoice
import com.phlox.tvwebbrowser.activity.main.view.ClearBrowsingDataDialog
import com.phlox.tvwebbrowser.webengine.DataProfile
import com.phlox.tvwebbrowser.browser.DownloadItem
import com.phlox.tvwebbrowser.browser.DownloadsModel
import com.phlox.tvwebbrowser.browser.UrlInputResolver
import com.phlox.tvwebbrowser.model.HostConfig
import com.phlox.tvwebbrowser.model.BrowserTab
import com.phlox.tvwebbrowser.singleton.shortcuts.ShortcutMgr
import com.phlox.tvwebbrowser.utils.BackNavigationEventsAdapter
import com.phlox.tvwebbrowser.utils.JoystickDpadRouter
import com.phlox.tvwebbrowser.utils.KeyboardArrows
import com.phlox.tvwebbrowser.utils.OverlayBackInvokedCallback
import com.phlox.tvwebbrowser.utils.Utils
import com.phlox.tvwebbrowser.utils.VoiceSearchHelper
import com.phlox.tvwebbrowser.utils.launchForResult
import com.phlox.tvwebbrowser.utils.activemodel.ActiveModelsRepository
import com.phlox.tvwebbrowser.utils.sameDay
import com.phlox.tvwebbrowser.utils.themeColor
import com.phlox.tvwebbrowser.webengine.DownloadRequest
import com.phlox.tvwebbrowser.webengine.SiteView
import com.phlox.tvwebbrowser.player.PictureInPicturePlayback
import com.phlox.tvwebbrowser.webengine.MediaCommand
import com.phlox.tvwebbrowser.webengine.SiteDataKind
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import com.phlox.tvwebbrowser.webengine.EngineUiHost
import com.phlox.tvwebbrowser.widgets.cursor.CursorDrawerDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * The browser screen. It owns what does not depend on the look of the screen (the browser core,
 * intents, navigation, incognito, downloads, keys and Back) and leaves the look to a [BrowserShell].
 */
class MainActivity : AppCompatActivity(), BrowserShell.Host {
    companion object {
        private val TAG = MainActivity::class.java.simpleName
        /** The actions of keys that open a panel, a screen or another space: none over a video (see [perform]) */
        private val KEY_LOCKED_BY_VIDEO = setOf(BrowserAction.SITE_SETTINGS, BrowserAction.PAGE_VIDEOS,
            BrowserAction.BOOKMARKS, BrowserAction.DOWNLOADS, BrowserAction.BOOKMARK_PAGE, BrowserAction.HISTORY,
            BrowserAction.SEND_TO_TV, BrowserAction.SETTINGS, BrowserAction.INCOGNITO, BrowserAction.SWITCH_PROFILE)
        /**
         * When the app itself started the activity (it restarts), by [SystemClock.elapsedRealtime]: the user was
         * just there, so a fresh process does not lock the main profile
         */
        private const val KEY_SESSION_TIME = "session_time"
        private const val SESSION_TIME_VALID_MS = 60_000L
        /** The start of this process was looked at ([ProfileLock.onColdStart]) */
        private var coldStartHandled = false
        /** The space the models of the browser activity were made for */
        private var modelsSpace: BrowserSpace? = null

        /** Marks the [intent] as one the app starts its browser activity with (see [KEY_SESSION_TIME]) */
        fun markSameSession(intent: Intent): Intent = intent.putExtra(KEY_SESSION_TIME, SystemClock.elapsedRealtime())

        private fun isSameSession(intent: Intent?): Boolean {
            val time = intent?.getLongExtra(KEY_SESSION_TIME, -1L) ?: -1L
            //an intent restored after a reboot holds a time of the boot before
            return time >= 0 && SystemClock.elapsedRealtime() - time in 0..SESSION_TIME_VALID_MS
        }
        /** Open the downloads (the notification of the download service) */
        const val KEY_SHOW_DOWNLOADS = "show_downloads"
        /** With [KEY_SHOW_DOWNLOADS]: the download to focus */
        const val KEY_DOWNLOAD_ID = "download_id"
        /** The picture-in-picture window of the built-in player was expanded: its video goes on in the browser */
        const val KEY_SHOW_PIP_PLAYER = "show_pip_player"
        /** A tile of the tabs channel of the TV home screen: the tab to show (its url is the data) */
        private const val EXTRA_TAB_ID = "channel_tab_id"
        /**
         * A tile of the bookmarks channel: a tab that shows the url already (engines may add a slash at its end)
         * is shown instead of a new one
         */
        private const val EXTRA_REUSE_TAB = "channel_reuse_tab"

        fun showDownloadsIntent(context: Context, focusId: Long? = null): Intent =
            Intent(context, MainActivity::class.java).putExtra(KEY_SHOW_DOWNLOADS, true).apply {
                if (focusId != null) putExtra(KEY_DOWNLOAD_ID, focusId)
            }

        fun channelBookmarkIntent(context: Context, url: String): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(url), context, MainActivity::class.java).putExtra(EXTRA_REUSE_TAB, true)

        fun channelTabIntent(context: Context, tabId: Long, url: String): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(url), context, MainActivity::class.java).putExtra(EXTRA_TAB_ID, tabId)

    }

    private lateinit var uiMode: UiMode
    private lateinit var shell: BrowserShell
    override lateinit var controller: BrowserController
    override lateinit var settingsModel: SettingsModel
    private lateinit var autoUpdateModel: AutoUpdateModel
    private lateinit var uiHandler: Handler
    private var isFullscreen: Boolean = false
        set(value) {
            field = value
            fullscreenBackCallback.isEnabled = value
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val overlayBack = fullscreenOverlayBack ?: OverlayBackInvokedCallback(onBackInvokedDispatcher) {
                    backNavigationEventsAdapter.dispatchSystemBackNavigationEvent()
                }.also { fullscreenOverlayBack = it }
                overlayBack.setRegistered(value)
            }
        }
    /** Back of a fullscreen page goes to the back callbacks of the screen, not to the fullscreen view of WebView */
    private var fullscreenOverlayBack: OverlayBackInvokedCallback? = null
    protected val config = AppContext.provideConfig()
    /**
     * What this activity shows ([wantedSpace] when it was created). Another space takes the screen in a new
     * activity ([switchSpace]), so the browser core, the engine views and all the models of this one go with it.
     */
    private var space = BrowserSpace.MAIN
    /** Another activity is taking the screen for another space ([switchSpace]) */
    private var switchingSpace = false
    private val profileLock by lazy { ProfileLock.get(this) }
    private val policy: ProfilePolicy get() = ProfilePolicy.current
    private val voiceSearchHelper = VoiceSearchHelper(this) { icon, message -> shell.showMessage(icon, message) }
    private val downloadLauncher = DownloadLauncher(this,
        onFolderUnavailable = { shell.showMessage(R.drawable.ic_warning, getString(R.string.download_folder_unavailable)) }
    ) { shell.onDownloadStarted(it) }
    var openUrlInExternalAppDialog: AlertDialog? = null
    private var tabsLoaded = false
    /** The PIN dialog of a block page of the site filter is shown */
    private var askingToAllowSite = false
    /** Url to open that arrived before the tabs were loaded */
    private var pendingIntent: Intent? = null

    override val activity: AppCompatActivity get() = this

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        //the kids profile is of the TV interface only
        uiMode = UiModeSelector.select(this, config.interfaceMode)
        if (!coldStartHandled) {
            coldStartHandled = true
            //the device was switched off, or the system ended the process (asking who is watching is in onResume)
            if (!isSameSession(intent)) profileLock.onColdStart()
        }
        val wanted = wantedSpace()
        //an incognito session that the kids profile ended, or one the engine can not keep apart any more
        if (wanted != BrowserSpace.INCOGNITO && config.incognitoMode) dropIncognitoTabs()
        space = wanted
        //before the models: they take the data of the profile shown. Those of another space (the system destroyed
        //the activity while another space came to be wanted) go
        if (modelsSpace != null && modelsSpace != wanted) ActiveModelsRepository.releaseAll()
        modelsSpace = wanted
        AppContext.kidsProfile = wanted == BrowserSpace.KIDS
        Log.d(TAG, "onCreate space: $space")

        TVBro.instance.startBrowser()
        //the filter of the kids profile is in memory only while it is shown
        TVBro.container.siteFilter.setShown(wanted == BrowserSpace.KIDS)
        ActivityResults.reset()
        AppSettingsStore.rememberStartupValues(config)
        lifecycleScope.launch(Dispatchers.IO) { LegacySync.drop(applicationContext, SendSettings(applicationContext, config.prefs)) }
        settingsModel = ActiveModelsRepository.get(SettingsModel::class, this)
        controller = ActiveModelsRepository.get(BrowserController::class, this)
        autoUpdateModel = ActiveModelsRepository.get(AutoUpdateModel::class, this)
        uiHandler = Handler(Looper.getMainLooper())
        shell = when (uiMode) {
            UiMode.TV -> TvShell(this)
            UiMode.PHONE -> PhoneShell(this)
        }
        requestedOrientation = shell.screenOrientation
        setContentView(shell.root)
        controller.viewHost = tabViewHost
        controller.interfaceSiteView = if (uiMode == UiMode.TV) SiteView.TABLET else SiteView.MOBILE

        config.theme.subscribe(this.lifecycle, false) {
            when (it) {
                Config.Theme.BLACK -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                Config.Theme.WHITE -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            }
            WebEngineFactory.onThemeSettingUpdated(it)
        }

        settingsModel.keepScreenOn.subscribe(this.lifecycle) {
            if (it) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        lifecycleScope.launch {
            controller.homePageLinks.links.collect {
                Log.i(TAG, "homePageLinks updated")
                val currentUrl = controller.currentTab.value?.url ?: return@collect
                if (Config.HOME_PAGE_URL == currentUrl) {
                    controller.currentTab.value?.webEngine?.reload()
                }
            }
        }

        lifecycleScope.launch {
            controller.currentTabState.collect { shell.render(it) }
        }
        lifecycleScope.launch {
            ActiveModelsRepository.get(DownloadsModel::class, this@MainActivity).inProgress
                .collect { downloadLauncher.onDownloadsInProgress(it) }
        }
        lifecycleScope.launch {
            controller.uiEvents.collect { onBrowserUiEvent(it) }
        }

        onBackPressedDispatcher.addCallback(onBackPressedCallback)
        shell.registerBackCallbacks(screenBackDispatcher, fullscreenBackCallback)
        //highest priority: Back cancels the voice input in progress
        screenBackDispatcher.addCallback(this, voiceSearchHelper.backCallback)

        loadState()
    }

    /** The choice of the profile shown ([askWhoIsWatching]) */
    private var whoIsWatchingDialog: AlertDialog? = null

    /**
     * The browser comes to the screen after the lock delay locked the main profile (also when the process starts,
     * [ProfileLock.onColdStart]; never while only the user locks it): the choice of the profile, if
     * [ProfileLock.askWhoIsWatching]. The one shown stays (the main one asks for the PIN, [switchProfile]); the tabs
     * of the profile shown load meanwhile. A link that came with the start opens in the profile shown before the
     * choice. Called in [onResume] of the activity that shows the space the browser is to be in, as the lock makes
     * another activity take the screen.
     */
    private fun askWhoIsWatching() {
        //taken in any case, so a flag of a shell without the kids profile does not wait for another one
        if (!profileLock.takeWhoIsWatching() || !kidsProfileEnabled) return
        //it was left open and the browser came back later
        if (whoIsWatchingDialog?.isShowing == true) return
        whoIsWatchingDialog = ProfileChooserDialog.show(this, profileLock.kidsTitle(this)) { main ->
            whoIsWatchingDialog = null
            if (isFinishing || switchingSpace) return@show
            if (main != (space != BrowserSpace.KIDS)) switchProfile()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkStateChanged()
        override fun onLost(network: Network) = onNetworkStateChanged()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            onNetworkStateChanged()

        //called on a ConnectivityManager thread, often with no actual changes
        private fun onNetworkStateChanged() {
            val connected = Utils.isNetworkConnected(this@MainActivity)
            if (connected == networkConnected) return
            networkConnected = connected
            uiHandler.post { controller.currentTab.value?.webEngine?.setNetworkAvailable(connected) }
        }
    }

    @Volatile
    private var networkConnected: Boolean? = null

    private fun updateNetworkAvailability() {
        val connected = Utils.isNetworkConnected(this)
        networkConnected = connected
        controller.currentTab.value?.webEngine?.setNetworkAvailable(connected)
    }

    override fun closeWindow() {
        Log.d(TAG, "closeWindow")
        lifecycleScope.launch {
            if (space == BrowserSpace.INCOGNITO) endIncognito()
            finish()
        }
    }

    override val downloadCommands = object : DownloadsNavigator.Commands {
        /** Repeated and resumed downloads get the cookies and the user agent of the current tab */
        private val engine get() = controller.currentTab.value?.takeIf { it.isWebEngineCreated }?.webEngine

        override fun pause(id: Long) = downloadLauncher.pause(id)

        override fun resume(item: DownloadItem) = downloadLauncher.resume(item, engine?.getCookies(item.url))

        override fun cancel(id: Long) = downloadLauncher.cancel(id)

        override fun downloadAgain(item: DownloadItem) {
            val engine = engine
            downloadLauncher.downloadAgain(item, engine?.userAgentString, engine?.getCookies(item.url))
        }

        override suspend fun remove(ids: List<Long>) = TVBro.container.mainData.downloads.delete(ids)

        override fun onScreenShown(shown: Boolean) = downloadLauncher.onScreenShown(shown)
    }

    /** Opens the settings of the shell at the [category] (the update dialog opens About) */
    fun showSettings(category: SettingsNavigator.Category? = null) {
        if (!policy.settings) return
        shell.showSettings(category)
    }

    override val kidsProfileEnabled: Boolean get() = kidsProfileAvailable && profileLock.enabled

    override val kidsProfileAvailable: Boolean
        get() = uiMode == UiMode.TV && WebEngineFactory.supportsKidsProfile()

    /** Where the browser is to be now: the kids profile unless its PIN was entered, else incognito or not */
    private fun wantedSpace(): BrowserSpace {
        if (kidsProfileAvailable && profileLock.kidsActive) return BrowserSpace.KIDS
        //never on while the kids profile is shown: leaving it goes to the main profile
        return if (config.incognitoMode && WebEngineFactory.supportsIncognito()) BrowserSpace.INCOGNITO else BrowserSpace.MAIN
    }

    /**
     * Deletes the tabs of an incognito session that ended without its activity: the kids profile took the screen
     * when the process started, or the engine no longer keeps the incognito data apart. The data of its pages
     * are deleted by the engine too (WebView deletes the profile of the incognito mode when it starts out of it).
     */
    private fun dropIncognitoTabs() {
        config.incognitoMode = false
        val app = applicationContext
        val container = TVBro.container
        container.tabWrites.enqueue {
            val data = container.mainData
            val tabs = data.tabs.load(incognito = true)
            data.tabs.deleteAll(incognito = true)
            withContext(Dispatchers.IO) {
                for (tab in tabs) container.mainTabFiles.removeFiles(tab.wvStateFileName, tab.thumbnailHash)
            }
            try {
                WebEngineFactory.clearIncognitoData(app)
            } catch (e: Exception) {
                Log.e(TAG, "dropIncognitoTabs", e)
            }
        }
    }

    /**
     * Leaving the incognito mode in its activity: its tabs are closed (their rows and files deleted, their engines
     * destroyed) and the engine deletes the data of their pages
     */
    private suspend fun endIncognito() {
        controller.onCloseAllTabs().join()
        controller.currentTab.value = null
        try {
            WebEngineFactory.clearIncognitoData(this)
        } catch (e: Exception) {
            Log.e(TAG, "endIncognito", e)
        }
        config.incognitoMode = false
    }

    /** Goes to the space the browser is to be in; @return false if this activity shows it */
    private fun routeToWantedSpace(forward: Intent? = null): Boolean {
        if (switchingSpace) return true
        val wanted = wantedSpace()
        if (wanted == space) return false
        switchSpace(wanted, forward)
        return true
    }

    /**
     * Another space takes the screen, in a new activity of this process: the tabs of this one are saved (those of
     * the incognito mode deleted, [endIncognito]), all the models are released, so the browser core and the engine
     * views go with them, and the new activity takes the data of its profile ([AppContext.kidsProfile]). [forward]:
     * an intent that came while another space was wanted (a link of another app), handled there.
     */
    private fun switchSpace(target: BrowserSpace, forward: Intent? = null) {
        if (switchingSpace) return
        Log.d(TAG, "switchSpace: $space -> $target")
        switchingSpace = true
        shell.showBusy(true)
        //its video is of this space
        PictureInPicturePlayback.end()
        controller.onActivityPause()
        val leavingIncognito = space == BrowserSpace.INCOGNITO && target != BrowserSpace.INCOGNITO
        val app = applicationContext
        TVBro.container.appScope.launch {
            if (leavingIncognito) endIncognito()
            TVBro.container.tabWrites.awaitPending()
            ActiveModelsRepository.releaseAll()
            val intent = if (forward != null) Intent(forward).setClass(app, MainActivity::class.java)
                else Intent(app, MainActivity::class.java)
            //a new instance: this one is finishing, so the singleTask activity is not reused
            finish()
            startActivity(intent, ActivityOptions.makeCustomAnimation(app, 0, 0).toBundle())
        }
    }

    override fun switchProfile() {
        if (!kidsProfileEnabled) return
        if (space == BrowserSpace.KIDS) {
            PinDialog.ask(this, getString(R.string.profile_main)) { right ->
                if (right) {
                    profileLock.enterMain()
                    routeToWantedSpace()
                }
            }
        } else {
            profileLock.enterKids()
            routeToWantedSpace()
        }
    }

    override fun toggleSiteAdBlock() {
        val tab = controller.currentTab.value ?: return
        controller.setSiteAdBlock(tab, !controller.currentTabState.value.adBlockEnabled)
    }

    override fun choosePopupBlockLevel() {
        lifecycleScope.launch {
            val tab = controller.currentTab.value ?: return@launch
            val currentHostConfig = controller.loadHostConfig(tab)
            val currentBlockPopupsLevelValue = currentHostConfig?.popupBlockLevel ?: HostConfig.DEFAULT_BLOCK_POPUPS_VALUE
            val hostName = currentHostConfig?.hostName ?: controller.currentTabState.value.host
            AlertDialog.Builder(this@MainActivity)
                .setTitle(getString(R.string.block_popups_s, hostName))
                .setSingleChoiceItems(R.array.popup_blocking_level, currentBlockPopupsLevelValue) { dialog, itemId ->
                    lifecycleScope.launch {
                        controller.changePopupBlockingLevel(itemId, tab)
                        dialog.dismiss()
                    }
                }
                .show()
        }
    }

    override fun chooseSiteView() {
        val tab = controller.currentTab.value ?: return
        val state = controller.currentTabState.value
        if (state.host.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.site_view_s, state.host))
            .setSingleChoiceItems(R.array.site_views, siteViewPosition(state.siteView)) { dialog, position ->
                controller.setSiteView(tab, SITE_VIEWS[position])
                dialog.dismiss()
            }
            .show()
    }

    override fun clearSiteData() {
        val tab = controller.currentTab.value ?: return
        val host = controller.currentTabState.value.host
        if (host.isEmpty()) return
        val kinds = listOf(SiteDataKind.COOKIES, SiteDataKind.STORAGE, SiteDataKind.CACHE)
        val labels = listOf(getString(R.string.clear_site_data_cookies),
            getString(R.string.clear_site_data_storage), getString(R.string.clear_site_data_cache))
        val checked = BooleanArray(kinds.size) { true }
        showClearDialog(getString(R.string.clear_site_data_title, host), labels, checked,
            getString(R.string.clear_site_data_keeps)) {
            val chosen = kinds.filterIndexed { i, _ -> checked[i] }.toSet()
            lifecycleScope.launch {
                try {
                    controller.clearSiteData(tab, chosen)
                } catch (e: Exception) {
                    Log.e(TAG, "clearSiteData", e)
                    Utils.showToast(this@MainActivity, R.string.clear_site_data_failed)
                }
            }
        }
    }

    override fun clearBrowsingData(onCleared: () -> Unit) {
        //the kids profile deletes no history and reaches no data of the other profiles
        if (refusedByProfile(policy.deleteHistory)) return
        lifecycleScope.launch {
            //the kids profile while it has data (its database would be created by asking it)
            val kids = kidsProfileAvailable && withContext(Dispatchers.IO) { KidsProfileData.exists(applicationContext) }
            val shown = if (space == BrowserSpace.INCOGNITO) DataProfile.INCOGNITO else DataProfile.MAIN
            val profiles = listOfNotNull(DataProfile.MAIN, DataProfile.KIDS.takeIf { kids },
                DataProfile.INCOGNITO.takeIf { shown == DataProfile.INCOGNITO })
            val choice = BrowsingDataChoice(profiles, WebEngineFactory::browsingDataClearing, config.clearBrowsingDataKinds)
            val notes = ArrayList<String>()
            if (choice.hasLinks) notes += getString(R.string.clear_browsing_data_together)
            if (DataProfile.INCOGNITO in profiles) notes += getString(R.string.clear_browsing_data_incognito)
            ClearBrowsingDataDialog.show(this@MainActivity, choice, notes) {
                config.clearBrowsingDataKinds = choice.remembered()
                val chosen = choice.chosen()
                lifecycleScope.launch {
                    try {
                        controller.clearBrowsingData(chosen, shown)
                    } catch (e: Exception) {
                        Log.e(TAG, "clearBrowsingData", e)
                        Utils.showToast(this@MainActivity, R.string.clear_browsing_data_failed)
                        return@launch
                    }
                    onCleared()
                }
            }
        }
    }

    /**
     * Asks which of the [labels] to clear, [checked] at first, with the [note] (what stays) under the list;
     * [onClear] runs on Clear, which is enabled while something is checked. The dialog keeps [checked] up to date.
     */
    private fun showClearDialog(title: String, labels: List<String>, checked: BooleanArray, note: String,
                                onClear: () -> Unit) {
        val builder = AlertDialog.Builder(this)
        //a dialog with a list has no message: what stays goes under the list
        val padding = TypedValue().let {
            builder.context.theme.resolveAttribute(androidx.appcompat.R.attr.dialogPreferredPadding, it, true)
            TypedValue.complexToDimensionPixelSize(it.data, resources.displayMetrics)
        }
        val noteView = TextView(builder.context, null, 0, R.style.Widget_TVBro_Text_Body).apply {
            text = note
            setTextColor(context.themeColor(R.attr.tbColorDsInk))
            setPaddingRelative(padding, padding / 3, padding, 0)
        }
        val dialog = builder
            .setTitle(title)
            .setMultiChoiceItems(labels.toTypedArray<CharSequence>(), checked) { d, _, _ ->
                (d as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = checked.any { it }
            }
            .setView(noteView)
            .setPositiveButton(R.string.clear) { _, _ -> onClear() }
            .setNegativeButton(R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = checked.any { it }
    }

    override fun download(request: DownloadRequest) {
        if (refusedByProfile(policy.downloads)) return
        downloadLauncher.download(request)
    }

    override suspend fun receiveDownload(request: DownloadRequest) =
        if (policy.downloads && policy.sendToTv) downloadLauncher.receive(request) else null

    /** Tells the user that the kids profile does not do it; @return true when it is refused */
    private fun refusedByProfile(allowed: Boolean): Boolean {
        if (allowed) return false
        shell.showMessage(R.drawable.ic_lock, getString(R.string.profile_not_available))
        return true
    }

    override fun copyToClipboard(url: String) = TabUiHost.copyToClipboard(this, url)

    override val commands: BrowserCommands = object : BrowserCommands {
        override fun perform(action: BrowserAction, origin: ActionOrigin) {
            //the panels, screens and other spaces keys open: not over a video in fullscreen or in the player, where
            //keys are pressed by habit (as the tab actions)
            if (origin == ActionOrigin.KEY && action in KEY_LOCKED_BY_VIDEO && tabsLocked()) return
            if (shell.performAction(action, origin)) return
            when (action) {
                BrowserAction.NAVIGATE_BACK -> goBack()
                BrowserAction.NAVIGATE_FORWARD -> controller.goForward()
                BrowserAction.NAVIGATE_HOME -> navigate(settingsModel.homePage)
                BrowserAction.REFRESH_PAGE -> controller.reload()
                BrowserAction.STOP_LOADING -> controller.stopLoading()
                BrowserAction.VOICE_SEARCH -> initiateVoiceSearch()
                BrowserAction.FIND_IN_PAGE -> shell.showFindInPage()
                BrowserAction.PAGE_UP -> scrollPage(up = true)
                BrowserAction.PAGE_DOWN -> scrollPage(up = false)
                //also over a page in fullscreen, where Back leaves the mode too (the shell refuses it over the video)
                BrowserAction.DIRECT_NAVIGATION -> shell.toggleDirectNavigation()
                BrowserAction.CLICK -> shell.clickAtCursor()
                BrowserAction.NEW_TAB -> if (!tabsLocked()) shell.openNewTab()
                BrowserAction.CLOSE_TAB -> closeTab()
                BrowserAction.NEXT_TAB -> switchTab(1)
                BrowserAction.PREVIOUS_TAB -> switchTab(-1)
                BrowserAction.PLAY_PAUSE -> if (!mediaCommand(MediaCommand.TOGGLE)) controller.togglePlayback()
                BrowserAction.MEDIA_STOP -> if (!mediaCommand(MediaCommand.STOP)) controller.stopPlayback()
                BrowserAction.MEDIA_REWIND -> if (!mediaCommand(MediaCommand.REWIND)) controller.rewind()
                BrowserAction.MEDIA_FAST_FORWARD ->
                    if (!mediaCommand(MediaCommand.FAST_FORWARD)) controller.fastForward()
                BrowserAction.CLEAR_BROWSING_DATA -> clearBrowsingData()
                BrowserAction.CLOSE_APP -> closeWindow()
                BrowserAction.INCOGNITO -> toggleIncognitoMode()
                BrowserAction.SETTINGS -> shell.showSettings()
                BrowserAction.SWITCH_PROFILE -> switchProfile()
                //the panels and screens of a shell: one that has none leaves them
                BrowserAction.SITE_SETTINGS, BrowserAction.PAGE_VIDEOS, BrowserAction.BOOKMARKS,
                BrowserAction.DOWNLOADS, BrowserAction.BOOKMARK_PAGE, BrowserAction.HISTORY,
                BrowserAction.SEND_TO_TV -> {}
            }
        }

        //the shell may ask while it is created, before it is the shell of the activity
        override fun isAvailable(action: BrowserAction): Boolean =
            (!::shell.isInitialized || shell.supportsAction(action)) && when (action) {
                BrowserAction.DOWNLOADS -> policy.downloads
                BrowserAction.INCOGNITO -> policy.incognito
                BrowserAction.SEND_TO_TV -> policy.sendToTv
                BrowserAction.SETTINGS -> policy.settings
                BrowserAction.CLEAR_BROWSING_DATA -> policy.deleteHistory
                BrowserAction.SWITCH_PROFILE -> kidsProfileEnabled
                //Fire TV has no voice input for apps
                BrowserAction.VOICE_SEARCH -> !Utils.isFireTV(this@MainActivity)
                else -> true
            }

        /** No history left: the shell decides (the TV bar opens or closes) */
        private fun goBack() {
            if (controller.goBack()) {
                return
            }
            shell.onNoBackHistory()
        }

        /** The built-in player, then its picture-in-picture window over the browser, before the page */
        private fun mediaCommand(command: MediaCommand): Boolean =
            shell.onMediaCommand(command) || PictureInPicturePlayback.mediaCommand(command)

        /**
         * The tabs and the page stay while a video is in fullscreen or in the player: the channel keys of a
         * remote are pressed by habit while watching
         */
        private fun tabsLocked() = isFullscreen || shell.takesDpad()

        /**
         * Both engines page on the Page Up and Down keys, so the key goes to the focused view as one of a
         * keyboard does (past the shortcuts, so a binding of the key itself does not loop)
         */
        private fun scrollPage(up: Boolean) {
            if (tabsLocked()) return
            val keyCode = if (up) KeyEvent.KEYCODE_PAGE_UP else KeyEvent.KEYCODE_PAGE_DOWN
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                window.superDispatchKeyEvent(KeyEvent(now, now, action, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD))
            }
        }

        //no dialog over the video
        private fun clearBrowsingData() {
            if (tabsLocked()) return
            this@MainActivity.clearBrowsingData {
                shell.showMessage(R.drawable.ic_check, getString(R.string.clear_browsing_data_done))
            }
        }

        private fun closeTab() {
            if (tabsLocked()) return
            val tab = controller.currentTab.value ?: return
            shell.showPage()
            controller.closeTab(tab)
        }

        private fun switchTab(offset: Int) {
            if (tabsLocked()) return
            val tabs = controller.tabsStates
            val index = tabs.indexOf(controller.currentTab.value)
            if (index == -1 || tabs.size < 2) return
            shell.showPage()
            controller.changeTab(tabs[Math.floorMod(index + offset, tabs.size)])
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        //a long press of B held while the activity closes must not go back in it later
        backNavigationEventsAdapter.consumeCurrentPress()
        //here properties can be uninitialized in case of wrong activity for incognito mode
        //detection and force activity restart in onCreate()
        if (::controller.isInitialized) {
            controller.onDetachActivity(tabViewHost)
        }
        super.onDestroy()
    }

    @SuppressLint("MissingSuperCall")
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        //the browser was away from the screen for too long: the main profile is locked, and the link opens in the
        //kids profile
        profileLock.onBackOnScreen()
        if (routeToWantedSpace(intent)) return
        if (intent.getBooleanExtra(KEY_SHOW_DOWNLOADS, false) && policy.downloads) {
            shell.showAllDownloads(intent.getLongExtra(KEY_DOWNLOAD_ID, 0L).takeIf { it > 0L })
        }
        if (intent.getBooleanExtra(KEY_SHOW_PIP_PLAYER, false) && policy.pictureInPicture) showPictureInPicturePlayer()
        if (intent.data != null) {
            if (tabsLoaded) {
                handleIntent(intent)
            } else {
                //the web engine is not initialized and the saved tabs are not loaded yet
                pendingIntent = intent
            }
        }
    }

    /** The video of the expanded picture-in-picture window goes on in the player of the shell, else it ends */
    private fun showPictureInPicturePlayer() {
        if (!shell.showPictureInPicturePlayer()) PictureInPicturePlayback.end()
    }

    private fun loadState() = lifecycleScope.launch(Dispatchers.Main) {
        Log.d(TAG, "loadState")
        WebEngineFactory.initialize(this@MainActivity, shell.tabsContainer)

        shell.showBusy(true)
        controller.loadState().join()

        if (!isActive) {
            return@launch
        }

        shell.showBusy(false)

        if (intent.data == null) {
            controller.selectStartTab()
        } else {
            handleIntent(intent)
        }
        tabsLoaded = true
        pendingIntent?.let {
            pendingIntent = null
            handleIntent(it)
        }

        shell.onTabsLoaded()
        if (intent.getBooleanExtra(KEY_SHOW_DOWNLOADS, false) && policy.downloads) {
            shell.showAllDownloads(intent.getLongExtra(KEY_DOWNLOAD_ID, 0L).takeIf { it > 0L })
        }
        //the window of the player was expanded after this activity had been destroyed
        if (intent.getBooleanExtra(KEY_SHOW_PIP_PLAYER, false) && policy.pictureInPicture) showPictureInPicturePlayer()
        if (policy.appUpdates && autoUpdateModel.needAutoCheckUpdates &&
            autoUpdateModel.updateChecker.versionCheckResult == null &&
                !autoUpdateModel.lastUpdateNotificationTime.sameDay(Calendar.getInstance())) {
            autoUpdateModel.checkUpdate(false){
                if (autoUpdateModel.updateChecker.hasUpdate()) {
                    autoUpdateModel.showUpdateDialogIfNeeded(this@MainActivity)
                }
            }
        }
    }

    private fun handleIntent(intent: Intent) {
        Log.d(TAG, "handleIntent: " + intent.data?.buildUpon()?.fragment(null)?.build())
        val url = intent.data.toString()
        //a tile of a home screen channel: the tab that is there already (the tabs of the channel are those
        //of the main profile, their ids mean nothing in another one)
        val tabId = if (policy.homeChannels) intent.getLongExtra(EXTRA_TAB_ID, 0L) else 0L
        val reuseUrl = if (intent.getBooleanExtra(EXTRA_REUSE_TAB, false)) url else null
        controller.tabsStates.firstOrNull {
            (tabId != 0L && it.id == tabId) || (reuseUrl != null && it.url.trimEnd('/') == reuseUrl.trimEnd('/'))
        }?.let {
            controller.changeTab(it)
            shell.showPage()
            return
        }
        if (intent.getBooleanExtra("com.phlox.tvwebbrowser.EXTRA_OPEN_IN_SAME_TAB", false) &&
            controller.tabsStates.isNotEmpty()) {
            if (controller.currentTab.value == null) {
                controller.changeTab(controller.tabsStates[0])
            }
            navigate(intent.data.toString())
            return
        }

        openInNewTab(intent.data.toString(), controller.tabsStates.size)
    }

    override fun openInNewTab(url: String, index: Int): BrowserTab? {
        val tab = controller.openInNewTab(url, index, navigateImmediately = true) ?: return null
        shell.showPage()
        return tab
    }

    private val tabViewHost = object : BrowserController.TabViewHost {
        override val tabsContainer: ViewGroup
            get() = shell.tabsContainer

        override fun createTabView(tab: BrowserTab): View? = createWebView(tab)

        override fun uiHost(tab: BrowserTab): EngineUiHost = TabUiHost(this@MainActivity, tab, controller,
            downloadLauncher, tabUiScreen)
    }

    private val tabUiScreen = object : TabUiHost.Screen {
        override val tabsContainer: ViewGroup
            get() = shell.tabsContainer

        override fun startVoiceSearch() = commands.perform(BrowserAction.VOICE_SEARCH)

        override fun openInNewTabAfterCurrent(url: String) = this@MainActivity.openInNewTabAfterCurrent(url)

        override fun showContextMenu(
            tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,
            baseUri: String?, linkUri: String?, srcUri: String?,
            title: String?, altText: String?, textContent: String?, x: Int, y: Int
        ) {
            shell.showContextMenu(tab, uiHost, cursorDrawer, baseUri, linkUri, srcUri, title, altText, textContent, x, y)
        }

        override fun onFullscreenChanged(fullscreen: Boolean) {
            isFullscreen = fullscreen
            shell.onFullscreenChanged(fullscreen)
            if (!fullscreen) {
                //the engine view may leave fullscreen by itself on BACK down (WebView does)
                backNavigationEventsAdapter.consumeCurrentPress()
            }
        }

        override fun onPageScrolled(scrollY: Int, dy: Int) = shell.onPageScrolled(scrollY, dy)
    }

    private fun openInNewTabAfterCurrent(url: String) {
        controller.openInNewTabAfterCurrent(url, navigateImmediately = true) ?: return
        shell.showPage()
    }

    private fun onBrowserUiEvent(event: BrowserUiEvent) {
        when (event) {
            BrowserUiEvent.LocalNetworkPermissionNeeded -> requestLocalNetworkPermission()
            is BrowserUiEvent.OpenInExternalApp ->
                if (!refusedByProfile(policy.externalApps)) {
                    TabUiHost.openInExternalApp(this, event.url) { title -> controller.onLinkOpenedInApp(event.url, title) }
                }
            is BrowserUiEvent.AskToOpenInExternalApp ->
                if (!refusedByProfile(policy.externalApps)) askUserAndOpenInExternalApp(event.url, event.intent)
            BrowserUiEvent.NoAppToOpenUrl ->
                Utils.showToast(applicationContext, getString(R.string.err_no_app_to_handle_url))
            is BrowserUiEvent.AskToAllowSite -> askToAllowSite(event.tab, event.url)
            else -> shell.onUiEvent(event)
        }
    }

    /** The PIN, then for how long the site of [url] is let in through the site filter */
    private fun askToAllowSite(tab: BrowserTab, url: String) {
        //one at a time: the button of the page may be pressed again meanwhile
        if (askingToAllowSite) return
        val host = Uri.parse(url).host ?: return
        askingToAllowSite = true
        //what is let in: the site, with its subdomains
        val site = (WebEngineFactory.siteFilter as? AppSiteFilter)?.siteOf(host) ?: host
        PinDialog.ask(this, getString(R.string.site_allow_title, site)) { right ->
            askingToAllowSite = false
            if (!right) return@ask
            val hour = 60 * 60 * 1000L
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.site_allow_title, site))
                .setItems(arrayOf(getString(R.string.site_allow_hour), getString(R.string.site_allow_always))) { _, which ->
                    controller.allowSite(tab, url, if (which == 0) System.currentTimeMillis() + hour else Long.MAX_VALUE)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun requestLocalNetworkPermission() {
        launchForResult(ActivityResultContracts.RequestPermission(), Manifest.permission.ACCESS_LOCAL_NETWORK) { granted ->
            if (granted) {
                val currentTab = controller.currentTab.value
                if (currentTab != null) {
                    navigate(currentTab.url)
                }
            } else {
                Utils.showToast(this, R.string.local_network_access_denied)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: BrowserTab): View? {
        val webView: View
        try {
            webView = tab.webEngine.getOrCreateView(this)
        } catch (e: Throwable) {
            e.printStackTrace()

            WebEngineFactory.onViewCreationFailed(this, e)
            return null
        }

        //the kids profile is not filled with what the system saved for its owner (addresses, cards)
        if (!policy.autofill && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        shell.onTabViewCreated(tab)

        return webView
    }

    override fun onTrimMemory(level: Int) {
        if (BackgroundTabs.unloadAllAt(level)) controller.trimMemory()
        super.onTrimMemory(level)
    }

    override fun onStart() {
        super.onStart()
        //the browser was away from the screen for too long: the main profile is locked
        //(another space takes the screen in onResume, after a link that came is given to onNewIntent)
        profileLock.onBackOnScreen()
        downloadLauncher.onActivityStarted()
    }

    override fun onStop() {
        super.onStop()
        downloadLauncher.onActivityStopped()
        //the browser left the screen, in any space (not for a picker it waits for, not to come back in another space)
        if (!switchingSpace && !isChangingConfigurations && !ActivityResults.awaited && !TVBro.restartsMainActivity) {
            profileLock.onLeftScreen()
        }
        if (!policy.homeChannels) return
        //the home screen shows now: its channels get what changed (the tabs once their files are written)
        val container = TVBro.container
        container.appScope.launch {
            container.tabWrites.awaitPending()
            HomeChannels.sync(applicationContext)
        }
    }

    override fun onResume() {
        super.onResume()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        updateNetworkAvailability()
        cm.registerDefaultNetworkCallback(networkCallback)
        //the main profile was locked while away (onStart); a link that came meanwhile went with onNewIntent
        if (routeToWantedSpace()) return
        controller.onActivityResume()
        askWhoIsWatching()
    }

    override fun onPause() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.unregisterNetworkCallback(networkCallback)
        controller.onActivityPause()
        super.onPause()
    }

    override fun navigate(url: String) {
        if (controller.currentTab.value == null) {
            //opening a new tab also shows it
            openInNewTab(url, 0)
        } else {
            controller.navigate(url)
        }
    }

    override fun search(text: String) {
        val url = UrlInputResolver.resolve(text, config.searchEngineURL.value)
        if (url == null) {
            Utils.showToast(this, R.string.error)
            return
        }
        navigate(url)
    }

    override fun toggleIncognitoMode() {
        if (switchingSpace) return
        if (space == BrowserSpace.INCOGNITO) {
            switchSpace(BrowserSpace.MAIN)
            return
        }
        if (refusedByProfile(policy.incognito)) return
        config.incognitoMode = true
        switchSpace(BrowserSpace.INCOGNITO)
    }

    val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            backNavigationEventsAdapter.dispatchSystemBackNavigationEvent()
        }
    }

    private val backNavigationEventsAdapter = BackNavigationEventsAdapter(
        onLongPressBack = {
            if (shell.takesLongBack() && !voiceSearchHelper.backCallback.isEnabled && !isSoftwareKeyboardVisible()) {
                ShortcutMgr.getInstance(this).handleLongBack(commands)
            } else {
                null
            }
        },
        mouseRightButtonBack = { config.mouseRightButtonBack },
        onEmulatedBackEvent = {
            Log.d(TAG, "onBackNavigation")
            if (!hideSoftwareKeyboardIfVisible()) {
                screenBackDispatcher.onBackPressed()
            }
        }
    )

    override val backEvents: BackNavigationEventsAdapter get() = backNavigationEventsAdapter

    /**
     * Back of this screen: each overlay has its callback here and enables it while it is shown.
     * Only [backNavigationEventsAdapter] (key, system and game controller back) feeds it;
     * the activity's own dispatcher has one always enabled callback that goes to the adapter.
     * The shell adds its callbacks ([BrowserShell.registerBackCallbacks]).
     */
    private val screenBackDispatcher = OnBackPressedDispatcher()

    private val fullscreenBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            controller.currentTab.value?.webEngine?.hideFullscreenView()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val localCallback = window.callback
        //the D-pad of a game controller (a hat) controls the video as the one of a remote does
        val joystickRouter = JoystickDpadRouter({ shell.takesDpad() }, localCallback::dispatchGenericMotionEvent)
        window.callback = object : Window.Callback by localCallback {
            override fun dispatchKeyEvent(keyEvent: KeyEvent): Boolean {
                //Log.d(TAG, "dispatchKeyEvent event: $keyEvent")
                val event = if (shell.keyboardArrowsLeaveTextFields) KeyboardArrows.asDpad(keyEvent, currentFocus) else keyEvent
                backNavigationEventsAdapter.dispatchKeyEvent(event)

                val keyCode = event.keyCode
                val keyCodeBackNavigation = keyCode == KeyEvent.KEYCODE_ESCAPE ||
                        keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_BACK
                if (keyCodeBackNavigation && isFullscreen) {
                    //the back callbacks decide (the video mode may take Back), not the fullscreen view of the engine;
                    //where the window gives Back to its callbacks, fullscreenOverlayBack does the same
                    return true
                }
                if (!keyCodeBackNavigation && shell.dispatchKeyEvent(event)) {
                    return true
                }
                if (!keyCodeBackNavigation && ShortcutMgr.getInstance(this@MainActivity).handle(event, commands,
                        typing = currentFocus?.onCheckIsTextEditor() == true,
                        passOn = { localCallback.dispatchKeyEvent(it) })) {
                    return true
                }

                return localCallback.dispatchKeyEvent(event)
            }

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                //Log.d(TAG, "dispatchGenericMotionEvent event: $event")
                if (backNavigationEventsAdapter.dispatchGenericMotionEvent(event)) {
                    return true
                }
                return joystickRouter.dispatch(event)
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                //a right click of a mouse that goes back does not reach the views
                if (backNavigationEventsAdapter.dispatchTouchEvent(event)) return true
                return localCallback.dispatchTouchEvent(event)
            }
        }
    }

    /**
     * When the IME is visible, the first back press should only dismiss it; this mirrors standard
     * Android behavior and avoids navigating away while the user is typing.
     *
     * @return true if the IME was visible and a hide was requested.
     */
    private fun hideSoftwareKeyboardIfVisible(): Boolean {
        if (!isSoftwareKeyboardVisible()) return false
        val view = currentFocus ?: window.decorView.rootView
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
        return true
    }

    private fun isSoftwareKeyboardVisible(): Boolean =
        ViewCompat.getRootWindowInsets(window.decorView.rootView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun initiateVoiceSearch() {
        shell.showPage()
        voiceSearchHelper.initiateVoiceSearch(object : VoiceSearchHelper.Callback {
            override fun onResult(text: String?) {
                if (text == null) {
                    voiceSearchHelper.showCanNotRecognize()
                    return
                }
                search(text)
                shell.showPage()
            }
        })
    }

    private fun askUserAndOpenInExternalApp(url: String, intent: Intent) {
        if (openUrlInExternalAppDialog != null) {
            return
        }
        openUrlInExternalAppDialog = AlertDialog.Builder(this)
            .setTitle(R.string.site_asks_to_open_unknown_url)
            .setMessage(getString(R.string.site_asks_to_open_unknown_url_message) + "\n\n" + url)
            .setPositiveButton(R.string.yes) { _, _ ->
                try {
                    startActivity(intent)
                } catch (e: Exception) {
                    e.printStackTrace()
                    Toast.makeText(this@MainActivity, R.string.external_app_open_error, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.no, null)
            .setOnDismissListener {
                openUrlInExternalAppDialog = null
            }
            .show()
    }
}
