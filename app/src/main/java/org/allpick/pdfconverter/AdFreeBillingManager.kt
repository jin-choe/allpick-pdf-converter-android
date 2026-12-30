package org.allpick.pdfconverter

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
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
    private const val PURCHASE_IN_FLIGHT_TIMEOUT_MS = 15_000L
    private val ACK_RETRY_DELAYS_MS = longArrayOf(1_500L, 4_000L, 9_000L)

    @VisibleForTesting
    internal data class OfferCandidate(
        val basePlanId: String,
        val offerId: String?,
        val offerToken: String
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val priceListeners = CopyOnWriteArraySet<() -> Unit>()
    private val connectionLock = Any()
    private val pendingConnectCallbacks = mutableListOf<(Boolean) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var purchaseInFlight: Boolean = false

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

    private val purchaseInFlightResetRunnable = Runnable {
        synchronized(connectionLock) {
            purchaseInFlight = false
            pendingMessageCallback = null
        }
    }

    private fun isRobolectric(): Boolean {
        return (Build.FINGERPRINT ?: "").contains("robolectric", ignoreCase = true)
    }

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val ctx = appContext ?: return@PurchasesUpdatedListener
        val callback = clearPurchaseInFlightAndTakeCallback()
        handlePurchasesUpdatedInternal(ctx, billingResult.responseCode, purchases, callback)
    }

    fun initialize(context: Context) {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        if (isRobolectric()) return

        ensureClient(ctx)
        connectIfNeeded(ctx, onConnected = null)
    }

    fun isAdFree(context: Context): Boolean {
        val ctx = context.applicationContext ?: context
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_AD_FREE, false)
    }

    fun setAdFree(context: Context, adFree: Boolean) {
        val ctx = context.applicationContext ?: context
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

    fun addPriceListener(listener: () -> Unit) {
        priceListeners.add(listener)
    }

    fun removePriceListener(listener: () -> Unit) {
        priceListeners.remove(listener)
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
        val ctx = context.applicationContext ?: context
        appContext = ctx
        if (isRobolectric()) {
            val active = isAdFree(ctx)
            onComplete?.let { cb ->
                runOnMain { cb(active) }
            }
            return
        }

        ensureClient(ctx)
        connectIfNeeded(ctx) { connected ->
            if (connected) {
                if (cachedProductDetails == null) {
                    queryProductDetails()
                }
                queryActivePurchases(ctx, onComplete)
            } else {
                val cached = isAdFree(ctx)
                onComplete?.let { cb -> runOnMain { cb(cached) } }
            }
        }
    }

    fun launchSubscription(
        activity: Activity,
        basePlanId: String,
        onMessage: (String) -> Unit
    ) {
        val ctx = activity.applicationContext ?: activity
        appContext = ctx

        if (isAdFree(ctx)) {
            deliverMessage(onMessage, activity.getString(R.string.billing_already_owned))
            return
        }

        if (isRobolectric()) {
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        val client = ensureClient(ctx)
        if (!client.isReady) {
            connectIfNeeded(ctx, onConnected = null)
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

        synchronized(connectionLock) {
            if (purchaseInFlight) return
            purchaseInFlight = true
            pendingMessageCallback = onMessage
        }
        mainHandler.removeCallbacks(purchaseInFlightResetRunnable)
        mainHandler.postDelayed(purchaseInFlightResetRunnable, PURCHASE_IN_FLIGHT_TIMEOUT_MS)

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        try {
            val result = client.launchBillingFlow(activity, flowParams)
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                clearPurchaseInFlightAndTakeCallback()
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                        refreshPurchases(ctx)
                        deliverMessage(onMessage, activity.getString(R.string.billing_already_owned))
                    }
                    BillingClient.BillingResponseCode.USER_CANCELED -> {
                        // Silent on user cancel
                    }
                    else -> {
                        deliverMessage(onMessage, activity.getString(R.string.billing_purchase_failed))
                    }
                }
            }
        } catch (_: Throwable) {
            clearPurchaseInFlightAndTakeCallback()
            deliverMessage(onMessage, activity.getString(R.string.billing_purchase_failed))
        }
    }

    @VisibleForTesting
    internal fun handlePurchasesUpdatedForTest(
        context: Context,
        responseCode: Int,
        purchases: List<Purchase>?,
        onMessage: ((String) -> Unit)? = null
    ) {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        clearPurchaseInFlightAndTakeCallback()
        handlePurchasesUpdatedInternal(ctx, responseCode, purchases, onMessage)
    }

    @VisibleForTesting
    internal fun applyQueriedPurchasesForTest(
        context: Context,
        responseCode: Int,
        purchases: List<Purchase>?
    ) {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        applyQueriedPurchasesInternal(ctx, responseCode, purchases)
    }

    @VisibleForTesting
    internal fun selectOfferForBasePlanForTest(
        offers: List<OfferCandidate>,
        basePlanId: String
    ): OfferCandidate? {
        return offers.firstOrNull { it.basePlanId == basePlanId && it.offerId == null }
            ?: offers.firstOrNull { it.basePlanId == basePlanId }
    }

    @VisibleForTesting
    internal fun setCachedPricesForTest(monthly: String?, yearly: String?) {
        monthlyFormattedPrice = monthly
        yearlyFormattedPrice = yearly
        notifyPriceListeners()
    }

    @VisibleForTesting
    internal fun resetForTest(context: Context) {
        clearPurchaseInFlightAndTakeCallback()
        monthlyFormattedPrice = null
        yearlyFormattedPrice = null
        setAdFree(context, false)
    }

    private fun ensureClient(ctx: Context): BillingClient {
        billingClient?.let { return it }
        synchronized(this) {
            billingClient?.let { return it }
            val pendingParams = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
            val created = BillingClient.newBuilder(ctx)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(pendingParams)
                .build()
            billingClient = created
            return created
        }
    }

    private fun connectIfNeeded(ctx: Context, onConnected: ((Boolean) -> Unit)? = null) {
        if (isRobolectric()) {
            onConnected?.invoke(false)
            return
        }
        val client = ensureClient(ctx)
        val shouldStartConnection: Boolean
        synchronized(connectionLock) {
            if (client.isReady) {
                shouldStartConnection = false
            } else {
                if (onConnected != null) {
                    pendingConnectCallbacks.add(onConnected)
                }
                if (isConnecting) {
                    return
                }
                isConnecting = true
                shouldStartConnection = true
            }
        }

        if (!shouldStartConnection) {
            if (cachedProductDetails == null) {
                queryProductDetails()
            }
            onConnected?.invoke(true)
            return
        }

        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    val ok = billingResult.responseCode == BillingClient.BillingResponseCode.OK
                    val callbacks = drainConnectCallbacks()
                    if (ok) {
                        queryProductDetails()
                        if (callbacks.isEmpty()) {
                            queryActivePurchases(ctx, null)
                        }
                    }
                    invokeConnectCallbacks(callbacks, ok)
                }

                override fun onBillingServiceDisconnected() {
                    val callbacks = drainConnectCallbacks()
                    invokeConnectCallbacks(callbacks, false)
                }
            })
        } catch (_: Throwable) {
            val callbacks = drainConnectCallbacks()
            invokeConnectCallbacks(callbacks, false)
        }
    }

    private fun drainConnectCallbacks(): List<(Boolean) -> Unit> {
        synchronized(connectionLock) {
            isConnecting = false
            val callbacks = pendingConnectCallbacks.toList()
            pendingConnectCallbacks.clear()
            return callbacks
        }
    }

    private fun invokeConnectCallbacks(callbacks: List<(Boolean) -> Unit>, connected: Boolean) {
        callbacks.forEach { cb ->
            try {
                cb(connected)
            } catch (_: Throwable) {
            }
        }
    }

    private fun clearPurchaseInFlightAndTakeCallback(): ((String) -> Unit)? {
        mainHandler.removeCallbacks(purchaseInFlightResetRunnable)
        synchronized(connectionLock) {
            purchaseInFlight = false
            val cb = pendingMessageCallback
            pendingMessageCallback = null
            return cb
        }
    }

    private fun handlePurchasesUpdatedInternal(
        ctx: Context,
        responseCode: Int,
        purchases: List<Purchase>?,
        callback: ((String) -> Unit)?
    ) {
        when (responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                var granted = false
                var hasPending = false
                purchases.orEmpty().forEach { purchase ->
                    if (!purchase.products.contains(PRODUCT_ID_AD_FREE)) return@forEach
                    when (purchase.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> {
                            granted = true
                            acknowledgeWithRetry(purchase, attempt = 0)
                        }
                        Purchase.PurchaseState.PENDING -> {
                            hasPending = true
                        }
                    }
                }
                if (granted) {
                    setAdFree(ctx, true)
                    deliverMessage(callback, ctx.getString(R.string.billing_purchase_success))
                } else if (hasPending) {
                    // Do not grant ad-free and do not revoke an existing active state while pending.
                    deliverMessage(callback, ctx.getString(R.string.billing_purchase_pending))
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                refreshPurchases(ctx)
                deliverMessage(callback, ctx.getString(R.string.billing_already_owned))
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                // Silent on user cancel
            }
            else -> {
                deliverMessage(callback, ctx.getString(R.string.billing_purchase_failed))
            }
        }
    }

    private fun applyQueriedPurchasesInternal(
        ctx: Context,
        responseCode: Int,
        purchases: List<Purchase>?
    ): Boolean {
        if (responseCode != BillingClient.BillingResponseCode.OK) {
            return isAdFree(ctx)
        }
        var hasActive = false
        purchases.orEmpty().forEach { purchase ->
            if (isActiveAdFreePurchase(purchase)) {
                hasActive = true
                acknowledgeWithRetry(purchase, attempt = 0)
            }
        }
        setAdFree(ctx, hasActive)
        return hasActive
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

                notifyPriceListeners()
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
                val active = applyQueriedPurchasesInternal(context, billingResult.responseCode, purchases)
                onComplete?.let { cb -> runOnMain { cb(active) } }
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

    private fun acknowledgeWithRetry(purchase: Purchase, attempt: Int = 0) {
        if (isRobolectric()) return
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED || purchase.isAcknowledged) return
        val client = billingClient
        if (client == null || !client.isReady) {
            if (attempt < ACK_RETRY_DELAYS_MS.size) {
                val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                mainHandler.postDelayed({
                    appContext?.let { ctx ->
                        connectIfNeeded(ctx) { connected ->
                            if (connected) {
                                acknowledgeWithRetry(purchase, attempt + 1)
                            }
                        }
                    }
                }, delayMs)
            }
            return
        }

        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        try {
            client.acknowledgePurchase(ackParams) { ackResult ->
                if (ackResult.responseCode != BillingClient.BillingResponseCode.OK &&
                    attempt < ACK_RETRY_DELAYS_MS.size
                ) {
                    val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                    mainHandler.postDelayed({
                        acknowledgeWithRetry(purchase, attempt + 1)
                    }, delayMs)
                }
            }
        } catch (_: Throwable) {
            if (attempt < ACK_RETRY_DELAYS_MS.size) {
                val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                mainHandler.postDelayed({
                    acknowledgeWithRetry(purchase, attempt + 1)
                }, delayMs)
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

    private fun notifyPriceListeners() {
        runOnMain {
            priceListeners.forEach { listener ->
                try {
                    listener()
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
