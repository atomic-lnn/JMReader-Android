package com.jmreader.android.core

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

object OfflineExportHelper {
    fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 32L) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    fun isValidImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 32) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    fun exportAlbumToPdf(context: Context, albumTitle: String, imageFiles: List<File>): File {
        if (imageFiles.isEmpty()) {
            throw IllegalStateException("离线目录中没有可导出的有效图片")
        }
        for (file in imageFiles) {
            if (!isValidImageFile(file)) {
                throw IllegalStateException("存在缺页或损坏图片，请先检查完整性并补下坏页")
            }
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
        var completed = false
        try {
            for ((index, file) in imageFiles.withIndex()) {
                val bytes = file.readBytes()
                val bmp = ImageSizingHelper.decode(bytes, maxPixelDimension = 2400)
                    ?: throw IllegalStateException("第 ${index + 1} 页解码失败，请先修复离线文件")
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
            completed = true
        } finally {
            pdf.close()
            if (!completed && destFile.exists()) {
                destFile.delete()
            }
        }
        return destFile
    }
}
