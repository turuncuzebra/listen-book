package com.umay.pdfreader.ads

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.umay.pdfreader.BuildConfig

/**
 * Her ekranın altında sabit duran banner. Reklamsız süre açıkken gizlenir,
 * süre bitince kendiliğinden geri gelir.
 */
class BannerAd(
    private val activity: AppCompatActivity,
    private val container: FrameLayout
) {
    private var adView: AdView? = null
    private var lastAttempt = 0L

    fun refresh() {
        if (activity.isFinishing || activity.isDestroyed) return
        if (AdController.isAdFree(activity)) {
            hide()
            return
        }
        if (adView != null) {
            container.isVisible = true
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastAttempt < RETRY_MS) return
        lastAttempt = now
        try {
            val widthDp = (activity.resources.displayMetrics.widthPixels /
                activity.resources.displayMetrics.density).toInt()
            val size = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp)
            val view = AdView(activity)
            view.adUnitId = BuildConfig.ADMOB_BANNER_ID
            view.setAdSize(if (size.width > 0) size else AdSize.BANNER)
            view.adListener = object : AdListener() {
                override fun onAdLoaded() {
                    if (!activity.isFinishing && !activity.isDestroyed &&
                        !AdController.isAdFree(activity) && adView === view
                    ) {
                        container.isVisible = true
                    }
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (adView === view) {
                        container.isVisible = false
                        adView = null
                    }
                }
            }
            adView = view
            container.removeAllViews()
            container.addView(
                view,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            view.loadAd(AdRequest.Builder().build())
        } catch (_: Throwable) {
            container.isVisible = false
            adView = null
        }
    }

    fun hide() {
        adView?.let { runCatching { it.destroy() } }
        adView = null
        container.removeAllViews()
        container.isVisible = false
    }

    fun destroy() = hide()

    private companion object {
        const val RETRY_MS = 60_000L
    }
}
