package org.dsqrwym.localload

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.platform.createAndroidPlatformBridge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = retainOrCreateContainer(applicationContext)

        setContent {
            App(container)
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            releaseContainer()
        }
        super.onDestroy()
    }

    private companion object {
        private var retainedContainer: AppContainer? = null

        @Synchronized
        fun retainOrCreateContainer(appContext: Context): AppContainer {
            return retainedContainer ?: AppContainer(
                platformBridge = createAndroidPlatformBridge(appContext),
            ).also { retainedContainer = it }
        }

        @Synchronized
        fun releaseContainer() {
            retainedContainer?.close()
            retainedContainer = null
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    val container = remember { AppContainer() }
    App(container)
}
