package com.statesave.app

import android.app.Application
import com.statesave.app.data.AnalyzeClient
import com.statesave.app.data.LocalKeyStore
import com.statesave.app.data.LocalSnapshotStore
import com.statesave.app.data.SnapshotRepository
import com.statesave.app.voice.TtsController
import com.statesave.app.work.QuickPauseStore

class AppContainer(application: Application) {
    val applicationContext = application.applicationContext
    val localStore = LocalSnapshotStore(application)
    val localKeyStore = LocalKeyStore(application)
    val quickPauseStore = QuickPauseStore(application)
    val snapshotRepository = SnapshotRepository()
    val analyzeClient = AnalyzeClient(
        initialBaseUrl = localStore.getApiBaseUrl(BuildConfig.API_BASE_URL),
        localKeyStore = localKeyStore,
    )
    val ttsController = TtsController(application)
}

class StateSaveApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
