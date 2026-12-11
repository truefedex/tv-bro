package com.phlox.tvwebbrowser.webengine

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.model.BrowserTab
import com.phlox.tvwebbrowser.net.AppDns
import com.phlox.tvwebbrowser.net.AppProxy
import com.phlox.tvwebbrowser.net.DnsSettings
import com.phlox.tvwebbrowser.net.ProxySettings

/**
 * Settings that only some engines support: the settings screen shows them only when the engine does.
 */
enum class EngineSpecificSetting {
    /** Darkening of pages that have no dark theme while the dark UI mode is on */
    ALGORITHMIC_DARKENING,
    /** The engine's own blocking of trackers ([Config.trackingProtection]) */
    TRACKING_PROTECTION,
    /** Going through a proxy ([WebEngineProviderCallback.applyProxy]) */
    PROXY,
    /** Finding sites through a DNS-over-HTTPS server ([WebEngineProviderCallback.applyDns]) */
    DNS
}

interface WebEngineProviderCallback {
    /**
     * [webViewContainer] is where engines put their views (see [WebEngine.onAttachToWindow]). An engine that
     * supports [EngineSpecificSetting.PROXY] goes through the proxy of [AppProxy.settings] before it returns,
     * and one that supports [EngineSpecificSetting.DNS] uses the DNS of [AppDns.settings], so that nothing loads
     * before.
     */
    suspend fun initialize(context: Context, webViewContainer: ViewGroup)
    fun createWebEngine(tab: BrowserTab): WebEngine
    fun onThemeSettingUpdated(value: Config.Theme)
    fun getWebEngineVersionString(): String

    /**
     * The engine can keep the data of the pages of incognito tabs (`BrowserTab.incognito`) apart from the others,
     * on this device
     */
    fun supportsIncognito(): Boolean = false

    /** Leaving the incognito mode, after its tabs are closed: deletes the data of their pages (cookies, storage, cache) */
    suspend fun clearIncognitoData(context: Context) {}

    /**
     * The engine can keep the data of the pages of the kids profile ([com.phlox.tvwebbrowser.AppContext.kidsProfile]
     * when the tab is created) apart from those of the main profile, on this device
     */
    fun supportsKidsProfile(): Boolean = false

    /**
     * Deletes the data of the pages of the kids profile (cookies, storage, cache) while another profile is shown;
     * the kids profile may have been shown before in this process
     */
    suspend fun deleteKidsData(context: Context) {}

    /** The engine could not create a view for a tab (for example the system WebView is broken) */
    fun onViewCreationFailed(activity: Activity, error: Throwable) {}

    fun supportsSetting(setting: EngineSpecificSetting): Boolean = false

    /** The engine can clear the data of one site ([clearSiteData]) */
    fun supportsSiteDataClearing(): Boolean = false

    /**
     * Removes the [kinds] of data of the site of [host]: its cookies (the user is signed out), its stored data
     * (local storage, IndexedDB and the like) and its cache; the others stay. The browser keeps the settings
     * and the history of the site.
     */
    suspend fun clearSiteData(context: Context, host: String, kinds: Set<SiteDataKind>) {}

    /** How [clearBrowsingData] can clear the data of the pages of the [profile] */
    fun browsingDataClearing(profile: DataProfile): DataClearing = DataClearing.NONE

    /**
     * Removes the [kinds] of data of all sites of the [profile], as [clearSiteData] does for one site: the
     * cookies (the user is signed out of all sites), the stored data and the cache. Permissions and the
     * settings of the browser stay. A profile cleared [DataClearing.WITH_OTHERS] clears those others too.
     */
    suspend fun clearBrowsingData(context: Context, profile: DataProfile, kinds: Set<SiteDataKind>) {}

    /**
     * Makes all pages of the engine go through [proxy] (directly when null), except the local addresses of
     * [ProxySettings.BYPASS_DOMAINS] and [ProxySettings.BYPASS_NETWORKS]; returns once it is applied.
     * Pages never fall back to a direct connection when the proxy fails.
     */
    suspend fun applyProxy(proxy: ProxySettings?) {}

    /**
     * Makes the pages of the engine find sites through the DNS-over-HTTPS server of [dns] (the DNS of the device
     * when null), except the local names of [ProxySettings.BYPASS_DOMAINS]; returns once it is applied.
     */
    suspend fun applyDns(dns: DnsSettings?) {}
}

