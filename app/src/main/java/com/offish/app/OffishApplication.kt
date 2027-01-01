package com.offish.app

import android.app.Application
import com.offish.app.data.repository.DocumentRepository
import com.offish.app.data.repository.PresetRepository
import com.offish.app.data.repository.UserPreferencesRepository
import com.offish.app.engine.word.DocxFontResolver
import com.offish.app.engine.word.OnnxLayoutAndTableEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class OffishApplication : Application() {

    lateinit var documentRepository: DocumentRepository
        private set

    lateinit var presetRepository: PresetRepository
        private set

    lateinit var preferencesRepository: UserPreferencesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        DocxFontResolver.init(applicationContext)
        OnnxLayoutAndTableEngine.init(applicationContext)
        documentRepository = DocumentRepository(this)
        presetRepository = PresetRepository(this)
        preferencesRepository = UserPreferencesRepository(this)
    }
}
