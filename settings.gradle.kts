pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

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
