package com.phlox.tvwebbrowser.activity.main

import androidx.annotation.StringRes
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.model.FullscreenPlayer

/** The name of the player in the choices */
@get:StringRes
val FullscreenPlayer.title: Int
    get() = when (this) {
        FullscreenPlayer.BUILT_IN -> R.string.built_in_player
        FullscreenPlayer.SITE -> R.string.site_player
        FullscreenPlayer.SITE_PLAIN -> R.string.site_player_plain
    }

/** The short value of a row */
@get:StringRes
val FullscreenPlayer.shortTitle: Int
    get() = when (this) {
        FullscreenPlayer.BUILT_IN -> R.string.player_for_site_built_in
        FullscreenPlayer.SITE -> R.string.player_for_site_site
        FullscreenPlayer.SITE_PLAIN -> R.string.player_for_site_plain
    }

/** What the player is good for */
@get:StringRes
val FullscreenPlayer.summary: Int
    get() = when (this) {
        FullscreenPlayer.BUILT_IN -> R.string.built_in_player_summary
        FullscreenPlayer.SITE -> R.string.site_player_summary
        FullscreenPlayer.SITE_PLAIN -> R.string.site_player_plain_summary
    }

/** Tells that the player is the default now */
@get:StringRes
val FullscreenPlayer.defaultCaption: Int
    get() = when (this) {
        FullscreenPlayer.BUILT_IN -> R.string.player_default_built_in
        FullscreenPlayer.SITE -> R.string.player_default_site
        FullscreenPlayer.SITE_PLAIN -> R.string.player_default_plain
    }
