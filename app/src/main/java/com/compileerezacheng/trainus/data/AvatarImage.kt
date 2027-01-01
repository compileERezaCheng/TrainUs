package com.compileerezacheng.trainus.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.compileerezacheng.trainus.R
import com.google.firebase.firestore.Blob
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val AVATAR_SIDE = 256
private const val AVATAR_BYTES = 64 * 1024

/** Other accounts choose these bytes, so the header is checked before the pixels are decoded. */
internal fun decodeAvatar(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val valid = bytes.size <= AVATAR_BYTES && bounds.outMimeType == "image/jpeg" &&
        bounds.outWidth in 1..AVATAR_SIDE && bounds.outHeight in 1..AVATAR_SIDE
    return if (valid) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
}

internal suspend fun readAvatarPreview(resolver: ContentResolver, uri: Uri): Bitmap =
    withContext(Dispatchers.IO) { readAvatar(resolver, uri) }

internal suspend fun encodeAvatar(resolver: ContentResolver, uri: Uri): Blob = withContext(Dispatchers.IO) {
    val bitmap = readAvatar(resolver, uri)
    try {
        val output = ByteArrayOutputStream()
        for (quality in listOf(85, 70, 55, 40)) {
            output.reset()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output) && output.size() in 1..AVATAR_BYTES) {
                return@withContext Blob.fromBytes(output.toByteArray())
            }
        }
        throw SocialOperationException(R.string.invalid_avatar)
    } finally {
        bitmap.recycle()
    }
}

private fun readAvatar(resolver: ContentResolver, uri: Uri): Bitmap = try {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val largestSide = maxOf(info.size.width, info.size.height)
            if (largestSide > AVATAR_SIDE) {
                decoder.setTargetSize(
                    (info.size.width.toLong() * AVATAR_SIDE / largestSide).toInt().coerceAtLeast(1),
                    (info.size.height.toLong() * AVATAR_SIDE / largestSide).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val largestSide = maxOf(bounds.outWidth, bounds.outHeight)
        val sample = Integer.highestOneBit((largestSide / AVATAR_SIDE).coerceAtLeast(1))
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw SocialOperationException(R.string.invalid_avatar)
    }
    val largestSide = maxOf(bitmap.width, bitmap.height)
    if (largestSide <= AVATAR_SIDE) bitmap else Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * AVATAR_SIDE / largestSide).coerceAtLeast(1),
        (bitmap.height * AVATAR_SIDE / largestSide).coerceAtLeast(1),
        true,
    ).also { bitmap.recycle() }
} catch (_: IOException) {
    throw SocialOperationException(R.string.invalid_avatar)
} catch (_: SecurityException) {
    throw SocialOperationException(R.string.invalid_avatar)
}
