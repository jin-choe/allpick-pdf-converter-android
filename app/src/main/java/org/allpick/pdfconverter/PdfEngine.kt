package org.allpick.pdfconverter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.io.FileOutputStream

enum class CompressMode {
    STANDARD,
    STRONG,
    NONE
}

data class PdfMetaInfo(
    val displayName: String,
    val sizeBytes: Long,
    val pageCount: Int
)

data class PdfConversionResult(
    val outputs: List<SavedOutput>,
    val summaryTitle: String,
    val summaryDetail: String
)

object PdfEngine {

    private fun ensureInit(context: Context) {
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
        } catch (_: Throwable) {
        }
    }

    fun inspectPdf(context: Context, uri: Uri): PdfMetaInfo {
        val name = PdfStorageHelper.queryDisplayName(context, uri)
        val size = PdfStorageHelper.queryFileSize(context, uri)
        var pages = 0
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    pages = renderer.pageCount
                }
            }
        } catch (_: Throwable) {
            try {
                ensureInit(context)
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream).use { doc ->
                        pages = doc.numberOfPages
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return PdfMetaInfo(name, size, pages)
    }

    /**
     * 1. Images -> Single PDF
     */
    fun imagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        fitA4: Boolean,
        onProgress: (Int, String) -> Unit
    ): PdfConversionResult {
        ensureInit(context)
        require(imageUris.isNotEmpty()) { context.getString(R.string.err_select_images) }

        val tempPdf = File(context.cacheDir, "img2pdf_${System.currentTimeMillis()}.pdf")
        PDDocument().use { doc ->
            imageUris.forEachIndexed { idx, uri ->
                val pct = ((idx * 90) / imageUris.size).coerceIn(5, 90)
                onProgress(pct, context.getString(R.string.progress_processing_image, idx + 1, imageUris.size))

                val bmp = decodeRotatedBitmap(context, uri, maxEdgePx = 2200)
                    ?: throw IllegalStateException(context.getString(R.string.err_cannot_read_image, idx + 1))
                try {
                    val pdImage = JPEGFactory.createFromImage(doc, bmp, 0.88f)
                    val pageRect: PDRectangle
                    val drawX: Float
                    val drawY: Float
                    val drawW: Float
                    val drawH: Float

                    if (fitA4) {
                        val landscape = bmp.width > bmp.height
                        pageRect = if (landscape) {
                            PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
                        } else {
                            PDRectangle.A4
                        }
                        val margin = 24f
                        val availW = pageRect.width - margin * 2
                        val availH = pageRect.height - margin * 2
                        val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                        drawW = bmp.width * scale
                        drawH = bmp.height * scale
                        drawX = (pageRect.width - drawW) / 2f
                        drawY = (pageRect.height - drawH) / 2f
                    } else {
                        // Scale pixel dimensions to 72pt PDF space capped around A4 width
                        val scale = minOf(1f, 595f / bmp.width.toFloat())
                        drawW = bmp.width * scale
                        drawH = bmp.height * scale
                        pageRect = PDRectangle(drawW, drawH)
                        drawX = 0f
                        drawY = 0f
                    }

                    val page = PDPage(pageRect)
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(pdImage, drawX, drawY, drawW, drawH)
                    }
                } finally {
                    bmp.recycle()
                }
            }
            onProgress(94, context.getString(R.string.progress_saving_pdf))
            doc.save(tempPdf)
        }

        val outName = "Allpick_Images_${PdfStorageHelper.timestampTag()}.pdf"
        val saved = PdfStorageHelper.savePdfFile(context, tempPdf, outName)
        tempPdf.delete()
        onProgress(100, context.getString(R.string.progress_done))
        return PdfConversionResult(
            outputs = listOf(saved),
            summaryTitle = context.getString(R.string.result_img_to_pdf_title, imageUris.size),
            summaryDetail = "${saved.locationLabel} (${PdfPageRangeParser.formatBytes(saved.sizeBytes)})"
        )
    }

    /**
     * 2. PDF -> High-res JPG/PNG Images via native Android PdfRenderer (perfect CJK font fidelity)
     */
    fun pdfToImages(
        context: Context,
        pdfUri: Uri,
        rangeInput: String?,
        formatPng: Boolean,
        onProgress: (Int, String) -> Unit
    ): PdfConversionResult {
        val tempInput = copyUriToTempFile(context, pdfUri, "in_pdf2img")
        val outputs = ArrayList<SavedOutput>()
        try {
            ParcelFileDescriptor.open(tempInput, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    require(total > 0) { context.getString(R.string.err_pdf_no_valid_pages) }
                    val indices = PdfPageRangeParser.parse(rangeInput, total, defaultAll = true)
                    require(indices.isNotEmpty()) { context.getString(R.string.err_invalid_page_range, total) }

                    val stamp = PdfStorageHelper.timestampTag()
                    indices.forEachIndexed { step, pageIndex ->
                        val pct = ((step * 92) / indices.size).coerceIn(5, 92)
                        onProgress(
                            pct,
                            context.getString(R.string.progress_rendering_page, pageIndex + 1, step + 1, indices.size)
                        )
                        renderer.openPage(pageIndex).use { page ->
                            val scale = minOf(2.4f, 2200f / maxOf(page.width, page.height).coerceAtLeast(1))
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bmp).drawColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val base = "Allpick_PDF_${stamp}_p${pageIndex + 1}"
                                outputs.add(PdfStorageHelper.saveBitmapImage(context, bmp, base, formatPng))
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
        } finally {
            tempInput.delete()
        }

        onProgress(100, context.getString(R.string.progress_done))
        val fmtLabel = if (formatPng) "PNG" else "JPG"
        return PdfConversionResult(
            outputs = outputs,
            summaryTitle = context.getString(R.string.result_pdf_to_img_title, outputs.size, fmtLabel),
            summaryDetail = context.getString(R.string.result_pdf_to_img_detail, outputs.size)
        )
    }

    /**
     * 3. Merge multiple PDFs losslessly in selected order
     */
    fun mergePdfs(
        context: Context,
        pdfUris: List<Uri>,
        onProgress: (Int, String) -> Unit
    ): PdfConversionResult {
        ensureInit(context)
        require(pdfUris.size >= 2) { context.getString(R.string.err_merge_select_two) }

        val tempPdf = File(context.cacheDir, "merged_${System.currentTimeMillis()}.pdf")
        val openedSources = ArrayList<PDDocument>()
        var totalPages = 0

        try {
            PDDocument().use { merged ->
                pdfUris.forEachIndexed { idx, uri ->
                    val pct = ((idx * 85) / pdfUris.size).coerceIn(5, 85)
                    onProgress(pct, context.getString(R.string.progress_merging_pdf, idx + 1, pdfUris.size))
                    val inputStream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(context.getString(R.string.err_cannot_open_pdf_index, idx + 1))
                    val srcDoc = inputStream.use { PDDocument.load(it) }
                    openedSources.add(srcDoc)
                    for (pageIdx in 0 until srcDoc.numberOfPages) {
                        merged.importPage(srcDoc.getPage(pageIdx))
                        totalPages++
                    }
                }
                onProgress(92, context.getString(R.string.progress_saving_merged_pdf))
                merged.save(tempPdf)
            }
        } finally {
            openedSources.forEach {
                try {
                    it.close()
                } catch (_: Throwable) {
                }
            }
        }

        val outName = "Allpick_Merged_${PdfStorageHelper.timestampTag()}.pdf"
        val saved = PdfStorageHelper.savePdfFile(context, tempPdf, outName)
        tempPdf.delete()
        onProgress(100, context.getString(R.string.progress_done))
        return PdfConversionResult(
            outputs = listOf(saved),
            summaryTitle = context.getString(R.string.result_merge_title, pdfUris.size, totalPages),
            summaryDetail = "${saved.locationLabel} (${PdfPageRangeParser.formatBytes(saved.sizeBytes)})"
        )
    }

    /**
     * 4. Split / extract specific page range from a PDF
     */
    fun splitPdf(
        context: Context,
        pdfUri: Uri,
        rangeInput: String?,
        onProgress: (Int, String) -> Unit
    ): PdfConversionResult {
        ensureInit(context)
        val tempPdf = File(context.cacheDir, "split_${System.currentTimeMillis()}.pdf")
        val extractedCount: Int

        onProgress(20, context.getString(R.string.progress_analyzing_pdf))
        val inputStream = context.contentResolver.openInputStream(pdfUri)
            ?: throw IllegalStateException(context.getString(R.string.err_cannot_open_pdf))

        inputStream.use { stream ->
            PDDocument.load(stream).use { src ->
                val total = src.numberOfPages
                require(total > 0) { context.getString(R.string.err_pdf_empty) }
                val indices = PdfPageRangeParser.parse(rangeInput, total, defaultAll = false)
                require(indices.isNotEmpty()) { context.getString(R.string.err_split_range, total) }
                extractedCount = indices.size

                PDDocument().use { outDoc ->
                    indices.forEachIndexed { step, pageIdx ->
                        val pct = 25 + ((step * 65) / indices.size)
                        onProgress(pct, context.getString(R.string.progress_extracting_page, pageIdx + 1))
                        outDoc.importPage(src.getPage(pageIdx))
                    }
                    onProgress(93, context.getString(R.string.progress_saving_split_pdf))
                    outDoc.save(tempPdf)
                }
            }
        }

        val outName = "Allpick_Split_${PdfStorageHelper.timestampTag()}.pdf"
        val saved = PdfStorageHelper.savePdfFile(context, tempPdf, outName)
        tempPdf.delete()
        onProgress(100, context.getString(R.string.progress_done))
        return PdfConversionResult(
            outputs = listOf(saved),
            summaryTitle = context.getString(R.string.result_split_title, extractedCount),
            summaryDetail = "${saved.locationLabel} (${PdfPageRangeParser.formatBytes(saved.sizeBytes)})"
        )
    }

    /**
     * 5. Compress and/or Rotate PDF
     */
    fun optimizePdf(
        context: Context,
        pdfUri: Uri,
        compressMode: CompressMode,
        rotateDegrees: Int,
        onProgress: (Int, String) -> Unit
    ): PdfConversionResult {
        ensureInit(context)
        val origSize = PdfStorageHelper.queryFileSize(context, pdfUri)
        val tempOut = File(context.cacheDir, "opt_${System.currentTimeMillis()}.pdf")
        var pageCount = 0

        if (compressMode == CompressMode.NONE) {
            onProgress(25, context.getString(R.string.progress_rotating_lossless))
            val inputStream = context.contentResolver.openInputStream(pdfUri)
                ?: throw IllegalStateException(context.getString(R.string.err_cannot_open_pdf))
            inputStream.use { stream ->
                PDDocument.load(stream).use { doc ->
                    pageCount = doc.numberOfPages
                    for (i in 0 until pageCount) {
                        val page = doc.getPage(i)
                        page.rotation = (page.rotation + rotateDegrees) % 360
                    }
                    onProgress(85, context.getString(R.string.progress_saving_pdf))
                    doc.save(tempOut)
                }
            }
        } else {
            val tempIn = copyUriToTempFile(context, pdfUri, "in_opt")
            try {
                val dpiScale = if (compressMode == CompressMode.STRONG) 1.15f else 1.55f
                val maxEdge = if (compressMode == CompressMode.STRONG) 1280f else 1750f
                val jpegQuality = if (compressMode == CompressMode.STRONG) 0.50f else 0.72f

                ParcelFileDescriptor.open(tempIn, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        pageCount = renderer.pageCount
                        require(pageCount > 0) { context.getString(R.string.err_pdf_empty) }
                        PDDocument().use { outDoc ->
                            for (i in 0 until pageCount) {
                                val pct = ((i * 90) / pageCount).coerceIn(5, 90)
                                onProgress(pct, context.getString(R.string.progress_compressing_page, i + 1, pageCount))
                                renderer.openPage(i).use { page ->
                                    val scale = minOf(dpiScale, maxEdge / maxOf(page.width, page.height).coerceAtLeast(1))
                                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                                    val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    var finalBmp = rawBmp
                                    try {
                                        Canvas(rawBmp).drawColor(Color.WHITE)
                                        page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        if (rotateDegrees != 0) {
                                            val m = Matrix().apply { postRotate(rotateDegrees.toFloat()) }
                                            finalBmp = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
                                        }
                                        val pdImg = JPEGFactory.createFromImage(outDoc, finalBmp, jpegQuality)
                                        val rect = if (rotateDegrees == 90 || rotateDegrees == 270) {
                                            PDRectangle(page.height.toFloat(), page.width.toFloat())
                                        } else {
                                            PDRectangle(page.width.toFloat(), page.height.toFloat())
                                        }
                                        val outPage = PDPage(rect)
                                        outDoc.addPage(outPage)
                                        PDPageContentStream(outDoc, outPage).use { cs ->
                                            cs.drawImage(pdImg, 0f, 0f, rect.width, rect.height)
                                        }
                                    } finally {
                                        if (finalBmp !== rawBmp) finalBmp.recycle()
                                        rawBmp.recycle()
                                    }
                                }
                            }
                            onProgress(94, context.getString(R.string.progress_saving_compressed_pdf))
                            outDoc.save(tempOut)
                        }
                    }
                }
            } finally {
                tempIn.delete()
            }
        }

        val outName = "Allpick_Optimized_${PdfStorageHelper.timestampTag()}.pdf"
        val saved = PdfStorageHelper.savePdfFile(context, tempOut, outName)
        tempOut.delete()
        onProgress(100, context.getString(R.string.progress_done))

        val sizeComparison = if (origSize > 0) {
            val ratio = ((origSize - saved.sizeBytes) * 100L / origSize)
            val deltaText = if (ratio > 0) {
                " (${context.getString(R.string.result_size_saved_suffix, ratio.toInt())})"
            } else {
                ""
            }
            "${PdfPageRangeParser.formatBytes(origSize)} → ${PdfPageRangeParser.formatBytes(saved.sizeBytes)}$deltaText"
        } else {
            PdfPageRangeParser.formatBytes(saved.sizeBytes)
        }

        return PdfConversionResult(
            outputs = listOf(saved),
            summaryTitle = context.getString(R.string.result_optimize_title, pageCount),
            summaryDetail = "${saved.locationLabel}\n$sizeComparison"
        )
    }

    /**
     * Pure helper used in JVM/Robolectric unit tests as well: merge two in-memory PDF files.
     */
    internal fun mergeFilesDirect(inputs: List<File>, output: File): Int {
        val opened = ArrayList<PDDocument>()
        var count = 0
        try {
            PDDocument().use { merged ->
                inputs.forEach { file ->
                    val src = PDDocument.load(file)
                    opened.add(src)
                    for (i in 0 until src.numberOfPages) {
                        merged.importPage(src.getPage(i))
                        count++
                    }
                }
                merged.save(output)
            }
        } finally {
            opened.forEach { try { it.close() } catch (_: Throwable) {} }
        }
        return count
    }

    private fun copyUriToTempFile(context: Context, uri: Uri, prefix: String): File {
        val temp = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.pdf")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException(context.getString(R.string.err_cannot_read_selected_pdf))
        input.use { ins ->
            FileOutputStream(temp).use { out -> ins.copyTo(out) }
        }
        return temp
    }

    private fun decodeRotatedBitmap(context: Context, uri: Uri, maxEdgePx: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sample = 1
        while (maxOf(opts.outWidth / sample, opts.outHeight / sample) > maxEdgePx * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val angle = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }

        val maxDim = maxOf(decoded.width, decoded.height)
        val scale = if (maxDim > maxEdgePx) maxEdgePx.toFloat() / maxDim.toFloat() else 1f
        if (angle == 0f && scale == 1f) return decoded

        val matrix = Matrix().apply {
            if (scale != 1f) postScale(scale, scale)
            if (angle != 0f) postRotate(angle)
        }
        val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (transformed !== decoded) decoded.recycle()
        return transformed
    }
}
