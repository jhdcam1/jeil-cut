// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ads

import android.app.Activity
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import app.concat.editor.BuildConfig
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 제일 컷 무료판 광고(AdMob). 광고 제거는 없다.
 * - 프로젝트 목록·설정 화면 아래 배너
 * - 편집을 마치고 목록으로 돌아올 때 전면 광고(3분에 한 번까지, 편집 중·내보내기 중에는 안 나옴)
 * 동의(UMP)를 먼저 받고, 받을 수 있을 때만 광고를 요청한다.
 */
object JeilAds {
    private const val TAG = "JeilAds"
    private const val GAP_MS = 3 * 60 * 1000L

    private val started = AtomicBoolean(false)
    private var ready by mutableStateOf(false)
    private var interstitial: InterstitialAd? = null
    private var loading = false
    private var lastShown = 0L

    /** 광고를 쓰지 않는 빌드(CI 스모크 시험)인지. */
    val enabled: Boolean get() = !BuildConfig.SMOKE

    fun start(activity: Activity) {
        if (!enabled || !started.compareAndSet(false, true)) return
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                    if (err != null) Log.w(TAG, "consent form: ${err.message}")
                    if (consent.canRequestAds()) begin(activity)
                }
            },
            { err ->
                Log.w(TAG, "consent info: ${err.message}")
                if (consent.canRequestAds()) begin(activity)
            },
        )
        if (consent.canRequestAds()) begin(activity)
    }

    private fun begin(activity: Activity) {
        if (ready) return
        ready = true
        MobileAds.initialize(activity.applicationContext) { loadInterstitial(activity) }
    }

    private fun loadInterstitial(activity: Activity) {
        if (!ready || loading || interstitial != null) return
        loading = true
        InterstitialAd.load(
            activity.applicationContext,
            BuildConfig.ADMOB_INTERSTITIAL,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    loading = false
                    interstitial = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    loading = false
                    Log.w(TAG, "interstitial: ${error.message}")
                }
            },
        )
    }

    /** 편집을 마치고 목록으로 돌아올 때. 3분 안에 이미 보였으면 건너뛴다. */
    fun onEditorClosed(activity: Activity) {
        if (!ready) return
        val now = SystemClock.elapsedRealtime()
        val ad = interstitial
        if (ad == null) {
            loadInterstitial(activity)
            return
        }
        if (lastShown != 0L && now - lastShown < GAP_MS) return
        interstitial = null
        lastShown = now
        ad.show(activity)
        loadInterstitial(activity)
    }

    /** 동의가 끝나 광고를 요청해도 되는지(Compose가 지켜봄). */
    val bannerReady: Boolean get() = ready
}

/** 화면 너비에 맞춘 하단 배너. 광고가 없으면 자리를 차지하지 않는다. */
@Composable
fun JeilBanner(modifier: Modifier = Modifier) {
    if (!JeilAds.enabled || !JeilAds.bannerReady) return
    val width = LocalConfiguration.current.screenWidthDp
    Box(modifier.fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(factory = { context ->
            AdView(context).apply {
                setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, width))
                adUnitId = BuildConfig.ADMOB_BANNER
                adListener = object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("JeilAds", "banner: ${error.message}")
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        })
    }
}
