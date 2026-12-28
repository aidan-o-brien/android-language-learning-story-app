package com.storylistener

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class App : Application() {
    val store by lazy { Store(this) }
    val player by lazy { Player(this, store) }
    val writer by lazy { Writer(this, store) }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
    }
}
