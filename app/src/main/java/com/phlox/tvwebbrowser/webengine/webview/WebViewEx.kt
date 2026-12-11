package com.phlox.tvwebbrowser.webengine.webview

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.media.MediaDrm
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.TextUtils
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebBackForwardList
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.phlox.tvwebbrowser.AppContext
import com.phlox.tvwebbrowser.net.AppProxy
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.webengine.SiteBlockPage
import com.phlox.tvwebbrowser.webengine.SiteBlock
import com.phlox.tvwebbrowser.webengine.EngineSiteFilter
import com.phlox.tvwebbrowser.webengine.MediaCommand
import com.phlox.tvwebbrowser.webengine.SiteView
import com.phlox.tvwebbrowser.webengine.WebEngineFactory
import com.phlox.tvwebbrowser.webengine.MediaState
import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.webengine.PageVideoMatch
import com.phlox.tvwebbrowser.R
import com.phlox.tvwebbrowser.utils.DPADNavigationEventsAdapter
import com.phlox.tvwebbrowser.webengine.ErrorPageTemplate
import com.phlox.tvwebbrowser.webengine.LoadErrorKind
import com.phlox.tvwebbrowser.webengine.LoadErrorPage
import java.net.URLEncoder
import java.util.UUID


/**
 * Copyright (c) 2016 Fedir Tsapana.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
/** [profile]: the profile of WebView where its pages keep their data ([WebViewProfiles]), null for the default one */
open class WebViewEx(context: Context, val callback: Callback, val jsInterface: AndroidJSInterface,
                     val profile: String? = null) : WebView(context) {
    companion object {
        val TAG = WebViewEx::class.java.simpleName
        const val WEB_VIEW_TAG = "TV Bro WebView"
        const val INTERNAL_SCHEME = "internal://"
        const val INTERNAL_SCHEME_WARNING_DOMAIN = "warning"
        const val INTERNAL_SCHEME_WARNING_DOMAIN_TYPE_CERT = "certificate"
        val WIDEVINE_UUID = UUID(-0x121074568629b532L,-0x5c37d8232ae2de13L)
    }

    //the first of all: WebView takes the profile only before anything else is done with the view
    @Suppress("unused")
    private val profileSet = profile?.let { WebViewCompat.setProfile(this, it) }
    private var virtualCursorMode: Boolean = true
    private var genericInjects: String? = null
    private var webChromeClient_: WebChromeClient
    private var fullscreenViewCallback: WebChromeClient.CustomViewCallback? = null
    private var pickFileCallback: ValueCallback<Array<Uri>>? = null
    private var permRequestDialog: AlertDialog? = null
    private var geoPermissionOrigin: String? = null
    private var geoPermissionsCallback: GeolocationPermissions.Callback? = null
    var lastSSLError: SslError? = null
    var trustSsl: Boolean = false
    var currentOriginalUrl: Uri? = null
    /**
     * The page the requests come from, for ad blocking: the page that started, or the main frame request of the
     * navigation in progress (requests of the new page can come before [WebViewClient.onPageStarted] reaches
     * the main thread). Written on the threads of WebView too.
     */
    @Volatile
    private var requestPageUrl: Uri? = null
    /**
     * The page that opened this view as a window, until its first web page is asked for: that address is checked
     * as a popup ([com.phlox.tvwebbrowser.webengine.EngineAdBlocker.shouldBlockPopup]). Read on the threads of
     * WebView.
     */
    @Volatile
    var popupOpener: Uri? = null
    /** The error page of the main frame load that failed: written over the error page of WebView when it loads */
    private var pendingErrorPage: PendingErrorPage? = null
    /** The url and the threat type of the last Safe Browsing hit of the main frame, for its error page */
    private var safeBrowsingThreat: Pair<String, Int>? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val config = AppContext.provideConfig()
    private val siteViewUserAgent = SiteViewUserAgent(this)
    private val pageZoom = WebViewPageZoom(this)
    private val mediaControls = WebViewMediaControls(this, WebViewProfiles.cookieManager(profile), { callback.onMediaStateChanged(it) },
        { callback.onPageVideosChanged(it) }, { callback.onMediaVideoChanged(it) })
    private val elementHiding = WebViewElementHiding(this) { requestPageUrl ?: currentOriginalUrl }

    init {
        //Widevine of sites that ask for more than the L3 of WebView
        WebViewWidevine.install(this)
        //the contents of blob: downloads come from the page
        WebViewBlobDownloads.install(this)
    }

    private val pagePermissions = WebViewPagePermissions(object : WebViewPagePermissions.Host {
        override fun hasAndroidPermission(permission: String): Boolean =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        override fun requestAndroidPermissions(permissions: Array<String>) {
            callback.requestPermissions(permissions, false)
        }

        override fun showDialog(resources: Array<String>, onAnswer: (Boolean) -> Unit): (() -> Unit)? {
            val activity = callback.getActivity() ?: return null
            val dialog = AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.web_perm_request_confirmation, TextUtils.join("\n", resources)))
                .setCancelable(false)
                .setNegativeButton(R.string.deny) { _, _ -> onAnswer(false) }
                .setPositiveButton(R.string.allow) { _, _ -> onAnswer(true) }
                .create()
            dialog.show()
            return dialog::dismiss
        }
    })

    interface Callback {
        fun getActivity(): Activity?
        fun onOpenInNewTabRequested(url: String)
        fun onDownloadRequested(url: String)
        fun onThumbnailError()
        fun onShowCustomView(view: View)
        fun onHideCustomView()
        fun onProgressChanged(newProgress: Int)
        fun onReceivedTitle(title: String)
        fun onShowFileChooser(intent: Intent): Boolean
        fun onReceivedIcon(icon: Bitmap)
        fun requestPermissions(array: Array<String>, geo: Boolean)
        fun shouldOverrideUrlLoading(url: String): Boolean
        /** Whether the page at [url] needs another site view than the view has (changes nothing) */
        fun changesSiteView(url: String): Boolean
        /**
         * The page goes to [url]: gives the view the site view of its host. Never call it from a callback of
         * a navigation that is starting (see [WebViewEx]'s shouldOverrideUrlLoading).
         * @return true if the view changed
         */
        fun switchSiteView(url: String): Boolean
        fun onPageStarted(url: String?)
        fun onScrolled(scrollY: Int, dy: Int)
        fun onPageFinished(url: String?)
        fun onPageCertificateError(url: String?)
        fun isDialogsBlockingEnabled(): Boolean
        fun onBlockedAd(url: Uri)
        fun onAskToAllowSite(url: String)
        fun onBlockedDialog(newTab: Boolean)
        fun onPopupPageBlocked()
        fun onCreateWindow(dialog: Boolean, userGesture: Boolean): WebViewEx?
        fun closeWindow(window: WebView)
        fun onDownloadStart(url: String, userAgent: String, contentDisposition: String, mimetype: String?, contentLength: Long)
        fun onCopyTextToClipboardRequested(url: String)
        fun onShareUrlRequested(url: String)
        fun onOpenInExternalAppRequested(url: String)
        fun onVisited(url: String)
        fun onContextMenu(baseUrl: String?, href: String?, x: Int, y: Int)
        /** The media the keys of the remote control changed (null: the page has none) */
        fun onMediaStateChanged(state: MediaState?)
        /** The videos of the page that other apps can play changed */
        fun onPageVideosChanged(videos: List<PageVideo>)
        /** The video of the page the media the keys control plays changed, or the videos it may be */
        fun onMediaVideoChanged(video: PageVideoMatch)
        /** The renderer process of the view died ([didCrash], or the system killed it): the view can not be used */
        fun onRenderProcessGone(didCrash: Boolean)
    }

    init {
        with(settings) {
            //Safe Browsing is always on (the default of WebView), whether ads of the site are blocked or not
            javaScriptEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            domStorageEnabled = true
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = !config.allowAutoplayMedia
            setGeolocationEnabled(true)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            setNeedInitialFocus(false)
            //as Chrome: images and media of http on https pages are upgraded to https (or shown), scripts and frames
            //stay blocked; the default of apps that target Android 5+ (MIXED_CONTENT_NEVER_ALLOW) blocks them all
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

            domStorageEnabled = true
            if (config.webEngineDebug) {
                setWebContentsDebuggingEnabled(true)
            }

            val allowDarkening = config.webviewUseAlgorithmicDarkeningWithDarkUiMode
            val uiNightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                    if (uiNightMode == Configuration.UI_MODE_NIGHT_YES && allowDarkening) {
                        WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, true)
                    } else {
                        WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, false)
                    }
                }
            } else {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                    if (uiNightMode == Configuration.UI_MODE_NIGHT_YES && allowDarkening) {
                        WebSettingsCompat.setForceDark(this, WebSettingsCompat.FORCE_DARK_ON)
                    } else {
                        WebSettingsCompat.setForceDark(this, WebSettingsCompat.FORCE_DARK_OFF)
                    }
                }
            }
        }

        setOnLongClickListener { v ->
            //the virtual cursor reports its long presses itself
            if (virtualCursorMode) return@setOnLongClickListener true
            //a long touch on a link or an image: its actions; on anything else the page handles it (selects text)
            val result = hitTestResult
            val target = when (result.type) {
                HitTestResult.SRC_ANCHOR_TYPE, HitTestResult.SRC_IMAGE_ANCHOR_TYPE, HitTestResult.IMAGE_TYPE -> result.extra
                else -> null
            } ?: return@setOnLongClickListener false
            callback.onContextMenu(currentOriginalUrl?.toString(), target, lastTouchDown.x.toInt(), lastTouchDown.y.toInt())
            true
        }

        webChromeClient_ = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                return if (callback.isDialogsBlockingEnabled()) {
                    callback.onBlockedDialog(false)
                    result.cancel()
                    true
                } else super.onJsAlert(view, url, message, result)
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                return if (callback.isDialogsBlockingEnabled()) {
                    callback.onBlockedDialog(false)
                    result.cancel()
                    true
                } else super.onJsConfirm(view, url, message, result)
            }

            override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String, result: JsPromptResult): Boolean {
                return if (callback.isDialogsBlockingEnabled()) {
                    callback.onBlockedDialog(false)
                    result.cancel()
                    true
                } else super.onJsPrompt(view, url, message, defaultValue, result)
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                this@WebViewEx.callback.onShowCustomView(view)
                fullscreenViewCallback = callback
            }

            override fun onHideCustomView() {
                callback.onHideCustomView()
                fullscreenViewCallback?.onCustomViewHidden()
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                callback.onProgressChanged(newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String) {
                callback.onReceivedTitle(title)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (request.resources.size == 1 &&
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID == request.resources[0]) {
                    //fast path for grant/deny RESOURCE_PROTECTED_MEDIA_ID
                    if (MediaDrm.isCryptoSchemeSupported(WIDEVINE_UUID)) {
                        val widevineKeyDrm = MediaDrm(WIDEVINE_UUID)
                        val version = widevineKeyDrm.getPropertyString(MediaDrm.PROPERTY_VERSION)
                        Log.i(TAG, "DRM widevine version = " + version)
                        request.grant(request.resources)
                    } else {
                        request.deny()
                    }
                    return
                }

                pagePermissions.onRequest(request)
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                pagePermissions.onRequestCanceled(request)
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val activity = this@WebViewEx.callback.getActivity() ?: return
                geoPermissionOrigin = origin
                geoPermissionsCallback = callback
                permRequestDialog = AlertDialog.Builder(activity)
                        .setMessage(activity.getString(R.string.web_perm_request_confirmation, activity.getString(R.string.location)))
                        .setCancelable(false)
                        .setNegativeButton(R.string.deny) { dialog, which ->
                            geoPermissionsCallback!!.invoke(geoPermissionOrigin, false, false)
                            permRequestDialog = null
                            geoPermissionsCallback = null
                        }
                        .setPositiveButton(R.string.allow) { dialog, which ->
                            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                                this@WebViewEx.callback.requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), true)
                            } else {
                                geoPermissionsCallback!!.invoke(geoPermissionOrigin, true, true)
                                geoPermissionsCallback = null
                            }
                            permRequestDialog = null
                        }
                        .create()
                permRequestDialog!!.show()
            }

            override fun onGeolocationPermissionsHidePrompt() {
                if (permRequestDialog != null) {
                    permRequestDialog!!.dismiss()
                    permRequestDialog = null
                }
                geoPermissionsCallback = null
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                val msg: String = "(" + consoleMessage.sourceId() + "[" + consoleMessage.lineNumber() + "]): " + consoleMessage.message()
                when (consoleMessage.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> Log.e(WEB_VIEW_TAG, msg)
                    ConsoleMessage.MessageLevel.WARNING -> Log.w(WEB_VIEW_TAG, msg)
                    else -> Log.i(WEB_VIEW_TAG, msg)
                }
                return true
            }


            override fun onShowFileChooser(mWebView: WebView, callback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
                pickFileCallback = callback

                val result = this@WebViewEx.callback.onShowFileChooser(fileChooserParams.createIntent())
                if (!result) {
                    pickFileCallback = null
                }
                return result
            }

            override fun onReceivedIcon(view: WebView?, icon: Bitmap) {
                Log.d(TAG, "onReceivedIcon: ${icon.width}x${icon.height}")
                callback.onReceivedIcon(icon)
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val webView = callback.onCreateWindow(isDialog, isUserGesture) ?: return false
                //WebView tells the address of the window only when it loads
                webView.popupOpener = view.url?.toUri()
                (resultMsg.obj as WebView.WebViewTransport).webView = webView
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                callback.closeWindow(window)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                Log.d(TAG, "shouldOverrideUrlLoading url: ${request.url}")
                val url = request.url.toString()
                //Ask a parent of the block page of the site filter
                EngineSiteFilter.askedUrl(request.url)?.let { asked ->
                    callback.onAskToAllowSite(asked)
                    return true
                }
                //a page the site filter blocks shows the block page (shouldInterceptRequest gives it), also after
                //a redirect, which shouldInterceptRequest does not see
                if (request.isForMainFrame && request.isRedirect &&
                    WebEngineFactory.siteFilter?.check(request.url, true, null) != null) {
                    uiHandler.post { loadUrl(url) }
                    return true
                }
                if (callback.shouldOverrideUrlLoading(url)) return true
                //the app's own loads do not come here: this is the page (a script, a link, a redirect). The page
                //is the one that started: view.url is already the address of this navigation
                if (request.isForMainFrame &&
                    WebEngineFactory.adBlocker?.shouldCancelNavigation(request.url, currentOriginalUrl) == true) {
                    Log.d(TAG, "Cancelled navigation to an ad: ${request.url}")
                    callback.onBlockedAd(request.url)
                    return true
                }
                //the page of another site may need another view; the User-Agent of a navigation is chosen
                //when it starts, so it starts again (POST requests and redirects do not come here,
                //the browser core loads such pages again after they start). The User-Agent changes only after
                //this returns: while a page loads, WebView reloads it when its User-Agent changes, and a
                //navigation started in the start of another one ends the process (SIGTRAP of a CHECK of Chromium)
                if (request.isForMainFrame && !request.isRedirect && request.url.scheme.let { it == "http" || it == "https" } &&
                    callback.changesSiteView(url)) {
                    uiHandler.post {
                        callback.switchSiteView(url)
                        loadUrl(url)
                    }
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val currentPageUrl = currentOriginalUrl

                if (currentPageUrl != null && currentPageUrl.toString().startsWith(Config.HOME_PAGE_URL,
                        ignoreCase = true)) {
                    HomePageHelper.shouldInterceptRequest(view, request)?.let {
                        return it
                    }
                    if (request.url.toString().startsWith(Config.HOME_PAGE_URL)) {
                        var relativePath = request.url.toString().substring(Config.HOME_PAGE_URL.length)
                        if (relativePath.isEmpty() || relativePath == "/") {
                            relativePath = "index.html"
                        }
                        val assetsPath = "pages/home/$relativePath"
                        val response = HomePageHelper.getWebResourceResponseFromAssets(view.context, assetsPath)
                        if (response != null) {
                            Log.d(TAG, "shouldInterceptRequest url: ${request.url} -> $assetsPath")
                            return response
                        } else {
                            Log.w(TAG, "shouldInterceptRequest url: ${request.url} -> not found in assets")
                        }
                        return response ?: super.shouldInterceptRequest(view, request)
                    }
                }

                //the site filter first: a page it blocks shows the block page at its address, a request of a
                //page fails (every tab asks, also one in the background)
                val siteFilter = WebEngineFactory.siteFilter
                if (siteFilter != null && siteFilter.active) {
                    val forMainFrame = request.isForMainFrame
                    val page = if (forMainFrame) null else requestPageUrl ?: currentPageUrl
                    val block = siteFilter.check(request.url, forMainFrame, page)
                    if (block != null) {
                        if (!forMainFrame) return blockedResponse()
                        requestPageUrl = request.url
                        return blockPageResponse(view.context, request.url.toString(), block)
                    }
                }

                //every tab asks, also one in the background (its callbacks are not set then)
                val blocker = WebEngineFactory.adBlocker ?: return super.shouldInterceptRequest(view, request)
                val isMainFrame = request.isForMainFrame
                val opener = popupOpener
                if (isMainFrame && opener != null && request.url.scheme.let { it == "http" || it == "https" }) {
                    popupOpener = null
                    if (blocker.shouldBlockPopup(request.url, opener)) {
                        uiHandler.post { callback.onPopupPageBlocked() }
                        return blockedResponse()
                    }
                }
                if (isMainFrame) requestPageUrl = request.url
                val page = if (isMainFrame) request.url else requestPageUrl ?: currentPageUrl
                val ad = blocker.shouldBlock(request.url, null, request.requestHeaders["Accept"], isMainFrame, page, page)
                return if (ad) {
                    uiHandler.post { callback.onBlockedAd(request.url) }
                    blockedResponse()
                } else super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                Log.d(TAG, "onPageStarted url: $url")
                if (pendingErrorPage?.url != url) pendingErrorPage = null
                currentOriginalUrl = url.toUri()
                requestPageUrl = currentOriginalUrl
                mediaControls.onPageStarted()
                elementHiding.onPageStarted()
                pageZoom.onPageStarted()
                callback.onPageStarted(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                Log.d(TAG, "onPageFinished url: $url")
                val errorPage = pendingErrorPage
                if (errorPage != null) {
                    pendingErrorPage = null
                    if (errorPage.url == url) showErrorPage(errorPage)
                }
                callback.onPageFinished(url)
                evaluateJavascript(getGenericJSInjects(), null)
                mediaControls.onPageFinished()
                elementHiding.onPageFinished()
                pageZoom.onPageFinished()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                super.onReceivedError(view, request, error)
                if (!request.isForMainFrame) return
                val url = request.url.toString()
                Log.d(TAG, "onReceivedError url: $url code: ${error.errorCode} ${error.description}")
                //the certificate warning is shown instead
                if (lastSSLError?.url == url) return
                val kind = WebViewLoadErrors.kind(error.errorCode)
                //the site button and the site settings tell that the connection is not secure
                if (kind == LoadErrorKind.INSECURE) callback.onPageCertificateError(url)
                val threat = safeBrowsingThreat?.takeIf { it.first == url }
                safeBrowsingThreat = null
                val errorCode = if (error.errorCode == ERROR_UNSAFE_RESOURCE && threat != null) {
                    WebViewLoadErrors.safeBrowsingThreatName(threat.second)
                } else {
                    error.description?.toString() ?: ""
                }
                pendingErrorPage = PendingErrorPage(url, LoadErrorPage.create(context, kind, url, errorCode))
            }

            @RequiresApi(Build.VERSION_CODES.O)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.e(TAG, "onRenderProcessGone crash: ${detail.didCrash()}")
                //the engine drops this view; returning false would end the app
                callback.onRenderProcessGone(detail.didCrash())
                return true
            }

            @RequiresApi(Build.VERSION_CODES.O_MR1)
            override fun onSafeBrowsingHit(view: WebView, request: WebResourceRequest, threatType: Int,
                                           callback: SafeBrowsingResponse) {
                Log.w(TAG, "onSafeBrowsingHit url: ${request.url} threat: $threatType main frame: ${request.isForMainFrame}")
                if (request.isForMainFrame) {
                    //instead of the warning of WebView: the load fails with ERROR_UNSAFE_RESOURCE, and
                    //onReceivedError shows the page of a dangerous site
                    safeBrowsingThreat = request.url.toString() to threatType
                    callback.backToSafety(false)
                } else {
                    super.onSafeBrowsingHit(view, request, threatType, callback)
                }
            }

            override fun onLoadResource(view: WebView, url: String) {
                super.onLoadResource(view, url)
                //Log.d(TAG, "onLoadResource url: $url")
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                Log.e(TAG, "onReceivedSslError url: ${error.url}")
                if (trustSsl && lastSSLError?.certificate?.toString()?.equals(error.certificate.toString()) == true) {
                    trustSsl = false
                    lastSSLError = null
                    handler.proceed()
                    return
                }
                handler.cancel()
                val errUrl = error.url ?: return
                val origUrl = currentOriginalUrl ?: return
                if (Uri.parse(errUrl).host == origUrl.host) {//skip ssl errors during loading non-page resources (Chrome did like this too)
                    showCertificateErrorPage(error)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String, isReload: Boolean) {
                if (!isReload) {
                    callback.onVisited(url)
                }
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                //the proxy asks for its login (it is the host): the saved one, unless it was refused already
                val proxyCredentials = AppProxy.settings?.takeIf { it.isProxyAddress(host, it.port) }?.credentials
                if (proxyCredentials != null && handler?.useHttpAuthUsernamePassword() == true) {
                    handler.proceed(proxyCredentials.first, proxyCredentials.second)
                    return
                }
                val userNameEdit = EditText(context).also {
                    it.hint = context.getString(com.phlox.tvwebbrowser.common.R.string.username)
                    it.isSingleLine = true
                }
                val passwordEdit = EditText(context).also {
                    it.hint = context.getString(com.phlox.tvwebbrowser.common.R.string.password)
                    it.isSingleLine = true
                    it.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                val container = LinearLayout(context).also {
                    it.orientation = LinearLayout.VERTICAL
                    it.addView(userNameEdit)
                    it.addView(passwordEdit)
                }
                AlertDialog.Builder(context)
                    .setTitle(R.string.http_auth_title)
                    .setCancelable(false)
                    .setView(container)
                    .setPositiveButton(android.R.string.ok) { _: DialogInterface, _:Int ->
                        handler?.proceed(userNameEdit.text.toString(), passwordEdit.text.toString())
                    }
                    .setNegativeButton(android.R.string.cancel) { _: DialogInterface, _:Int ->
                        handler?.cancel()
                    }
                    .show()
            }
        }

        webChromeClient = webChromeClient_

        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            Log.i(TAG, "DownloadListener.onDownloadStart url: $url disposition: $contentDisposition type: $mimetype length: $contentLength")
            //the navigation became a download: the page stays
            requestPageUrl = currentOriginalUrl
            callback.onDownloadStart(url, userAgent, contentDisposition, mimetype, contentLength)
        }

        addJavascriptInterface(jsInterface, "TVBro")
    }

    override fun restoreState(inState: Bundle): WebBackForwardList? {
        val result = super.restoreState(inState)
        currentOriginalUrl = url?.toUri()
        requestPageUrl = currentOriginalUrl
        return result
    }

    /** Where the last touch started: a long touch shows its menu there */
    private val lastTouchDown = PointF()

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) {
            callback.onScrolled(t, t - oldt)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            lastTouchDown.set(event.x, event.y)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (virtualCursorMode && DPADNavigationEventsAdapter.isNavigationGenericMotionSource(event.source))
            return false
        return super.dispatchGenericMotionEvent(event)
    }

    /** The answer to a blocked request: empty, 403 */
    /** The block page of the site filter, at the address of the page it blocks (history and Back work as for a page) */
    private fun blockPageResponse(context: Context, url: String, block: SiteBlock): WebResourceResponse {
        val html = SiteBlockPage.create(context, url, block)
        return WebResourceResponse("text/html", "utf-8", html.byteInputStream()).apply {
            responseHeaders = mapOf("Cache-Control" to "no-store")
        }
    }

    private fun blockedResponse(): WebResourceResponse {
        val response = WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
        response.setStatusCodeAndReasonPhrase(403, "Blocked")
        return response
    }

    private fun showCertificateErrorPage(error: SslError) {
        callback.onPageCertificateError(error.url)
        lastSSLError = error
        val url = INTERNAL_SCHEME + INTERNAL_SCHEME_WARNING_DOMAIN +
                "?type=" + INTERNAL_SCHEME_WARNING_DOMAIN_TYPE_CERT +
                "&url=" + URLEncoder.encode(error.url, "UTF-8")
        loadUrl(url)
    }

    /**
     * Pages load in the [view], with the [userAgent] in place of the one of the view if not null; takes effect
     * with the next load
     */
    fun setSiteView(view: SiteView, userAgent: String?) {
        siteViewUserAgent.apply(view, userAgent)
        pageZoom.wideView = view.wide
    }

    /** Gives the page shown the [zoom] (see [com.phlox.tvwebbrowser.webengine.PageZoom]) at once */
    fun applyPageZoom(zoom: Int) = pageZoom.apply(zoom)

    /** Tells the zoom of the page relative to its width once a zoom just started has settled */
    fun visualZoom(callback: (Double?) -> Unit) = pageZoom.visualZoom(callback)

    override fun loadUrl(url: String) {
        when {
            url.startsWith(INTERNAL_SCHEME) -> {
                val uri = Uri.parse(url)
                when (uri.authority) {
                    INTERNAL_SCHEME_WARNING_DOMAIN -> {
                        when (uri.getQueryParameter("type")) {
                            INTERNAL_SCHEME_WARNING_DOMAIN_TYPE_CERT -> {
                                val failedUrl = uri.getQueryParameter("url")
                                loadDataWithBaseURL("file:///android_asset/", certificateErrorPage(failedUrl),
                                    "text/html", "UTF-8", failedUrl)
                            }
                        }
                    }
                }
            }
            else -> {
                currentOriginalUrl = Uri.parse(url)
                super.loadUrl(url)
            }
        }
    }

    private fun certificateErrorPage(failedUrl: String?): String {
        val template = context.assets.open("pages/warning-certificate.html").bufferedReader().use { it.readText() }
        val error = lastSSLError
        return ErrorPageTemplate.fill(template, mapOf(
            "dir" to ErrorPageTemplate.textDirection(context),
            "title" to context.getString(com.phlox.tvwebbrowser.common.R.string.connection_isnt_secure),
            "message" to context.getString(com.phlox.tvwebbrowser.common.R.string.error_page_insecure_message),
            "hostnameLabel" to context.getString(com.phlox.tvwebbrowser.common.R.string.hostname),
            "hostname" to (failedUrl?.toUri()?.host ?: ""),
            "errorLabel" to context.getString(R.string.err_desk),
            "error" to (error?.let { sslErrorDescription(it) } ?: ""),
            "backToSafety" to context.getString(com.phlox.tvwebbrowser.common.R.string.back_to_safety),
            "details" to context.getString(com.phlox.tvwebbrowser.common.R.string.details),
            "errorDetails" to (error?.toString() ?: ""),
            "continue" to context.getString(R.string.go_im_aware),
            "homeUrl" to Config.HOME_PAGE_URL
        ))
    }

    private class PendingErrorPage(val url: String, val page: String)

    /** Shows the error page of [kind] for [url] as a page of its own (a new view, which has no page to replace) */
    fun showLoadErrorPage(kind: LoadErrorKind, url: String, errorCode: String) {
        loadDataWithBaseURL(null, LoadErrorPage.create(context, kind, url, errorCode), "text/html", "UTF-8", url)
    }

    /**
     * Shows the error page in place of the one of WebView, which is in the history already: writing it over
     * that one adds no entry. If its scripts do not run there, it is loaded instead (Back then goes through
     * the page of WebView too)
     */
    private fun showErrorPage(errorPage: PendingErrorPage) {
        evaluateJavascript(WebViewLoadErrors.replaceDocumentScript(errorPage.page)) { result ->
            if (result != "true") {
                Log.w(TAG, "Failed to replace the error page of WebView: $result")
                loadDataWithBaseURL(null, errorPage.page, "text/html", "UTF-8", errorPage.url)
            }
        }
    }

    private fun sslErrorDescription(error: SslError): String = when (error.primaryError) {
        SslError.SSL_EXPIRED -> context.getString(R.string.ssl_expired)
        SslError.SSL_IDMISMATCH -> context.getString(R.string.ssl_idmismatch)
        SslError.SSL_DATE_INVALID -> context.getString(R.string.ssl_date_invalid)
        SslError.SSL_INVALID -> context.getString(R.string.ssl_invalid)
        else -> ""
    }

    private fun getGenericJSInjects(): String {
        var injects = genericInjects
        if (injects == null) {
            injects =
                context.assets.open("generic_injects.js").bufferedReader().use { it.readText() }
            genericInjects = injects
        }
        return injects
    }

    fun renderThumbnail(bitmap: Bitmap?): Bitmap? {
        if (width == 0 || height == 0) return null
        var thumbnail = bitmap
        if (thumbnail == null) {
            try {
                thumbnail = createBitmap(width, height, Bitmap.Config.RGB_565)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
        if (thumbnail == null) {
            return null
        }
        val canvas = Canvas(thumbnail)
        val scaleFactor = thumbnail.width / width.toFloat()
        canvas.scale(scaleFactor, scaleFactor)
        canvas.translate(-scrollX.toFloat() * scaleFactor, -scrollY.toFloat() * scaleFactor)
        super.draw(canvas)
        return thumbnail
    }

    /** A media key of the remote for the media of the page */
    fun mediaCommand(command: MediaCommand) = mediaControls.command(command)

    /** The engine drops the view: the playlists it reads are not waited for */
    fun releaseMediaControls() = mediaControls.close()

    fun seekMediaTo(position: Double) = mediaControls.seekTo(position)

    fun seekMediaBy(delta: Double) = mediaControls.seekBy(delta)

    fun hideCustomView() {
        webChromeClient_.onHideCustomView()
    }

    fun onFilePicked(resultCode: Int, data: Intent?) {
        //WebView needs the result even if the user cancelled, otherwise the page can not pick files again
        pickFileCallback?.onReceiveValue(pickedFiles(resultCode, data))
        pickFileCallback = null
    }

    /** parseResult reads only [Intent.getData]: pickers of several files (an input with `multiple`)
     *  often give the files only in its ClipData, also when one is chosen */
    private fun pickedFiles(resultCode: Int, data: Intent?): Array<Uri>? {
        val clip = data?.clipData
        if (resultCode == android.app.Activity.RESULT_OK && clip != null && clip.itemCount > 0) {
            val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            if (uris.isNotEmpty()) return uris.toTypedArray()
        }
        return WebChromeClient.FileChooserParams.parseResult(resultCode, data)
    }

    fun onPermissionsResult(permissions: Array<String>, grantResults: IntArray, typeGeo: Boolean) {
        if (typeGeo) geoPermissionsCallback?.apply {
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                this.invoke(geoPermissionOrigin, true, true)
            } else {
                this.invoke(geoPermissionOrigin, false, false)
            }
            geoPermissionsCallback = null
            geoPermissionOrigin = null


        } else {
            pagePermissions.onAndroidPermissionsResult(permissions, grantResults)
        }
    }

    fun setVirtualCursorMode(enabled: Boolean) {
        this.virtualCursorMode = enabled
    }
}
