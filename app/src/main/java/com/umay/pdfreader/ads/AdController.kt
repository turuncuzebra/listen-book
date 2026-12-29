package com.umay.pdfreader.ads

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.umay.pdfreader.BuildConfig
import kotlin.math.ceil

/**
 * Reklam kuralları:
 * - Banner yalnız kitaplık ekranındadır.
 * - Geçiş reklamı en fazla 10 dakikada bir, uygulamaya dönünce gösterilir.
 * - Ödüllü reklam kullanıcı isterse 30 dakika reklamsız süre verir.
 * - Reklam yüklenemezse uygulama çalışmaya devam eder.
 */
object AdController {
    private const val PREFS = "listenbook_ads"
    private const val KEY_LAST_INTERSTITIAL = "last_interstitial_at"
    private const val KEY_AD_FREE_UNTIL = "ad_free_until"

    const val INTERSTITIAL_INTERVAL_MS = 10 * 60 * 1000L
    const val REWARD_AD_FREE_MS = 30 * 60 * 1000L

    @Volatile
    private var initialized = false

    private var interstitial: InterstitialAd? = null
    private var loadingInterstitial = false
    private var rewarded: RewardedAd? = null
    private var loadingRewarded = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun initialize(context: Context) {
        val app = context.applicationContext
        if (initialized) return
        initialized = true
        ensureClockStarted(app)
        runCatching {
            MobileAds.initialize(app) {
                loadInterstitial(app)
                loadRewarded(app)
            }
        }
    }

    private fun ensureClockStarted(context: Context) {
        val p = prefs(context)
        if (p.getLong(KEY_LAST_INTERSTITIAL, 0L) == 0L) {
            p.edit().putLong(KEY_LAST_INTERSTITIAL, System.currentTimeMillis()).apply()
        }
    }

    fun adFreeUntil(context: Context): Long = prefs(context).getLong(KEY_AD_FREE_UNTIL, 0L)

    fun isAdFree(context: Context): Boolean = System.currentTimeMillis() < adFreeUntil(context)

    fun remainingAdFreeMinutes(context: Context): Int {
        val remaining = adFreeUntil(context) - System.currentTimeMillis()
        if (remaining <= 0L) return 0
        return ceil(remaining / 60_000.0).toInt().coerceAtLeast(1)
    }

    fun grantAdFree(context: Context) {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        p.edit()
            .putLong(KEY_AD_FREE_UNTIL, now + REWARD_AD_FREE_MS)
            .putLong(KEY_LAST_INTERSTITIAL, now)
            .apply()
    }

    private fun canShowInterstitial(context: Context): Boolean {
        ensureClockStarted(context)
        if (isAdFree(context)) return false
        val last = prefs(context).getLong(KEY_LAST_INTERSTITIAL, 0L)
        return System.currentTimeMillis() - last >= INTERSTITIAL_INTERVAL_MS
    }

    fun loadInterstitial(context: Context) {
        val app = context.applicationContext
        if (loadingInterstitial || interstitial != null || isAdFree(app)) return
        loadingInterstitial = true
        runCatching {
            InterstitialAd.load(
                app,
                BuildConfig.ADMOB_INTERSTITIAL_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        loadingInterstitial = false
                        interstitial = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loadingInterstitial = false
                        interstitial = null
                    }
                }
            )
        }.onFailure {
            loadingInterstitial = false
        }
    }

    /** Zamanı geldiyse geçiş reklamını gösterir. Reklam gösterildiyse true döner. */
    fun maybeShowInterstitial(activity: Activity, onShown: () -> Unit = {}): Boolean {
        if (!canShowInterstitial(activity)) return false
        val ad = interstitial
        if (ad == null) {
            loadInterstitial(activity)
            return false
        }
        interstitial = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                loadInterstitial(activity)
                loadRewarded(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loadInterstitial(activity)
            }
        }
        val shown = runCatching { ad.show(activity) }.isSuccess
        if (shown) {
            prefs(activity).edit()
                .putLong(KEY_LAST_INTERSTITIAL, System.currentTimeMillis())
                .apply()
            onShown()
        } else {
            interstitial = null
            loadInterstitial(activity)
        }
        return shown
    }

    fun loadRewarded(context: Context) {
        val app = context.applicationContext
        if (loadingRewarded || rewarded != null || isAdFree(app)) return
        loadingRewarded = true
        runCatching {
            RewardedAd.load(
                app,
                BuildConfig.ADMOB_REWARDED_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        loadingRewarded = false
                        rewarded = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loadingRewarded = false
                        rewarded = null
                    }
                }
            )
        }.onFailure {
            loadingRewarded = false
        }
    }

    fun showRewarded(
        activity: Activity,
        onReward: () -> Unit,
        onUnavailable: () -> Unit
    ) {
        if (isAdFree(activity)) {
            onUnavailable()
            return
        }
        val ad = rewarded
        if (ad == null) {
            loadRewarded(activity)
            onUnavailable()
            return
        }
        rewarded = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                loadRewarded(activity)
                loadInterstitial(activity)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loadRewarded(activity)
                onUnavailable()
            }
        }
        runCatching {
            ad.show(activity) {
                onReward()
            }
        }.onFailure {
            loadingRewarded = false
            loadRewarded(activity)
            onUnavailable()
        }
    }
}
