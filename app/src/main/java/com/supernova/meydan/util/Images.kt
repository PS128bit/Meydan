package com.supernova.meydan.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.ImageView
import androidx.annotation.DrawableRes
import com.bumptech.glide.Glide
import com.supernova.meydan.data.remote.Api
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/*
 * Photos: picked from the gallery → shrunk and saved inside the app (so they
 * survive being offline) → sent to the server as Base64 by the sync.
 * Shown with Glide, from the server URL or the local file.
 */
object Images {

    private const val MAX_SIDE = 1280

    /** Copy a picked image into app storage as a JPEG no bigger than 1280px. Returns the file path. */
    fun saveFromUri(context: Context, uri: Uri): String? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > MAX_SIDE * 2 || bounds.outHeight / sample > MAX_SIDE * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
            } else bitmap
            val dir = File(context.filesDir, "photos").apply { mkdirs() }
            val file = File(dir, UUID.randomUUID().toString() + ".jpg")
            FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            file.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** File → Base64 text for the API's "image" field. */
    fun base64(path: String): String? {
        val file = File(path)
        if (!file.exists()) return null
        return Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }
}

/**
 * Show a ground photo (server path or local file). With no photo, show the
 * sport's court drawing the way the layouts were designed.
 */
fun ImageView.showPhoto(source: String?, @DrawableRes fallback: Int) {
    val url = Api.imageUrl(source)
    if (url == null) {
        Glide.with(this).clear(this)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageResource(fallback)
        return
    }
    scaleType = ImageView.ScaleType.CENTER_CROP
    setPadding(0, 0, 0, 0)
    val model: Any = if (url.startsWith("/")) File(url) else url
    Glide.with(this).load(model).placeholder(fallback).error(fallback).centerCrop().into(this)
}
