package org.allpick.pdfconverter

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.Insets
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.Purchase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AllpickPdfApp::class, qualifiers = "w360dp-h800dp-xhdpi")
class PdfConverterRuntimeTest {

    @Test
    fun mainActivity_bootsAndSwitchesAllModesCleanly() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)

        val btnLang = activity.findViewById<TextView>(R.id.btnLanguage)
        assertNotNull(btnLang)
        assertTrue(btnLang.text.toString().startsWith("🌐 "))

        val title = activity.findViewById<TextView>(R.id.tvModeTitle)
        assertEquals(activity.getString(R.string.mode_title_img_to_pdf), title.text.toString())

        activity.switchMode(ConverterMode.PDF_TO_IMAGE, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelPdfToImgOptions).visibility)

        activity.switchMode(ConverterMode.SPLIT_PDF, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelSplitOptions).visibility)

        activity.switchMode(ConverterMode.OPTIMIZE_PDF, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelOptimizeOptions).visibility)

        activity.switchMode(ConverterMode.MERGE_PDF, clearList = true)
        assertEquals(activity.getString(R.string.mode_title_merge), title.text.toString())
    }

    @Test
    fun mainActivity_handlesLargeFontScaleWithoutCrash() {
        val config = Configuration().apply { fontScale = 1.3f }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
        val root = activity.window.decorView.rootView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.AT_MOST)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertTrue(root.measuredHeight > 0)
    }

    @Test
    fun allTenLocales_loadCleanlyWithValidFormattedStrings() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        val base = ApplicationProvider.getApplicationContext<Context>()
        val expectedAppNames = mapOf(
            "en" to "PDF Converter",
            "ko" to "PDF 변환기",
            "zh" to "PDF 转换器",
            "ja" to "PDF変換",
            "hi" to "PDF कन्वर्टर",
            "ru" to "PDF Конвертер",
            "es" to "Conversor PDF",
            "pt" to "Conversor PDF",
            "vi" to "Chuyển đổi PDF",
            "th" to "ตัวแปลง PDF"
        )
        val expectedButtonLabels = mapOf(
            "en" to "🌐 EN",
            "ko" to "🌐 KO",
            "zh" to "🌐 中文",
            "ja" to "🌐 日本語",
            "hi" to "🌐 हिन्दी",
            "ru" to "🌐 RU",
            "es" to "🌐 ES",
            "pt" to "🌐 PT",
            "vi" to "🌐 VI",
            "th" to "🌐 ไทย"
        )

        assertEquals("ru", LocaleHelper.resolveTag("ru-RU"))
        assertEquals("es", LocaleHelper.resolveTag("es-419"))
        assertEquals("pt", LocaleHelper.resolveTag("pt-BR"))
        assertEquals("vi", LocaleHelper.resolveTag("vi-VN"))
        assertEquals("th", LocaleHelper.resolveTag("th-TH"))
        assertEquals("en", LocaleHelper.resolveTag("fr-FR"))

        expectedAppNames.forEach { (tag, expectedName) ->
            val cfg = Configuration(base.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(tag))
            }
            val localized = base.createConfigurationContext(cfg)

            assertEquals("app_name mismatch for $tag", expectedName, localized.getString(R.string.app_name))
            assertEquals("button label mismatch for $tag", expectedButtonLabels[tag], LocaleHelper.formatButtonLabel(localized))
            assertTrue(localized.getString(R.string.header_title).isNotBlank())
            assertTrue(localized.getString(R.string.language_dialog_title).isNotBlank())
            assertTrue(localized.getString(R.string.cross_promo_title).isNotBlank())

            // Verify positional format specifiers across every locale
            assertTrue(localized.getString(R.string.selected_files_summary, 3, "1.2 MB").contains("3"))
            assertTrue(localized.getString(R.string.file_pages_suffix, 5).contains("5"))
            assertTrue(localized.getString(R.string.progress_processing_image, 1, 4).contains("1/4"))
            assertTrue(localized.getString(R.string.progress_rendering_page, 2, 1, 3).contains("1/3"))
            assertTrue(localized.getString(R.string.result_pdf_to_img_title, 4, "PNG").contains("PNG"))
            assertTrue(localized.getString(R.string.result_merge_title, 2, 10).contains("10"))
            assertTrue(localized.getString(R.string.result_size_saved_suffix, 42).contains("42%"))
            assertTrue(localized.getString(R.string.btn_remove_ads).isNotBlank())
            assertTrue(localized.getString(R.string.btn_ad_free_active).isNotBlank())
            assertTrue(localized.getString(R.string.ad_free_yearly_badge).contains("50%"))
            assertTrue(localized.getString(R.string.ad_free_price_monthly_fmt, "₩5,000").contains("₩5,000"))
            assertTrue(localized.getString(R.string.ad_free_price_yearly_fmt, "₩30,000").contains("₩30,000"))
            assertTrue(localized.getString(R.string.billing_not_ready).isNotBlank())
            assertTrue(localized.getString(R.string.billing_purchase_pending).isNotBlank())
            assertTrue(localized.getString(R.string.btn_manage_subscription).isNotBlank())
            assertTrue(localized.getString(R.string.ad_free_auto_renew_note).isNotBlank())
            assertTrue(localized.getString(R.string.btn_bug_report).isNotBlank())
            assertTrue(localized.getString(R.string.bug_report_email_subject).isNotBlank())
            assertTrue(localized.getString(R.string.bug_report_email_body_hint).isNotBlank())
            assertTrue(
                localized.getString(R.string.bug_report_no_email_app, AppFeedbackHelper.SUPPORT_EMAIL)
                    .contains(AppFeedbackHelper.SUPPORT_EMAIL)
            )
        }
    }

    @Test
    fun mainActivity_launchesCleanlyAcrossAppliedAppLocales() {
        val tags = listOf("en", "ko", "zh", "ja", "hi", "ru", "es", "pt", "vi", "th")
        val hostController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            tags.forEach { tag ->
                LocaleHelper.applyLanguage(tag)
                val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
                val activity = controller.get()
                assertNotNull(activity)
                val expected = LocaleHelper.supportedLanguages.first { it.tag == tag }
                val btnLang = activity.findViewById<TextView>(R.id.btnLanguage)
                assertEquals("🌐 ${expected.shortLabel}", btnLang.text.toString())
                controller.destroy()
            }
        } finally {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
            hostController.destroy()
        }
    }

    @Test
    fun windowInsets_applySystemBarsAndCutoutWithoutCompounding() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.findViewById<LinearLayout>(R.id.rootContainer)
        val header = activity.findViewById<LinearLayout>(R.id.headerContainer)
        val banner = activity.findViewById<FrameLayout>(R.id.adBannerContainer)

        val baseHeaderLeft = header.paddingLeft
        val baseHeaderTop = header.paddingTop
        val baseHeaderRight = header.paddingRight
        val baseBannerBottom = banner.paddingBottom

        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(10, 84, 12, 64))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(16, 84, 0, 0))
            .build()

        // First dispatch
        ViewCompat.dispatchApplyWindowInsets(root, insets)
        assertEquals(baseHeaderTop + 84, header.paddingTop)
        assertEquals(baseHeaderLeft + 16, header.paddingLeft)
        assertEquals(baseHeaderRight + 12, header.paddingRight)
        assertEquals(baseBannerBottom + 64, banner.paddingBottom)

        // Repeated dispatch must NOT compound padding
        ViewCompat.dispatchApplyWindowInsets(root, insets)
        assertEquals(baseHeaderTop + 84, header.paddingTop)
        assertEquals(baseHeaderLeft + 16, header.paddingLeft)
        assertEquals(baseHeaderRight + 12, header.paddingRight)
        assertEquals(baseBannerBottom + 64, banner.paddingBottom)

        // Dispatch with zero insets resets cleanly to base padding
        val zeroInsets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.NONE)
            .build()
        ViewCompat.dispatchApplyWindowInsets(root, zeroInsets)
        assertEquals(baseHeaderTop, header.paddingTop)
        assertEquals(baseBannerBottom, banner.paddingBottom)
    }

    @Test
    fun pageRangeParser_parsesComplexRangesSafely() {
        assertEquals(listOf(0, 1, 2, 4, 7, 8, 9), PdfPageRangeParser.parse("1-3, 5, 8-10", 12))
        assertEquals(listOf(0, 1, 2), PdfPageRangeParser.parse("", 3, defaultAll = true))
        assertEquals(listOf(0), PdfPageRangeParser.parse("", 3, defaultAll = false))
        assertEquals(listOf(1, 2, 3), PdfPageRangeParser.parse("4-2", 5))
    }

    @Test
    fun pdfEngine_mergesRealPdfFiles() {
        val tmpDir = createTempDir("pdf_merge_test")
        try {
            val f1 = File(tmpDir, "a.pdf")
            val f2 = File(tmpDir, "b.pdf")
            val out = File(tmpDir, "merged.pdf")

            PDDocument().use { d ->
                d.addPage(PDPage())
                d.save(f1)
            }
            PDDocument().use { d ->
                d.addPage(PDPage())
                d.addPage(PDPage())
                d.save(f2)
            }

            val mergedPages = PdfEngine.mergeFilesDirect(listOf(f1, f2), out)
            assertEquals(3, mergedPages)
            PDDocument.load(out).use { d ->
                assertEquals(3, d.numberOfPages)
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun crossPromo_filtersLiveAndExcludesCurrentPackage() {
        val sampleJson = """
            {
              "apps": [
                {"packageId": "org.allpick.pdfconverter", "name": "PDF Converter", "live": true},
                {"packageId": "org.allpick.ocrscanner", "name": "OCR Scanner", "subtitle": "Multilingual OCR", "badge": "AI", "accent": "#4F46E5", "live": true},
                {"packageId": "org.allpick.qrgenerator", "name": "QR Generator", "live": false}
              ]
            }
        """.trimIndent()
        val parsed = AllpickCrossPromo.parseLiveApps(sampleJson, "org.allpick.pdfconverter")
        assertEquals(1, parsed.size)
        assertEquals("org.allpick.ocrscanner", parsed[0].packageId)
    }

    @Test
    fun adFreeBilling_constantsPersistenceAndRemoveAdsButtonWorkCleanly() {
        assertEquals("allpick_ad_free", AdFreeBillingManager.PRODUCT_ID_AD_FREE)
        assertEquals("monthly", AdFreeBillingManager.BASE_PLAN_MONTHLY)
        assertEquals("yearly", AdFreeBillingManager.BASE_PLAN_YEARLY)
        assertEquals(60_000L, AdManager.PRE_USE_COOLDOWN_MS)
        assertEquals(90_000L, AdManager.POST_USE_COOLDOWN_MS)
        assertEquals(2_200L, AdManager.PRE_USE_WAIT_TIMEOUT_MS)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val btnRemoveAds = activity.findViewById<TextView>(R.id.btnRemoveAds)
            val banner = activity.findViewById<FrameLayout>(R.id.adBannerContainer)
            assertNotNull(btnRemoveAds)
            assertEquals(View.VISIBLE, btnRemoveAds.visibility)
            assertEquals(activity.getString(R.string.btn_remove_ads), btnRemoveAds.text.toString())
            assertEquals(View.VISIBLE, banner.visibility)
            assertFalse(AdFreeBillingManager.isAdFree(ctx))

            // Verify persistence in SharedPreferences and immediate UI update
            AdFreeBillingManager.setAdFree(ctx, true)
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            val prefs = ctx.getSharedPreferences("allpick_billing_prefs", Context.MODE_PRIVATE)
            assertTrue(prefs.getBoolean("is_ad_free", false))
            assertEquals(activity.getString(R.string.btn_ad_free_active), btnRemoveAds.text.toString())
            assertEquals(View.GONE, banner.visibility)

            // Verify AdManager pre-use callback executes immediately in Robolectric/ad-free
            var proceeded = false
            AdManager.showBeforeAction(activity) { proceeded = true }
            assertTrue(proceeded)
        } finally {
            AdFreeBillingManager.setAdFree(ctx, false)
            controller.destroy()
        }
    }

    @Test
    fun appFeedbackHelper_enforcesReviewCooldownAndBuildsDiagnosticMailIntent() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            AppFeedbackHelper.resetForTest(activity)
            val tvBug = activity.findViewById<TextView>(R.id.tvBugReportLink)
            assertNotNull(tvBug)
            assertEquals(View.VISIBLE, tvBug.visibility)

            val t0 = 1_700_000_000_000L
            assertFalse("1st success must not nag", AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0))
            assertTrue("2nd success should be eligible", AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 1_000L))
            assertFalse(
                "Must stay suppressed within 30-day cooldown",
                AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 10L * 24L * 60L * 60L * 1000L)
            )
            assertTrue(
                "Should re-enable after 30-day cooldown",
                AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + AppFeedbackHelper.REVIEW_COOLDOWN_MS + 5_000L)
            )

            val intent = AppFeedbackHelper.buildBugReportIntent(activity)
            assertEquals(android.content.Intent.ACTION_SENDTO, intent.action)
            assertEquals("mailto:", intent.dataString)
            assertEquals(AppFeedbackHelper.SUPPORT_EMAIL, intent.getStringArrayExtra(android.content.Intent.EXTRA_EMAIL)?.first())
            assertTrue(intent.getStringExtra(android.content.Intent.EXTRA_SUBJECT).orEmpty().contains(BuildConfig.VERSION_NAME))
            assertTrue(intent.getStringExtra(android.content.Intent.EXTRA_TEXT).orEmpty().contains(activity.packageName))
        } finally {
            AppFeedbackHelper.resetForTest(activity)
            controller.destroy()
        }
    }

    @Test
    fun billing8_endToEndPurchasePendingErrorsRevokeOfflineAndDialogFlow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AdFreeBillingManager.resetForTest(ctx)

        // Seed cached cross-promo catalog so crossPromoContainer renders VISIBLE while unpaid
        val samplePromoJson = """
            {
              "apps": [
                {"packageId": "org.allpick.ocrscanner", "name": "OCR Scanner", "subtitle": "Fast OCR", "badge": "AI", "accent": "#4F46E5", "live": true}
              ]
            }
        """.trimIndent()
        ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE)
            .edit()
            .putString("catalog_json_v1", samplePromoJson)
            .commit()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val banner = activity.findViewById<FrameLayout>(R.id.adBannerContainer)
            val crossPromo = activity.findViewById<LinearLayout>(R.id.crossPromoContainer)
            assertEquals(View.VISIBLE, banner.visibility)
            assertEquals(View.VISIBLE, crossPromo.visibility)

            // 1. Real Purchase JSON (purchaseState = 4 -> PENDING) must NOT grant ad-free
            val pendingJson = """
                {
                  "orderId": "GPA.0000-0000-0000-00001",
                  "packageName": "${ctx.packageName}",
                  "productIds": ["${AdFreeBillingManager.PRODUCT_ID_AD_FREE}"],
                  "purchaseTime": 1700000000000,
                  "purchaseState": 4,
                  "purchaseToken": "tok_pending_1",
                  "acknowledged": false
                }
            """.trimIndent()
            val pendingPurchase = Purchase(pendingJson, "sig_pending")
            assertEquals(Purchase.PurchaseState.PENDING, pendingPurchase.purchaseState)

            var pendingMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(pendingPurchase)
            ) { pendingMsg = it }
            assertFalse("PENDING purchase must keep isAdFree false", AdFreeBillingManager.isAdFree(ctx))
            assertEquals(ctx.getString(R.string.billing_purchase_pending), pendingMsg)
            assertEquals(View.VISIBLE, banner.visibility)

            // 2. ITEM_ALREADY_OWNED, ERROR deliver messages; USER_CANCELED stays silent
            var alreadyOwnedMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED,
                null
            ) { alreadyOwnedMsg = it }
            assertEquals(ctx.getString(R.string.billing_already_owned), alreadyOwnedMsg)

            var errorMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.ERROR,
                null
            ) { errorMsg = it }
            assertEquals(ctx.getString(R.string.billing_purchase_failed), errorMsg)

            var cancelCallbackCalled = false
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.USER_CANCELED,
                null
            ) { cancelCallbackCalled = true }
            assertFalse("USER_CANCELED must remain silent", cancelCallbackCalled)

            // 3. Offer selection prefers base plan (offerId == null) over promotional offers
            val offerSelection = AdFreeBillingManager.selectOfferForBasePlanForTest(
                listOf(
                    AdFreeBillingManager.OfferCandidate("monthly", "promo_free_trial", "tok_promo"),
                    AdFreeBillingManager.OfferCandidate("monthly", null, "tok_base")
                ),
                AdFreeBillingManager.BASE_PLAN_MONTHLY
            )
            assertEquals("tok_base", offerSelection?.offerToken)

            // 4. Open AdFreeDialog in unpaid state, verify live price update & auto-dismiss on purchase
            val unpaidDialog = AdFreeDialog.show(activity)
            assertNotNull(unpaidDialog)
            assertTrue(unpaidDialog!!.isShowing)
            val unpaidDecor = unpaidDialog.window!!.decorView
            val cardMonthly = unpaidDecor.findViewWithTag<View>("card_monthly")
            val cardYearly = unpaidDecor.findViewWithTag<View>("card_yearly")
            val priceMonthly = unpaidDecor.findViewWithTag<TextView>("price_monthly")
            val priceYearly = unpaidDecor.findViewWithTag<TextView>("price_yearly")
            val manageBtnUnpaid = unpaidDecor.findViewWithTag<View>("btn_manage_subscription")
            val autoRenewNote = unpaidDecor.findViewWithTag<TextView>("auto_renew_note")
            assertTrue(cardMonthly.isEnabled)
            assertTrue(cardYearly.isEnabled)
            assertEquals(View.GONE, manageBtnUnpaid.visibility)
            assertEquals(activity.getString(R.string.ad_free_auto_renew_note), autoRenewNote.text.toString())

            AdFreeBillingManager.setCachedPricesForTest("$4.99", "$29.99")
            assertEquals(activity.getString(R.string.ad_free_price_monthly_fmt, "$4.99"), priceMonthly.text.toString())
            assertEquals(activity.getString(R.string.ad_free_price_yearly_fmt, "$29.99"), priceYearly.text.toString())

            // 5. Real Purchase JSON (purchaseState = 0 -> PURCHASED) activates Ad-Free, hides banner + cross-promo, dismisses dialog
            val purchasedJson = """
                {
                  "orderId": "GPA.0000-0000-0000-00002",
                  "packageName": "${ctx.packageName}",
                  "productIds": ["${AdFreeBillingManager.PRODUCT_ID_AD_FREE}"],
                  "purchaseTime": 1700000001000,
                  "purchaseState": 0,
                  "purchaseToken": "tok_purchased_2",
                  "acknowledged": true
                }
            """.trimIndent()
            val purchased = Purchase(purchasedJson, "sig_purchased")
            assertEquals(Purchase.PurchaseState.PURCHASED, purchased.purchaseState)

            var successMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(purchased)
            ) { successMsg = it }
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(ctx.getString(R.string.billing_purchase_success), successMsg)
            assertEquals(View.GONE, banner.visibility)
            assertEquals(View.GONE, crossPromo.visibility)
            assertFalse("Dialog must auto-dismiss on mid-session purchase", unpaidDialog.isShowing)

            // Pre-use and post-use interstitial callbacks run immediately when Ad-Free
            var preRan = false
            var postRan = false
            AdManager.showBeforeAction(activity) { preRan = true }
            AdManager.showAfterAction(activity) { postRan = true }
            assertTrue(preRan)
            assertTrue(postRan)

            // PENDING event while already subscribed must NOT revoke existing true state
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(pendingPurchase)
            )
            assertTrue("Existing active subscription must not be revoked by PENDING", AdFreeBillingManager.isAdFree(ctx))

            // 6. Subscribed AdFreeDialog shows Manage Subscription & disables plan cards
            val subDialog = AdFreeDialog.show(activity)
            assertNotNull(subDialog)
            val subDecor = subDialog!!.window!!.decorView
            val subMonthly = subDecor.findViewWithTag<View>("card_monthly")
            val subYearly = subDecor.findViewWithTag<View>("card_yearly")
            val subManageBtn = subDecor.findViewWithTag<View>("btn_manage_subscription")
            val subActiveBadge = subDecor.findViewWithTag<View>("active_badge")
            assertFalse(subMonthly.isEnabled)
            assertFalse(subYearly.isEnabled)
            assertEquals(View.VISIBLE, subActiveBadge.visibility)
            assertEquals(View.VISIBLE, subManageBtn.visibility)

            // 7. SERVICE_UNAVAILABLE preserves cached true state (offline safe)
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                ctx,
                BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
                emptyList()
            )
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(View.GONE, banner.visibility)

            // 8. OK with empty list revokes true -> false, restores banner, and re-enables cards in open dialog
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                emptyList()
            )
            assertFalse(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(View.VISIBLE, banner.visibility)
            assertTrue("Cards must re-enable if expiry detected while dialog is open", subMonthly.isEnabled)
            assertEquals(View.GONE, subManageBtn.visibility)
            subDialog.dismiss()
        } finally {
            AdFreeBillingManager.resetForTest(ctx)
            ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE).edit().clear().commit()
            controller.destroy()
        }
    }

    @Test
    fun windowInsets_routeBottomAndImePaddingToScrollViewWhenAdBannerGone() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AdFreeBillingManager.resetForTest(ctx)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<LinearLayout>(R.id.rootContainer)
            val scrollView = activity.findViewById<ScrollView>(R.id.mainScrollView)
            val banner = activity.findViewById<FrameLayout>(R.id.adBannerContainer)

            val baseScrollBottom = scrollView.paddingBottom
            val baseBannerBottom = banner.paddingBottom

            val navAndImeInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 84, 0, 64))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 280))
                .build()

            // Unpaid: banner is VISIBLE -> bottom inset applies to banner, scrollView keeps base bottom
            ViewCompat.dispatchApplyWindowInsets(root, navAndImeInsets)
            assertEquals(baseBannerBottom + 280, banner.paddingBottom)
            assertEquals(baseScrollBottom, scrollView.paddingBottom)

            // Paid (Ad-Free): banner becomes GONE -> bottom inset routes to scrollView, banner resets to 0
            AdFreeBillingManager.setAdFree(ctx, true)
            assertEquals(View.GONE, banner.visibility)
            ViewCompat.dispatchApplyWindowInsets(root, navAndImeInsets)
            assertEquals(0, banner.paddingBottom)
            assertEquals(baseScrollBottom + 280, scrollView.paddingBottom)

            // Nav bar only (no IME) while Ad-Free
            val navOnlyInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 84, 0, 64))
                .build()
            ViewCompat.dispatchApplyWindowInsets(root, navOnlyInsets)
            assertEquals(baseScrollBottom + 64, scrollView.paddingBottom)
        } finally {
            AdFreeBillingManager.resetForTest(ctx)
            controller.destroy()
        }
    }
}
