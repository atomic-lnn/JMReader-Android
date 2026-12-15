package com.jmreader.android.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import java.io.ByteArrayOutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object ImageDescrambler {
    const val SCRAMBLE_220980 = 220980
    const val SCRAMBLE_268850 = 268850
    const val SCRAMBLE_421926 = 421926

    fun sliceCount(scrambleId: Int, photoId: Int, filenameWithoutExt: String): Int {
        if (photoId < scrambleId) return 0
        if (photoId < SCRAMBLE_268850) return 10
        val modulo = if (photoId < SCRAMBLE_421926) 10 else 8
        val hash = JMCrypto.md5Hex("$photoId$filenameWithoutExt")
        if (hash.isEmpty()) return 10
        val code = hash.last().code
        return (code % modulo) * 2 + 2
    }

    fun descramble(
        imageData: ByteArray,
        photoId: String,
        scrambleId: Int,
        filename: String
    ): ByteArray {
        val lower = filename.lowercase()
        if (lower.endsWith(".gif")) return imageData

        val aid = photoId.toIntOrNull() ?: 0
        val dotIdx = filename.lastIndexOf('.')
        val stem = if (dotIdx >= 0) filename.substring(0, dotIdx) else filename
        val num = sliceCount(scrambleId, aid, stem)
        if (num <= 0) return imageData

        val src = BitmapFactory.decodeByteArray(imageData, 0, imageData.size) ?: return imageData
        val width = src.width
        val height = src.height
        if (width <= 0 || height <= num) {
            src.recycle()
            return imageData
        }

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val over = height % num
        val baseMove = height / num

        for (i in 0 until num) {
            var move = baseMove
            val ySrc = height - (baseMove * (i + 1)) - over
            var yDst = baseMove * i
            if (i == 0) {
                move += over
            } else {
                yDst += over
            }
            val srcRect = Rect(0, ySrc, width, ySrc + move)
            val dstRect = Rect(0, yDst, width, yDst + move)
            canvas.drawBitmap(src, srcRect, dstRect, null)
        }
        src.recycle()

        val baos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 92, baos)
        out.recycle()
        return baos.toByteArray()
    }
}

object ImageSizingHelper {
    fun decode(data: ByteArray, maxPixelDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, boundsOpts)
        val w = boundsOpts.outWidth
        val h = boundsOpts.outHeight
        if (w <= 0 || h <= 0) return null

        var inSampleSize = 1
        var longest = max(w, h)
        while (longest / inSampleSize > maxPixelDimension) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, decodeOpts)
    }

    fun isWideSpread(bitmap: Bitmap): Boolean {
        if (bitmap.height <= 0) return false
        return bitmap.width.toFloat() / bitmap.height.toFloat() > 1.15f
    }

    fun isThinSlice(bitmap: Bitmap): Boolean {
        if (bitmap.width <= 0 || bitmap.height <= 0) return false
        return bitmap.height.toFloat() / bitmap.width.toFloat() < 0.45f
    }

    fun stitchVertically(images: List<Bitmap>): Bitmap {
        val first = images.firstOrNull() ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        if (images.size <= 1 || first.width <= 0) return first

        val targetW = first.width.toFloat()
        val scaledHeights = FloatArray(images.size)
        var totalH = 0f
        for (i in images.indices) {
            val bmp = images[i]
            if (bmp.width <= 0 || bmp.height <= 0) continue
            val h = bmp.height * (targetW / bmp.width)
            scaledHeights[i] = h
            totalH += h
        }
        if (totalH <= 0f) return first

        val maxEdge = 4096f
        val ratio = min(1f, maxEdge / max(targetW, totalH))
        val drawW = floor(targetW * ratio).toInt()
        val drawH = floor(totalH * ratio).toInt()
        if (drawW <= 0 || drawH <= 0) return first

        val out = Bitmap.createBitmap(drawW, drawH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        var y = 0f
        for (i in images.indices) {
            val bmp = images[i]
            val h = scaledHeights[i] * ratio
            if (h <= 0f) continue
            val srcRect = Rect(0, 0, bmp.width, bmp.height)
            val dstRect = Rect(0, y.toInt(), drawW, (y + h).toInt())
            canvas.drawBitmap(bmp, srcRect, dstRect, null)
            y += h
        }
        return out
    }

    fun composeSpread(left: Bitmap?, right: Bitmap): Bitmap {
        if (left == null) return right
        val targetH = max(left.height, right.height).toFloat()
        if (targetH <= 0f || left.height <= 0 || right.height <= 0) return right

        val leftW = left.width * (targetH / left.height)
        val rightW = right.width * (targetH / right.height)
        val gap = max(2f, targetH * 0.002f)
        val totalW = leftW + gap + rightW

        val maxEdge = 4096f
        val ratio = min(1f, maxEdge / max(totalW, targetH))
        val drawW = floor(totalW * ratio).toInt()
        val drawH = floor(targetH * ratio).toInt()
        if (drawW <= 0 || drawH <= 0) return right

        val out = Bitmap.createBitmap(drawW, drawH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(
            left,
            Rect(0, 0, left.width, left.height),
            Rect(0, 0, (leftW * ratio).toInt(), drawH),
            null
        )
        canvas.drawBitmap(
            right,
            Rect(0, 0, right.width, right.height),
            Rect(((leftW + gap) * ratio).toInt(), 0, drawW, drawH),
            null
        )
        return out
    }
}
