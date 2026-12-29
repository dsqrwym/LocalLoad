import org.jetbrains.compose.desktop.application.dsl.AotMode
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(projects.shared)

    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutinesSwing)

    implementation(libs.compose.uiToolingPreview)
}

val desktopJavaHome = providers.gradleProperty("localload.desktopJavaHome")
    .orElse(
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
        }.map { it.metadata.installationPath.asFile.absolutePath }
    )

compose.desktop {
    application {
        mainClass = "org.dsqrwym.localload.MainKt"
        javaHome = desktopJavaHome.get()
        jvmArgs += listOf(
            "--enable-native-access=ALL-UNNAMED",
            "-XX:+IgnoreUnrecognizedVMOptions",
            "-XX:+UseZGC",
            "-XX:+ZGenerational",
            "-XX:SoftMaxHeapSize=256m",
            "-Xmx512m",
            "-XX:ZUncommitDelay=30",
        )

        buildTypes.release {
            proguard {
                isEnabled.set(false)
            }
            aot {
                mode = AotMode.AotPrebuild
            }
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            modules("jdk.unsupported", "java.naming", "java.instrument")
            packageName = "LocalLoad"
            packageVersion = "1.0.0"
            description = "Local HTTP load testing tool"
            vendor = "dsqrwym"

            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menu = true
                shortcut = true
                menuGroup = "LocalLoad"
                upgradeUuid = "9a6c3e2d-4f1b-4c89-9b5e-7d2e8f1a6c34"
            }

            macOS {
                iconFile.set(project.file("icons/icon.icns"))
                bundleID = "org.dsqrwym.localload"
            }

            linux {
                iconFile.set(project.file("icons/icon.png"))
                packageName = "localload"
            }
        }
    }
}
