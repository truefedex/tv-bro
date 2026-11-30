package com.phlox.tvwebbrowser.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey


@Entity(tableName = "hosts", indices = arrayOf(
    Index(value = ["host_name"], name = "hosts_name_idx", unique = true)
))
class HostConfig(
    @ColumnInfo(name = "host_name")
    val hostName: String
) {
    @PrimaryKey(autoGenerate = true)
    var id: Long = 0
    @ColumnInfo(name = "popup_block_level")
    var popupBlockLevel: Int? = null
    var favicon: String? = null
    /** Ads blocking on this host; null if it follows the global setting */
    var adblock: Boolean? = null
    /**
     * The view pages of this host load in, the [com.phlox.tvwebbrowser.webengine.SiteView.code] (the column kept
     * its name of when it was true for desktop and false for mobile); null if it follows the default
     */
    @ColumnInfo(name = "desktop_view")
    var siteView: Int? = null
    /**
     * The player of the videos this host puts in fullscreen, the [FullscreenPlayer.code] (the column kept its name
     * of when it was true for the built-in player and false for the one of the site); null if they follow the default
     */
    @ColumnInfo(name = "built_in_player")
    var player: Int? = null
    /**
     * The zoom of the pages of this host in percent, below 100 to show more of them (their layout gets wider);
     * null for 100
     */
    @ColumnInfo(name = "page_zoom")
    var pageZoom: Int? = null
    /**
     * The site filter lets this site in (the row of a registrable domain, with its subdomains): a parent allowed it
     * with the PIN at [allowedAt] until [allowedUntil] (`Long.MAX_VALUE`: for good); null if it is not allowed
     */
    @ColumnInfo(name = "allowed_at")
    var allowedAt: Long? = null
    @ColumnInfo(name = "allowed_until")
    var allowedUntil: Long? = null

    companion object {
        const val POPUP_BLOCK_NONE = 0
        const val POPUP_BLOCK_DIALOGS = 1
        const val POPUP_BLOCK_NEW_AUTO_OPENED_TABS = 2
        const val POPUP_BLOCK_NEW_TABS_EVEN_BY_USER_GESTURE = 3

        const val DEFAULT_BLOCK_POPUPS_VALUE = POPUP_BLOCK_NEW_AUTO_OPENED_TABS
    }
}