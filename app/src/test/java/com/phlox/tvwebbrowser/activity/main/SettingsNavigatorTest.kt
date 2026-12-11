package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.model.FullscreenPlayer
import com.phlox.tvwebbrowser.webengine.SiteView
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.activity.main.SettingsNavigator.Category
import com.phlox.tvwebbrowser.activity.main.SettingsNavigator.Key
import com.phlox.tvwebbrowser.activity.main.SettingsNavigator.Row
import com.phlox.tvwebbrowser.activity.main.SettingsNavigator.Screen
import com.phlox.tvwebbrowser.browser.adblock.FilterListCatalog
import com.phlox.tvwebbrowser.data.FavoritesRepository
import com.phlox.tvwebbrowser.net.DnsSettings
import com.phlox.tvwebbrowser.net.ProxySettings
import com.phlox.tvwebbrowser.singleton.shortcuts.KeyBinding
import com.phlox.tvwebbrowser.singleton.shortcuts.Shortcut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SettingsNavigatorTest {
    private val context = RuntimeEnvironment.getApplication()

    private class FakeStore : SettingsNavigator.Store {
        override var startupValues = SettingsNavigator.StartupValues(Config.InterfaceMode.AUTO, Config.Theme.SYSTEM,
            darkening = false, webEngineDebug = false)
        override var searchEngineUrl = Config.SearchEnginesURLs[0]
        override var searchSuggestions = true
        override var searchSuggestUrl = ""
        /** What the site of the engine tells; the detection waits while [detecting] is set */
        var detectedSuggestUrl: String? = null
        var detecting: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        val detections = ArrayList<String>()
        override suspend fun detectSearchSuggestUrl(searchUrl: String): String? {
            detections += searchUrl
            detecting?.await()
            return detectedSuggestUrl
        }
        override var homePageMode = Config.HomePageMode.HOME_PAGE
        override var homePageUrl = Config.HOME_URL_ALIAS
        override var homePageLinksMode = Config.HomePageLinksMode.BOOKMARKS
        override fun setHomePage(mode: Config.HomePageMode, customUrl: String?, linksMode: Config.HomePageLinksMode) {
            homePageMode = mode
            homePageLinksMode = linksMode
            homePageUrl = if (mode == Config.HomePageMode.CUSTOM) customUrl ?: Config.HOME_URL_ALIAS else Config.HOME_URL_ALIAS
        }
        override var homePageBookmarksFolder = FavoritesRepository.HOME_PAGE
        override var supportsHomeChannels = true
        override var channelBookmarks = false
        override var channelBookmarksSource = Config.ChannelBookmarksSource.HOME_PAGE
        override var channelBookmarksFolder = 0L
        override fun setChannelBookmarks(source: Config.ChannelBookmarksSource, folder: Long) {
            channelBookmarksSource = source
            channelBookmarksFolder = folder
        }
        var folders = listOf(SettingsNavigator.BookmarkFolder(5, "News"), SettingsNavigator.BookmarkFolder(6, "News / Local"))
        override suspend fun bookmarkFolders() = folders
        override var channelTabs = false
        override var channelDownloads = false
        override var defaultSiteView: SiteView? = null
        override var userAgent: String? = null
        override var allowAutoplayMedia = false
        override var adBlockEnabled = true
        override var supportsTrackingProtection = false
        override var trackingProtection = true
        val enabledLists = mutableSetOf(FilterListCatalog.EASYLIST, FilterListCatalog.EASYPRIVACY)
        var customUrl = ""
        var updating = false
        val lists = MutableStateFlow(lists())
        var filterListUpdates = 0
        override val filterLists get() = lists.value
        override val filterListsChanges get() = lists
        private fun lists() = SettingsNavigator.FilterLists(
            FilterListCatalog.lists.map {
                SettingsNavigator.FilterList(it.id, it.title, it.id in enabledLists, it.isRegional, 10, 1, false)
            }, customUrl, null, updating, 1, 3)
        fun publish() {
            lists.value = lists()
        }
        override fun setFilterListEnabled(id: String, enabled: Boolean) {
            if (enabled) enabledLists += id else enabledLists -= id
            publish()
        }
        override fun setRegionalFilterList(id: String?) {
            enabledLists.removeAll(FilterListCatalog.regional.map { it.id }.toSet())
            if (id != null) enabledLists += id
            publish()
        }
        override fun setCustomFilterList(url: String) {
            customUrl = url
            publish()
        }
        override suspend fun updateFilterLists(): Boolean {
            filterListUpdates++
            return true
        }
        override var pageVideoHint = false
        override var askBeforeDownload = true
        override var defaultPlayer = FullscreenPlayer.BUILT_IN
        override var interfaceMode = Config.InterfaceMode.AUTO
        override var theme = Config.Theme.SYSTEM
        override var supportsDarkening = true
        override var darkening = false
        override var barFocus = Config.BarFocus.ADDRESS
        override var keepScreenOn = false
        override var matchFrameRate = false
        override var joystickNavigation = true
        override var mouseRightButtonBack = true
        override var cursorPointer = Config.CursorPointer.AUTO
        override var cursorSpeed = 100
        override var cursorAcceleration = 100
        override fun bindingsOf(shortcut: Shortcut) = shortcut.defaultBindings.toList()
        override var webEngineDebug = false
        override var historyRetention = Config.HistoryRetention.YEAR
        override var downloadFolderPickerAvailable = true
        override var downloadFolderName: String? = null
        override fun resetDownloadFolder() { downloadFolderName = null }
        override var supportsProxy = true
        override var proxyEnabled = false
        override var proxyType = ProxySettings.Type.HTTP
        override var proxyHost = ""
        override var proxyPort = 0
        override var proxyUsername = ""
        override var proxyPassword = ""
        override val proxy get() =
            ProxySettings.of(proxyEnabled, proxyType, proxyHost, proxyPort, proxyUsername, proxyPassword)
        override var supportsDns = true
        override var dnsProvider = DnsSettings.Provider.SYSTEM
        override var customDnsUrl = ""
        override val dns get() = DnsSettings.of(dnsProvider, customDnsUrl)
        override val versionName = "2.2.0"
        override val buildName = "generic"
        override val engineVersion = "WebView 1.0"
        override var notices = listOf(
            ThirdPartyNotices.Notice("a", "Library A", "Apache License 2.0", "apache-2.0.txt", "Copyright A",
                "https://a.example", null, null),
            ThirdPartyNotices.Notice("b", "Logos", "Trademarks of their owners", null, null, null, null, "Logos.")
        )
        override var builtInUpdates = true
        override var autoCheckUpdates = true
        override var updateChannel = "release"
        var updates: SettingsNavigator.Updates? = SettingsNavigator.Updates(listOf("release", "beta"), null)
        val checks = ArrayList<Boolean>()
        override suspend fun checkUpdates(force: Boolean): SettingsNavigator.Updates? {
            checks += force
            return updates
        }
    }

    private val store = FakeStore()
    private lateinit var screen: Screen
    private val log = ArrayList<String>()
    private var confirmAnswer = true
    /** What the picker of folders gives, null when the user cancels */
    private var pickedFolder: String? = null
    /** The option the list dialog gives, null when the user cancels */
    private var pickedOption: Int? = null
    private var listOptions: List<String> = emptyList()
    private var listChecked = -2

    private val host = object : SettingsNavigator.Host {
        override fun render(screen: Screen) { this@SettingsNavigatorTest.screen = screen }
        override fun showMessage(icon: Int, message: String) { log += "message $message" }
        override fun confirm(title: String?, message: String, positive: String, onResult: (Boolean) -> Unit) {
            log += "confirm"
            onResult(confirmAnswer)
        }
        override fun captureKey(shortcut: Shortcut, onDone: () -> Unit) {
            log += "capture $shortcut"
            onDone()
        }
        override fun pickDownloadFolder(onDone: () -> Unit) {
            log += "pick folder"
            store.downloadFolderName = pickedFolder
            onDone()
        }
        override fun clearBrowsingData(onCleared: () -> Unit) {
            log += "clear browsing data"
            onCleared()
        }
        override fun pickFromList(title: String, options: List<String>, checked: Int, onChosen: (Int) -> Unit) {
            log += "pick from list"
            listOptions = options
            listChecked = checked
            pickedOption?.let(onChosen)
        }
        override fun open(url: String) { log += "open $url" }
        override fun showNotice(notice: ThirdPartyNotices.Notice) { log += "notice ${notice.id}" }
        override fun startUpdate() { log += "update" }
        override fun restart() { log += "restart" }
    }

    private fun navigator(tvUi: Boolean) =
        SettingsNavigator(context, store, CoroutineScope(Dispatchers.Unconfined), host, tvUi)

    private fun rows(): List<Row> = screen.sections.flatMap { it.rows }

    @Test
    fun searchSuggestionsCanBeTurnedOff() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        val toggle = rows().first { it.key == Key.SEARCH_SUGGESTIONS } as Row.Toggle
        assertTrue(toggle.checked)
        //the engines of the list need no address of suggestions
        assertTrue(rows().none { it.key == Key.SEARCH_SUGGEST_URL })
        navigator.toggle(toggle)
        assertFalse(store.searchSuggestions)
        assertFalse((rows().first { it.key == Key.SEARCH_SUGGESTIONS } as Row.Toggle).checked)
    }

    @Test
    fun theUsersSearchEngineHasAnAddressOfSuggestions() {
        val navigator = navigator(tvUi = false)
        navigator.show(Category.SEARCH)
        navigator.choose(Key.SEARCH_ENGINE, SettingsNavigator.CUSTOM_SEARCH_ENGINE)
        //not before the engine has an address
        assertTrue(rows().none { it.key == Key.SEARCH_SUGGEST_URL })
        navigator.setText(Key.SEARCH_URL, "https://search.example.com/?q=[query]")
        val field = rows().first { it.key == Key.SEARCH_SUGGEST_URL } as Row.Field
        assertEquals("", field.text)
        assertEquals(context.getString(R.string.settings_search_suggest_detect), field.action)
        assertFalse(field.busy)
        navigator.setText(Key.SEARCH_SUGGEST_URL, "  https://search.example.com/ac?q=[query] ")
        assertEquals("https://search.example.com/ac?q=[query]", store.searchSuggestUrl)
        assertEquals(store.searchSuggestUrl, (rows().first { it.key == Key.SEARCH_SUGGEST_URL } as Row.Field).text)
        //emptied: no suggestions
        navigator.setText(Key.SEARCH_SUGGEST_URL, "")
        assertEquals("", store.searchSuggestUrl)
        //the field goes with the suggestions and with the engine
        navigator.toggle(Key.SEARCH_SUGGESTIONS)
        assertTrue(rows().none { it.key == Key.SEARCH_SUGGEST_URL })
        navigator.toggle(Key.SEARCH_SUGGESTIONS)
        navigator.choose(Key.SEARCH_ENGINE, 1)
        assertTrue(rows().none { it.key == Key.SEARCH_SUGGEST_URL })
    }

    @Test
    fun theAddressOfSuggestionsIsDetectedFromTheSite() {
        val searchUrl = "https://search.example.com/?q=[query]"
        store.searchEngineUrl = searchUrl
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        fun field() = rows().first { it.key == Key.SEARCH_SUGGEST_URL } as Row.Field

        store.detecting = kotlinx.coroutines.CompletableDeferred()
        navigator.act(field())
        assertTrue(field().busy)
        //one question at a time
        navigator.act(field())
        assertEquals(listOf(searchUrl), store.detections)
        store.detecting!!.complete(Unit)
        assertFalse(field().busy)
        assertEquals("", store.searchSuggestUrl)
        assertEquals(listOf("message " + context.getString(R.string.settings_search_suggest_not_found)), log)

        log.clear()
        store.detecting = null
        store.detectedSuggestUrl = "https://search.example.com/ac?q=[query]"
        navigator.act(field())
        assertEquals("https://search.example.com/ac?q=[query]", store.searchSuggestUrl)
        assertEquals("https://search.example.com/ac?q=[query]", field().text)
        assertTrue(log.isEmpty())
    }

    @Test
    fun anAnswerForAnotherEngineIsDropped() {
        store.searchEngineUrl = "https://search.example.com/?q=[query]"
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        store.detecting = kotlinx.coroutines.CompletableDeferred()
        store.detectedSuggestUrl = "https://search.example.com/ac?q=[query]"
        navigator.act(rows().first { it.key == Key.SEARCH_SUGGEST_URL })
        navigator.setText(Key.SEARCH_URL, "https://other.example.org/?q=[query]")
        store.detecting!!.complete(Unit)
        assertEquals("", store.searchSuggestUrl)
        assertFalse((rows().first { it.key == Key.SEARCH_SUGGEST_URL } as Row.Field).busy)
        assertTrue(log.isEmpty())
    }
    private fun keys(): List<Key> = rows().map { it.key }
    private inline fun <reified T : Row> row(key: Key): T = rows().first { it.key == key } as T

    @Test
    fun tvOpensTheFirstCategoryAndHasTheRemote() {
        val navigator = navigator(tvUi = true)
        navigator.show()
        assertEquals(Category.SEARCH, screen.page)
        assertTrue(screen.categories.any { it.category == Category.REMOTE })
        assertFalse(navigator.back())
    }

    @Test
    fun phoneStartsWithTheListAndHasNoRemote() {
        val navigator = navigator(tvUi = false)
        navigator.show()
        assertNull(screen.page)
        assertTrue(screen.sections.isEmpty())
        assertFalse(screen.categories.any { it.category == Category.REMOTE })
        navigator.open(Category.SITES)
        assertEquals(Category.SITES, screen.page)
        assertTrue(navigator.back())
        assertNull(screen.page)
        assertFalse(navigator.back())
    }

    @Test
    fun customSearchEngineShowsItsAddress() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        assertFalse(Key.SEARCH_URL in keys())
        navigator.choose(Key.SEARCH_ENGINE, SettingsNavigator.CUSTOM_SEARCH_ENGINE)
        //the address of the engine changes only when one is typed
        assertEquals(Config.SearchEnginesURLs[0], store.searchEngineUrl)
        assertEquals("", row<Row.Field>(Key.SEARCH_URL).text)
        navigator.setText(Key.SEARCH_URL, "  https://example.com/?q=[query] ")
        assertEquals("https://example.com/?q=[query]", store.searchEngineUrl)
        assertEquals(SettingsNavigator.CUSTOM_SEARCH_ENGINE, row<Row.Choice>(Key.SEARCH_ENGINE).selected)
        assertEquals("https://example.com/?q=[query]", row<Row.Field>(Key.SEARCH_URL).text)
        navigator.choose(Key.SEARCH_ENGINE, 3)
        assertEquals(Config.SearchEnginesURLs[3], store.searchEngineUrl)
        assertFalse(Key.SEARCH_URL in keys())
    }

    @Test
    fun homePageModeShowsItsOwnRow() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        assertTrue(Key.HOME_PAGE_LINKS in keys())
        assertFalse(Key.HOME_PAGE_URL in keys())
        navigator.choose(Key.HOME_PAGE, Config.HomePageMode.CUSTOM.ordinal)
        assertFalse(Key.HOME_PAGE_LINKS in keys())
        assertEquals("", row<Row.Field>(Key.HOME_PAGE_URL).text)
        //no address yet: the home page stays the built-in one
        assertEquals(Config.HOME_URL_ALIAS, store.homePageUrl)
        navigator.setText(Key.HOME_PAGE_URL, "https://example.com")
        assertEquals("https://example.com", store.homePageUrl)
        navigator.choose(Key.HOME_PAGE, Config.HomePageMode.BLANK.ordinal)
        assertFalse(Key.HOME_PAGE_LINKS in keys())
        assertFalse(Key.HOME_PAGE_URL in keys())
        navigator.choose(Key.HOME_PAGE, Config.HomePageMode.HOME_PAGE.ordinal)
        navigator.choose(Key.HOME_PAGE_LINKS, Config.HomePageLinksMode.MOST_VISITED.ordinal)
        assertEquals(Config.HomePageLinksMode.MOST_VISITED, store.homePageLinksMode)
    }

    @Test
    fun autoSiteViewIsNoSetting() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        assertEquals(SettingsNavigator.SITE_VIEW_AUTO, row<Row.Choice>(Key.SITE_VIEW).selected)
        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_MOBILE_OPTION)
        assertEquals(SiteView.MOBILE, store.defaultSiteView)
        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_DESKTOP_OPTION)
        assertEquals(SiteView.DESKTOP, store.defaultSiteView)
        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_AUTO)
        assertNull(store.defaultSiteView)
        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_TABLET_OPTION)
        assertEquals(SiteView.TABLET, store.defaultSiteView)
    }

    @Test
    fun userAgentFollowsTheSiteViewUntilChosen() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        assertEquals(SettingsNavigator.USER_AGENT_AUTO, row<Row.Choice>(Key.USER_AGENT).selected)
        assertFalse(Key.USER_AGENT_STRING in keys())

        val firefox = SettingsNavigator.USER_AGENT_PRESETS[2]
        navigator.choose(Key.USER_AGENT, 3)
        assertEquals(firefox.second, store.userAgent)
        assertEquals(3, row<Row.Choice>(Key.USER_AGENT).selected)
        assertFalse(Key.USER_AGENT_STRING in keys())

        //Custom shows an empty field and keeps the preset until a User-Agent is typed
        navigator.choose(Key.USER_AGENT, SettingsNavigator.USER_AGENT_CUSTOM)
        assertEquals(SettingsNavigator.USER_AGENT_CUSTOM, row<Row.Choice>(Key.USER_AGENT).selected)
        assertEquals("", row<Row.Field>(Key.USER_AGENT_STRING).text)
        navigator.setText(Key.USER_AGENT_STRING, "")
        assertEquals(firefox.second, store.userAgent)
        assertTrue(Key.USER_AGENT_STRING in keys())
        navigator.setText(Key.USER_AGENT_STRING, " MyAgent/1.0 ")
        assertEquals("MyAgent/1.0", store.userAgent)
        assertEquals("MyAgent/1.0", row<Row.Field>(Key.USER_AGENT_STRING).text)

        //a stored User-Agent shows as Custom when it is no preset
        navigator.show(Category.SITES)
        assertEquals(SettingsNavigator.USER_AGENT_CUSTOM, row<Row.Choice>(Key.USER_AGENT).selected)
        //an emptied field gives Auto back
        navigator.setText(Key.USER_AGENT_STRING, "")
        assertNull(store.userAgent)
        assertFalse(Key.USER_AGENT_STRING in keys())

        navigator.choose(Key.USER_AGENT, 1)
        navigator.choose(Key.USER_AGENT, SettingsNavigator.USER_AGENT_AUTO)
        assertNull(store.userAgent)
    }

    @Test
    fun filterListsOnlyWhileAdsAreBlocked() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        val easyList = rows().filterIsInstance<Row.Toggle>().first { it.item == FilterListCatalog.EASYLIST }
        assertTrue(easyList.checked)
        assertEquals("FILTER_LIST_easylist", easyList.id)
        navigator.toggle(easyList)
        assertFalse(FilterListCatalog.EASYLIST in store.enabledLists)
        //the rows follow the store
        assertFalse(rows().filterIsInstance<Row.Toggle>().first { it.item == FilterListCatalog.EASYLIST }.checked)

        val regional = FilterListCatalog.regional
        assertEquals(0, row<Row.Choice>(Key.REGIONAL_LIST).selected)
        navigator.choose(Key.REGIONAL_LIST, 2)
        assertTrue(regional[1].id in store.enabledLists)
        assertEquals(2, row<Row.Choice>(Key.REGIONAL_LIST).selected)
        navigator.choose(Key.REGIONAL_LIST, 0)
        assertTrue(regional.none { it.id in store.enabledLists })

        navigator.setText(Key.CUSTOM_LIST, " https://my.example/list.txt ")
        assertEquals("https://my.example/list.txt", store.customUrl)
        assertEquals("https://my.example/list.txt", row<Row.Field>(Key.CUSTOM_LIST).text)

        navigator.act(row<Row.Action>(Key.UPDATE_LISTS))
        assertEquals(1, store.filterListUpdates)
        assertTrue(row<Row.Action>(Key.UPDATE_LISTS).summary!!.contains("3"))
        store.updating = true
        store.publish()
        //no second update while one runs
        navigator.act(row<Row.Action>(Key.UPDATE_LISTS))
        assertEquals(1, store.filterListUpdates)

        navigator.toggle(Key.AD_BLOCK)
        assertFalse(store.adBlockEnabled)
        assertFalse(Key.FILTER_LIST in keys())
        assertFalse(Key.UPDATE_LISTS in keys())
    }

    @Test
    fun trackingProtectionOnlyWhenTheEngineHasIt() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        assertFalse(Key.TRACKING_PROTECTION in keys())
        store.supportsTrackingProtection = true
        navigator.show(Category.SITES)
        assertTrue(row<Row.Toggle>(Key.TRACKING_PROTECTION).checked)
        navigator.toggle(Key.TRACKING_PROTECTION)
        assertFalse(store.trackingProtection)
        //it is not part of ad blocking
        navigator.toggle(Key.AD_BLOCK)
        assertTrue(Key.TRACKING_PROTECTION in keys())
    }

    @Test
    fun darkeningOnlyWhenTheEngineSupportsIt() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.APPEARANCE)
        assertTrue(Key.DARKENING in keys())
        store.supportsDarkening = false
        navigator.show(Category.APPEARANCE)
        assertFalse(Key.DARKENING in keys())
    }

    @Test
    fun theFrameRateOfVideosIsMatchedOnTvOnly() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.APPEARANCE)
        assertFalse(row<Row.Toggle>(Key.MATCH_FRAME_RATE).checked)
        navigator.toggle(Key.MATCH_FRAME_RATE)
        assertTrue(store.matchFrameRate)
        assertTrue(row<Row.Toggle>(Key.MATCH_FRAME_RATE).checked)
        navigator(tvUi = false).show(Category.APPEARANCE)
        assertFalse(Key.MATCH_FRAME_RATE in keys())
    }

    @Test
    fun theFocusOfTheBarIsChosenOnTvOnly() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.APPEARANCE)
        assertEquals(Config.BarFocus.ADDRESS.ordinal, row<Row.Choice>(Key.BAR_FOCUS).selected)
        navigator.choose(Key.BAR_FOCUS, Config.BarFocus.LAST.ordinal)
        assertEquals(Config.BarFocus.LAST, store.barFocus)
        assertEquals(Config.BarFocus.LAST.ordinal, row<Row.Choice>(Key.BAR_FOCUS).selected)
        navigator.choose(Key.BAR_FOCUS, Config.BarFocus.BACK.ordinal)
        assertEquals(Config.BarFocus.BACK, store.barFocus)
        navigator(tvUi = false).show(Category.APPEARANCE)
        assertFalse(Key.BAR_FOCUS in keys())
    }

    @Test
    fun thePlayerOfFullscreenVideosIsOnTvOnlyAndTheBuiltInOneByDefault() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        val choice = row<Row.Choice>(Key.VIDEO_PLAYER)
        assertEquals(0, choice.selected)
        assertEquals(FullscreenPlayer.entries.size, choice.options.size)
        assertTrue(choice.segmented)
        for (player in listOf(FullscreenPlayer.SITE, FullscreenPlayer.SITE_PLAIN, FullscreenPlayer.BUILT_IN)) {
            navigator.choose(Key.VIDEO_PLAYER, player.ordinal)
            assertEquals(player, store.defaultPlayer)
            assertEquals(player.ordinal, row<Row.Choice>(Key.VIDEO_PLAYER).selected)
        }
        navigator(tvUi = false).show(Category.SITES)
        assertFalse(Key.VIDEO_PLAYER in keys())
    }

    @Test
    fun theHintAboutVideosIsOnTvOnlyAndOffByDefault() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SITES)
        assertFalse(row<Row.Toggle>(Key.VIDEO_HINT).checked)
        navigator.toggle(Key.VIDEO_HINT)
        assertTrue(store.pageVideoHint)
        assertTrue(row<Row.Toggle>(Key.VIDEO_HINT).checked)
        navigator(tvUi = false).show(Category.SITES)
        assertFalse(Key.VIDEO_HINT in keys())
    }

    @Test
    fun restartIsOfferedWhileASettingDiffersFromTheStart() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.APPEARANCE)
        assertFalse(screen.restartPending)
        assertTrue(row<Row.Choice>(Key.THEME).restart)
        assertFalse(row<Row.Toggle>(Key.KEEP_SCREEN_ON).restart)
        navigator.choose(Key.THEME, Config.Theme.BLACK.ordinal)
        assertEquals(Config.Theme.BLACK, store.theme)
        assertTrue(screen.restartPending)
        //it stays offered when the settings open again
        navigator.onHidden()
        navigator.show(Category.SEARCH)
        assertTrue(screen.restartPending)
        navigator.open(Category.APPEARANCE)
        navigator.choose(Key.THEME, Config.Theme.SYSTEM.ordinal)
        assertFalse(screen.restartPending)
        navigator.choose(Key.INTERFACE, Config.InterfaceMode.PHONE.ordinal)
        assertTrue(screen.restartPending)
        navigator.restart()
        assertEquals("restart", log.last())
    }

    @Test
    fun engineDebuggingAsksFirst() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        confirmAnswer = false
        navigator.toggle(Key.ENGINE_DEBUG)
        assertEquals("confirm", log.last())
        assertFalse(store.webEngineDebug)
        assertFalse(row<Row.Toggle>(Key.ENGINE_DEBUG).checked)
        confirmAnswer = true
        navigator.toggle(Key.ENGINE_DEBUG)
        assertTrue(store.webEngineDebug)
        assertTrue(screen.restartPending)
        //turning it off does not ask
        log.clear()
        navigator.toggle(Key.ENGINE_DEBUG)
        assertFalse(store.webEngineDebug)
        assertTrue(log.isEmpty())
    }

    @Test
    fun proxyRowsShowWhileItIsOn() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        assertTrue(Key.PROXY in keys())
        assertFalse(Key.PROXY_HOST in keys())
        navigator.toggle(Key.PROXY)
        assertTrue(store.proxyEnabled)
        assertEquals(listOf(Key.PROXY, Key.PROXY_TYPE, Key.PROXY_HOST, Key.PROXY_PORT, Key.PROXY_USERNAME,
            Key.PROXY_PASSWORD), keys().dropWhile { it != Key.PROXY })
        assertEquals(Row.Field.Input.NUMBER, row<Row.Field>(Key.PROXY_PORT).input)
        assertEquals(Row.Field.Input.PASSWORD, row<Row.Field>(Key.PROXY_PASSWORD).input)
        //not in use until the address is complete
        assertEquals(context.getString(com.phlox.tvwebbrowser.R.string.settings_proxy_incomplete),
            row<Row.Toggle>(Key.PROXY).summary)
        //WebView can not log in to a SOCKS proxy
        navigator.choose(Key.PROXY_TYPE, ProxySettings.Type.SOCKS5.ordinal)
        assertEquals(ProxySettings.Type.SOCKS5, store.proxyType)
        assertFalse(Key.PROXY_USERNAME in keys())
        assertFalse(Key.PROXY_PASSWORD in keys())
    }

    @Test
    fun dnsServerIsChosenInAdvanced() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        val row = row<Row.Choice>(Key.DNS)
        assertEquals(DnsSettings.Provider.entries.size, row.options.size)
        assertEquals(DnsSettings.Provider.SYSTEM.ordinal, row.selected)
        assertEquals(context.getString(R.string.settings_dns_summary), row.summary)
        assertFalse(Key.DNS_URL in keys())

        navigator.choose(Key.DNS, DnsSettings.Provider.CLOUDFLARE.ordinal)
        assertEquals(DnsSettings.Provider.CLOUDFLARE, store.dnsProvider)
        assertEquals("Cloudflare", row<Row.Choice>(Key.DNS).options[DnsSettings.Provider.CLOUDFLARE.ordinal])
        assertEquals(context.getString(R.string.settings_dns_in_use_s, "Cloudflare"), row<Row.Choice>(Key.DNS).summary)
        assertFalse(Key.DNS_URL in keys())
        //the DNS comes before the proxy
        assertTrue(keys().indexOf(Key.DNS) < keys().indexOf(Key.PROXY))
    }

    @Test
    fun anotherDnsServerIsUsedOnceItsAddressIsOne() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        navigator.choose(Key.DNS, DnsSettings.Provider.CUSTOM.ordinal)
        assertEquals(DnsSettings.Provider.CUSTOM, store.dnsProvider)
        assertEquals(context.getString(R.string.settings_dns_incomplete), row<Row.Choice>(Key.DNS).summary)
        assertNull(row<Row.Field>(Key.DNS_URL).summary)

        navigator.setText(Key.DNS_URL, "dns.example.com")
        assertEquals(context.getString(R.string.settings_dns_bad_url), row<Row.Field>(Key.DNS_URL).summary)
        assertNull(store.dns)

        navigator.setText(Key.DNS_URL, " https://dns.example.com/dns-query ")
        assertEquals("https://dns.example.com/dns-query", store.customDnsUrl)
        assertNull(row<Row.Field>(Key.DNS_URL).summary)
        assertEquals(context.getString(R.string.settings_dns_in_use_s, "dns.example.com"), row<Row.Choice>(Key.DNS).summary)
    }

    @Test
    fun theProxyFindsTheSitesWhileItIsInUse() {
        store.dnsProvider = DnsSettings.Provider.GOOGLE
        store.proxyEnabled = true
        store.proxyHost = "proxy.example.com"
        store.proxyPort = 3128
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        assertEquals(context.getString(R.string.settings_dns_proxy), row<Row.Choice>(Key.DNS).summary)
    }

    @Test
    fun dnsIsHiddenWhereTheEngineHasNone() {
        store.supportsDns = false
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        assertFalse(Key.DNS in keys())
    }

    @Test
    fun theTimeHistoryIsKeptIsChosenInAdvanced() {
        val navigator = navigator(tvUi = false)
        navigator.show(Category.ADVANCED)
        val row = row<Row.Choice>(Key.HISTORY_RETENTION)
        assertEquals(Config.HistoryRetention.entries.size, row.options.size)
        assertEquals(Config.HistoryRetention.YEAR.ordinal, row.selected)

        navigator.choose(Key.HISTORY_RETENTION, Config.HistoryRetention.MONTH.ordinal)
        assertEquals(Config.HistoryRetention.MONTH, store.historyRetention)
        assertEquals(Config.HistoryRetention.MONTH.ordinal, row<Row.Choice>(Key.HISTORY_RETENTION).selected)
    }

    @Test
    fun proxyIsHiddenWhereTheEngineHasNone() {
        store.supportsProxy = false
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        assertFalse(Key.PROXY in keys())
    }

    @Test
    fun proxyAddressGivesItsPortAndType() {
        store.proxyEnabled = true
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        navigator.setText(Key.PROXY_HOST, " socks5://user@proxy.example.com:1080/ ")
        assertEquals("proxy.example.com", store.proxyHost)
        assertEquals(1080, store.proxyPort)
        assertEquals(ProxySettings.Type.SOCKS5, store.proxyType)
        assertEquals("1080", row<Row.Field>(Key.PROXY_PORT).text)
        assertEquals(ProxySettings(ProxySettings.Type.SOCKS5, "proxy.example.com", 1080), store.proxy)
        navigator.setText(Key.PROXY_HOST, "[2001:db8::1]:3128")
        assertEquals("[2001:db8::1]", store.proxyHost)
        assertEquals(3128, store.proxyPort)
        navigator.setText(Key.PROXY_HOST, "2001:db8::2")
        assertEquals("2001:db8::2", store.proxyHost)
        assertEquals(3128, store.proxyPort)
    }

    @Test
    fun badProxyPortIsTold() {
        store.proxyEnabled = true
        store.proxyHost = "proxy.example.com"
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        navigator.setText(Key.PROXY_PORT, "70000")
        assertEquals(70000, store.proxyPort)
        assertTrue(row<Row.Field>(Key.PROXY_PORT).summary != null)
        assertNull(store.proxy)
        navigator.setText(Key.PROXY_PORT, "8080")
        assertNull(row<Row.Field>(Key.PROXY_PORT).summary)
        assertEquals(8080, store.proxy?.port)
        //the password keeps its spaces, the user name does not
        navigator.setText(Key.PROXY_USERNAME, " user ")
        navigator.setText(Key.PROXY_PASSWORD, " pass ")
        assertEquals("user" to " pass ", store.proxy?.credentials)
    }

    @Test
    fun clearBrowsingDataTellsWhenDone() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        navigator.act(row<Row.Action>(Key.CLEAR_DATA))
        assertEquals(listOf("clear browsing data",
            "message " + context.getString(com.phlox.tvwebbrowser.R.string.clear_browsing_data_done)), log.takeLast(2))
    }

    @Test
    fun cursorSettingsKeepTheirRange() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.REMOTE)
        navigator.setSlider(Key.CURSOR_SPEED, 1000)
        assertEquals(Config.CURSOR_PHYSICS_PERCENT_MAX, store.cursorSpeed)
        navigator.setSlider(Key.CURSOR_ACCELERATION, 0)
        assertEquals(Config.CURSOR_PHYSICS_PERCENT_MIN, store.cursorAcceleration)
        assertEquals(Shortcut.entries.size, rows().count { it is Row.ShortcutKey })
        navigator.act(rows().first { it is Row.ShortcutKey })
        assertEquals("capture ${Shortcut.entries.first()}", log.last())
    }

    @Test
    fun cursorPointerIsChosen() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.REMOTE)
        assertEquals(Config.CursorPointer.AUTO.ordinal, row<Row.Choice>(Key.CURSOR_POINTER).selected)
        navigator.choose(Key.CURSOR_POINTER, Config.CursorPointer.MOUSE.ordinal)
        assertEquals(Config.CursorPointer.MOUSE, store.cursorPointer)
        assertEquals(Config.CursorPointer.MOUSE.ordinal, row<Row.Choice>(Key.CURSOR_POINTER).selected)
        navigator.choose(Key.CURSOR_POINTER, Config.CursorPointer.TOUCH.ordinal)
        assertEquals(Config.CursorPointer.TOUCH, store.cursorPointer)
    }

    @Test
    fun mouseRightButtonGoesBackUntilTurnedOff() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.REMOTE)
        assertTrue(row<Row.Toggle>(Key.MOUSE_RIGHT_BUTTON).checked)
        navigator.toggle(Key.MOUSE_RIGHT_BUTTON)
        assertFalse(store.mouseRightButtonBack)
        assertFalse(row<Row.Toggle>(Key.MOUSE_RIGHT_BUTTON).checked)
        navigator.show(Category.APPEARANCE)
        assertFalse(Key.MOUSE_RIGHT_BUTTON in keys())
    }

    /** Phones have no Remote and cursor category: the row is in Appearance */
    @Test
    fun phoneHasTheMouseRightButtonInAppearance() {
        val navigator = navigator(tvUi = false)
        navigator.show(Category.APPEARANCE)
        assertTrue(row<Row.Toggle>(Key.MOUSE_RIGHT_BUTTON).checked)
        navigator.toggle(Key.MOUSE_RIGHT_BUTTON)
        assertFalse(store.mouseRightButtonBack)
    }

    @Test
    fun updatesOnlyInTheGenericBuild() {
        store.builtInUpdates = false
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ABOUT)
        assertTrue(store.checks.isEmpty())
        assertFalse(Key.AUTO_UPDATE in keys())
        assertTrue(Key.LINK_SOURCE in keys())
    }

    @Test
    fun newVersionCanBeInstalled() {
        store.updates = SettingsNavigator.Updates(listOf("release", "beta"), "9.9.9")
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ABOUT)
        assertEquals(listOf(false), store.checks)
        assertEquals("Update", screen.categories.first { it.category == Category.ABOUT }.badge)
        navigator.act(row<Row.Action>(Key.UPDATE))
        assertEquals("update", log.last())
        assertTrue(row<Row.Choice>(Key.UPDATE_CHANNEL).segmented)
        navigator.choose(Key.UPDATE_CHANNEL, 1)
        assertEquals("beta", store.updateChannel)
        assertEquals(listOf(false, true), store.checks)
        //without automatic checks neither the version nor the channel is shown
        navigator.toggle(Key.AUTO_UPDATE)
        assertFalse(Key.UPDATE in keys())
        assertFalse(Key.UPDATE_CHANNEL in keys())
        assertNull(screen.categories.first { it.category == Category.ABOUT }.badge)
    }

    @Test
    fun linksOpenTheirPages() {
        val navigator = navigator(tvUi = false)
        navigator.show(Category.ABOUT)
        navigator.act(row<Row.Link>(Key.LINK_LICENSE))
        assertEquals("open ${SettingsNavigator.URL_LICENSE}", log.last())
    }

    @Test
    fun noticesOfThirdPartyComponentsAreListedInAbout() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ABOUT)
        val section = screen.sections.first { it.title == context.getString(R.string.settings_group_third_party) }
        val rows = section.rows.map { it as Row.Notice }
        assertEquals(listOf("Library A", "Logos"), rows.map { it.title })
        assertEquals("Apache License 2.0", rows[0].summary)
        //rows of one key are told apart by their ids
        assertEquals(2, rows.map { it.id }.distinct().size)
        navigator.act(rows[1])
        assertEquals("notice b", log.last())
        //nothing to list: no section
        store.notices = emptyList()
        navigator.show(Category.ABOUT)
        assertTrue(screen.sections.none { it.title == context.getString(R.string.settings_group_third_party) })
    }

    @Test
    fun downloadFolderIsChosenInThePickerAndReset() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        val default = context.getString(R.string.settings_download_folder_default)
        val choose = context.getString(R.string.settings_download_folder_choose)
        var row = row<Row.Choice>(Key.DOWNLOAD_FOLDER)
        assertEquals(listOf(default, choose), row.options)
        assertEquals(0, row.selected)
        assertFalse(row.segmented)
        //cancelled: nothing changes
        navigator.choose(Key.DOWNLOAD_FOLDER, 1)
        assertEquals("pick folder", log.last())
        assertEquals(0, row<Row.Choice>(Key.DOWNLOAD_FOLDER).selected)
        pickedFolder = "USB/Movies"
        navigator.choose(Key.DOWNLOAD_FOLDER, 1)
        row = row(Key.DOWNLOAD_FOLDER)
        assertEquals(listOf(default, "USB/Movies", choose), row.options)
        assertEquals(1, row.selected)
        //the chosen folder again: no picker
        log.clear()
        navigator.choose(Key.DOWNLOAD_FOLDER, 1)
        assertTrue(log.isEmpty())
        assertEquals("USB/Movies", store.downloadFolderName)
        navigator.choose(Key.DOWNLOAD_FOLDER, 0)
        assertNull(store.downloadFolderName)
        assertEquals(listOf(default, choose), row<Row.Choice>(Key.DOWNLOAD_FOLDER).options)
    }

    @Test
    fun askBeforeDownloadIsOnByDefaultAndShownWithoutAPicker() {
        store.downloadFolderPickerAvailable = false
        val navigator = navigator(tvUi = false)
        navigator.show(Category.ADVANCED)
        assertTrue(row<Row.Toggle>(Key.ASK_BEFORE_DOWNLOAD).checked)
        navigator.toggle(Key.ASK_BEFORE_DOWNLOAD)
        assertFalse(store.askBeforeDownload)
        assertFalse(row<Row.Toggle>(Key.ASK_BEFORE_DOWNLOAD).checked)
    }

    @Test
    fun downloadFolderNeedsAPicker() {
        store.downloadFolderPickerAvailable = false
        val navigator = navigator(tvUi = true)
        navigator.show(Category.ADVANCED)
        assertFalse(Key.DOWNLOAD_FOLDER in keys())
        //a folder chosen before can still be reset, and its option opens nothing
        store.downloadFolderName = "Movies"
        navigator.show(Category.ADVANCED)
        assertEquals(listOf(context.getString(R.string.settings_download_folder_default), "Movies"),
            row<Row.Choice>(Key.DOWNLOAD_FOLDER).options)
        navigator.choose(Key.DOWNLOAD_FOLDER, 1)
        assertFalse("pick folder" in log)
        navigator.choose(Key.DOWNLOAD_FOLDER, 0)
        assertFalse(Key.DOWNLOAD_FOLDER in keys())
    }

    @Test
    fun keyNamesReadLikeTheRemote() {
        assertEquals("Refresh", KeyBinding.nameOfConstant("KEYCODE_REFRESH"))
        assertEquals("Rewind", KeyBinding.nameOfConstant("KEYCODE_MEDIA_REWIND"))
        assertEquals("Page down", KeyBinding.nameOfConstant("KEYCODE_PAGE_DOWN"))
        assertEquals("10000", KeyBinding.nameOfConstant("10000"))
        assertEquals("Play/Pause", KeyBinding.keyName(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals("Fast forward", KeyBinding.keyName(android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
    }

    @Test
    fun homeScreenChannelsAreOnlyOnTvsThatHaveThem() {
        navigator(tvUi = true).show(Category.SEARCH)
        assertTrue(Key.CHANNEL_BOOKMARKS in keys())
        assertTrue(Key.CHANNEL_TABS in keys())
        assertTrue(Key.CHANNEL_DOWNLOADS in keys())

        navigator(tvUi = false).show(Category.SEARCH)
        assertFalse(Key.CHANNEL_BOOKMARKS in keys())

        store.supportsHomeChannels = false
        navigator(tvUi = true).show(Category.SEARCH)
        assertFalse(Key.CHANNEL_BOOKMARKS in keys())
        assertFalse(Key.CHANNEL_TABS in keys())
    }

    @Test
    fun channelTogglesGoToTheStore() {
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        assertFalse(Key.CHANNEL_BOOKMARKS_SOURCE in keys())
        navigator.toggle(row<Row.Toggle>(Key.CHANNEL_BOOKMARKS))
        navigator.toggle(row<Row.Toggle>(Key.CHANNEL_TABS))
        navigator.toggle(row<Row.Toggle>(Key.CHANNEL_DOWNLOADS))
        assertTrue(store.channelBookmarks && store.channelTabs && store.channelDownloads)
        assertTrue(row<Row.Toggle>(Key.CHANNEL_TABS).checked)
        //the source shows only while the bookmarks channel is on
        assertEquals(SettingsNavigator.CHANNEL_SOURCE_HOME_PAGE, row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE).selected)
    }

    @Test
    fun theBookmarksOfTheChannelComeFromAChosenFolder() {
        store.channelBookmarks = true
        val navigator = navigator(tvUi = true)
        navigator.show(Category.SEARCH)
        val source = row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE)
        assertEquals(listOf("Home page bookmarks", "All bookmarks", "Choose a folder…"), source.options)

        navigator.choose(Key.CHANNEL_BOOKMARKS_SOURCE, SettingsNavigator.CHANNEL_SOURCE_ALL)
        assertEquals(Config.ChannelBookmarksSource.ALL, store.channelBookmarksSource)
        assertEquals(SettingsNavigator.CHANNEL_SOURCE_ALL, row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE).selected)

        //the list has the top level first, then the folders as paths; nothing is chosen in it yet
        pickedOption = 2
        navigator.choose(Key.CHANNEL_BOOKMARKS_SOURCE, 2)
        assertEquals(listOf("Bookmarks (top level)", "News", "News / Local"), listOptions)
        assertEquals(-1, listChecked)
        assertEquals(Config.ChannelBookmarksSource.FOLDER, store.channelBookmarksSource)
        assertEquals(6L, store.channelBookmarksFolder)
        val chosen = row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE)
        assertEquals("News / Local", chosen.options[SettingsNavigator.CHANNEL_SOURCE_FOLDER])
        assertEquals(SettingsNavigator.CHANNEL_SOURCE_FOLDER, chosen.selected)
        assertEquals("Choose a folder…", chosen.options.last())

        //the chosen folder is checked in the list; cancelling changes nothing
        pickedOption = null
        navigator.choose(Key.CHANNEL_BOOKMARKS_SOURCE, chosen.options.lastIndex)
        assertEquals(2, listChecked)
        assertEquals(6L, store.channelBookmarksFolder)

        //the top level is a folder too
        pickedOption = 0
        navigator.choose(Key.CHANNEL_BOOKMARKS_SOURCE, chosen.options.lastIndex)
        assertEquals(0L, store.channelBookmarksFolder)
        assertEquals("Bookmarks (top level)", row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE).options[SettingsNavigator.CHANNEL_SOURCE_FOLDER])
    }

    @Test
    fun aGoneFolderShowsAsTheHomePage() {
        store.channelBookmarks = true
        store.setChannelBookmarks(Config.ChannelBookmarksSource.FOLDER, 99)
        navigator(tvUi = true).show(Category.SEARCH)
        val source = row<Row.Choice>(Key.CHANNEL_BOOKMARKS_SOURCE)
        assertEquals(SettingsNavigator.CHANNEL_SOURCE_HOME_PAGE, source.selected)
        assertEquals(3, source.options.size)
    }

    @Test
    fun theHomePageShowsTheBookmarksOfAChosenFolder() {
        //the phone has it too
        val navigator = navigator(tvUi = false)
        navigator.show(Category.SEARCH)
        val folder = row<Row.Choice>(Key.HOME_PAGE_BOOKMARKS_FOLDER)
        assertEquals(listOf("Home page bookmarks", "Choose a folder…"), folder.options)
        assertEquals(SettingsNavigator.HOME_PAGE_FOLDER_OWN, folder.selected)

        //the list has the top level first, then the folders as paths; nothing is chosen in it yet
        pickedOption = 1
        navigator.choose(Key.HOME_PAGE_BOOKMARKS_FOLDER, folder.options.lastIndex)
        assertEquals(listOf("Bookmarks (top level)", "News", "News / Local"), listOptions)
        assertEquals(-1, listChecked)
        assertEquals(5L, store.homePageBookmarksFolder)
        val chosen = row<Row.Choice>(Key.HOME_PAGE_BOOKMARKS_FOLDER)
        assertEquals(listOf("Home page bookmarks", "News", "Choose a folder…"), chosen.options)
        assertEquals(SettingsNavigator.HOME_PAGE_FOLDER_CHOSEN, chosen.selected)

        //the chosen folder is checked in the list
        pickedOption = null
        navigator.choose(Key.HOME_PAGE_BOOKMARKS_FOLDER, chosen.options.lastIndex)
        assertEquals(1, listChecked)

        navigator.choose(Key.HOME_PAGE_BOOKMARKS_FOLDER, SettingsNavigator.HOME_PAGE_FOLDER_OWN)
        assertEquals(FavoritesRepository.HOME_PAGE, store.homePageBookmarksFolder)

        //only bookmarks have a folder
        navigator.choose(Key.HOME_PAGE_LINKS, Config.HomePageLinksMode.LATEST_HISTORY.ordinal)
        assertFalse(Key.HOME_PAGE_BOOKMARKS_FOLDER in keys())
    }

    @Test
    fun aGoneHomePageFolderShowsAsTheHomePageOne() {
        store.homePageBookmarksFolder = 99
        navigator(tvUi = true).show(Category.SEARCH)
        val folder = row<Row.Choice>(Key.HOME_PAGE_BOOKMARKS_FOLDER)
        assertEquals(SettingsNavigator.HOME_PAGE_FOLDER_OWN, folder.selected)
        assertEquals(2, folder.options.size)
    }
}
