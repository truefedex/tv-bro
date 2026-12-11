package com.phlox.tvwebbrowser.browser

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.phlox.tvwebbrowser.R

/**
 * An action of the browser the user can run: from a key ([com.phlox.tvwebbrowser.singleton.shortcuts.Shortcut]),
 * a button of the bar or a row of its ⋮ menu. [BrowserCommands.perform] runs it.
 *
 * @param id stable: layouts of the bar and its menu keep actions by it, so it never changes
 * @param titleResId its name on a button or a menu row (a shell may show another one, see [SWITCH_PROFILE])
 * @param icon 0 for none
 */
enum class BrowserAction(val id: String, @StringRes val titleResId: Int, @DrawableRes val icon: Int = 0) {
    NAVIGATE_BACK("back", R.string.navigate_back, R.drawable.ic_back),
    NAVIGATE_FORWARD("forward", R.string.navigate_forward, R.drawable.ic_forward),
    NAVIGATE_HOME("home", R.string.home_page, R.drawable.ic_home),
    REFRESH_PAGE("reload", R.string.refresh_page, R.drawable.ic_refresh),
    STOP_LOADING("stop", R.string.stop_loading, R.drawable.ic_stop),
    VOICE_SEARCH("voice_search", R.string.voice_search, R.drawable.ic_voice_search),
    FIND_IN_PAGE("find_in_page", R.string.find_in_page, R.drawable.ic_search),
    PAGE_UP("page_up", R.string.page_up),
    PAGE_DOWN("page_down", R.string.page_down),
    DIRECT_NAVIGATION("direct_navigation", R.string.direct_navigation_mode_title, R.drawable.ic_dpad_mode),
    /** Clicks the page where the virtual cursor stands, also in the direct navigation mode; keys only (not in the bar) */
    CLICK("click", R.string.click_at_cursor),
    NEW_TAB("new_tab", R.string.new_tab, R.drawable.ic_new_tab),
    CLOSE_TAB("close_tab", R.string.close_tab, R.drawable.ic_close),
    NEXT_TAB("next_tab", R.string.next_tab),
    PREVIOUS_TAB("previous_tab", R.string.previous_tab),
    PLAY_PAUSE("play_pause", R.string.play_pause, R.drawable.ic_play),
    MEDIA_STOP("media_stop", R.string.media_stop, R.drawable.ic_stop),
    MEDIA_REWIND("media_rewind", R.string.media_rewind, R.drawable.ic_fast_rewind),
    MEDIA_FAST_FORWARD("media_fast_forward", R.string.media_fast_forward, R.drawable.ic_fast_forward),
    CLEAR_BROWSING_DATA("clear_browsing_data", R.string.clear_browsing_data, R.drawable.ic_clear_all),
    CLOSE_APP("close_app", R.string.close_application, R.drawable.ic_close),
    /** The site panel of the current page (its connection and settings) */
    SITE_SETTINGS("site_settings", R.string.site_settings, R.drawable.ic_site),
    /** The panel of the videos of the page other apps can play */
    PAGE_VIDEOS("page_videos", R.string.videos_on_page, R.drawable.ic_video),
    BOOKMARKS("bookmarks", R.string.bookmarks, R.drawable.ic_favorites),
    DOWNLOADS("downloads", R.string.downloads, R.drawable.ic_downloads),
    /** Turns the incognito mode on or off */
    INCOGNITO("incognito", R.string.incognito_mode, R.drawable.ic_incognito),
    /** Adds the current page to the bookmarks, or opens the form of its bookmark */
    BOOKMARK_PAGE("bookmark_page", R.string.bookmark_this_page, R.drawable.ic_favorites),
    HISTORY("history", R.string.history, R.drawable.ic_history),
    SEND_TO_TV("send_to_tv", R.string.send_title, R.drawable.ic_devices),
    SETTINGS("settings", R.string.settings, R.drawable.ic_settings),
    /**
     * The other profile: the main one (behind the PIN) in the kids profile, the kids one in the main one; shells name it
     * after that profile, this title and icon are those of the main one
     */
    SWITCH_PROFILE("switch_profile", R.string.profile_main, R.drawable.ic_lock);

    companion object {
        private val byId = entries.associateBy { it.id }

        /** The action of a kept [id], null for one this version does not know */
        fun ofId(id: String): BrowserAction? = byId[id]
    }
}

/** Where the user ran an action: actions of the bar act on what the bar shows (see [BrowserCommands.perform]) */
enum class ActionOrigin {
    /** A key, voice or anything outside the bar */
    KEY,
    /** A button of the bar or a row of its ⋮ menu, while the bar is open */
    BAR
}
