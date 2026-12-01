package com.example

import android.app.Application
import com.example.di.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MetaVaultApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { PDFBoxResourceLoader.init(applicationContext) }
        container = AppContainer(applicationContext)
    }
}
