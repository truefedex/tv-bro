package com.phlox.tvwebbrowser.activity.main

import android.view.KeyEvent
import com.phlox.tvwebbrowser.webengine.DownloadRequest
import com.phlox.tvwebbrowser.webengine.MediaCommand
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import com.phlox.tvwebbrowser.browser.ActionOrigin
import com.phlox.tvwebbrowser.browser.BrowserAction
import com.phlox.tvwebbrowser.browser.BrowserCommands
import com.phlox.tvwebbrowser.browser.BrowserController
import com.phlox.tvwebbrowser.browser.BrowserUiEvent
import com.phlox.tvwebbrowser.browser.BrowsingDataKind
import com.phlox.tvwebbrowser.browser.CurrentTabState
import com.phlox.tvwebbrowser.model.BrowserTab
import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.utils.BackNavigationEventsAdapter
import com.phlox.tvwebbrowser.webengine.EngineUiHost
import com.phlox.tvwebbrowser.widgets.cursor.CursorDrawerDelegate

/**
 * The look of the browser screen (the TV one now, a phone one later): its views and how they show
 * the browser. [MainActivity] keeps what does not depend on the look and gives it as [Host]:
 * the browser core, intents, navigation, incognito, downloads, keys and the screen's Back dispatcher.
 */
interface BrowserShell {
    /** The content of the activity */
    val root: View

    /** Holds the engine views of the tabs */
    val tabsContainer: ViewGroup

    /**
     * The orientation the activity asks for (one of ActivityInfo.SCREEN_ORIENTATION_*). The activity is
     * not recreated when the screen rotates or changes its size (the engine views live as long as their
     * tabs): the shell's views adapt themselves.
     */
    val screenOrientation: Int

    /**
     * Adds the Back callbacks of the shell's overlays to the screen's [dispatcher] (the callback added
     * last goes first), with [fullscreen] (enabled while a page shows a fullscreen view) at its place among them.
     */
    fun registerBackCallbacks(dispatcher: OnBackPressedDispatcher, fullscreen: OnBackPressedCallback)

    /**
     * The engine view of the [tab] was created. It is created again when the engine dropped it to free
     * memory, so its settings that belong to the look are set here.
     */
    fun onTabViewCreated(tab: BrowserTab)

    /**
     * The page shows or hides a fullscreen view (a video) in the engine view of its tab; the system bars
     * are already hidden or shown
     */
    fun onFullscreenChanged(fullscreen: Boolean) {}

    /**
     * A long press of the Back key may run its shortcut now: a Back would go to the page or the bar over it, not to
     * a panel, a screen or a video; else the press is an ordinary Back
     */
    fun takesLongBack(): Boolean = false

    /**
     * A key event before the views and the shortcuts get it (Back goes to the back callbacks instead)
     * @return true if the shell took it
     */
    fun dispatchKeyEvent(event: KeyEvent): Boolean = false

    /**
     * The arrows of keyboards (and of remotes the system takes for keyboards) leave text fields at the ends of
     * their text, as the D-pad does ([com.phlox.tvwebbrowser.utils.KeyboardArrows]); else they stay in the field
     */
    val keyboardArrowsLeaveTextFields: Boolean get() = false

    /**
     * The video takes the D-pad (the video mode, the built-in player): the joystick motion of game controllers, whose
     * D-pad is mostly a hat, then goes to the platform, which makes D-pad keys of it ([dispatchKeyEvent] gets them),
     * not to the views, where the cursor of the page would take it ([com.phlox.tvwebbrowser.utils.JoystickDpadRouter])
     */
    fun takesDpad(): Boolean = false

    /** A media key of the remote (play/pause, stop, rewind, fast forward) before the page gets it; @return true if taken */
    fun onMediaCommand(command: MediaCommand): Boolean = false

    /**
     * The picture-in-picture window of the built-in player was expanded: its video goes on in the player of the
     * shell ([com.phlox.tvwebbrowser.player.PictureInPicturePlayback.takeBack]). @return false if the shell has
     * no player
     */
    fun showPictureInPicturePlayer(): Boolean = false

    /** The page of the current tab scrolled vertically to [scrollY] by [dy] (in pixels, positive downwards) */
    fun onPageScrolled(scrollY: Int, dy: Int) {}

    /** Shows that the app is busy (loading the tabs, leaving the incognito mode) */
    fun showBusy(busy: Boolean)

    /** The saved tabs are loaded and the start tab is shown */
    fun onTabsLoaded()

    fun render(state: CurrentTabState)

    /** The events that concern the look; the activity handles the others (other apps, permissions) */
    fun onUiEvent(event: BrowserUiEvent)

