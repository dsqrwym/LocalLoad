import org.jetbrains.compose.desktop.application.dsl.AotMode
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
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
            packageName = "org.dsqrwym.localload"
            packageVersion = "1.0.0"
        }
    }
}
