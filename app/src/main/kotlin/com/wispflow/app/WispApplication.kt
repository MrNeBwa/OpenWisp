package com.wispflow.app

import android.app.Application
import com.wispflow.app.ai.ModelDownloader
import com.wispflow.app.ai.WispPipeline
import com.wispflow.app.audio.AudioPreviewPlayer
import com.wispflow.app.audio.VoiceEnrollmentManager
import com.wispflow.app.data.DeviceCapabilities
import com.wispflow.app.data.DeviceProfile
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.data.SettingsRepository

class WispApplication : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var modelDownloader: ModelDownloader
        private set
    lateinit var pipeline: WispPipeline
        private set
    lateinit var audioPreviewPlayer: AudioPreviewPlayer
        private set
    lateinit var voiceEnrollmentManager: VoiceEnrollmentManager
        private set
    lateinit var deviceProfile: DeviceProfile
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settingsRepository = SettingsRepository(this)
        LocaleHelper.saveLocale(this, settingsRepository.current.appLocale)
        modelDownloader = ModelDownloader(this)
        audioPreviewPlayer = AudioPreviewPlayer()
        voiceEnrollmentManager = VoiceEnrollmentManager(this, audioPreviewPlayer)
        deviceProfile = DeviceCapabilities.inspect(this)
        pipeline = WispPipeline(this, settingsRepository)
    }

    companion object {
        lateinit var instance: WispApplication
            private set
    }
}
