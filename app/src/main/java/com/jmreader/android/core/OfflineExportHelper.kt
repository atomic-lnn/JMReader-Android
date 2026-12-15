package com.jmreader.android.core

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

object OfflineExportHelper {
    fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 512L) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    fun exportAlbumToPdf(context: Context, albumTitle: String, imageFiles: List<File>): File {
        val valid = imageFiles.filter { isValidImageFile(it) }
        if (valid.isEmpty()) {
            throw IllegalStateException("没有可用于导出的有效图片文件")
        }

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = albumTitle
            .replace(Regex("[/\\\\:*?\"<>|\\n]"), "_")
            .trim()
            .ifEmpty { "JMReader_Export" }
            .take(50)
        val destFile = File(exportDir, "$safeName.pdf")
        if (destFile.exists()) destFile.delete()

        val pdf = PdfDocument()
        try {
            for ((index, file) in valid.withIndex()) {
                val bytes = file.readBytes()
                val bmp = ImageSizingHelper.decode(bytes, maxPixelDimension = 2048) ?: continue
                val pageW = bmp.width.coerceAtLeast(1)
                val pageH = bmp.height.coerceAtLeast(1)
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                val page = pdf.startPage(pageInfo)
                page.canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), null)
                pdf.finishPage(page)
                bmp.recycle()
            }
            FileOutputStream(destFile).use { fos ->
                pdf.writeTo(fos)
            }
        } finally {
            pdf.close()
        }
        return destFile
    }
}