    /** Back found no history in the current tab */
    fun onNoBackHistory()

    /** Something the user started will show a page (a new tab, a voice search): hide what covers it */
    fun showPage()

    /**
     * Opens a new tab with the home page at the end (the New tab hotkey). With a blank home page there is
     * nothing to do on the page, so the shell offers the address instead.
     */
    fun openNewTab()

    /** Shows a toast at the bottom center of the window: an [icon] and one line */
    fun showMessage(@DrawableRes icon: Int, message: String)

    /** The [download] started: the shell tells about it */
    fun onDownloadStarted(download: Download)

    /** Opens the settings at the [category] (the first one on TV, the list of the categories on the phone) */
    fun showSettings(category: SettingsNavigator.Category? = null)

    /** Opens the find bar of the current page (Find in page), its field focused with the keyboard */
    fun showFindInPage()

    /**
     * Turns the direct navigation mode of the current tab on or off and tells which it is now (the hotkey;
     * a shell without the virtual cursor does nothing)
     */
    fun toggleDirectNavigation() {}

    /**
     * Clicks the page where the virtual cursor stands, also in the direct navigation mode (the Click hotkey: controls
     * that take only a pointer, such as a player in a frame of another site); a shell without the virtual cursor does
     * nothing
     */
    fun clickAtCursor() {}

    /**
     * Runs the [action] if the shell does it itself: its panels and screens, or a way of its own from the [origin]
     * (the activity runs the rest, see [BrowserCommands.perform])
     * @return false to leave the action to the activity
     */
    fun performAction(action: BrowserAction, origin: ActionOrigin): Boolean = false

    /** Whether the shell has the [action] at all (one it has nothing for is not offered) */
    fun supportsAction(action: BrowserAction): Boolean = true

    /** Opens all downloads, the download [focusId] focused (else the first one) */
    fun showAllDownloads(focusId: Long? = null)

    fun showContextMenu(
        tab: BrowserTab, uiHost: EngineUiHost, cursorDrawer: CursorDrawerDelegate,
        baseUri: String?, linkUri: String?, srcUri: String?,
        title: String?, altText: String?, textContent: String?, x: Int, y: Int
    )

    /**
     * What the shells get from the activity.
     */
    interface Host {
        val activity: AppCompatActivity
        val controller: BrowserController
        val settingsModel: SettingsModel
        /** Actions of hotkeys and buttons */
        val commands: BrowserCommands
        /** What the downloads screens change */
        val downloadCommands: DownloadsNavigator.Commands
        /** Turns Back events of keys, the system and game controllers into the screen's Back */
        val backEvents: BackNavigationEventsAdapter

        /** Loads the url in the current tab (in a new one if there is none) */
        fun navigate(url: String)
        /** Navigates to the url or searches the text */
        fun search(text: String)
        /** Opens the url in a new tab at [index] and shows it ([showPage]) */
        fun openInNewTab(url: String, index: Int): BrowserTab?
        /** Leaves the incognito mode if it is on and finishes the activity */
        fun closeWindow()
        fun toggleIncognitoMode()
        /** There is a kids profile to turn on: the TV interface, and an engine that keeps the data of its pages apart */
        val kidsProfileAvailable: Boolean
        /** The kids profile is on: the menu offers the other profile */
        val kidsProfileEnabled: Boolean
        /** Goes to the other profile, the kids or the main one; leaving the kids profile asks for its PIN */
        fun switchProfile()
        /** Turns ad blocking of the current site on or off; the page reloads */
        fun toggleSiteAdBlock()
        /** Lets the user choose the popup blocking level of the current site */
        fun choosePopupBlockLevel()
        /** Lets the user choose the site view (desktop or mobile) of the current site; the page reloads */
        fun chooseSiteView()
        /** Asks whether to clear the cookies, stored data and cache of the current site; the page reloads */
        fun clearSiteData()
        /**
         * Asks which browsing data to clear in which profile ([BrowsingDataKind]) and clears them; [onCleared], to
         * tell it where the user is, is not called when the user cancels, nor when it failed (told by a toast)
         */
        fun clearBrowsingData(onCleared: () -> Unit)
        /** Downloads a file (not from the engine: a link the shell offers, as a video of the page) */
        fun download(request: DownloadRequest)
        /** Starts a download whose bytes the shell writes (a file a phone sends), see [DownloadLauncher.receive] */
        suspend fun receiveDownload(request: DownloadRequest): DownloadLauncher.Incoming?
        /** Copies the [url] to the clipboard and tells it */
        fun copyToClipboard(url: String)
    }
}
