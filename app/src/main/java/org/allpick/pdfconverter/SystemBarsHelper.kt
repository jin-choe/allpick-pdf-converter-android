package org.allpick.pdfconverter

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

object SystemBarsHelper {

    private data class InitialPadding(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    private fun View.capturePadding(): InitialPadding {
        return InitialPadding(paddingLeft, paddingTop, paddingRight, paddingBottom)
    }

    @Suppress("DEPRECATION")
    fun enableEdgeToEdge(
        activity: Activity,
        lightStatusBars: Boolean = false,
        lightNavigationBars: Boolean = true
    ) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                window.isNavigationBarContrastEnforced = false
            } catch (_: Throwable) {
            }
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = lightStatusBars
        controller.isAppearanceLightNavigationBars = lightNavigationBars
    }

    /**
     * Applies system bar + display cutout (+ IME bottom) insets to top, bottom bar, scroll content,
     * and optional horizontal views without compounding base padding on repeated inset dispatches.
     * When [bottomView] is GONE (e.g. Ad-Free user), bottom inset is routed to [scrollView].
     */
    fun applyInsets(
        rootView: View,
        topView: View,
        bottomView: View?,
        horizontalViews: List<View> = emptyList(),
        scrollView: View? = null
    ) {
        val topBase = topView.capturePadding()
        val bottomBase = bottomView?.capturePadding()
        val scrollBase = scrollView?.capturePadding()
        val horizontalBases = horizontalViews
            .filter { it !== scrollView }
            .map { it to it.capturePadding() }

        (scrollView as? ViewGroup)?.clipToPadding = false

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomInset = maxOf(bars.bottom, ime.bottom)

            topView.setPadding(
                topBase.left + bars.left,
                topBase.top + bars.top,
                topBase.right + bars.right,
                topBase.bottom
            )

            val bannerVisible = bottomView != null && bottomView.visibility != View.GONE
            if (bannerVisible && bottomView != null && bottomBase != null) {
                bottomView.setPadding(
                    bottomBase.left + bars.left,
                    bottomBase.top,
                    bottomBase.right + bars.right,
                    bottomBase.bottom + bottomInset
                )
                if (scrollView != null && scrollBase != null) {
                    scrollView.setPadding(
                        scrollBase.left + bars.left,
                        scrollBase.top,
                        scrollBase.right + bars.right,
                        scrollBase.bottom
                    )
                }
            } else {
                if (bottomView != null && bottomBase != null) {
                    bottomView.setPadding(
                        bottomBase.left + bars.left,
                        bottomBase.top,
                        bottomBase.right + bars.right,
                        0
                    )
                }
                if (scrollView != null && scrollBase != null) {
                    scrollView.setPadding(
                        scrollBase.left + bars.left,
                        scrollBase.top,
                        scrollBase.right + bars.right,
                        scrollBase.bottom + bottomInset
                    )
                }
            }

            horizontalBases.forEach { (view, base) ->
                view.setPadding(
                    base.left + bars.left,
                    base.top,
                    base.right + bars.right,
                    base.bottom
                )
            }
            insets
        }

        if (rootView.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(rootView)
        } else {
            rootView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }

    fun applyToActivity(
        activity: Activity,
        rootView: View,
        topView: View,
        bottomView: View?,
        horizontalViews: List<View> = emptyList(),
        scrollView: View? = null,
        lightStatusBars: Boolean = false,
        lightNavigationBars: Boolean = true
    ) {
        enableEdgeToEdge(activity, lightStatusBars, lightNavigationBars)
        applyInsets(rootView, topView, bottomView, horizontalViews, scrollView)
    }
}
