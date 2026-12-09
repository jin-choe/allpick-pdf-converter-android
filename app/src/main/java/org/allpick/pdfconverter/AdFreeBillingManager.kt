package org.allpick.pdfconverter

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.util.concurrent.CopyOnWriteArraySet

object AdFreeBillingManager {

    const val PRODUCT_ID_AD_FREE = "allpick_ad_free"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"

    private const val PREFS_NAME = "allpick_billing_prefs"
    private const val KEY_IS_AD_FREE = "is_ad_free"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var cachedProductDetails: ProductDetails? = null

    @Volatile
    private var monthlyOfferToken: String? = null

    @Volatile
    private var yearlyOfferToken: String? = null

    @Volatile
    private var monthlyFormattedPrice: String? = null

    @Volatile
    private var yearlyFormattedPrice: String? = null

    @Volatile
    private var pendingMessageCallback: ((String) -> Unit)? = null

    private fun isRobolectric(): Boolean {
        return Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val ctx = appContext ?: return@PurchasesUpdatedListener
        val callback = pendingMessageCallback
        pendingMessageCallback = null

        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (!purchases.isNullOrEmpty()) {
                    var granted = false
                    purchases.forEach { purchase ->
                        if (isActiveAdFreePurchase(purchase)) {
                            granted = true
                            acknowledgeIfNeeded(purchase)
                        }
                    }
                    if (granted) {
                        setAdFree(ctx, true)
                        deliverMessage(callback, ctx.getString(R.string.billing_purchase_success))
                    }
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                refreshPurchases(ctx)
                deliverMessage(callback, ctx.getString(R.string.billing_already_owned))
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                deliverMessage(callback, ctx.getString(R.string.billing_purchase_canceled))
            }
            else -> {
                deliverMessage(callback, ctx.getString(R.string.billing_purchase_failed))
            }
        }
    }

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (isRobolectric()) return

        synchronized(this) {
            if (billingClient == null) {
                val pendingParams = PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()

                billingClient = BillingClient.newBuilder(ctx)
                    .setListener(purchasesUpdatedListener)
                    .enablePendingPurchases(pendingParams)
                    .build()
            }
        }
        connectIfNeeded()
    }

    fun isAdFree(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_AD_FREE, false)
    }

    fun setAdFree(context: Context, adFree: Boolean) {
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previous = prefs.getBoolean(KEY_IS_AD_FREE, false)
        prefs.edit().putBoolean(KEY_IS_AD_FREE, adFree).apply()
        if (adFree) {
            AdManager.clearInterstitial()
        }
        if (previous != adFree) {
            notifyListeners(adFree)
        }
    }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    fun getMonthlyPriceLabel(context: Context): String {
        val price = monthlyFormattedPrice
        return if (!price.isNullOrBlank()) {
            context.getString(R.string.ad_free_price_monthly_fmt, price)
        } else {
            context.getString(R.string.ad_free_price_monthly_fallback)
        }
    }

    fun getYearlyPriceLabel(context: Context): String {
        val price = yearlyFormattedPrice
        return if (!price.isNullOrBlank()) {
            context.getString(R.string.ad_free_price_yearly_fmt, price)
        } else {
            context.getString(R.string.ad_free_price_yearly_fallback)
        }
    }

    fun refreshPurchases(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        if (isRobolectric()) {
            val active = isAdFree(ctx)
            onComplete?.let { cb ->
                runOnMain { cb(active) }
            }
            return
        }

        if (billingClient == null) {
            initialize(ctx)
        }
        val client = billingClient
        if (client == null || !client.isReady) {
            connectIfNeeded {
                queryActivePurchases(ctx, onComplete)
            }
            return
        }
        queryActivePurchases(ctx, onComplete)
    }

    fun launchSubscription(
        activity: Activity,
        basePlanId: String,
        onMessage: (String) -> Unit
    ) {
        val ctx = activity.applicationContext
        appContext = ctx

        if (isRobolectric()) {
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        if (billingClient == null) {
            initialize(ctx)
        }
        val client = billingClient
        if (client == null || !client.isReady) {
            connectIfNeeded()
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        val details = cachedProductDetails
        val offerToken = when (basePlanId) {
            BASE_PLAN_MONTHLY -> monthlyOfferToken
            BASE_PLAN_YEARLY -> yearlyOfferToken
            else -> findOfferForBasePlan(details, basePlanId)?.offerToken
        }

        if (details == null || offerToken.isNullOrBlank()) {
            queryProductDetails()
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        pendingMessageCallback = onMessage
        val result = client.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            pendingMessageCallback = null
            deliverMessage(onMessage, activity.getString(R.string.billing_purchase_failed))
        }
    }

    private fun connectIfNeeded(onConnected: (() -> Unit)? = null) {
        if (isRobolectric()) return
        val client = billingClient ?: return
        if (client.isReady) {
            queryProductDetails()
            onConnected?.invoke()
            return
        }
        if (isConnecting) return
        isConnecting = true

        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    isConnecting = false
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryProductDetails()
                        appContext?.let { ctx ->
                            queryActivePurchases(ctx, null)
                        }
                        onConnected?.invoke()
                    }
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                }
            })
        } catch (_: Throwable) {
            isConnecting = false
        }
    }

    private fun queryProductDetails() {
        val client = billingClient ?: return
        if (!client.isReady) return

        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT_ID_AD_FREE)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()

        try {
            client.queryProductDetailsAsync(params) { billingResult, queryResult ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
                val productDetailsList = queryResult.productDetailsList
                val details = productDetailsList.firstOrNull { it.productId == PRODUCT_ID_AD_FREE }
                    ?: return@queryProductDetailsAsync

                cachedProductDetails = details

                val monthlyOffer = findOfferForBasePlan(details, BASE_PLAN_MONTHLY)
                monthlyOfferToken = monthlyOffer?.offerToken
                monthlyFormattedPrice = monthlyOffer?.pricingPhases?.pricingPhaseList
                    ?.lastOrNull()?.formattedPrice

                val yearlyOffer = findOfferForBasePlan(details, BASE_PLAN_YEARLY)
                yearlyOfferToken = yearlyOffer?.offerToken
                yearlyFormattedPrice = yearlyOffer?.pricingPhases?.pricingPhaseList
                    ?.lastOrNull()?.formattedPrice
            }
        } catch (_: Throwable) {
        }
    }

    private fun findOfferForBasePlan(
        details: ProductDetails?,
        basePlanId: String
    ): ProductDetails.SubscriptionOfferDetails? {
        val offers = details?.subscriptionOfferDetails ?: return null
        return offers.firstOrNull { it.basePlanId == basePlanId && it.offerId == null }
            ?: offers.firstOrNull { it.basePlanId == basePlanId }
    }

    private fun queryActivePurchases(
        context: Context,
        onComplete: ((Boolean) -> Unit)?
    ) {
        val client = billingClient
        if (client == null || !client.isReady) {
            val cached = isAdFree(context)
            onComplete?.let { cb -> runOnMain { cb(cached) } }
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        try {
            client.queryPurchasesAsync(params) { billingResult, purchases ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    val cached = isAdFree(context)
                    onComplete?.let { cb -> runOnMain { cb(cached) } }
                    return@queryPurchasesAsync
                }

                var hasActive = false
                purchases.forEach { purchase ->
                    if (isActiveAdFreePurchase(purchase)) {
                        hasActive = true
                        acknowledgeIfNeeded(purchase)
                    }
                }
                setAdFree(context, hasActive)
                onComplete?.let { cb -> runOnMain { cb(hasActive) } }
            }
        } catch (_: Throwable) {
            val cached = isAdFree(context)
            onComplete?.let { cb -> runOnMain { cb(cached) } }
        }
    }

    private fun isActiveAdFreePurchase(purchase: Purchase): Boolean {
        return purchase.products.contains(PRODUCT_ID_AD_FREE) &&
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        val client = billingClient ?: return
        if (!client.isReady) return
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED && !purchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            try {
                client.acknowledgePurchase(ackParams) { _ -> }
            } catch (_: Throwable) {
            }
        }
    }

    private fun notifyListeners(adFree: Boolean) {
        runOnMain {
            listeners.forEach { listener ->
                try {
                    listener(adFree)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun deliverMessage(callback: ((String) -> Unit)?, message: String) {
        if (callback == null) return
        runOnMain { callback(message) }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }
}
