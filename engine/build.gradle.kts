import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
}

kotlin {
    explicitApi()
    applyDefaultHierarchyTemplate()

    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }

    android {
        namespace = "org.dsqrwym.localload.engine"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
        withHostTest {}
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            packaging {
                resources {
                    excludes += "/META-INF/{AL2.0,LGPL2.1}"
                    excludes += "/META-INF/INDEX.LIST"
                    excludes += "/META-INF/io.netty.versions.properties"
                }
            }
        }
    }

    val iosTestInfoPlist = layout.projectDirectory.file("src/iosTest/resources/Info.plist").asFile.absolutePath
    iosArm64()
    iosSimulatorArm64 {
        binaries.withType<org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable>().configureEach {
            linkerOpts("-sectcreate", "__TEXT", "__info_plist", iosTestInfoPlist)
        }
    }

    val webBenchUrl = providers.gradleProperty("localload.webBenchUrl").orNull

    js {
        browser {
            testTask {
                if (!webBenchUrl.isNullOrBlank()) {
                    environment("LOCALLOAD_WEB_BENCH_URL", webBenchUrl)
                }
                useKarma {
                    useChromeHeadlessNoSandbox()
                }
            }
        }
    }

    wasmJs {
        browser {
            testTask {
                if (!webBenchUrl.isNullOrBlank()) {
                    environment("LOCALLOAD_WEB_BENCH_URL", webBenchUrl)
                }
                useKarma {
                    useChromeHeadlessNoSandbox()
                }
            }
        }
    }

    sourceSets {
        val nettyMain = create("nettyMain") {
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.netty.codec.http)
                implementation(libs.netty.codec.http2)
                implementation(libs.netty.handler)
            }
        }

        jvmMain {
            dependsOn(nettyMain)
            dependencies {
                implementation(libs.netty.transport.native.epoll)
                runtimeOnly("io.netty:netty-transport-native-epoll:${libs.versions.netty.get()}:linux-x86_64")
                runtimeOnly("io.netty:netty-transport-native-epoll:${libs.versions.netty.get()}:linux-aarch_64")
                implementation(libs.netty.transport.native.kqueue)
                runtimeOnly("io.netty:netty-transport-native-kqueue:${libs.versions.netty.get()}:osx-x86_64")
                runtimeOnly("io.netty:netty-transport-native-kqueue:${libs.versions.netty.get()}:osx-aarch_64")
            }
        }

        androidMain {
            dependsOn(nettyMain)
        }

        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.hdrhistogram.kotlin)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        webMain.dependencies {
            implementation(libs.kotlinx.browser)
        }

        named("androidDeviceTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.espresso.core)
        }
    }
}

val testGc = providers.gradleProperty("localload.testGc").orNull
tasks.named<Test>("jvmTest") {
    when (testGc) {
        "zgc-tuned" -> jvmArgs(
            "-XX:+IgnoreUnrecognizedVMOptions",
            "-XX:+UseZGC",
            "-XX:+ZGenerational",
            "-XX:SoftMaxHeapSize=256m",
            "-Xmx512m",
            "-XX:ZUncommitDelay=30",
        )
        "zgc-untuned" -> jvmArgs(
            "-XX:+IgnoreUnrecognizedVMOptions",
            "-XX:+UseZGC",
            "-XX:+ZGenerational",
        )
    }
}
