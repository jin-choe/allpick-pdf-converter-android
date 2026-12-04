package org.allpick.pdfconverter

import android.content.res.Configuration
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AllpickPdfApp::class, qualifiers = "w360dp-h800dp-xhdpi")
class PdfConverterRuntimeTest {

    @Test
    fun mainActivity_bootsAndSwitchesAllModesCleanly() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)

        val title = activity.findViewById<TextView>(R.id.tvModeTitle)
        assertTrue(title.text.toString().contains("이미지"))

        activity.switchMode(ConverterMode.PDF_TO_IMAGE, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelPdfToImgOptions).visibility)

        activity.switchMode(ConverterMode.SPLIT_PDF, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelSplitOptions).visibility)

        activity.switchMode(ConverterMode.OPTIMIZE_PDF, clearList = true)
        assertEquals(View.VISIBLE, activity.findViewById<LinearLayout>(R.id.panelOptimizeOptions).visibility)

        activity.switchMode(ConverterMode.MERGE_PDF, clearList = true)
        assertTrue(title.text.toString().contains("합치기"))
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
                {"packageId": "org.allpick.pdfconverter", "name": "PDF 변환기", "live": true},
                {"packageId": "org.allpick.ocrscanner", "name": "OCR 스캐너", "subtitle": "다국어 OCR", "badge": "AI", "accent": "#4F46E5", "live": true},
                {"packageId": "org.allpick.qrgenerator", "name": "QR 제작기", "live": false}
              ]
            }
        """.trimIndent()
        val parsed = AllpickCrossPromo.parseLiveApps(sampleJson, "org.allpick.pdfconverter")
        assertEquals(1, parsed.size)
        assertEquals("org.allpick.ocrscanner", parsed[0].packageId)
    }
}
