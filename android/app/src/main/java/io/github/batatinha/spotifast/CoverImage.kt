package io.github.batatinha.spotifast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Spotify takes a playlist cover of at most 256 KB of base64: about 190 KB of JPEG. */
private const val MAX_JPEG_BYTES = 190_000
private const val COVER_SIDE = 640

/**
 * The picture at [uri] as a square JPEG cover for Spotify: cropped to its
 * centre, at most [COVER_SIDE] pixels a side, and compressed until it fits.
 */
fun coverJpeg(context: Context, uri: Uri): ByteArray? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= COVER_SIDE) sample *= 2
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val side = minOf(decoded.width, decoded.height)
    val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
    val scaled = if (side > COVER_SIDE) Bitmap.createScaledBitmap(square, COVER_SIDE, COVER_SIDE, true) else square
    var quality = 90
    while (true) {
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (out.size() <= MAX_JPEG_BYTES || quality <= 30) return out.toByteArray().takeIf { it.size <= MAX_JPEG_BYTES }
        quality -= 10
    }
}
