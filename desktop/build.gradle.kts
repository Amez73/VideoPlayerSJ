import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

val hostOs = System.getProperty("os.name").lowercase()

dependencies {
    implementation(project(":core"))
    implementation(project(":torrent"))
    implementation(project(":transfer"))
    // libtorrent's native build for the OS doing the packaging, like compose.desktop.currentOs.
    implementation(
        when {
            hostOs.startsWith("windows") -> libs.libtorrent4j.windows
            hostOs.contains("mac") -> libs.libtorrent4j.macos
            else -> libs.libtorrent4j.linux
        },
    )
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.vlcj)
    implementation(libs.jamepad)

    testImplementation(kotlin("test"))
}

// --- Bundled VLC (Windows) -------------------------------------------------------------------
// Playback goes through libVLC, which handles the mkv/HEVC/AC3/DTS mix typical of downloaded
// shows. On Windows the libVLC binaries are shipped inside the app so nothing else needs
// installing; on macOS/Linux the app falls back to a system VLC install.
val vlcVersion = "3.0.24"
val vlcSha256 = "fcf30850371ad10c9373cc4f0f4501e7dee49e3e9ae9f20c72fb2661a1ca6323"
val isWindowsHost = System.getProperty("os.name").startsWith("Windows")
val vlcZip = layout.buildDirectory.file("vlc/vlc-$vlcVersion-win64.zip")
val vlcResourcesRoot = layout.buildDirectory.dir("vlc-dist")

val downloadVlc by tasks.registering {
    val zipFile = vlcZip
    outputs.file(zipFile)
    onlyIf { !zipFile.get().asFile.exists() }
    doLast {
        val target = zipFile.get().asFile
        target.parentFile.mkdirs()
        val url = "https://download.videolan.org/pub/videolan/vlc/$vlcVersion/win64/vlc-$vlcVersion-win64.zip"
        val partial = File(target.parentFile, target.name + ".part")
        URI(url).toURL().openStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(partial.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (digest != vlcSha256) {
            partial.delete()
            throw GradleException("VLC download checksum mismatch: expected $vlcSha256, got $digest")
        }
        partial.renameTo(target)
    }
}

// Only libVLC itself and its plugins are needed; VLC's own Qt interface is by far the largest
// plugin and is never loaded when embedding.
val extractVlc by tasks.registering(Sync::class) {
    dependsOn(downloadVlc)
    from(zipTree(vlcZip)) {
        include("*/libvlc.dll", "*/libvlccore.dll", "*/plugins/**")
        exclude("*/plugins/gui/**", "*/plugins/skins2/**")
        eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
        includeEmptyDirs = false
    }
    into(vlcResourcesRoot.map { it.dir("windows/vlc") })
}

compose.desktop {
    application {
        mainClass = "com.shareef.videoplayersj.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "VideoPlayerSJ"
            // A new version for every CI build: Windows Installer only replaces an installed copy
            // cleanly when the version goes up. MSI caps the last part at 65535.
            packageVersion = "1.2.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
            description = "Plays a folder of downloaded shows and movies"
            vendor = "Shareef"
            modules("java.instrument", "jdk.unsupported")
            if (isWindowsHost) {
                appResourcesRootDir.set(vlcResourcesRoot)
            }
            macOS {
                // Lets the app be picked to open magnet links.
                infoPlist {
                    extraKeysRawXml = """
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>Magnet link</string>
                                <key>CFBundleURLSchemes</key>
                                <array><string>magnet</string></array>
                            </dict>
                        </array>
                    """.trimIndent()
                }
            }
            windows {
                menuGroup = "VideoPlayerSJ"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "5b0c7a52-3f7e-4d0e-9a1c-8f1d2b6e4c31"
            }
        }
    }
}

// Puts a copy of the installer at the top of the repo under an obvious name, rather than leaving
// it buried in build/compose/binaries/main/msi. Done by hand rather than with a Copy task, which
// would treat the whole repo root as its output directory.
val installerName = "VideoPlayerSJ-Windows-Installer.msi"
val copyInstallerToRoot by tasks.registering {
    val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi")
    val target = rootProject.layout.projectDirectory.file(installerName)
    doLast {
        val msi = msiDir.get().asFile.listFiles { file -> file.extension == "msi" }?.maxByOrNull { it.lastModified() }
            ?: throw GradleException("No MSI found in ${msiDir.get().asFile}")
        msi.copyTo(target.asFile, overwrite = true)
        logger.lifecycle("Installer: ${target.asFile}")
    }
}

if (isWindowsHost) {
    tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(extractVlc) }
    tasks.matching { it.name == "packageMsi" }.configureEach { finalizedBy(copyInstallerToRoot) }
}

tasks.test {
    useJUnitPlatform()
    // Lets the playback tests find the bundled libVLC the same way the packaged app does.
    if (isWindowsHost) {
        dependsOn(extractVlc)
        systemProperty("compose.application.resources.dir", vlcResourcesRoot.get().dir("windows").asFile.path)
    }
}
