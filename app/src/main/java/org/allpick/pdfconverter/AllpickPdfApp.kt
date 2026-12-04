package org.allpick.pdfconverter

import android.app.Application
import com.google.android.gms.ads.MobileAds
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AllpickPdfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            PDFBoxResourceLoader.init(applicationContext)
        } catch (_: Throwable) {
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MobileAds.initialize(this@AllpickPdfApp) {}
            } catch (_: Throwable) {
            }
        }
    }
}
