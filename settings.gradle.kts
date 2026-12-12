pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
// No foojay-resolver plugin (toolchain downloads): the F-Droid scanner refuses it ("usual suspect"). The JDK 21
// toolchain is taken from the machine; the daemon JVM keeps its download urls in gradle/gradle-daemon-jvm.properties.

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // GeckoView only, on one line: the F-Droid recipe deletes it with app/gecko. The F-Droid scanner fails the
        // build on any maven repository url in a .gradle(.kts) file that is not in its allowed_repos list (Maven
        // Central and its mirrors, Google, JitPack, Sonatype, the Gradle plugin portal...; maven.mozilla.org is not):
        // https://gitlab.com/fdroid/fdroidserver/-/blob/4fec67d28e7a2517f1ee594181ec5635bd809273/fdroidserver/scanner.py#L739-776
        // ("unknown maven repo", L1120-1127)
        maven("https://maven.mozilla.org/maven2/") { content { includeGroupByRegex("org\\.mozilla(\\..*)?") } }
    }
}

rootProject.name = "tv-bro"
include(":app")
include(":app:common")
// the GeckoView engine; a source tree without it (the F-Droid recipe deletes it) builds only the WebView app
if (file("app/gecko").isDirectory) include(":app:gecko")
include(":adblock")
