package com.phlox.tvwebbrowser.browser

/**
 * Runs the [BrowserAction]s the user triggers from anywhere: hotkeys, buttons and menus of the bar, voice.
 * The activity implements it; the shell gets the actions first (`BrowserShell.performAction`), then the activity
 * runs those the shell left.
 */
interface BrowserCommands {
    /**
     * Runs the [action]. From a key Back with no history left goes to the shell (`onNoBackHistory`), tab actions do
     * nothing while a video is in fullscreen or in the player; from the bar ([ActionOrigin.BAR]) a shell may act on
     * what the bar shows instead (see `TvShell.routeOf`).
     */
    fun perform(action: BrowserAction, origin: ActionOrigin = ActionOrigin.KEY)

    /**
     * Whether the [action] is there at all for the profile shown, the device and the shell (a refused one is not
     * offered); whether it can act on the current page is up to the shell
     */
    fun isAvailable(action: BrowserAction): Boolean
}
