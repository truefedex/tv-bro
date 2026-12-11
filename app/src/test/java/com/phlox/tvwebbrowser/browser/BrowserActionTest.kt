package com.phlox.tvwebbrowser.browser

import com.phlox.tvwebbrowser.activity.main.TvShell
import com.phlox.tvwebbrowser.activity.main.TvShell.Route
import com.phlox.tvwebbrowser.activity.main.view.ActionBar
import com.phlox.tvwebbrowser.singleton.shortcuts.Shortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

//Shortcut makes KeyEvents
@RunWith(RobolectricTestRunner::class)
class BrowserActionTest {
    /** Layouts of the bar and its menu keep actions by their ids: an id never changes */
    @Test
    fun idsAreStable() {
        assertEquals(listOf("back", "forward", "home", "reload", "stop", "voice_search", "find_in_page", "page_up",
            "page_down", "direct_navigation", "click", "new_tab", "close_tab", "next_tab", "previous_tab", "play_pause",
            "media_stop", "media_rewind", "media_fast_forward", "clear_browsing_data", "close_app", "site_settings",
            "page_videos", "bookmarks", "downloads", "incognito", "bookmark_page", "history", "send_to_tv",
            "settings", "switch_profile"), BrowserAction.entries.map { it.id })
        BrowserAction.entries.forEach { assertEquals(it, BrowserAction.ofId(it.id)) }
        assertNull(BrowserAction.ofId("unknown"))
    }

    /** The keys the users set are kept under these keys of the prefs */
    @Test
    fun shortcutsKeepTheirKeysAndOrder() {
        assertEquals(listOf("shortcut_nav_back", "shortcut_nav_forward", "shortcut_nav_home", "shortcut_refresh_page",
            "shortcut_voice_search", "shortcut_find_in_page", "shortcut_page_up", "shortcut_page_down",
            "shortcut_direct_navigation", "shortcut_click", "shortcut_new_tab", "shortcut_close_tab", "shortcut_next_tab",
            "shortcut_previous_tab", "shortcut_play_pause", "shortcut_media_stop", "shortcut_media_rewind",
            "shortcut_media_fast_forward", "shortcut_clear_browsing_data", "shortcut_bookmark_page", "shortcut_bookmarks",
            "shortcut_history", "shortcut_downloads", "shortcut_incognito", "shortcut_settings", "shortcut_close_app"),
            Shortcut.entries.map { it.prefsKey })
        //each shortcut runs the action of its name, and no action has two
        Shortcut.entries.forEach { assertEquals(it.name, it.action.name) }
    }

    /**
     * From a key everything goes to the activity as before; from the bar Back stays in the bar (no
     * `onNoBackHistory`, which would close it) and Home closes it; the panels open under their buttons
     */
    @Test
    fun theTvShellRoutesActionsByOrigin() {
        val bar = mapOf(BrowserAction.NAVIGATE_BACK to Route.BACK_IN_PLACE,
            BrowserAction.NAVIGATE_HOME to Route.HOME_CLOSING_BAR, BrowserAction.SITE_SETTINGS to Route.SITE_PANEL,
            BrowserAction.PAGE_VIDEOS to Route.VIDEOS_PANEL, BrowserAction.BOOKMARKS to Route.BOOKMARKS_PANEL,
            BrowserAction.DOWNLOADS to Route.DOWNLOADS_PANEL, BrowserAction.BOOKMARK_PAGE to Route.BOOKMARK_PAGE,
            BrowserAction.HISTORY to Route.HISTORY, BrowserAction.SEND_TO_TV to Route.SEND_SCREEN)
        val shellOnly = bar - BrowserAction.NAVIGATE_BACK - BrowserAction.NAVIGATE_HOME
        for (action in BrowserAction.entries) {
            assertEquals(action.id, bar[action] ?: Route.ACTIVITY, TvShell.routeOf(action, ActionOrigin.BAR))
            assertEquals(action.id, shellOnly[action] ?: Route.ACTIVITY, TvShell.routeOf(action, ActionOrigin.KEY))
        }
        //the keys of the shortcuts older than the registry run as before: none of them goes to the shell; the keys of
        //the panels and screens of the bar (added later) open them as the bar does
        Shortcut.entries.takeWhile { it != Shortcut.BOOKMARK_PAGE }
            .forEach { assertEquals(Route.ACTIVITY, TvShell.routeOf(it.action, ActionOrigin.KEY)) }
        assertEquals(Route.BOOKMARKS_PANEL, TvShell.routeOf(Shortcut.BOOKMARKS.action, ActionOrigin.KEY))
    }

    /** Refresh of the bar stops a page that loads; the key of Refresh only reloads */
    @Test
    fun refreshOfTheBarStopsWhileLoading() {
        assertEquals(BrowserAction.STOP_LOADING, ActionBar.refreshAction(loading = true))
        assertEquals(BrowserAction.REFRESH_PAGE, ActionBar.refreshAction(loading = false))
        assertEquals(BrowserAction.REFRESH_PAGE, Shortcut.REFRESH_PAGE.action)
    }
}
