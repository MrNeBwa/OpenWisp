package com.wispflow.app

import android.app.Application
import com.wispflow.app.ai.ModelDownloader
import com.wispflow.app.ai.WispPipeline
import com.wispflow.app.data.SettingsRepository

class WispApplication : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var modelDownloader: ModelDownloader
        private set
    lateinit var pipeline: WispPipeline
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = SettingsRepository(this)
        modelDownloader = ModelDownloader(this)
        pipeline = WispPipeline(this, settingsRepository)
    }

    companion object {
        lateinit var instance: WispApplication
            private set
    }
}
