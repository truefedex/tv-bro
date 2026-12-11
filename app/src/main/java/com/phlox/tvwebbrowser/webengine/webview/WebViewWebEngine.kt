package com.phlox.tvwebbrowser.webengine.webview

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.appcompat.app.AlertDialog
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.model.BrowserTab
import com.phlox.tvwebbrowser.net.AppProxy
import com.phlox.tvwebbrowser.net.DnsSettings
import com.phlox.tvwebbrowser.net.ProxySettings
import com.phlox.tvwebbrowser.utils.Utils
import com.phlox.tvwebbrowser.webengine.DownloadRequest
import com.phlox.tvwebbrowser.webengine.EngineSpecificSetting
import com.phlox.tvwebbrowser.webengine.LoadErrorKind
import com.phlox.tvwebbrowser.webengine.SiteView
import com.phlox.tvwebbrowser.webengine.WebEngine
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import com.phlox.tvwebbrowser.webengine.WebEngineProvider
import com.phlox.tvwebbrowser.webengine.WebEngineProviderCallback
import com.phlox.tvwebbrowser.webengine.WebEngineCallbacks
import com.phlox.tvwebbrowser.webengine.VirtualCursorSupport
import com.phlox.tvwebbrowser.webengine.PageZoomSupport
import com.phlox.tvwebbrowser.webengine.SiteViewSupport
import com.phlox.tvwebbrowser.webengine.SiteDataKind
import com.phlox.tvwebbrowser.webengine.DataClearing
import com.phlox.tvwebbrowser.webengine.DataProfile
import com.phlox.tvwebbrowser.webengine.CursorModes
import com.phlox.tvwebbrowser.webengine.FindInPageSupport
import com.phlox.tvwebbrowser.webengine.FindResult
import com.phlox.tvwebbrowser.webengine.MediaPlaybackSupport
import com.phlox.tvwebbrowser.webengine.MediaCommand
import com.phlox.tvwebbrowser.webengine.MediaState
import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.webengine.PageVideoMatch
import com.phlox.tvwebbrowser.webengine.PageVideosSupport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import com.phlox.tvwebbrowser.widgets.cursor.CursorDrawerDelegate
import com.phlox.tvwebbrowser.widgets.cursor.CursorLayout


