package com.phlox.tvwebbrowser.activity.main

import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.TVBro
import com.phlox.tvwebbrowser.activity.main.view.ClearDownloadsDialog
import com.phlox.tvwebbrowser.activity.main.view.PhoneBar
import com.phlox.tvwebbrowser.activity.main.view.PhoneFindBar
import com.phlox.tvwebbrowser.activity.main.view.PhoneMenuSheet
import com.phlox.tvwebbrowser.activity.main.view.PhoneTabSwitcher
import com.phlox.tvwebbrowser.activity.main.view.ScrollAwayBar
import com.phlox.tvwebbrowser.activity.main.view.SiteSettingsView
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.browser.ActionOrigin
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.browser.BrowserUiEvent
import com.phlox.tvwebbrowser.browser.CurrentTabState
import com.phlox.tvwebbrowser.browser.search.SearchEngineSuggestions
import com.phlox.tvwebbrowser.browser.DownloadEvent
import com.phlox.tvwebbrowser.browser.DownloadsModel
import com.phlox.tvwebbrowser.databinding.ActivityMainPhoneBinding
import com.phlox.tvwebbrowser.model.BrowserTab
import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.utils.DownloadFileActions
import com.phlox.tvwebbrowser.utils.SystemBars
import com.phlox.tvwebbrowser.utils.VoiceSearchHelper
import com.phlox.tvwebbrowser.utils.activemodel.ActiveModelsRepository
import com.phlox.tvwebbrowser.webengine.EngineUiHost
import com.phlox.tvwebbrowser.webengine.findInPage
import com.phlox.tvwebbrowser.webengine.virtualCursor
import com.phlox.tvwebbrowser.widgets.NotificationView
import com.phlox.tvwebbrowser.widgets.cursor.CursorDrawerDelegate
import kotlinx.coroutines.launch

/**
 * The phone look: touch only (no virtual cursor), the page between the system bars, any orientation.
 */
class PhoneShell(private val host: BrowserShell.Host) : BrowserShell {
    private val activity = host.activity
    /** Recognizes speech for the bookmarks search (not for the search of the bar, which shows the page) */
    private val bookmarksVoiceSearch = VoiceSearchHelper(activity, ::showMessage)
    private val controller = host.controller
    private val vb = ActivityMainPhoneBinding.inflate(activity.layoutInflater)

    override val root: View get() = vb.root
    override val tabsContainer: ViewGroup get() = vb.flWebViewContainer
    override val screenOrientation: Int get() = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    /** A fullscreen view (a video) fills the whole window, without the bar */
    private var fullscreen = false
    /** The bar slides away while the page scrolls down */
    private val scrollAwayBar = ScrollAwayBar(vb.vPhoneBar, vb.flWebViewContainer)
    /** The page and its loading state shown last: a new page or a new load shows the bar */
    private var renderedUrl: String? = null
    private var renderedLoading = false

    init {
        //the window is drawn edge to edge: the content keeps out of the system bars and the keyboard,
        //the menu sheet out of the navigation bar (its scrim covers the bars), the tab switcher out of both;
        //a fullscreen view covers the whole window
        ViewCompat.setOnApplyWindowInsetsListener(vb.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            if (fullscreen) {
                vb.rlRoot.setPadding(0, 0, 0, 0)
            } else {
                vb.rlRoot.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            }
            vb.vMenuSheet.setInsets(bars.left, bars.right, bars.bottom)
            vb.vSiteSheet.setInsets(bars.left, bars.right, bars.bottom)
            vb.vTabSwitcher.setInsets(bars.left, bars.top, bars.right, bars.bottom)
            vb.vBookmarks.setInsets(bars.left, bars.top, bars.right, bars.bottom, keyboard.bottom)
            vb.vDownloads.setInsets(bars.left, bars.top, bars.right, bars.bottom)
            vb.vHistory.setInsets(bars.left, bars.top, bars.right, bars.bottom, keyboard.bottom)
            vb.vSettings.setInsets(bars.left, bars.top, bars.right, bars.bottom, keyboard.bottom)
            vb.vActionsSheet.setInsets(bars.left, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        SystemBars.matchIconsToTheme(activity.window)
        //the page changes its size and scroll position when the screen rotates
        vb.root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) scrollAwayBar.show(animate = false)
        }
    }

