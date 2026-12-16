package com.cray.childcare.shared.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Renders a PDF worksheet page (using Android's built-in PdfRenderer) into a crisp,
 * lightweight JPEG Base64 string for syncing to CRayChild without external PDF libraries.
 */
object PdfSheetHelper {

    fun renderPdfFirstPageToBase64(context: Context, pdfUri: Uri, maxWidthPx: Int = 900): String? {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(pdfUri, "r") ?: return null
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val scale = (maxWidthPx.toFloat() / page.width.toFloat()).coerceIn(0.5f, 2.5f)
                        val w = (page.width * scale).toInt().coerceAtLeast(300)
                        val h = (page.height * scale).toInt().coerceAtLeast(300)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                        bmp.recycle()
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64ToBitmap(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }
}
