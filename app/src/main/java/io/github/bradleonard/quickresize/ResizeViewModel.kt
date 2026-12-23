package io.github.bradleonard.quickresize

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ResizeViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var images by mutableStateOf<List<Uri>>(emptyList())
        private set

    // Settings (remembered between uses)
    var selectedOption by mutableStateOf(prefs.getString("option", "Medium")!!)
    var customWidth by mutableStateOf(prefs.getString("customW", "1600")!!)
    var customHeight by mutableStateOf(prefs.getString("customH", "1200")!!)
    var percent by mutableStateOf(prefs.getString("percent", "50")!!)
    var quality by mutableIntStateOf(prefs.getInt("quality", 85))
    var shrinkOnly by mutableStateOf(prefs.getBoolean("shrinkOnly", true))
    var convertToJpeg by mutableStateOf(prefs.getBoolean("toJpeg", true))

    // Work state
    var busy by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    var results by mutableStateOf<List<ResizeResult>>(emptyList())
        private set
    var errors by mutableStateOf<List<String>>(emptyList())
        private set

    fun loadImages(uris: List<Uri>) {
        images = uris.distinct()
        clearResults()
    }

    fun clearResults() {
        results = emptyList()
        errors = emptyList()
    }

    fun currentSpec(): SizeSpec? = when (selectedOption) {
        "Custom" -> {
            val w = customWidth.toIntOrNull()
            val h = customHeight.toIntOrNull()
            if (w != null && h != null && w in 1..20000 && h in 1..20000) SizeSpec.Box("${w}x$h", w, h) else null
        }
        "Percent" -> percent.toIntOrNull()?.takeIf { it in 1..400 }?.let { SizeSpec.Percent(it) }
        else -> Presets.all.firstOrNull { it.tag == selectedOption }
    }

    fun resize() {
        val spec = currentSpec() ?: return
        savePrefs()
        val options = ResizeOptions(spec, quality, shrinkOnly, convertToJpeg)
        val ctx = getApplication<Application>()
        busy = true
        done = 0
        viewModelScope.launch {
            val out = mutableListOf<ResizeResult>()
            val errs = mutableListOf<String>()
            withContext(Dispatchers.IO) { ImageResizer.clearOutput(ctx) }
            for ((i, uri) in images.withIndex()) {
                try {
                    out += withContext(Dispatchers.IO) { ImageResizer.resize(ctx, uri, options) }
                } catch (e: Exception) {
                    errs += "Photo ${i + 1}: ${e.message ?: e.javaClass.simpleName}"
                }
                done = i + 1
            }
            results = out
            errors = errs
            busy = false
        }
    }

    fun saveAllToGallery(onDone: (saved: Int) -> Unit) {
        val ctx = getApplication<Application>()
        val toSave = results
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                toSave.count { runCatching { ImageResizer.saveToGallery(ctx, it) != null }.getOrDefault(false) }
            }
            onDone(saved)
        }
    }

    private fun savePrefs() {
        prefs.edit()
            .putString("option", selectedOption)
            .putString("customW", customWidth)
            .putString("customH", customHeight)
            .putString("percent", percent)
            .putInt("quality", quality)
            .putBoolean("shrinkOnly", shrinkOnly)
            .putBoolean("toJpeg", convertToJpeg)
            .apply()
    }
}
