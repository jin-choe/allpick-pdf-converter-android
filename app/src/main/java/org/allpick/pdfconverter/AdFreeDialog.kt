package org.allpick.pdfconverter

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object AdFreeDialog {

    private data class PlanCardViews(
        val card: LinearLayout,
        val priceView: TextView
    )

    fun show(activity: Activity): AlertDialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        val appCtx = activity.applicationContext ?: activity
        val density = activity.resources.displayMetrics.density
        val dp: (Int) -> Int = { v -> (v * density).toInt() }
        val mainHandler = Handler(Looper.getMainLooper())

        val initiallyAdFree = AdFreeBillingManager.isAdFree(activity)
        var actionInFlight = false
        var restoreInFlight = false
        val unlockActionRunnable = Runnable { actionInFlight = false }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(8))
        }

        val tvSubtitle = TextView(activity).apply {
            text = activity.getString(R.string.ad_free_dialog_subtitle)
            setTextColor(Color.parseColor("#475569"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(tvSubtitle)

        val activeBadge = TextView(activity).apply {
            tag = "active_badge"
            text = activity.getString(R.string.ad_free_active_badge)
            setTextColor(Color.parseColor("#065F46"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DCFCE7"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#86EFAC"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        root.addView(activeBadge)

        val manageBtn = TextView(activity).apply {
            tag = "btn_manage_subscription"
            text = activity.getString(R.string.btn_manage_subscription)
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F1F5F9"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#94A3B8"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            setOnClickListener {
                openManageSubscriptions(activity)
            }
        }
        root.addView(manageBtn)

        val monthlyViews = buildPlanCard(
            activity = activity,
            cardTag = "card_monthly",
            priceTag = "price_monthly",
            title = activity.getString(R.string.ad_free_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceLabel(activity),
            description = activity.getString(R.string.ad_free_monthly_desc),
            badgeText = null,
            highlighted = false,
            dp = dp
        ) {
            if (AdFreeBillingManager.isAdFree(activity) || actionInFlight) return@buildPlanCard
            actionInFlight = true
            mainHandler.removeCallbacks(unlockActionRunnable)
            mainHandler.postDelayed(unlockActionRunnable, 1_500L)
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_MONTHLY
            ) { msg ->
                mainHandler.removeCallbacks(unlockActionRunnable)
                actionInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(monthlyViews.card)

        val yearlyViews = buildPlanCard(
            activity = activity,
            cardTag = "card_yearly",
            priceTag = "price_yearly",
            title = activity.getString(R.string.ad_free_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceLabel(activity),
            description = activity.getString(R.string.ad_free_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_yearly_badge),
            highlighted = true,
            dp = dp
        ) {
            if (AdFreeBillingManager.isAdFree(activity) || actionInFlight) return@buildPlanCard
            actionInFlight = true
            mainHandler.removeCallbacks(unlockActionRunnable)
            mainHandler.postDelayed(unlockActionRunnable, 1_500L)
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_YEARLY
            ) { msg ->
                mainHandler.removeCallbacks(unlockActionRunnable)
                actionInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(yearlyViews.card)

        val noteView = TextView(activity).apply {
            tag = "auto_renew_note"
            text = activity.getString(R.string.ad_free_auto_renew_note)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        root.addView(noteView)

        fun applySubscribedUi(subscribed: Boolean) {
            activeBadge.visibility = if (subscribed) View.VISIBLE else View.GONE
            manageBtn.visibility = if (subscribed) View.VISIBLE else View.GONE
            val canSubscribe = !subscribed
            monthlyViews.card.isEnabled = canSubscribe
            monthlyViews.card.isClickable = canSubscribe
            monthlyViews.card.isFocusable = canSubscribe
            monthlyViews.card.alpha = if (canSubscribe) 1f else 0.55f
            yearlyViews.card.isEnabled = canSubscribe
            yearlyViews.card.isClickable = canSubscribe
            yearlyViews.card.isFocusable = canSubscribe
            yearlyViews.card.alpha = if (canSubscribe) 1f else 0.55f
        }
        applySubscribedUi(initiallyAdFree)

        val scrollView = ScrollView(activity).apply {
            addView(root)
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.ad_free_dialog_title)
            .setView(scrollView)
            .setNeutralButton(R.string.ad_free_btn_restore, null)
            .setNegativeButton(R.string.ad_free_btn_close, null)
            .create()

        val purchaseListener: (Boolean) -> Unit = { nowAdFree ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                actionInFlight = false
                applySubscribedUi(nowAdFree)
                if (nowAdFree && !initiallyAdFree && dialog.isShowing) {
                    dialog.dismiss()
                }
            }
        }

        val priceListener: () -> Unit = {
            if (!activity.isFinishing && !activity.isDestroyed) {
                monthlyViews.priceView.text = AdFreeBillingManager.getMonthlyPriceLabel(activity)
                yearlyViews.priceView.text = AdFreeBillingManager.getYearlyPriceLabel(activity)
            }
        }

        AdFreeBillingManager.addListener(purchaseListener)
        AdFreeBillingManager.addPriceListener(priceListener)
        dialog.setOnDismissListener {
            mainHandler.removeCallbacks(unlockActionRunnable)
            AdFreeBillingManager.removeListener(purchaseListener)
            AdFreeBillingManager.removePriceListener(priceListener)
        }

        AdFreeBillingManager.refreshPurchases(activity)
        dialog.show()

        val restoreBtn = dialog.getButton(DialogInterface.BUTTON_NEUTRAL)
        restoreBtn?.setOnClickListener {
            if (restoreInFlight) return@setOnClickListener
            restoreInFlight = true
            restoreBtn.isEnabled = false
            AdFreeBillingManager.refreshPurchases(activity) { active ->
                restoreInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    restoreBtn.isEnabled = true
                    val msgRes = if (active) {
                        R.string.billing_restore_found
                    } else {
                        R.string.billing_restore_none
                    }
                    Toast.makeText(appCtx, appCtx.getString(msgRes), Toast.LENGTH_SHORT).show()
                    if (active && dialog.isShowing) {
                        dialog.dismiss()
                    }
                }
            }
        }

        return dialog
    }

    private fun openManageSubscriptions(activity: Activity) {
        try {
            val url = "https://play.google.com/store/account/subscriptions" +
                "?sku=${AdFreeBillingManager.PRODUCT_ID_AD_FREE}&package=${activity.packageName}"
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
        }
    }

    private fun buildPlanCard(
        activity: Activity,
        cardTag: String,
        priceTag: String,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        dp: (Int) -> Int,
        onClick: () -> Unit
    ): PlanCardViews {
        val card = LinearLayout(activity).apply {
            tag = cardTag
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(if (highlighted) Color.parseColor("#FFF7ED") else Color.parseColor("#F8FAFC"))
                cornerRadius = dp(12).toFloat()
                setStroke(
                    dp(if (highlighted) 2 else 1),
                    if (highlighted) Color.parseColor("#EA580C") else Color.parseColor("#CBD5E1")
                )
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
            setOnClickListener { onClick() }
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(activity).apply {
            text = title
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        topRow.addView(titleView)

        if (!badgeText.isNullOrBlank()) {
            val badgeView = TextView(activity).apply {
                text = badgeText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#EA580C"))
                    cornerRadius = dp(99).toFloat()
                }
                setPadding(dp(8), dp(2), dp(8), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
            }
            topRow.addView(badgeView)
        }

        card.addView(topRow)

        val priceView = TextView(activity).apply {
            tag = priceTag
            text = price
            setTextColor(if (highlighted) Color.parseColor("#C2410C") else Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }
        card.addView(priceView)

        val descView = TextView(activity).apply {
            text = description
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        }
        card.addView(descView)

        return PlanCardViews(card = card, priceView = priceView)
    }
}
