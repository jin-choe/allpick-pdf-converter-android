package org.allpick.pdfconverter

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object AdFreeDialog {

    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return

        val appCtx = activity.applicationContext
        val density = activity.resources.displayMetrics.density
        val dp: (Int) -> Int = { v -> (v * density).toInt() }

        val isAdFree = AdFreeBillingManager.isAdFree(activity)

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

        if (isAdFree) {
            val activeBadge = TextView(activity).apply {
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
        }

        val monthlyCard = buildPlanCard(
            activity = activity,
            title = activity.getString(R.string.ad_free_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceLabel(activity),
            description = activity.getString(R.string.ad_free_monthly_desc),
            badgeText = null,
            highlighted = false,
            enabled = !isAdFree,
            dp = dp
        ) {
            if (AdFreeBillingManager.isAdFree(activity)) return@buildPlanCard
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_MONTHLY
            ) { msg ->
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(monthlyCard)

        val yearlyCard = buildPlanCard(
            activity = activity,
            title = activity.getString(R.string.ad_free_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceLabel(activity),
            description = activity.getString(R.string.ad_free_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_yearly_badge),
            highlighted = true,
            enabled = !isAdFree,
            dp = dp
        ) {
            if (AdFreeBillingManager.isAdFree(activity)) return@buildPlanCard
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_YEARLY
            ) { msg ->
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(yearlyCard)

        val scrollView = ScrollView(activity).apply {
            addView(root)
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.ad_free_dialog_title)
            .setView(scrollView)
            .setNeutralButton(R.string.ad_free_btn_restore) { _, _ ->
                AdFreeBillingManager.refreshPurchases(activity) { active ->
                    val msgRes = if (active) {
                        R.string.billing_restore_found
                    } else {
                        R.string.billing_restore_none
                    }
                    Toast.makeText(appCtx, appCtx.getString(msgRes), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.ad_free_btn_close, null)
            .create()

        val purchaseListener: (Boolean) -> Unit = { nowAdFree ->
            if (nowAdFree && !isAdFree && dialog.isShowing) {
                dialog.dismiss()
            }
        }
        AdFreeBillingManager.addListener(purchaseListener)
        dialog.setOnDismissListener {
            AdFreeBillingManager.removeListener(purchaseListener)
        }

        dialog.show()
    }

    private fun buildPlanCard(
        activity: Activity,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        enabled: Boolean,
        dp: (Int) -> Int,
        onClick: () -> Unit
    ): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isEnabled = enabled
            isClickable = enabled
            isFocusable = enabled
            alpha = if (enabled) 1f else 0.55f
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
            if (enabled) {
                setOnClickListener { onClick() }
            }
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

        return card
    }
}
