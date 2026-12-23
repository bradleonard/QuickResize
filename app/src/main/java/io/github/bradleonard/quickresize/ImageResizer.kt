package io.github.bradleonard.quickresize

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How big the output should be. */
sealed interface SizeSpec {
    /** Used in the output file name, e.g. "IMG_1234 (Medium).jpg". */
    val tag: String

    /** Fit inside a width x height box, keeping the aspect ratio. */
    data class Box(override val tag: String, val width: Int, val height: Int, val hint: String = "") : SizeSpec

    /** Scale both sides by a percentage. */
    data class Percent(val percent: Int) : SizeSpec {
        override val tag get() = "${percent}pct"
    }
}

/** Same defaults as PowerToys Image Resizer. */
object Presets {
    val all = listOf(
        SizeSpec.Box("Small", 854, 480, "Smallest files, fine for a quick look"),
        SizeSpec.Box("Medium", 1366, 768, "Good default for email"),
        SizeSpec.Box("Large", 1920, 1080, "Full-screen viewing on a laptop"),
        SizeSpec.Box("Phone", 320, 568, "Tiny, for texts and chats"),
    )
}

data class ResizeOptions(
    val spec: SizeSpec,
    val jpegQuality: Int = 85,
    /** Never make an image bigger than it already is. */
    val shrinkOnly: Boolean = true,
    /** Output JPEG even for PNG sources (much smaller for photos). */
    val convertToJpeg: Boolean = true,
)

data class ResizeResult(
    val source: Uri,
    val file: File,
    val mimeType: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val originalBytes: Long,
    val width: Int,
    val height: Int,
    val bytes: Long,
)

object ImageResizer {

    private fun outputDir(context: Context) = File(context.cacheDir, "resized").apply { mkdirs() }

    fun clearOutput(context: Context) {
        outputDir(context).listFiles()?.forEach { it.delete() }
    }

    /**
     * Works out the output size. Like PowerToys' "ignore orientation" option, a landscape box such as
     * 1920x1080 is turned into 1080x1920 for portrait photos, so both get the same treatment.
     */
    fun targetSize(srcW: Int, srcH: Int, options: ResizeOptions): Pair<Int, Int> {
        var scale = when (val s = options.spec) {
            is SizeSpec.Box -> {
                var bw = s.width
                var bh = s.height
                if (srcW != srcH && (bw > bh) != (srcW > srcH)) {
                    val t = bw; bw = bh; bh = t
                }
                min(bw.toDouble() / srcW, bh.toDouble() / srcH)
            }
            is SizeSpec.Percent -> s.percent / 100.0
        }
        if (options.shrinkOnly) scale = min(scale, 1.0)
        return max(1, (srcW * scale).roundToInt()) to max(1, (srcH * scale).roundToInt())
    }

    /**
     * Decodes, resizes and re-encodes one image into the app's cache.
     * ImageDecoder applies EXIF rotation and reads HEIC/HEIF (Samsung camera's "high efficiency" format).
     * Re-encoding drops all metadata, including GPS location, which is handy before emailing photos.
     */
    fun resize(context: Context, uri: Uri, options: ResizeOptions): ResizeResult {
        val resolver = context.contentResolver
        val (name, originalBytes) = queryNameAndSize(resolver, uri)

        var srcW = 0
        var srcH = 0
        var srcMime = ""
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            srcW = info.size.width
            srcH = info.size.height
            srcMime = info.mimeType
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = targetSize(srcW, srcH, options)
            if (w != srcW || h != srcH) decoder.setTargetSize(w, h)
        }

        val asPng = !options.convertToJpeg && srcMime == "image/png"
        val toWrite = if (!asPng && decoded.hasAlpha()) flattenOnWhite(decoded) else decoded
        val ext = if (asPng) "png" else "jpg"
        val outFile = uniqueFile(outputDir(context), "${baseName(name)} (${options.spec.tag})", ext)

        try {
            FileOutputStream(outFile).use { out ->
                val ok = toWrite.compress(
                    if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                    if (asPng) 100 else options.jpegQuality,
                    out,
                )
                check(ok) { "Couldn't encode the image" }
            }
            return ResizeResult(
                source = uri,
                file = outFile,
                mimeType = if (asPng) "image/png" else "image/jpeg",
                originalWidth = srcW,
                originalHeight = srcH,
                originalBytes = originalBytes,
                width = toWrite.width,
                height = toWrite.height,
                bytes = outFile.length(),
            )
        } finally {
            if (toWrite !== decoded) toWrite.recycle()
            decoded.recycle()
        }
    }

    /** Copies a resized file into Pictures/Resized so it shows up in Gallery. */
    fun saveToGallery(context: Context, result: ResizeResult): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, result.file.name)
            put(MediaStore.Images.Media.MIME_TYPE, result.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Resized")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out -> result.file.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't open output")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    /**
     * Builds a send intent for the resized files.
     * @param emailOnly limit the chooser to email apps (Gmail, Samsung Email, Outlook...).
     */
    fun sendIntent(context: Context, results: List<ResizeResult>, emailOnly: Boolean): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList(results.map { FileProvider.getUriForFile(context, authority, it.file) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.type = if (results.all { it.mimeType == "image/jpeg" }) "image/jpeg" else "image/*"
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData is what actually carries the read permission for multiple URIs.
        val clip = ClipData.newUri(context.contentResolver, "Resized photos", uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        if (emailOnly) intent.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        return intent
    }

    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, 0f, 0f, null)
        }
        return out
    }

    private fun queryNameAndSize(resolver: ContentResolver, uri: Uri): Pair<String, Long> {
        var name = "photo"
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
        }
        if (size < 0) runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { size = it.length } }
        return name to size
    }

    private fun baseName(name: String) =
        name.substringBeforeLast('.').replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "photo" }

    private fun uniqueFile(dir: File, base: String, ext: String): File {
        var f = File(dir, "$base.$ext")
        var i = 2
        while (f.exists()) f = File(dir, "$base $i.$ext").also { i++ }
        return f
    }
}

fun formatBytes(b: Long): String = when {
    b < 0 -> "?"
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.0f KB".format(b / 1024.0)
    else -> "%.1f MB".format(b / (1024.0 * 1024.0))
}
