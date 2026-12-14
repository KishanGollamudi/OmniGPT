package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.data.model.ImageAttachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ImageEncoder {

    private const val MAX_DIMENSION_PX = 1280
    private const val JPEG_QUALITY = 82

    fun createCameraImageUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera_images").apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val imageFile = File(dir, "capture_$timestamp.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile
        )
    }

    suspend fun encodeUriToAttachment(
        context: Context,
        uri: Uri
    ): Result<ImageAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver

            // 1. Decode image bounds first to avoid OOM on high-resolution camera captures
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            } ?: error("Unable to open selected image")

            val srcWidth = boundsOptions.outWidth
            val srcHeight = boundsOptions.outHeight
            if (srcWidth <= 0 || srcHeight <= 0) {
                error("Unsupported or corrupted image")
            }

            var inSampleSize = 1
            while ((srcWidth / inSampleSize) > MAX_DIMENSION_PX * 2 ||
                (srcHeight / inSampleSize) > MAX_DIMENSION_PX * 2
            ) {
                inSampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: error("Failed to decode image")

            val scaled = scaleBitmapIfNeeded(decoded, MAX_DIMENSION_PX)
            if (scaled !== decoded) {
                decoded.recycle()
            }

            val output = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            scaled.recycle()

            val base64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            val dataUrl = "data:image/jpeg;base64,$base64"

            ImageAttachment(
                uri = uri,
                dataUrl = dataUrl,
                displayName = "Image attached"
            )
        }
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val longest = maxOf(width, height)
        if (longest <= maxDim) return bitmap

        val scale = maxDim.toFloat() / longest.toFloat()
        val matrix = Matrix().apply { postScale(scale, scale) }
        return Bitmap.createBitmap(bitmap, 0, 0, width, height, matrix, true)
    }
}
