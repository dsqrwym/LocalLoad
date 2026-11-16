import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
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

    androidLibrary {
        namespace = "org.dsqrwym.localload.engine"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
        withHostTest {}
    }

    iosArm64()
    iosSimulatorArm64()

    js {
        browser()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        val nettyMain by creating {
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
    }
}
