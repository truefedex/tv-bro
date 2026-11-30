package com.phlox.tvwebbrowser.model

/**
 * What plays the videos pages put in fullscreen on TV, in the order the choices list them:
 * - [BUILT_IN]: the built-in player (TV Bro player), where it can.
 * - [SITE]: the player of the site, with the remote controlling the video (the video mode and its seek bar).
 * - [SITE_PLAIN]: the player of the site as it is: no video mode, the cursor, a mouse and a keyboard control it.
 *
 * [code] is how the player of a host is stored (0 and 1 were false and true, when there were only two).
 */
enum class FullscreenPlayer(val code: Int) {
    BUILT_IN(1),
    SITE(0),
    SITE_PLAIN(2);

    companion object {
        fun ofCode(code: Int?): FullscreenPlayer? = entries.firstOrNull { it.code == code }
    }
}
