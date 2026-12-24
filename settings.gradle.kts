import org.gradle.api.artifacts.repositories.MavenArtifactRepository

rootProject.name = "simpleApp"

// repo.maven.apache.org (Maven Central) answers some networks with HTTP 429, and Gradle reacts
// by disabling that repository for the rest of the build. The Gradle Plugin Portal and the Maven
// Central redirects behind it then go down with it, so the settings classpath itself cannot be
// resolved and every task fails before anything is compiled.
//
// Setting mavenCentralMirrorUrl in gradle.properties puts a Central mirror ahead of the upstream
// repositories, which keeps the requests away from the rate-limited host. Where a file was
// downloaded from does not change what lands on the classpath: gradle/verification-metadata.xml
// pins the SHA-256 of every artifact and metadata file, so a mirror cannot substitute content.
// Drop the mirror with -PmavenCentralMirrorUrl= (or by emptying the property) to resolve from the
// upstream repositories only.
val mavenCentralMirrorUrl = providers.gradleProperty("mavenCentralMirrorUrl").getOrElse("")

pluginManagement {
    val allowLocalPlugins = providers.gradleProperty("allowMavenLocal")
        .map(String::toBoolean)
        .getOrElse(false)
    // pluginManagement is evaluated before the rest of the script, so the property is read again
    // here instead of reusing the top level mavenCentralMirrorUrl below.
    val mavenCentralMirror = providers.gradleProperty("mavenCentralMirrorUrl").getOrElse("")
    repositories {
        // Local plugin artifacts are useful while developing the plugin, but they must never
        // silently override the reviewed repositories used for a release build.
        if (allowLocalPlugins) mavenLocal()
        if (mavenCentralMirror.isNotEmpty()) {
            maven {
                name = "MavenCentralMirror"
                url = uri(mavenCentralMirror)
            }
        }
        // Google Maven is asked before the plugin portal because the Android plugin markers
        // (com.android.application, com.android.library, ...) live there, and the portal only
        // redirects those requests to repo.maven.apache.org. A 429 from that redirect does not
        // just cost a retry: Gradle blacklists the portal for the rest of the build and fails the
        // resolution outright instead of falling through to the next repository, so the portal
        // must not be the repository that answers for AGP. Everything the portal really hosts
        // (the software.morphe.patches marker) is still served by it directly.
        google()
        gradlePluginPortal()
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/MorpheApp/registry")
            credentials {
                username = providers.gradleProperty("gpr.user").getOrElse(System.getenv("GITHUB_ACTOR"))
                password = providers.gradleProperty("gpr.key").getOrElse(System.getenv("GITHUB_TOKEN"))
            }
        }
        // baksmali and smali come from a source build, resolved as com.github.MorpheApp.smali
        // rather than from Maven Central. The comment used to name iBotPeaches/smali, which the
        // build stopped using when the patches plugin switched forks at 1.3.2.
        //
        // google/smali 3.0.10 shipped officially on 2026-08-20, so "until official releases come
        // out again" is no longer the reason to keep this. The reason is that the pin has to be
        // whatever the patcher was built against: two copies of dexlib2 on the R8 classpath fail
        // buildAndroid with "Classpath type already present".
        maven { url = uri("https://jitpack.io") }
    }
}

// The settings classpath brings Bouncy Castle 1.80.2, by way of the patcher's 1.77 pin, the
// plugin's own 1.77 (its bundle signer, which this build never hands a key: see buildAndroid in
// patches/build.gradle.kts) and the 1.80.2 that AGP 9.5.3's build tools (sdk-common 32.5.3,
// apkzlib and builder 9.5.3) ask for: 1.77 is inside all seven advisories (CVE-2025-8916 1.44 to
// 1.78, CVE-2026-5588 1.67 to 1.83 apart from 1.80.2 and 1.81.1, CVE-2025-14813, CVE-2026-0636
// fixed in 1.84, CVE-2026-8763, CVE-2026-13506 fixed in 1.85, CVE-2026-97873 fixed in 1.86), and
// 1.80.2 is inside CVE-2026-8763, CVE-2026-13506 and CVE-2026-97873 (GitHub's advisory database
// also lists its bcpkix inside CVE-2026-5588, which NVD's ranges leave out).
// :patches and :extensions:tiktok each force their own graphs to
// the reviewed release, but neither reaches this one: a force on a project configuration cannot
// touch the classpath the plugins themselves resolve on, and that classpath is where the
// signing code actually runs. 1.87 is spelled out here rather than read from
// gradle/libs.versions.toml because the version catalog does not exist yet at this point in the
// build; the catalog pins the same value and says why it is that one. Move both together.
//
// Guava arrives here at 33.5.0-jre (the Android build tools, the patcher and the plugin ask for
// 18.0 to 33.5.0), and every one of those is inside CVE-2026-102554 (fixed in 33.7.2) and
// CVE-2026-118042 (fixed in 33.8.0). Same reason as Bouncy Castle for spelling the version out;
// the catalog pins it too.
buildscript {
    configurations.all {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.bouncycastle") {
                useVersion("1.87")
            }
            if (requested.group == "com.google.guava" && requested.name == "guava") {
                useVersion("33.8.0-jre")
            }
        }
    }
}

val allowMavenLocal = providers.gradleProperty("allowMavenLocal")
    .map(String::toBoolean)
    .getOrElse(false)

plugins {
    id("software.morphe.patches") version "2.3.0"
}

settings {
    extensions {
        defaultNamespace = "app.morphe.extension"

        // Must resolve to an absolute path (not relative),
        // otherwise the extensions in subfolders will fail to find the proguard config.
        proguardFiles(rootProject.projectDir.resolve("extensions/proguard-rules.pro").toString())
    }
}

if (!allowMavenLocal) {
    val localMavenUrl = file(System.getProperty("user.home"))
        .resolve(".m2/repository")
        .toURI()
        .toString()
        .removeSuffix("/")
    val localRepositories = dependencyResolutionManagement.repositories.filter { repository ->
        repository is MavenArtifactRepository
                && repository.url.toString().removeSuffix("/") == localMavenUrl
    }
    localRepositories.forEach { repository ->
        dependencyResolutionManagement.repositories.remove(repository)
    }
}

// The dependency repositories are declared by the software.morphe.patches plugin above, and they
// include Maven Central, which answers HTTP 429 on the networks described at the top of this file.
// Gradle does not treat that as "try the next repository": a 429 blacklists the repository for the
// rest of the build and fails the resolution outright, so any request that reaches Central —
// including one for an artifact Central does not have, such as app.morphe:morphe-patcher, which
// only lives in the GitHub Packages registry and is looked up after Central — breaks the build.
//
// With a mirror configured the mirror replaces Central: it is consulted first and the upstream
// repositories it mirrors are dropped, so repo.maven.apache.org is never contacted. See
// mavenCentralMirrorUrl above.
if (mavenCentralMirrorUrl.isNotEmpty()) {
    val repositories = dependencyResolutionManagement.repositories
    val mirror = repositories.maven {
        name = "MavenCentralMirror"
        url = uri(mavenCentralMirrorUrl)
    }
    // maven {} appends the repository; move it to the front so the mirror is consulted before the
    // remaining upstream repositories.
    repositories.remove(mirror)
    repositories.addFirst(mirror)
    repositories
        .filter { repository ->
            repository is MavenArtifactRepository &&
                repository.url.host in setOf("repo.maven.apache.org", "repo1.maven.org")
        }
        .forEach(repositories::remove)
}

include(":patches:stub")
include(":extensions:shared-youtube:library")
include(":extensions:shared-youtube:stub")
include(":extensions:youtube:stub")
