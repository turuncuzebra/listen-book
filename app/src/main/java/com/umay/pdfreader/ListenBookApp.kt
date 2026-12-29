package com.umay.pdfreader

import android.app.Application
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.umay.pdfreader.ads.AdController
import com.umay.pdfreader.widget.ListenWidgetProvider

class ListenBookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            if (!PDFBoxResourceLoader.isReady()) PDFBoxResourceLoader.init(applicationContext)
        }
        runCatching {
            MobileAds.setRequestConfiguration(
                RequestConfiguration.Builder()
                    .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G)
                    .setTagForChildDirectedTreatment(
                        RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE
                    )
                    .setTagForUnderAgeOfConsent(
                        RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE
                    )
                    .build()
            )
        }
        AdController.initialize(this)
        ListenWidgetProvider.refreshAll(this)
    }
}