    private val barCallback = object : PhoneBar.Callback {
        override fun navigateBack() {
            controller.goBack()
        }

        override fun reloadOrStop() {
            if (controller.currentTabState.value.loading) controller.stopLoading() else controller.reload()
        }

        override fun showSiteSettings() = showSiteSheet()

        override fun showTabs() {
            vb.vPhoneBar.stopEditing()
            vb.vMenuSheet.hide()
            vb.vTabSwitcher.show()
        }

        override fun showMenu() = showMenuSheet()

        override fun search(text: String) = host.search(text)

        override fun openUrl(url: String) = host.navigate(url)

        override fun onEditingChanged(editing: Boolean) {
            editingBackCallback.isEnabled = editing
            if (editing) scrollAwayBar.show()
        }
    }

    /** Ends the editing of the address (a first Back hides the keyboard) */
    private val editingBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = vb.vPhoneBar.stopEditing()
    }

    /** The phone has no panel of the videos of the page, no virtual cursor and does not receive what is sent */
    override fun supportsAction(action: BrowserAction): Boolean = action != BrowserAction.PAGE_VIDEOS &&
            action != BrowserAction.DIRECT_NAVIGATION && action != BrowserAction.CLICK && action != BrowserAction.SEND_TO_TV

    /** Its pages and sheets over the window; the activity runs the rest */
    override fun performAction(action: BrowserAction, origin: ActionOrigin): Boolean {
        when (action) {
            BrowserAction.SITE_SETTINGS -> showSiteSheet()
            BrowserAction.BOOKMARKS -> vb.vBookmarks.show()
            BrowserAction.DOWNLOADS -> vb.vDownloads.show()
            BrowserAction.HISTORY -> vb.vHistory.show()
            BrowserAction.BOOKMARK_PAGE -> bookmarkPage()
            else -> return false
        }
        return true
    }

    /** Adds the page to the bookmarks, or opens the form of its bookmark */
    private fun bookmarkPage() {
        activity.lifecycleScope.launch {
            val page = BookmarksNavigator.PageInfo.of(controller.currentTab.value) ?: return@launch
            val bookmark = TVBro.container.data.favorites.findByUrl(page.url)
            if (bookmark != null) vb.vBookmarks.showForm(bookmark) else vb.vBookmarks.addPage(page)
        }
    }

    private val menuCallback = object : PhoneMenuSheet.Callback {
        override fun goForward() = controller.goForward()

        override fun openNewTab() = this@PhoneShell.openNewTab()

        override fun toggleIncognitoMode() = host.toggleIncognitoMode()

        override fun findInPage() = showFindInPage()

        override fun bookmarkPage() = this@PhoneShell.bookmarkPage()

        override fun showHistory() = vb.vHistory.show()

        override fun showBookmarks() = vb.vBookmarks.show()

        override fun showDownloads() = vb.vDownloads.show()

        override fun showSettings() = this@PhoneShell.showSettings(null)
    }

    override fun showSettings(category: SettingsNavigator.Category?) {
        vb.vPhoneBar.stopEditing()
        vb.vMenuSheet.hide()
        vb.vSettings.show(category)
    }

    private val settingsCallback by lazy {
        SettingsShellCallback(host) { icon, message ->
            NotificationView.show(if (vb.vSettings.isOpen) vb.vSettings else vb.rlRoot, icon, message)
        }
    }

    private fun showSiteSheet() {
        if (controller.currentTabState.value.host.isEmpty()) return
        vb.vPhoneBar.stopEditing()
        vb.vMenuSheet.hide()
        vb.vSiteSheet.show()
    }

    /** The Bookmark button of the sheet is selected on a page that is bookmarked */
    private fun showMenuSheet() {
        vb.vMenuSheet.setBookmarked(false)
        vb.vMenuSheet.show()
        val page = BookmarksNavigator.PageInfo.of(controller.currentTab.value) ?: return
        activity.lifecycleScope.launch {
            vb.vMenuSheet.setBookmarked(TVBro.container.data.favorites.findByUrl(page.url) != null)
        }
    }

    private val bookmarksCallback = object : BookmarksNavigator.ShellCallback {
        override fun currentPage() = BookmarksNavigator.PageInfo.of(controller.currentTab.value)

        override fun openBookmark(url: String) = host.navigate(url)

        override fun openBookmarkInNewTab(url: String) {
            host.openInNewTab(url, controller.tabsStates.size)
        }

        //the home page shows the bookmarks of its folder
        override fun onBookmarksChanged() {
            controller.modelScope.launch { controller.homePageLinks.load() }
        }

        override fun showMessage(icon: Int, message: String) {
            NotificationView.show(vb.rlRoot, icon, message)
        }

        override fun confirm(message: String, action: () -> Unit) {
            AlertDialog.Builder(activity)
                .setMessage(message)
                .setPositiveButton(R.string.delete) { _, _ -> action() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        override fun startVoiceSearch(onResult: (String) -> Unit) = bookmarksVoiceSearch.recognize(onResult)

        override val bookmarkFiles = DeviceBookmarkFiles(activity)
    }

    private val historyCallback = object : HistoryNavigator.ShellCallback {
        override fun open(url: String) = host.navigate(url)

        override fun openInNewTab(url: String) {
            host.openInNewTab(url, controller.tabsStates.size)
        }

        override fun showMessage(icon: Int, message: String) {
            NotificationView.show(vb.rlRoot, icon, message)
        }

        override fun confirm(message: String, action: () -> Unit) {
            AlertDialog.Builder(activity)
                .setMessage(message)
                .setPositiveButton(R.string.delete) { _, _ -> action() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        override fun startVoiceSearch(onResult: (String) -> Unit) = bookmarksVoiceSearch.recognize(onResult)
    }

    /** The switcher stays open when tabs are closed, it closes when a tab is chosen or opened */
    private val tabSwitcherCallback = object : PhoneTabSwitcher.Callback {
        override fun selectTab(tab: BrowserTab) {
            controller.changeTab(tab)
            vb.vTabSwitcher.hide()
        }

        override fun closeTab(tab: BrowserTab) = controller.closeTab(tab)

        /** Leaves one tab with the home page */
        override fun closeAllTabs() {
            val tab = host.openInNewTab(host.settingsModel.homePage, controller.tabsStates.size) ?: return
            controller.closeOtherTabs(tab)
        }

        override fun openNewTab() = this@PhoneShell.openNewTab()

        override fun toggleIncognitoMode() = host.toggleIncognitoMode()
    }

    /** A blank home page has nothing to do on it: the address is edited at once */
    override fun openNewTab() {
        host.openInNewTab(host.settingsModel.homePage, controller.tabsStates.size) ?: return
        if (host.settingsModel.homePageMode == Config.HomePageMode.BLANK) vb.vPhoneBar.startEditing(empty = true)
    }

    private val downloadsModel = ActiveModelsRepository.get(DownloadsModel::class, activity)
    private val downloadDevice = DeviceDownloads(activity)

    private val downloadsCallback = object : DownloadsNavigator.ShellCallback {
        override val downloads get() = downloadsModel.downloads
        override val downloadCommands get() = host.downloadCommands
        override val downloadDevice get() = this@PhoneShell.downloadDevice

        override fun showMessage(icon: Int, message: String) {
            NotificationView.show(vb.rlRoot, icon, message)
        }

        override fun confirmClearAll(request: DownloadsNavigator.ClearAllRequest, onConfirm: (Boolean) -> Unit) =
            ClearDownloadsDialog.show(activity, request, onConfirm)
    }

    /** The snackbar tells when a download ends, with the action OK would do on its row */
    private fun onDownloadEvent(event: DownloadEvent) {
        if (vb.vDownloads.isOpen) return
        val item = event.item
        when (event) {
            is DownloadEvent.Completed -> {
                val apk = DownloadFileActions.isApk(item.toDownload())
                vb.vSnackbar.show(R.drawable.ic_check, activity.getString(R.string.download_complete), item.filename,
                    activity.getString(if (apk) R.string.install else R.string.open)) {
                    if (apk) downloadDevice.install(item) else downloadDevice.open(item)
                }
            }
            is DownloadEvent.Failed -> vb.vSnackbar.show(R.drawable.ic_error,
                activity.getString(R.string.download_failed_named, item.filename), null,
                activity.getString(R.string.show)) { vb.vDownloads.show(item.id) }
        }
    }

    /**
     * The site settings of the site sheet and of the menu sheet keep the sheet open: changing ad blocking
     * or the site view reloads the page under it. The site header of the menu sheet opens the site sheet.
     */
    private val siteSettingsCallback = object : SiteSettingsView.Callback {
        override fun toggleAdBlock() = host.toggleSiteAdBlock()

        override fun choosePopupBlockLevel() = host.choosePopupBlockLevel()

        override fun chooseSiteView() = host.chooseSiteView()

        override fun clearSiteData() = host.clearSiteData()

        override fun openSiteSettings() = showSiteSheet()
    }

    /** Find in page: the find bar in the place of the bar */
    private val findInPage: FindInPageController = FindInPageController(activity.lifecycleScope, object : FindInPageController.Host {
        override fun currentEngine() = controller.currentTab.value?.webEngine?.findInPage

        override fun render(state: FindInPageController.State?) {
            vb.vFindBar.render(state)
            findBackCallback.isEnabled = state != null
            if (!fullscreen) vb.vPhoneBar.visibility = if (state != null) View.INVISIBLE else View.VISIBLE
            //the find bar does not slide away
            if (state != null) scrollAwayBar.show(animate = false)
        }
    })

    private val findBarCallback = object : PhoneFindBar.Callback {
        override fun onQueryChanged(text: String) = findInPage.setQuery(text)

        override fun next() = findInPage.next()

        override fun previous() = findInPage.previous()

        override fun close() = findInPage.close()
    }

    /** Back closes the find bar (a first Back hides the keyboard) */
    private val findBackCallback: OnBackPressedCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = findInPage.close()
    }

    override fun showFindInPage() {
        if (fullscreen) return
        vb.vPhoneBar.stopEditing()
        if (!findInPage.open()) return
        vb.vFindBar.focusField()
    }

    /** The suggestions of the history and of the search engine above the bar while the address is edited */
    private val addressSuggestions = AddressSuggestions(TVBro.container.data.history, activity.lifecycleScope,
        object : AddressSuggestions.Host {
            override fun render(rows: List<AddressSuggestions.Row>) = vb.vAddressSuggestions.render(rows)
        }, searchSource = SearchEngineSuggestions(AppContext.provideConfig()))

    //after the callbacks: properties are initialized in their order
    init {
        vb.vPhoneBar.callback = barCallback
        vb.vAddressSuggestions.rowLayout = R.layout.view_phone_address_suggestion_row
        vb.vAddressSuggestions.bestAtBottom = true
        vb.vPhoneBar.setSuggestions(addressSuggestions, vb.vAddressSuggestions)
        vb.vFindBar.callback = findBarCallback
        vb.vMenuSheet.callback = menuCallback
        vb.vMenuSheet.siteSettings.callback = siteSettingsCallback
        vb.vSiteSheet.siteSettings.callback = siteSettingsCallback
        vb.vTabSwitcher.bind(controller)
        vb.vTabSwitcher.callback = tabSwitcherCallback
        vb.vBookmarks.attach(activity.lifecycleScope, vb.vActionsSheet, bookmarksCallback)
        vb.vDownloads.attach(activity.lifecycleScope, vb.vActionsSheet, downloadsCallback)
        vb.vHistory.attach(activity.lifecycleScope, vb.vActionsSheet, historyCallback)
        vb.vSettings.attach(activity.lifecycleScope, vb.vActionsSheet, settingsCallback)
        activity.lifecycleScope.launch { downloadsModel.events.collect(::onDownloadEvent) }
        controller.tabsStates.subscribe(activity, observer = { vb.vPhoneBar.setTabCount(it.size) })
    }

    /** Lowest priority: back in the page, or out of the app (to the launcher) when it has no history */
    private val pageBackCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (!controller.goBack()) {
                onNoBackHistory()
            }
        }
    }

    override fun registerBackCallbacks(dispatcher: OnBackPressedDispatcher, fullscreen: OnBackPressedCallback) {
        //the enabled callback added last goes first
        dispatcher.addCallback(activity, pageBackCallback)
        dispatcher.addCallback(activity, editingBackCallback)
        dispatcher.addCallback(activity, findBackCallback)
        dispatcher.addCallback(activity, vb.vMenuSheet.backCallback)
        dispatcher.addCallback(activity, vb.vSiteSheet.backCallback)
        dispatcher.addCallback(activity, vb.vTabSwitcher.backCallback)
        dispatcher.addCallback(activity, vb.vBookmarks.backCallback)
        dispatcher.addCallback(activity, vb.vDownloads.backCallback)
        dispatcher.addCallback(activity, vb.vHistory.backCallback)
        dispatcher.addCallback(activity, vb.vSettings.backCallback)
        dispatcher.addCallback(activity, vb.vActionsSheet.backCallback)
        dispatcher.addCallback(activity, fullscreen)
        //the voice input of the bookmarks search: Back cancels it
        dispatcher.addCallback(activity, bookmarksVoiceSearch.backCallback)
    }

    /** Videos are mostly wide: fullscreen turns the screen to landscape (either way, whatever the rotation lock) */
    override fun onFullscreenChanged(fullscreen: Boolean) {
        this.fullscreen = fullscreen
        if (fullscreen) {
            findInPage.close()
            vb.vPhoneBar.stopEditing()
            vb.vMenuSheet.hide()
            vb.vSiteSheet.hide()
            vb.vTabSwitcher.hide()
            vb.vActionsSheet.hide()
            vb.vBookmarks.hide()
            vb.vDownloads.hide()
            vb.vHistory.hide()
            vb.vSettings.hide()
            vb.vSnackbar.hide()
            scrollAwayBar.show(animate = false)
        }
        vb.vPhoneBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        activity.requestedOrientation =
            if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else screenOrientation
        ViewCompat.requestApplyInsets(vb.root)
    }

    override fun showBusy(busy: Boolean) {
        vb.progressBarGeneric.visibility = if (busy) View.VISIBLE else View.GONE
    }

    override fun onTabsLoaded() {}

    /** Touch only: the page gets the touches, the virtual cursor is never shown */
    override fun onTabViewCreated(tab: BrowserTab) {
        tab.webEngine.virtualCursor?.setVirtualCursorMode(false)
    }

    override fun render(state: CurrentTabState) {
        findInPage.onPage(state.tabIdentity, state.url, state.loading)
        //another tab or page, or the page starts loading
        if (state.url != renderedUrl || (state.loading && !renderedLoading)) {
            scrollAwayBar.show()
        }
        renderedUrl = state.url
        renderedLoading = state.loading
        vb.vPhoneBar.render(state)
        vb.vMenuSheet.render(state)
        vb.vSiteSheet.render(state)
    }

    /**
     * Only scrolling by the user moves the bar: the page also scrolls by itself (when it is laid out
     * again after a rotation, restores its position or jumps to an anchor)
     */
    override fun onPageScrolled(scrollY: Int, dy: Int) {
        if (fullscreen || editingBackCallback.isEnabled || findInPage.isOpen || !vb.flWebViewContainer.isTouchedRecently) return
        scrollAwayBar.onPageScrolled(scrollY, dy)
    }

    override fun onUiEvent(event: BrowserUiEvent) {
        when (event) {
            is BrowserUiEvent.Progress -> {
                vb.progressBar.visibility = if (event.value < 100) View.VISIBLE else View.GONE
                vb.progressBar.progress = event.value
            }
            is BrowserUiEvent.PopupBlocked -> {
                val msg = activity.getString(if (event.newTab) R.string.new_tab_blocked else R.string.popup_dialog_blocked)
                NotificationView.show(vb.rlRoot, R.drawable.ic_block_popups, msg)
            }
            else -> {}
        }
    }

    /** Phones have the system Back and Home: no history leaves the app without closing it */
    override fun onNoBackHistory() {
        activity.moveTaskToBack(true)
    }

    override fun showMessage(icon: Int, message: String) {
        NotificationView.show(vb.rlRoot, icon, message)
    }

    override fun showPage() {
        vb.vSettings.hide()
        vb.vPhoneBar.stopEditing()
        vb.vMenuSheet.hide()
        vb.vSiteSheet.hide()
        vb.vTabSwitcher.hide()
        vb.vActionsSheet.hide()
        vb.vBookmarks.hide()
        vb.vDownloads.hide()
        vb.vHistory.hide()
    }

    override fun onDownloadStarted(download: Download) {
        vb.vSnackbar.show(R.drawable.ic_downloads, activity.getString(R.string.downloading_named_file, download.filename),
            null, activity.getString(R.string.show)) { vb.vDownloads.show(download.id) }
    }

    override fun showAllDownloads(focusId: Long?) {
        vb.vMenuSheet.hide()
        vb.vDownloads.show(focusId)
    }

    /** A long press on a link: the actions for the link (there is no cursor menu) */
    override fun showContextMenu(
        tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,
        baseUri: String?, linkUri: String?, srcUri: String?,
        title: String?, altText: String?, textContent: String?, x: Int, y: Int
    ) {
        uiHost.suggestActionsForLink(baseUri, linkUri, srcUri, title, altText, textContent, x, y)
    }
}
