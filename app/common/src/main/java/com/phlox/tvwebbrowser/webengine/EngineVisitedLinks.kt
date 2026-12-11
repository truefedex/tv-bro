package com.phlox.tvwebbrowser.webengine

/**
 * The links pages show as visited (`:visited`): the browsing history of the profile shown, which the engines do
 * not keep themselves past the process (WebView) or the tab (GeckoView), with the `intent:` links opened in other
 * apps, which no engine loads. Nothing while incognito mode is on (it keeps no history). Set by the app
 * ([WebEngineFactory.visitedLinks]); asked and answered on the main thread.
 */
interface EngineVisitedLinks {
    /** All the visited urls, each once */
    fun all(onResult: (List<String>) -> Unit)

    /** Which of the [urls] were visited */
    fun visited(urls: List<String>, onResult: (Set<String>) -> Unit)

    /** [listener] gets the links visited from now on without a page the engine loaded (a link opened in an app) */
    fun addListener(listener: (String) -> Unit)

    fun removeListener(listener: (String) -> Unit)
}
