package org.dsqrwym.localload.di

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.currentEngineCapabilities
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.platform.createDefaultPlatformBridge
import org.dsqrwym.localload.storage.HistoryStore
import org.dsqrwym.localload.storage.SettingsStore
import org.dsqrwym.localload.viewmodel.LoadTestViewModel

/**
 * 极简手动依赖装配容器：在平台入口创建一次并传入 App()，严禁在 @Composable 内裸建。
 */
class AppContainer(
    val platformBridge: PlatformBridge,
    val capabilities: EngineCapabilities,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    constructor(
        platformBridge: PlatformBridge = createDefaultPlatformBridge(),
    ) : this(
        platformBridge = platformBridge,
        capabilities = currentEngineCapabilities(),
    )

    private val appScope = CoroutineScope(SupervisorJob() + dispatcher)
    val historyStore: HistoryStore = HistoryStore(platformBridge)
    val settingsStore: SettingsStore = SettingsStore(platformBridge)
    val viewModel: LoadTestViewModel = LoadTestViewModel(
        capabilities = capabilities,
        historyStore = historyStore,
        settingsStore = settingsStore,
        platformBridge = platformBridge,
        scope = appScope,
    )

    fun close() {
        viewModel.close()
    }
}
