package org.allpick.pdfconverter

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

object AdManager {

    const val PRE_USE_COOLDOWN_MS = 60_000L
    const val POST_USE_COOLDOWN_MS = 90_000L
    const val PRE_USE_WAIT_TIMEOUT_MS = 2_200L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoading: Boolean = false

    @Volatile
    private var lastShownElapsedMs: Long = 0L

    @Volatile
    private var pendingWaitCallback: ((InterstitialAd?) -> Unit)? = null

    private fun isRobolectric(): Boolean {
        return Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }

    fun clearInterstitial() {
        interstitialAd = null
        val waiting = pendingWaitCallback
        pendingWaitCallback = null
        waiting?.let { cb -> runOnMain { cb(null) } }
    }

    fun preloadInterstitial(context: Context) {
        if (isRobolectric()) return
        val appCtx = context.applicationContext
        if (AdFreeBillingManager.isAdFree(appCtx)) {
            clearInterstitial()
            return
        }
        if (interstitialAd != null || isLoading) return

        isLoading = true
        runOnMain {
            if (AdFreeBillingManager.isAdFree(appCtx)) {
                isLoading = false
                clearInterstitial()
                return@runOnMain
            }
            try {
                InterstitialAd.load(
                    appCtx,
                    BuildConfig.ADMOB_INTERSTITIAL_ID,
                    AdRequest.Builder().build(),
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            isLoading = false
                            if (AdFreeBillingManager.isAdFree(appCtx)) {
                                interstitialAd = null
                                deliverPendingWait(null)
                                return
                            }
                            interstitialAd = ad
                            deliverPendingWait(ad)
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            isLoading = false
                            interstitialAd = null
                            deliverPendingWait(null)
                        }
                    }
                )
            } catch (_: Throwable) {
                isLoading = false
                interstitialAd = null
                deliverPendingWait(null)
            }
        }
    }

    fun showBeforeAction(activity: Activity, onProceed: () -> Unit) {
        val proceeded = AtomicBoolean(false)
        fun proceedOnce() {
            if (proceeded.compareAndSet(false, true)) {
                runOnMain { onProceed() }
            }
        }

        if (isRobolectric() ||
            AdFreeBillingManager.isAdFree(activity) ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            proceedOnce()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val isFirstUse = (lastShownElapsedMs == 0L)
        if (!isFirstUse && (now - lastShownElapsedMs) < PRE_USE_COOLDOWN_MS) {
            preloadInterstitial(activity)
            proceedOnce()
            return
        }

        fun showLoadedAd(ad: InterstitialAd) {
            if (activity.isFinishing || activity.isDestroyed || AdFreeBillingManager.isAdFree(activity)) {
                proceedOnce()
                return
            }
            interstitialAd = null
            lastShownElapsedMs = SystemClock.elapsedRealtime()
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    ad.fullScreenContentCallback = null
                    preloadInterstitial(activity)
                    proceedOnce()
                }

                override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                    ad.fullScreenContentCallback = null
                    preloadInterstitial(activity)
                    proceedOnce()
                }
            }
            try {
                ad.show(activity)
            } catch (_: Throwable) {
                ad.fullScreenContentCallback = null
                preloadInterstitial(activity)
                proceedOnce()
            }
        }

        val readyAd = interstitialAd
        if (readyAd != null) {
            showLoadedAd(readyAd)
            return
        }

        val timeoutRunnable = Runnable {
            pendingWaitCallback = null
            proceedOnce()
        }
        pendingWaitCallback = { loadedAd ->
            mainHandler.removeCallbacks(timeoutRunnable)
            if (!proceeded.get() && loadedAd != null) {
                showLoadedAd(loadedAd)
            } else {
                proceedOnce()
            }
        }
        mainHandler.postDelayed(timeoutRunnable, PRE_USE_WAIT_TIMEOUT_MS)
        preloadInterstitial(activity)
    }

    fun showAfterAction(activity: Activity, onFinished: () -> Unit = {}) {
        if (isRobolectric() ||
            AdFreeBillingManager.isAdFree(activity) ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            onFinished()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val elapsedSinceLast = if (lastShownElapsedMs == 0L) Long.MAX_VALUE else (now - lastShownElapsedMs)
        if (elapsedSinceLast < POST_USE_COOLDOWN_MS) {
            preloadInterstitial(activity)
            onFinished()
            return
        }

        val readyAd = interstitialAd
        if (readyAd == null) {
            preloadInterstitial(activity)
            onFinished()
            return
        }

        interstitialAd = null
        lastShownElapsedMs = now
        readyAd.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                readyAd.fullScreenContentCallback = null
                preloadInterstitial(activity)
                onFinished()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                readyAd.fullScreenContentCallback = null
                preloadInterstitial(activity)
                onFinished()
            }
        }
        try {
            readyAd.show(activity)
        } catch (_: Throwable) {
            readyAd.fullScreenContentCallback = null
            preloadInterstitial(activity)
            onFinished()
        }
    }

    private fun deliverPendingWait(ad: InterstitialAd?) {
        val cb = pendingWaitCallback ?: return
        pendingWaitCallback = null
        runOnMain { cb(ad) }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }
}
