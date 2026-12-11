package com.phlox.tvwebbrowser.webengine

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup

interface WebEngine {
    val url: String?
    /**
     * The User-Agent the engine sends now (the one of the site view or the user's), for downloads; null if
     * unknown
     */
    val userAgentString: String?

    fun getWebEngineName(): String

    /**
     * Prefix of the names of tab state files saved by this engine ("" or "name:"),
     * so that the state saved by another engine is not restored.
     */
    val stateFilePrefix: String get() = ""

    /**
     * Cookies of this engine for [url] ("Cookie" header value), to download the url outside of the engine.
     * Null if there are none or the engine does not share them (then its downloads should come with a stream).
     */
    fun getCookies(url: String): String? = null
    fun saveState(): Any?//Bundle or any Object convertible to string
    fun restoreState(savedInstanceState: Any)
    fun stateFromBytes(bytes: ByteArray): Any?
    fun loadUrl(url: String)
    fun canGoForward(): Boolean
    fun goForward()
    fun canZoomIn(): Boolean
    fun zoomIn()
    fun canZoomOut(): Boolean
    fun zoomOut()
    fun zoomBy(zoomBy: Float)
    fun evaluateJavascript(script: String)
    fun setNetworkAvailable(connected: Boolean)
    fun getView(): View?
    @Throws(Exception::class)
    fun getOrCreateView(activityContext: Context): View
    fun canGoBack(): Boolean
    fun goBack()
    fun reload()
    /** Stops loading the page; the engine may report the page as finished */
    fun stopLoading()
    fun onResume()
    fun onPause()
    fun hideFullscreenView()
    fun togglePlayback()
    /**
     * A picture of the page (into [bitmap] when it fits). [onScreen]: the page is shown and the caller covers it
     * right after, so the engine may take what the screen shows (nothing else may cover the page meanwhile)
     */
    suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean = false): Bitmap?
    /**
     * At this point of time web view should be already created but not attached to window
     */
    fun onAttachToWindow(callback: WebEngineCallbacks, parent: ViewGroup)
    fun onDetachFromWindow(completely: Boolean, destroyTab: Boolean)
    /**
     * The tab is in the background: drop the page (its view, its session), keeping what restores it when the tab
     * is attached again. Nothing while the page is shown; called again for a tab whose page is dropped already.
     */
    fun trimMemory()
    fun isSameSession(internalRepresentation: Any): Boolean
    fun stopPlayback()
    fun rewind()
    fun fastForward()
}