class WebViewWebEngine(val tab: BrowserTab) : WebEngine, VirtualCursorSupport, SiteViewSupport, PageZoomSupport,
    MediaPlaybackSupport, PageVideosSupport, FindInPageSupport, CursorDrawerDelegate.Callback {
    private var webView: WebViewEx? = null
    internal var callback: WebEngineCallbacks? = null
    /** The cursor surface around [webView] and the fullscreen view, created and dropped together with [webView] */
    private var cursorLayout: CursorLayout? = null
    private val _cursorModes = MutableStateFlow(CursorModes())
    override val cursorModes: StateFlow<CursorModes> = _cursorModes.asStateFlow()
    private var fullScreenView: View? = null
    private val _mediaState = MutableStateFlow<MediaState?>(null)
    override val mediaState: StateFlow<MediaState?> = _mediaState.asStateFlow()
    private val _pageVideos = MutableStateFlow<List<PageVideo>>(emptyList())
    override val pageVideos: StateFlow<List<PageVideo>> = _pageVideos.asStateFlow()
    private val _mediaVideo = MutableStateFlow(PageVideoMatch.NONE)
    override val mediaVideo: StateFlow<PageVideoMatch> = _mediaVideo.asStateFlow()
    private val _findResult = MutableStateFlow<FindResult?>(null)
    override val findResult: StateFlow<FindResult?> = _findResult.asStateFlow()
    /** The text of the search in the view, null while there is none */
    private var findQuery: String? = null
    private val jsInterface = AndroidJSInterface(this)
    /** The page whose renderer died while the tab was shown: the next view shows the page of the crash for it */
    private var lostPage: LostPage? = null
    /** The view is paused (the activity paused, or the tab is not shown) until the tab is shown again */
    private var paused = false

    private class LostPage(val url: String, val crashed: Boolean)

    override fun getWebEngineName(): String = "WebView"

    /** Where the pages of the tab keep their data: a profile of WebView of the kids profile or the incognito mode */
    private val profile = WebViewProfiles.of(tab.incognito)

    override fun getCookies(url: String): String? = WebViewProfiles.cookieManager(profile).getCookie(url)

    override fun isSameSession(internalRepresentation: Any): Boolean {
        return internalRepresentation == webView
    }

    override val url: String?
        get() = webView?.url

    override val userAgentString: String?
        get() = webView?.settings?.userAgentString

    /** The view of the host, as the core sets it */
    private var hostView = SiteView.MOBILE
    /** The view the WebView has: the one of the host, except on pages that need the mobile view */
    private var appliedView = SiteView.MOBILE
    /** The User-Agent of the user the WebView has: none on pages that need the mobile view */
    private var appliedUserAgent: String? = null
    /** The view was corrected when a page started, so the page loaded again */
    private var siteViewCorrected = false

    override var view: SiteView
        get() = hostView
        set(value) {
            hostView = value
            applySiteView(webView?.url)
        }

    override var userAgentOverride: String? = null
        set(value) {
            field = value
            applySiteView(webView?.url)
        }

    /**
     * Gives the WebView the view for [url]. Pages that need the mobile view get the system User-Agent, also
     * when the user chose another one.
     * @return true if the view changed
     */
    private fun applySiteView(url: String?): Boolean {
        if (!changesSiteView(url, hostView)) return false
        val mobilePage = MobileViewPages.matches(url)
        val view = if (mobilePage) SiteView.MOBILE else hostView
        val userAgent = if (mobilePage) null else userAgentOverride
        Log.d("WebViewWebEngine", "Site view of $url: $appliedView -> $view, " +
            "User-Agent of the user ${appliedUserAgent != null} -> ${userAgent != null}")
        appliedView = view
        appliedUserAgent = userAgent
        webView?.setSiteView(view, userAgent)
        applyPointerMode()
        return true
    }

    /** Whether [applySiteView] would change the view of the WebView for [url] with the [host] view */
    private fun changesSiteView(url: String?, host: SiteView): Boolean {
        val mobilePage = MobileViewPages.matches(url)
        val view = if (mobilePage) SiteView.MOBILE else host
        val userAgent = if (mobilePage) null else userAgentOverride
        return view != appliedView || userAgent != appliedUserAgent
    }

    /** The cursor is a mouse for pages in a wide view (desktop, tablet), a finger in the mobile one, unless chosen */
    override fun applyPointerMode() {
        cursorLayout?.cursorDrawerDelegate?.pointerMode =
            AppContext.provideConfig().cursorPointer.pointerModeOf(appliedView)
    }

    override fun saveState(): Any {
        val bundle = Bundle()
        webView?.saveState(bundle)
        return bundle
    }

    override fun restoreState(savedInstanceState: Any) {
        if (savedInstanceState is Bundle) {
            webView?.restoreState(savedInstanceState)
        } else {
            throw IllegalArgumentException("savedInstanceState must be Bundle")
        }
    }

    override fun stateFromBytes(bytes: ByteArray): Any? =
        Utils.bytesToBundle(bytes)

    override fun loadUrl(url: String) {
        if (callback?.shouldOverrideUrlLoading(url) == true) {
            return
        }
        applySiteView(url)
        //what the user loads is no popup of the page that opened the window
        webView?.popupOpener = null
        webView?.loadUrl(url)
    }

    override fun canGoForward(): Boolean {
        return webView?.canGoForward() ?: false
    }

    override fun goForward() {
        webView?.goForward()
    }

    override fun canZoomIn(): Boolean {
        return webView?.canZoomIn() ?: false
    }

    override fun zoomIn() {
        webView?.zoomIn()
    }

    override fun canZoomOut(): Boolean {
        return webView?.canZoomOut() ?: false
    }

    override fun zoomOut() {
        webView?.zoomOut()
    }

    override fun zoomBy(zoomBy: Float) {
        webView?.zoomBy(zoomBy)
    }

    override fun applyPageZoom(zoom: Int) {
        webView?.applyPageZoom(zoom)
    }

    /** WebView zooms out (a pinch) as far as the page fits the screen */
    override fun isZoomedIn(callback: (Boolean) -> Unit) {
        callback(webView?.canZoomOut() ?: false)
    }

    override fun zoomVisually(zoomIn: Boolean, onDone: (Double?) -> Unit) {
        val webView = webView ?: return onDone(null)
        if (zoomIn) webView.zoomIn() else webView.zoomOut()
        webView.visualZoom(onDone)
    }

    override fun evaluateJavascript(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    override fun setNetworkAvailable(connected: Boolean) {
        webView?.setNetworkAvailable(connected)
    }

    override fun getView(): View? {
        return webView
    }

    @Throws(Exception::class)
    override fun getOrCreateView(activityContext: Context): View {
        if (webView == null) {
            val webView = WebViewEx(activityContext, webViewCallback, jsInterface, profile)
            //the pages of the profile show the visits of the history as visited links
            WebViewVisitedLinks.onViewCreated(activityContext, profile)
            if (appliedView != SiteView.MOBILE || appliedUserAgent != null) webView.setSiteView(appliedView, appliedUserAgent)
            cursorLayout = CursorLayout(activityContext).apply {
                addView(webView)
                cursorDrawerDelegate.callback = this@WebViewWebEngine
                mouseClicks = WebViewMouseClicks.get(activityContext)
            }
            applyPointerMode()
            //a new cursor surface starts in the cursor mode
            _cursorModes.value = CursorModes()
            //the matches of findAllAsync, counted on: their number grows until it is done
            webView.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                val query = findQuery ?: return@setFindListener
                _findResult.value = FindResult(query, if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0,
                    numberOfMatches)
            }
            this.webView = webView
            lostPage?.let {
                lostPage = null
                webView.showLoadErrorPage(LoadErrorKind.CRASHED, it.url,
                    if (it.crashed) "RENDER_PROCESS_CRASHED" else "RENDER_PROCESS_KILLED")
            }
        }
        return webView!!
    }

    override fun canGoBack(): Boolean {
        return webView?.canGoBack() ?: false
    }

    override fun goBack() {
        webView?.goBack()
    }

    override fun reload() {
        webView?.reload()
    }

    override fun stopLoading() {
        webView?.stopLoading()
    }

    override fun onResume() {
        paused = false
        webView?.onResume()
    }

    override fun onPause() {
        paused = true
        webView?.onPause()
    }

    override fun hideFullscreenView() {
        webView?.hideCustomView()
    }

    override fun togglePlayback() {
        webView?.mediaCommand(MediaCommand.TOGGLE)
    }

    override fun stopPlayback() {
        webView?.mediaCommand(MediaCommand.STOP)
    }

    override fun rewind() {
        webView?.mediaCommand(MediaCommand.REWIND)
    }

    override fun fastForward() {
        webView?.mediaCommand(MediaCommand.FAST_FORWARD)
    }

    override fun seekTo(position: Double) {
        webView?.seekMediaTo(position)
    }

    override fun seekBy(delta: Double) {
        webView?.seekMediaBy(delta)
    }

    override fun pausePlayback() {
        webView?.mediaCommand(MediaCommand.PAUSE)
    }

    override fun resumePlayback() {
        webView?.mediaCommand(MediaCommand.PLAY)
    }

    override fun find(text: String) {
        if (text.isEmpty()) {
            clearFind()
            return
        }
        findQuery = text
        webView?.findAllAsync(text)
    }

    override fun findNext(forward: Boolean) {
        if (findQuery == null) return
        webView?.findNext(forward)
    }

    override fun clearFind() {
        findQuery = null
        webView?.clearMatches()
        _findResult.value = null
    }

    override suspend fun renderThumbnail(bitmap: Bitmap?, onScreen: Boolean): Bitmap? {
        val view = webView ?: return null
        //A software draw waits for the renderer of the page, blocking the main thread while its scripts run
        //(ANRs): the thumbnail is taken only once the renderer has drawn the state of the page, else the old one stays
        if (!view.isAttachedToWindow || !view.isShown) return null
        withTimeoutOrNull(THUMBNAIL_RENDERER_TIMEOUT_MS) { WebViewScreenCapture.awaitVisualState(view) } ?: return null
        if (webView !== view || !view.isAttachedToWindow) return null
        //WebView draws a page it showed again at once (going back to it while another page loads) squashed in
        //software until it loads again, while the screen shows it right
        if (onScreen) {
            val window = callback?.getActivity()?.window
            if (window != null) {
                WebViewScreenCapture.capture(view, cursorLayout, window, bitmap)?.let { return it }
            }
            if (webView !== view) return null
        }
        return view.renderThumbnail(bitmap)
    }

    override fun onAttachToWindow(callback: WebEngineCallbacks, parent: ViewGroup) {
        this.callback = callback
        val cursorLayout = cursorLayout ?: throw IllegalStateException("WebView is null")
        (cursorLayout.parent as? ViewGroup)?.removeView(cursorLayout)
        parent.removeAllViews()
        parent.addView(cursorLayout)
        onResume()
    }

    override fun onDetachFromWindow(completely: Boolean, destroyTab: Boolean) {
        onPause()
        cursorLayout?.let { (it.parent as? ViewGroup)?.removeView(it) }
        callback = null
        if (completely) {
            dropView()
        }
    }

    override fun trimMemory() {
        val webView = webView
        if (webView != null && !webView.isAttachedToWindow) {
            dropView()
        }
    }

    /**
     * Destroys the view and forgets it and its cursor surface (taking them out of the window); a new one is created
     * when needed. Not destroyed, it stayed alive: the objects WebView gives its pages (the bridges, the message
     * listeners) refer to it from native code until it is destroyed
     */
    private fun dropView() {
        cursorLayout?.let { (it.parent as? ViewGroup)?.removeView(it) }
        webView?.let {
            it.releaseMediaControls()
            it.destroy()
        }
        webView = null
        cursorLayout = null
        _mediaState.value = null
        _pageVideos.value = emptyList()
        _mediaVideo.value = PageVideoMatch.NONE
        findQuery = null
        _findResult.value = null
    }

    override fun onLongPress(x: Int, y: Int) {
        webView?.let {
            it.evaluateJavascript(Scripts.LONG_PRESS_SCRIPT) { href ->
                val linkUrl = if (href == "null") null else href
                webViewCallback.onContextMenu(
                    it.currentOriginalUrl.toString(),
                    linkUrl, x, y
                )
            }
        }
    }

    override fun isVirtualCursorMode(): Boolean {
        return cursorLayout?.cursorEnabled ?: true
    }

    override fun setVirtualCursorMode(enabled: Boolean) {
        val cursorLayout = cursorLayout ?: return
        cursorLayout.cursorEnabled = enabled
        if (enabled) {
            cursorLayout.cursorDrawerDelegate.animateAppearing()
        }
        webView?.setVirtualCursorMode(enabled)
        _cursorModes.update { it.copy(directNavigation = !enabled) }
    }

    override fun onGrabModeChanged(grabMode: Boolean) {
        _cursorModes.update { it.copy(grab = grabMode) }
    }

    override fun getCursorDrawerDelegate(): CursorDrawerDelegate? {
        return cursorLayout?.cursorDrawerDelegate
    }

    private val webViewCallback = object : WebViewEx.Callback {
        override fun getActivity(): Activity? {
            return callback?.getActivity()
        }

        override fun onOpenInNewTabRequested(url: String) {
            callback?.onOpenInNewTabRequested(url, true)
        }

        override fun onDownloadRequested(url: String) {
            callback?.onDownloadRequested(DownloadRequest.forLink(url, tab.url, userAgentString, getCookies(url)))
        }

        override fun onThumbnailError() {
            //nop for now
        }

        override fun onShowCustomView(view: View) {
            callback?.onPrepareForFullscreen()
            webView?.visibility = View.GONE
            cursorLayout?.apply {
                addView(view)
            }
            fullScreenView = view
        }

        override fun onHideCustomView() {
            if (fullScreenView != null) {
                cursorLayout?.removeView(fullScreenView)
                fullScreenView = null
            }
            webView?.visibility = View.VISIBLE
            callback?.onExitFullscreen()
        }

        override fun onRenderProcessGone(didCrash: Boolean) {
            val webView = webView ?: return
            val url = webView.url ?: tab.url
            if (fullScreenView != null) {
                fullScreenView = null
                callback?.onExitFullscreen()
            }
            dropView()
            //a background tab gets a new view, restored from its saved state, when it is shown;
            //the current one shows the page of the crash in a new view now
            val callback = callback ?: return
            this@WebViewWebEngine.callback = null
            //the system killed the renderer while the app was away (for memory): as a background tab, the page
            //loads again from the state saved when the activity paused, once it comes back (the core restores
            //the current tab without a view on resume)
            if (!didCrash && paused) return
            lostPage = LostPage(url, didCrash)
            callback.onEngineViewLost()
        }

        override fun onProgressChanged(newProgress: Int) {
            callback?.onProgressChanged(newProgress)
        }

        override fun onReceivedTitle(title: String) {
            callback?.onReceivedTitle(title)
        }

        override fun requestPermissions(array: Array<String>, geo: Boolean) {
            callback?.requestPermissions(array) { results ->
                // no results (the request was cancelled) deny: the page waits for an answer
                val grantResults = IntArray(array.size) {
                    if (results[array[it]] == true) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                }
                webView?.onPermissionsResult(array, grantResults, geo)
            }
        }

        override fun onShowFileChooser(intent: Intent): Boolean {
            return callback?.pickFile(intent) { resultCode, data ->
                webView?.onFilePicked(resultCode, data)
            } ?: false
        }

        override fun onReceivedIcon(icon: Bitmap) {
            callback?.onReceivedIcon(icon)
        }

        override fun shouldOverrideUrlLoading(url: String): Boolean {
            return callback?.shouldOverrideUrlLoading(url) ?: false
        }

        override fun changesSiteView(url: String): Boolean {
            val host = callback?.siteViewOf(url) ?: return false
            return changesSiteView(url, host)
        }

        override fun switchSiteView(url: String): Boolean {
            hostView = callback?.siteViewOf(url) ?: return false
            return applySiteView(url)
        }

        override fun onPageStarted(url: String?) {
            //a page that came in the wrong view (a redirect to or from a page that needs the mobile view, going
            //back) loads again in its own, once. For a redirect WebView (58 at least) still tells the page before
            //it as its url here: a reload would load that one again, so the page is loaded by its url
            if (!siteViewCorrected && applySiteView(url)) {
                siteViewCorrected = true
                val webView = webView
                if (url != null && webView?.url != null && webView.url != url) {
                    webView.loadUrl(url)
                } else {
                    webView?.reload()
                }
            } else {
                siteViewCorrected = false
            }
            callback?.onPageStarted(url)
        }

        override fun onScrolled(scrollY: Int, dy: Int) {
            callback?.onPageScrolled(scrollY, dy)
        }

        override fun onPageFinished(url: String?) {
            callback?.onPageFinished(url)
        }

        override fun onPageCertificateError(url: String?) {
            callback?.onPageCertificateError(url)
        }

        override fun isDialogsBlockingEnabled(): Boolean {
            return callback?.isDialogsBlockingEnabled() ?: false
        }

        override fun onBlockedAd(url: Uri) {
            callback?.onBlockedAd(url.toString())
        }

        override fun onAskToAllowSite(url: String) {
            callback?.onAskToAllowSite(url)
        }

        override fun onBlockedDialog(newTab: Boolean) {
            callback?.onBlockedDialog(newTab)
        }

        override fun onPopupPageBlocked() {
            callback?.onPopupPageBlocked()
        }

        override fun onCreateWindow(dialog: Boolean, userGesture: Boolean): WebViewEx? {
            return callback?.onCreateWindow(dialog, userGesture) as? WebViewEx
        }

        override fun closeWindow(window: WebView) {
            callback?.closeWindow(window)
        }

        override fun onDownloadStart(url: String, userAgent: String, contentDisposition: String, mimetype: String?, contentLength: Long) {
            val callback = callback ?: return
            if (!url.startsWith("blob:", ignoreCase = true)) {
                callback.onDownloadRequested(DownloadRequest(url = url, referer = tab.url, userAgent = userAgent,
                    cookies = getCookies(url), mimeType = mimetype, contentDisposition = contentDisposition, size = contentLength))
                return
            }
            //only the page has the blob; the download fails when no frame gives it
            val referer = tab.url
            WebViewBlobDownloads.open(url) { blob, input ->
                callback.onDownloadRequested(DownloadRequest(url = url, referer = referer, userAgent = userAgent,
                    fileName = blob?.name, mimeType = blob?.type ?: mimetype, contentDisposition = contentDisposition,
                    size = blob?.size ?: contentLength, stream = input ?: FailedInputStream("The page did not give $url")))
            }
        }

        override fun onCopyTextToClipboardRequested(url: String) {
            callback?.onCopyTextToClipboardRequested(url)
        }

        override fun onShareUrlRequested(url: String) {
            callback?.onShareUrlRequested(url)
        }

        override fun onOpenInExternalAppRequested(url: String) {
            callback?.onOpenInExternalAppRequested(url)
        }

        override fun onVisited(url: String) {
            callback?.onVisited(url)
        }

        override fun onMediaStateChanged(state: MediaState?) {
            _mediaState.value = state
        }

        override fun onPageVideosChanged(videos: List<PageVideo>) {
            _pageVideos.value = videos
        }

        override fun onMediaVideoChanged(video: PageVideoMatch) {
            _mediaVideo.value = video
        }

        override fun onContextMenu(baseUrl:String?, href: String?, x: Int, y: Int) {
            callback?.onContextMenu(
                cursorLayout!!.cursorDrawerDelegate,
                baseUri = baseUrl,
                linkUri = href,
                srcUri = null,
                title = null,
                altText = null,
                textContent = null,
                x = x,
                y = y
            )
        }
    }

    companion object {
        /** How long a thumbnail waits for the renderer of the page to draw what it has */
        private const val THUMBNAIL_RENDERER_TIMEOUT_MS = 500L

        init {
            WebEngineFactory.registerProvider(WebEngineProvider("WebView", object : WebEngineProviderCallback {
                override suspend fun initialize(context: Context, webViewContainer: ViewGroup) {
                    //before any WebView is created
                    WebViewProfiles.prepare(context)
                    //before any WebView of the tabs loads a page
                    //the proxy of the user or the relay of the DNS (DnsRelay)
                    AppProxy.current?.let { WebViewProxy.apply(it) }
                }

                //WebView has no setting of its DNS: it goes through the relay of the DNS, as the app does
                override suspend fun applyProxy(proxy: ProxySettings?) {
                    WebViewProxy.apply(AppProxy.current)
                }

                override suspend fun applyDns(dns: DnsSettings?) {
                    WebViewProxy.apply(AppProxy.current)
                }

                override fun createWebEngine(tab: BrowserTab): WebEngine {
                    return WebViewWebEngine(tab)
                }

                override fun onThemeSettingUpdated(value: Config.Theme) {
                    //nop
                }

                override fun getWebEngineVersionString(): String {
                    val webViewPackage = WebViewCompat.getCurrentWebViewPackage(AppContext.get())
                    return (webViewPackage?.packageName ?: "unknown") + ":" + (webViewPackage?.versionName ?: "unknown")
                }

                override fun supportsIncognito(): Boolean = WebViewProfiles.isSupported

                override suspend fun clearIncognitoData(context: Context) = WebViewProfiles.wipe(context, WebViewProfiles.INCOGNITO)

                override fun supportsKidsProfile(): Boolean = WebViewProfiles.isSupported

                override suspend fun deleteKidsData(context: Context) = WebViewProfiles.wipe(context, WebViewProfiles.KIDS)

                override fun supportsSiteDataClearing(): Boolean = true

                override suspend fun clearSiteData(context: Context, host: String, kinds: Set<SiteDataKind>) {
                    WebViewSiteData.clear(context, host, kinds, WebViewProfiles.ofShown())
                }

                //each profile of the browser has a profile of WebView of its own (the main one the default)
                override fun browsingDataClearing(profile: DataProfile): DataClearing =
                    if (profile == DataProfile.MAIN || WebViewProfiles.isSupported) DataClearing.SEPARATE
                    else DataClearing.NONE

                override suspend fun clearBrowsingData(context: Context, profile: DataProfile, kinds: Set<SiteDataKind>) {
                    if (browsingDataClearing(profile) == DataClearing.NONE) return
                    val webViewProfile = when (profile) {
                        DataProfile.MAIN -> null
                        DataProfile.KIDS -> WebViewProfiles.KIDS
                        DataProfile.INCOGNITO -> WebViewProfiles.INCOGNITO
                    }
                    WebViewProfiles.clear(context, webViewProfile, kinds)
                }

                override fun onViewCreationFailed(activity: Activity, error: Throwable) {
                    showWebViewNotAvailableDialog(activity)
                }

                override fun supportsSetting(setting: EngineSpecificSetting): Boolean = when (setting) {
                    //the same features WebViewEx uses for it
                    EngineSpecificSetting.ALGORITHMIC_DARKENING -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)
                    } else {
                        WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)
                    }
                    //WebView has no blocking of trackers of its own
                    EngineSpecificSetting.TRACKING_PROTECTION -> false
                    EngineSpecificSetting.PROXY -> WebViewProxy.isSupported()
                    //through the relay of the DNS (DnsRelay), as through a proxy
                    EngineSpecificSetting.DNS -> WebViewProxy.isSupported()
                }
            }))
        }

        private fun showWebViewNotAvailableDialog(activity: Activity) {
            val dialogBuilder = AlertDialog.Builder(activity)
                .setTitle(R.string.error)
                .setCancelable(false)
                .setMessage(R.string.err_webview_can_not_link)
                .setNegativeButton(R.string.exit) { _, _ -> activity.finish() }

            val appPackageName = "com.google.android.webview"
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$appPackageName"))
            val activities = activity.packageManager.queryIntentActivities(intent, 0)
            if (activities.size > 0) {
                dialogBuilder.setPositiveButton(R.string.find_in_apps_store) { _, _ ->
                    try {
                        activity.startActivity(intent)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    activity.finish()
                }
            }
            dialogBuilder.show()
        }
    }
}