data class WebEngineProvider(
    val name: String,
    val callback: WebEngineProviderCallback
)

/**
 * The web engine of the app. Each variant of the app has one engine, which registers itself here
 * (see `TVBro.initWebEngineStuff`).
 */
object WebEngineFactory {
    const val TAG = "WebEngineFactory"
    private var registeredProvider: WebEngineProvider? = null
    private lateinit var initializedProvider: WebEngineProvider

    /** Set by the app; null blocks nothing */
    @Volatile
    var adBlocker: EngineAdBlocker? = null

    /** Set by the app; null filters nothing */
    @Volatile
    var siteFilter: EngineSiteFilter? = null

    /** Set by the app; null leaves all pages at 100% */
    @Volatile
    var pageZooms: EnginePageZooms? = null

    /** Set by the app; null leaves the engines with the links they loaded themselves */
    @Volatile
    var visitedLinks: EngineVisitedLinks? = null

    fun registerProvider(provider: WebEngineProvider) {
        val registered = registeredProvider
        check(registered == null || registered.name == provider.name) {
            "Web engine ${registered?.name} is registered already, can not register ${provider.name}"
        }
        registeredProvider = provider
    }

    @UiThread
    suspend fun initialize(context: Context, webViewContainer: ViewGroup) {
        val provider = registeredProvider ?: throw IllegalStateException("No web engine is registered")
        provider.callback.initialize(context, webViewContainer)
        initializedProvider = provider
    }

    /** Makes [createWebEngine] use the [provider] without [initialize] */
    @VisibleForTesting
    fun initializeForTests(provider: WebEngineProvider) {
        initializedProvider = provider
    }

    /** The provider of the engine, available before [initialize] */
    private fun selectedProvider(): WebEngineProvider? {
        if (this::initializedProvider.isInitialized) return initializedProvider
        return registeredProvider
    }

    fun supportsIncognito(): Boolean = selectedProvider()?.callback?.supportsIncognito() == true

    fun supportsKidsProfile(): Boolean = selectedProvider()?.callback?.supportsKidsProfile() == true

    suspend fun deleteKidsData(context: Context) {
        selectedProvider()?.callback?.deleteKidsData(context)
    }

    suspend fun clearIncognitoData(context: Context) {
        selectedProvider()?.callback?.clearIncognitoData(context)
    }

    fun onViewCreationFailed(activity: Activity, error: Throwable) {
        selectedProvider()?.callback?.onViewCreationFailed(activity, error)
    }

    /** Whether the engine supports [setting] */
    fun supportsSetting(setting: EngineSpecificSetting): Boolean =
        selectedProvider()?.callback?.supportsSetting(setting) ?: false

    fun createWebEngine(tab: BrowserTab): WebEngine {
        return initializedProvider.callback.createWebEngine(tab)
    }

    suspend fun clearBrowsingData(context: Context, profile: DataProfile, kinds: Set<SiteDataKind>) {
        if (kinds.isEmpty()) return
        initializedProvider.callback.clearBrowsingData(context, profile, kinds)
    }

    fun browsingDataClearing(profile: DataProfile): DataClearing =
        selectedProvider()?.callback?.browsingDataClearing(profile) ?: DataClearing.NONE

    fun supportsSiteDataClearing(): Boolean = selectedProvider()?.callback?.supportsSiteDataClearing() ?: false

    suspend fun clearSiteData(context: Context, host: String, kinds: Set<SiteDataKind>) {
        if (kinds.isEmpty()) return
        initializedProvider.callback.clearSiteData(context, host, kinds)
    }

    /** See [WebEngineProviderCallback.applyProxy]; does nothing before [initialize] (it applies the proxy itself) */
    suspend fun applyProxy(proxy: ProxySettings?) {
        if (!this::initializedProvider.isInitialized) return
        initializedProvider.callback.applyProxy(proxy)
    }

    /** See [WebEngineProviderCallback.applyDns]; does nothing before [initialize] (it applies the DNS itself) */
    suspend fun applyDns(dns: DnsSettings?) {
        if (!this::initializedProvider.isInitialized) return
        initializedProvider.callback.applyDns(dns)
    }

    fun onThemeSettingUpdated(value: Config.Theme) {
        initializedProvider.callback.onThemeSettingUpdated(value)
    }

    fun getWebEngineVersionString(): String {
        return initializedProvider.callback.getWebEngineVersionString()
    }
}
