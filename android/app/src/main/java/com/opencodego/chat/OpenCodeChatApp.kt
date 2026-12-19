package com.opencodego.chat

import android.app.Application
import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.decode.SvgDecoder
import com.opencodego.chat.data.api.OpenCodeApi
import com.opencodego.chat.data.files.AndroidDownloadSaver
import com.opencodego.chat.data.files.AttachmentStore
import com.opencodego.chat.data.files.DownloadSaver
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.ChatDao
import com.opencodego.chat.data.prefs.SecureKeyStore
import com.opencodego.chat.data.prefs.SettingsStore
import com.opencodego.chat.data.repo.ChatRepository
import com.opencodego.chat.data.repo.MediaCatalogRepository
import com.opencodego.chat.data.repo.ModelCatalogRepository
import com.opencodego.chat.data.repo.PromptBuilder
import com.opencodego.chat.data.speech.AndroidAudioPlayer
import com.opencodego.chat.data.speech.AndroidAudioRecorder
import com.opencodego.chat.data.speech.AudioPlayer
import com.opencodego.chat.data.speech.AudioRecorder
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AppContainer(
    context: Context,
    apiClient: OpenCodeApi = OpenCodeApi(),
    audioPlayer: AudioPlayer? = null,
    downloadSaver: DownloadSaver? = null,
    audioRecorder: AudioRecorder? = null
) {
    val appContext: Context = context.applicationContext
    val settingsStore = SettingsStore(appContext)
    val secureKeyStore = SecureKeyStore(appContext)
    val db: AppDatabase = AppDatabase.get(appContext)
    val dao: ChatDao = db.chatDao()
    val attachmentStore = AttachmentStore(appContext)
    val api: OpenCodeApi = apiClient
    val catalogRepository = ModelCatalogRepository(appContext, api, settingsStore)
    val mediaCatalogRepository = MediaCatalogRepository(appContext, api, settingsStore)
    val chatRepository = ChatRepository(db, attachmentStore, PromptBuilder(attachmentStore))
    val audioPlayer: AudioPlayer = audioPlayer ?: AndroidAudioPlayer()
    val downloadSaver: DownloadSaver = downloadSaver ?: AndroidDownloadSaver(appContext)
    val audioRecorder: AudioRecorder = audioRecorder ?: AndroidAudioRecorder(appContext)
}

class OpenCodeChatApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .components { add(SvgDecoder.Factory()) }
                .build()
        )
        container = AppContainer(this)
    }
}
