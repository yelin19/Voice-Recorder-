package com.example.voicerecorder

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

private data class DatasetFile(val name: String, val uri: Uri, val mimeType: String)

private suspend fun readDatasetFiles(context: Context, relativePath: String): List<DatasetFile> = withContext(Dispatchers.IO) {
    val collection = MediaStore.Files.getContentUri("external")
    val files = mutableListOf<DatasetFile>()
    context.contentResolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE),
        "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
        arrayOf("$relativePath/"),
        MediaStore.MediaColumns.DISPLAY_NAME
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        while (cursor.moveToNext()) {
            val name = cursor.getString(nameColumn) ?: continue
            if (name.endsWith(".wav") || name.endsWith(".txt") || name == "manifest.json" || name == "metadata.csv") {
                files += DatasetFile(name, Uri.withAppendedPath(collection, cursor.getLong(idColumn).toString()), cursor.getString(mimeColumn) ?: "")
            }
        }
    }
    files
}

private suspend fun readRecordedPhraseTexts(context: Context, voiceName: String): Set<String> = withContext(Dispatchers.IO) {
    val safeName = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val files = readDatasetFiles(context, "Documents/VoiceRecorder/$safeName")
    files.filter { it.name.endsWith(".txt") }.mapNotNull { file ->
        context.contentResolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8).trim() }
            ?.takeIf { it.isNotBlank() }
    }.toSet()
}

private data class RecordedHistoryItem(
    val stem: String,
    val text: String,
    val wavUri: Uri,
    val txtUri: Uri
)

private suspend fun readRecordedHistory(context: Context, voiceName: String): List<RecordedHistoryItem> = withContext(Dispatchers.IO) {
    val safeName = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val files = readDatasetFiles(context, "Documents/VoiceRecorder/$safeName")
    val wavFiles = files.filter { it.name.endsWith(".wav") }.associateBy { it.name.removeSuffix(".wav") }
    val txtFiles = files.filter { it.name.endsWith(".txt") }.associateBy { it.name.removeSuffix(".txt") }
    txtFiles.keys.intersect(wavFiles.keys).mapNotNull { stem ->
        val txt = txtFiles[stem] ?: return@mapNotNull null
        val wav = wavFiles[stem] ?: return@mapNotNull null
        val text = context.contentResolver.openInputStream(txt.uri)?.use { it.readBytes().toString(Charsets.UTF_8).trim() }.orEmpty()
        RecordedHistoryItem(stem, text, wav.uri, txt.uri)
    }.sortedBy { it.stem }
}

private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"").replace("\n", " ").replace("\r", " ")}\""

private suspend fun writeDatasetFile(context: Context, relativePath: String, name: String, mimeType: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
    val collection = MediaStore.Files.getContentUri("external")
    context.contentResolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
        arrayOf("$relativePath/", name),
        null
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        while (cursor.moveToNext()) context.contentResolver.delete(Uri.withAppendedPath(collection, cursor.getLong(idColumn).toString()), null, null)
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = context.contentResolver.insert(collection, values) ?: error("$name ကို မသိမ်းနိုင်ပါ")
    try {
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("$name ကို မရေးနိုင်ပါ")
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (error: Throwable) {
        context.contentResolver.delete(uri, null, null)
        throw error
    }
}

private suspend fun exportDatasetFiles(context: Context, voiceName: String, voiceId: String): Int = withContext(Dispatchers.IO) {
    val safeName = voiceName.ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val relativePath = "Documents/VoiceRecorder/$safeName"
    val files = readDatasetFiles(context, relativePath)
    val pairs = files.map { it.name.removeSuffix(".wav").removeSuffix(".txt") }.toSet().filter { stem ->
        files.any { it.name == "$stem.wav" } && files.any { it.name == "$stem.txt" }
    }.sorted()
    val rows = pairs.mapNotNull { stem ->
        val textFile = files.firstOrNull { it.name == "$stem.txt" } ?: return@mapNotNull null
        val text = context.contentResolver.openInputStream(textFile.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        "$stem.wav,$stem.txt,${csvCell(text)}"
    }
    val metadata = buildString {
        appendLine("wav_file,txt_file,text")
        rows.forEach { appendLine(it) }
    }.toByteArray(Charsets.UTF_8)
    val manifest = JSONObject().apply {
        put("schema_version", 1)
        put("voice_name", safeName)
        put("voice_id", voiceId.ifBlank { safeName })
        put("language", "my")
        put("sample_rate", WavFile.SAMPLE_RATE)
        put("channels", WavFile.CHANNELS)
        put("bits_per_sample", WavFile.BITS_PER_SAMPLE)
        put("format", "pcm_s16le_wav")
        put("pair_count", pairs.size)
        put("dataset_path", relativePath)
    }.toString(2).toByteArray(Charsets.UTF_8)
    writeDatasetFile(context, relativePath, "manifest.json", "application/json", manifest)
    writeDatasetFile(context, relativePath, "metadata.csv", "text/csv", metadata)

    val refreshedFiles = readDatasetFiles(context, relativePath)
    val zipBytes = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip ->
            refreshedFiles.filter { it.name.endsWith(".wav") || it.name.endsWith(".txt") || it.name == "manifest.json" || it.name == "metadata.csv" }
                .sortedBy { it.name }
                .forEach { file ->
                    zip.putNextEntry(ZipEntry(file.name))
                    context.contentResolver.openInputStream(file.uri)?.use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        output.toByteArray()
    }
    writeDatasetFile(context, relativePath, "$safeName-dataset.zip", "application/zip", zipBytes)
    pairs.size
}

private fun aiChatEndpoint(rawUrl: String): String {
    val trimmed = rawUrl.trim().trimEnd('/')
    return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
}

private fun phrasePrompt(level: PhraseLevel, count: Int): String = """
မြန်မာဘာသာ offline TTS voice dataset အတွက် အသံသွင်းရန် စကားစု $count ခု ရေးပေးပါ။
အဆင့်: ${level.title}
လိုအပ်ချက်: ${level.description}

Level 1 ဖြစ်လျှင် အသုံးများသော စကားလုံးနှင့် စကားလုံးတိုစပ်များကို ရေးပါ။
Level 2 ဖြစ်လျှင် ၂ မှ ၇ စကားလုံးခန့်ရှိသော နေ့စဉ်သုံး စကားစုတိုများကို ရေးပါ။
Level 3 ဖြစ်လျှင် ၆ မှ ၂၀ စကားလုံးခန့်ရှိသော သဘာဝကျပြီး အဓိပ္ပာယ်ပြည့်စုံသည့် စာကြောင်းများကို ရေးပါ။

စည်းမျဉ်းများ:
1. မြန်မာစာကိုသာ သုံးပါ။
2. စာကြောင်းတိုင်း အဓိပ္ပာယ်ရှိပြီး စာလုံးပေါင်းမှန်ရမည်။
3. စာကြောင်းများ ထပ်မနေစေရ။
4. နံပါတ်စဉ်၊ bullet၊ quotation mark၊ explanation၊ emotion tag၊ SSML မထည့်ပါနှင့်။
5. စကားကြောင်းတစ်ကြောင်းလျှင် line တစ်ကြောင်းသာ အသုံးပြုပါ။
6. အသံသွင်းရန် သဘာဝကျသော punctuation ကိုသာ ထည့်ပါ။
စာကြောင်းများကိုသာ ပြန်ပေးပါ။
""".trimIndent()

private suspend fun generateBurmesePhrases(
    endpoint: String,
    apiKey: String,
    model: String,
    level: PhraseLevel,
    count: Int
): List<String> = withContext(Dispatchers.IO) {
    val request = JSONObject().apply {
        put("model", model)
        put("temperature", 0.7)
        put("max_tokens", (count * 32).coerceIn(256, 4096))
        put("messages", JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", "You create accurate Burmese speech dataset lines. Output only one Burmese phrase per line."))
            put(JSONObject().put("role", "user").put("content", phrasePrompt(level, count)))
        })
    }
    val connection = URL(aiChatEndpoint(endpoint)).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 20_000
        connection.readTimeout = 90_000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (status !in 200..299) {
            val errorMessage = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
            error("AI request failed ($status): ${errorMessage?.takeIf { it.isNotBlank() } ?: body.take(240)}")
        }
        val content = JSONObject(body).optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content").orEmpty()
        val parsed = content.lines().mapNotNull { line ->
            line.trim()
                .removePrefix("```").removeSuffix("```").trim()
                .replace(Regex("^\\s*(?:[-*•]|\\d+[.)])\\s*"), "")
                .removeSurrounding("\"").trim()
                .takeIf { it.isNotBlank() && it.length >= 2 }
        }.distinct()
        if (parsed.isEmpty()) error("AI က စကားစုမပြန်ပေးပါ")
        parsed.take(count)
    } finally {
        connection.disconnect()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { VoiceRecorderTheme { VoiceRecorderScreen() } }
    }
}

@Composable
private fun VoiceRecorderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            primary = Color(0xFFB58CFF),
            secondary = Color(0xFF64E5FF),
            background = Color(0xFF10131B),
            surface = Color(0xFF1B2030)
        ), content = content
    )
}

private data class CurrentRecording(val pcm: ByteArray, val durationMs: Long)

private fun formatDurationMs(value: Float): String {
    val totalSeconds = (value / 1000f).toInt().coerceAtLeast(0)
    return "%02d:%02d.%03d".format(totalSeconds / 60, totalSeconds % 60, value.toInt().coerceAtLeast(0) % 1000)
}

private fun waveformPeaks(pcm: ByteArray, bars: Int = 96): List<Float> {
    if (pcm.isEmpty()) return List(bars) { 0.08f }
    val bytesPerBar = (pcm.size / bars).coerceAtLeast(2)
    return List(bars) { index ->
        val start = (index * bytesPerBar).coerceAtMost(pcm.size - 2)
        val end = (start + bytesPerBar).coerceAtMost(pcm.size - 1)
        var peak = 0
        var position = start - (start % 2)
        while (position + 1 < end) {
            val sample = kotlin.math.abs((pcm[position].toInt() and 0xff) or (pcm[position + 1].toInt() shl 8))
            peak = maxOf(peak, sample)
            position += 2
        }
        (peak / 32768f).coerceIn(0.05f, 1f)
    }
}

private data class ImportedPhrase(
    val category: String,
    val subcategory: String,
    val level: PhraseLevel,
    val text: String
)

private fun parseImportedPhrases(
    raw: String,
    defaultCategory: String = "အထွေထွေ",
    defaultSubcategory: String = "အထွေထွေ",
    defaultLevel: PhraseLevel = PhraseLevel.LEVEL_1
): List<ImportedPhrase> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyList()
    if (trimmed.startsWith("[")) {
        val array = JSONArray(trimmed)
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val text = item.optString("text").trim()
            val level = parsePhraseLevel(item.optString("level"))
            text.takeIf { it.isNotBlank() && level != null }?.let {
                ImportedPhrase(item.optString("category", "အထွေထွေ").trim().ifBlank { "အထွေထွေ" }, item.optString("subcategory", "အထွေထွေ").trim().ifBlank { "အထွေထွေ" }, level!!, it)
            }
        }
    }
    val lines = trimmed.lines().filter { it.isNotBlank() }
    if (lines.isEmpty()) return emptyList()
    val header = lines.first().split(',').map { it.trim().removePrefix("\uFEFF").lowercase() }
    val hasHeader = header.any { it == "category" } && header.any { it == "text" }
    val hasSingleTextHeader = header.size == 1 && header[0] in setOf("word", "words", "phrase", "text", "စာလုံး", "စကားလုံး")
    if (hasSingleTextHeader) {
        return lines.drop(1).mapNotNull { row ->
            val text = row.trim().removeSurrounding("\"").trim()
            text.takeIf { it.isNotBlank() }?.let {
                ImportedPhrase(
                    defaultCategory.trim().ifBlank { "အထွေထွေ" },
                    defaultSubcategory.trim().ifBlank { "အထွေထွေ" },
                    defaultLevel,
                    it
                )
            }
        }
    }
    val rows = if (hasHeader) lines.drop(1) else lines
    fun column(row: String, name: String, fallback: Int): String = row.split(',').getOrNull(if (hasHeader) header.indexOf(name).takeIf { it >= 0 } ?: fallback else fallback).orEmpty().trim().removeSurrounding("\"")
    return rows.mapNotNull { row ->
        val category = column(row, "category", 0).ifBlank { defaultCategory.trim().ifBlank { "အထွေထွေ" } }
        val subcategory = column(row, "subcategory", 1).ifBlank { defaultSubcategory.trim().ifBlank { "အထွေထွေ" } }
        val level = parsePhraseLevel(column(row, "level", 2)) ?: defaultLevel
        val text = column(row, "text", 3)
        text.takeIf { it.isNotBlank() }?.let { ImportedPhrase(category, subcategory, level, it) }
    }
}

private fun parsePhraseLevel(value: String): PhraseLevel? = when (value.trim().uppercase().replace(" ", "_")) {
    "LEVEL_1", "1" -> PhraseLevel.LEVEL_1
    "LEVEL_2", "2" -> PhraseLevel.LEVEL_2
    "LEVEL_3", "3" -> PhraseLevel.LEVEL_3
    else -> null
}

private fun loadImportedPhrases(prefs: android.content.SharedPreferences): List<ImportedPhrase> = runCatching {
    val array = JSONArray(prefs.getString("imported_phrases", "[]"))
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val level = parsePhraseLevel(item.optString("level")) ?: return@mapNotNull null
        ImportedPhrase(item.optString("category"), item.optString("subcategory"), level, item.optString("text"))
    }
}.getOrDefault(emptyList())

private fun importedPhrasesJson(records: List<ImportedPhrase>): String = JSONArray().apply {
    records.forEach { record ->
        put(JSONObject().apply {
            put("category", record.category)
            put("subcategory", record.subcategory)
            put("level", record.level.name)
            put("text", record.text)
        })
    }
}.toString()

private fun saveImportedPhrases(prefs: android.content.SharedPreferences, records: List<ImportedPhrase>) {
    prefs.edit().putString("imported_phrases", importedPhrasesJson(records)).apply()
}

private fun loadCategoryLibrary(prefs: android.content.SharedPreferences): Map<String, List<String>> = runCatching {
    val root = JSONObject(prefs.getString("category_library", "{}"))
    root.keys().asSequence().associateWith { category ->
        val values = root.optJSONArray(category) ?: JSONArray()
        (0 until values.length()).map { values.optString(it).trim() }.filter { it.isNotBlank() }.distinct()
    }
}.getOrDefault(emptyMap())

private fun saveCategoryLibrary(prefs: android.content.SharedPreferences, library: Map<String, List<String>>) {
    val root = JSONObject().apply {
        library.toSortedMap().forEach { (category, subcategories) ->
            put(category, JSONArray(subcategories.distinct().sorted()))
        }
    }
    prefs.edit().putString("category_library", root.toString()).apply()
}

private fun backupCategoryLibrary(context: Context, library: Map<String, List<String>>) {
    val root = JSONObject().apply {
        library.toSortedMap().forEach { (category, subcategories) -> put(category, JSONArray(subcategories.distinct().sorted())) }
    }
    val resolver = context.contentResolver
    val collection = MediaStore.Files.getContentUri("external")
    resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
        arrayOf("Documents/VoiceRecorder/", "category-library.json"),
        null
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        while (cursor.moveToNext()) resolver.delete(Uri.withAppendedPath(collection, cursor.getLong(idColumn).toString()), null, null)
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "category-library.json")
        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/VoiceRecorder")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(collection, values) ?: return
    runCatching {
        resolver.openOutputStream(uri)?.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }.onFailure { resolver.delete(uri, null, null) }
}

private fun backupImportedPhrases(context: Context, records: List<ImportedPhrase>) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "phrase-library-backup-${System.currentTimeMillis()}.json")
        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/VoiceRecorder")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { it.write(importedPhrasesJson(records).toByteArray(Charsets.UTF_8)) }
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }.onFailure { context.contentResolver.delete(uri, null, null) }
}


/**
 * Scrolls the field into view when it gains focus. The delay lets the IME animation finish so the
 * (already shrunk by imePadding) viewport is final before we ask the parent LazyColumn to scroll.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.bringIntoViewOnFocus(): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    this.bringIntoViewRequester(requester).onFocusEvent { focus ->
        if (focus.isFocused) scope.launch { delay(350); requester.bringIntoView() }
    }
}

// Index of the "current phrase + Record/Play" card in the root LazyColumn (see VoiceRecorderScreen).
private const val RECORD_CARD_INDEX = 4

private data class VoiceProfile(val name: String, val id: String)

private fun loadVoiceProfiles(prefs: android.content.SharedPreferences): List<VoiceProfile> = runCatching {
    val array = JSONArray(prefs.getString("voice_profiles", "[]"))
    (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val name = item.optString("name").trim()
        val id = item.optString("id").trim()
        if (name.isBlank()) null else VoiceProfile(name, id.ifBlank { name })
    }
}.getOrDefault(emptyList())

private fun saveVoiceProfiles(prefs: android.content.SharedPreferences, profiles: List<VoiceProfile>) {
    val array = JSONArray().apply {
        profiles.forEach { profile -> put(JSONObject().apply { put("name", profile.name); put("id", profile.id) }) }
    }
    prefs.edit().putString("voice_profiles", array.toString()).apply()
}

private fun loadLevelVoice(prefs: android.content.SharedPreferences, level: PhraseLevel): VoiceProfile? {
    val name = prefs.getString("level_${level.name}_voice_name", "").orEmpty().trim()
    if (name.isBlank()) return null
    val id = prefs.getString("level_${level.name}_voice_id", name).orEmpty().trim().ifBlank { name }
    return VoiceProfile(name, id)
}

private fun saveLevelVoice(prefs: android.content.SharedPreferences, level: PhraseLevel, profile: VoiceProfile) {
    prefs.edit()
        .putString("level_${level.name}_voice_name", profile.name)
        .putString("level_${level.name}_voice_id", profile.id)
        .apply()
}

private fun saveLevelFilters(prefs: android.content.SharedPreferences, level: PhraseLevel, category: String, subcategory: String) {
    prefs.edit()
        .putString("level_${level.name}_category", category)
        .putString("level_${level.name}_subcategory", subcategory)
        .apply()
}

@Composable
private fun RecordedHistoryPage(
    voiceName: String,
    historyItems: List<RecordedHistoryItem>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: (RecordedHistoryItem) -> Unit
) {
    val context = LocalContext.current
    var playingStem by remember { mutableStateOf<String?>(null) }
    var historyPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { historyPlayer?.stop() }
            runCatching { historyPlayer?.release() }
            historyPlayer = null
        }
    }

    fun stopHistoryPlayback() {
        runCatching { historyPlayer?.stop() }
        runCatching { historyPlayer?.release() }
        historyPlayer = null
        playingStem = null
    }

    fun playHistoryItem(item: RecordedHistoryItem) {
        if (playingStem == item.stem) {
            stopHistoryPlayback()
            return
        }
        stopHistoryPlayback()
        runCatching {
            historyPlayer = MediaPlayer().apply {
                setDataSource(context, item.wavUri)
                setOnCompletionListener {
                    it.release()
                    historyPlayer = null
                    playingStem = null
                }
                prepare()
                start()
            }
            playingStem = item.stem
        }.onFailure {
            stopHistoryPlayback()
            Toast.makeText(context, "${item.stem}.wav ကို ဖွင့်၍မရပါ။", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onBack) { Text("‹ Back") }
                Text("Recorded History", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefresh) { Text("Refresh") }
            }
            Text("Voice: ${voiceName.ifBlank { "unnamed-voice" }}", color = Color(0xFFB8C0D5), fontSize = 13.sp)
            Text("သိမ်းပြီးသား WAV + TXT pair ${historyItems.size} ခု", color = Color(0xFF64E5FF), fontSize = 13.sp)
        }
        if (historyItems.isEmpty()) {
            item {
                Text(
                    "ဒီ Voice name အတွက် recorded history မရှိသေးပါ။",
                    color = Color(0xFFB8C0D5),
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            }
        } else {
            items(historyItems, key = { it.stem }) { record ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232A3B)), modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(record.stem, color = Color(0xFF64E5FF), fontWeight = FontWeight.Bold)
                            Text(record.text.ifBlank { "(စာသားမရှိပါ)" }, color = Color.White)
                            Text("${record.stem}.wav + ${record.stem}.txt", color = Color(0xFFB8C0D5), fontSize = 11.sp)
                        }
                        TextButton(onClick = { playHistoryItem(record) }) {
                            Text(if (playingStem == record.stem) "Stop" else "Play")
                        }
                        TextButton(onClick = { if (playingStem == record.stem) stopHistoryPlayback(); onDelete(record) }) { Text("Delete", color = Color(0xFFFF8A80)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceRecorderScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiPrefs = remember { context.getSharedPreferences("ai_phrase_generator", Context.MODE_PRIVATE) }
    val voicePrefs = remember { context.getSharedPreferences("voice_profiles", Context.MODE_PRIVATE) }
    var voiceName by remember { mutableStateOf("") }
    var voiceId by remember { mutableStateOf("") }
    var voiceProfiles by remember { mutableStateOf(loadVoiceProfiles(voicePrefs)) }
    var voiceMenu by remember { mutableStateOf(false) }
    var aiEndpoint by remember { mutableStateOf(aiPrefs.getString("endpoint", "https://api.openai.com/v1") ?: "https://api.openai.com/v1") }
    var aiApiKey by remember { mutableStateOf(aiPrefs.getString("api_key", "") ?: "") }
    var aiModel by remember { mutableStateOf(aiPrefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini") }
    var showAiSettings by remember { mutableStateOf(false) }
    var aiBusy by remember { mutableStateOf(false) }
    var generationCountText by remember { mutableStateOf("25") }
    var selectedLevel by remember { mutableStateOf(PhraseLevel.LEVEL_1) }
    var levelMenu by remember { mutableStateOf(false) }
    var level1GroupMenu by remember { mutableStateOf(false) }
    var selectedLevel1Group by remember { mutableStateOf("အားလုံး") }
    var categoryMenu by remember { mutableStateOf(false) }
    var subcategoryMenu by remember { mutableStateOf(false) }
    var selectedPhrase by remember { mutableStateOf(0) }
    var customPhrase by remember { mutableStateOf("") }
    var phrases by remember { mutableStateOf(PhraseCatalog.byLevel.getValue(PhraseLevel.LEVEL_1)) }
    var generatedByLevel by remember { mutableStateOf(PhraseLevel.entries.associateWith { emptyList<String>() }) }
    var importedPhrases by remember { mutableStateOf(loadImportedPhrases(aiPrefs)) }
    var categoryLibrary by remember { mutableStateOf(loadCategoryLibrary(aiPrefs)) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showAddSubcategoryDialog by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }
    var newSubcategoryName by remember { mutableStateOf("") }
    var importCategory by remember { mutableStateOf("") }
    var importSubcategory by remember { mutableStateOf("") }
    var importedOnly by remember { mutableStateOf(false) }
    var recordedTexts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var current by remember { mutableStateOf<CurrentRecording?>(null) }
    var trimStart by remember { mutableFloatStateOf(0f) }
    var trimEnd by remember { mutableFloatStateOf(0f) }
    var savedCount by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var recorderJob by remember { mutableStateOf<Job?>(null) }
    var audioRecord by remember { mutableStateOf<AudioRecord?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPreviewing by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var historyItems by remember { mutableStateOf<List<RecordedHistoryItem>>(emptyList()) }
    var historyDeleteCandidate by remember { mutableStateOf<RecordedHistoryItem?>(null) }

    fun phrasesFor(level: PhraseLevel): List<String> {
        val imported = importedPhrases.filter { it.level == level && (importCategory.isBlank() || it.category.contains(importCategory.trim(), true)) && (importSubcategory.isBlank() || it.subcategory.contains(importSubcategory.trim(), true)) }.map { it.text }
        val all = if (importedOnly) imported else (PhraseCatalog.byLevel.getValue(level) + generatedByLevel[level].orEmpty() + imported)
        val groupFiltered = if (level == PhraseLevel.LEVEL_1 && selectedLevel1Group != "အားလုံး") {
            all.filter { it.trimStart().startsWith(selectedLevel1Group) }
        } else all
        return groupFiltered
            .distinct()
            .filterNot { it.trim() in recordedTexts }
    }

    fun selectLevel(level: PhraseLevel) {
        val currentName = voiceName.trim()
        if (currentName.isNotBlank()) saveLevelVoice(voicePrefs, selectedLevel, VoiceProfile(currentName, voiceId.trim().ifBlank { currentName }))
        saveLevelFilters(voicePrefs, selectedLevel, importCategory, importSubcategory)
        selectedLevel = level
        loadLevelVoice(voicePrefs, level)?.let {
            voiceName = it.name
            voiceId = it.id
        }
        importCategory = voicePrefs.getString("level_${level.name}_category", "").orEmpty()
        importSubcategory = voicePrefs.getString("level_${level.name}_subcategory", "").orEmpty()
        phrases = phrasesFor(level)
        selectedPhrase = 0
        current = null
        trimStart = 0f
        trimEnd = 0f
    }

    fun selectPhrase(index: Int) {
        if (index !in phrases.indices) return
        selectedPhrase = index
        current = null
        trimStart = 0f
        trimEnd = 0f
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        isPreviewing = false
    }

    fun rememberVoiceProfile() {
        val name = voiceName.trim().ifBlank { return }
        val id = voiceId.trim().ifBlank { name }
        val updated = (voiceProfiles.filterNot { it.name.equals(name, true) } + VoiceProfile(name, id)).takeLast(30)
        voiceProfiles = updated
        saveVoiceProfiles(voicePrefs, updated)
        saveLevelVoice(voicePrefs, selectedLevel, VoiceProfile(name, id))
    }

    fun stopRecording() {
        if (!recording) return
        recording = false
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    fun startRecording() {
        if (recording) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            message = "အသံသွင်းရန် microphone permission ကို ခွင့်ပြုပေးပါ။"
            return
        }
        val minBuffer = AudioRecord.getMinBufferSize(
            WavFile.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            WavFile.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer * 2
        )
        val bytes = ByteArrayOutputStream()
        audioRecord = recorder
        recording = true
        elapsedMs = 0L
        current = null
        recorder.startRecording()
        recorderJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(minBuffer)
            val started = System.currentTimeMillis()
            while (recording) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    bytes.write(buffer, 0, read)
                    elapsedMs = System.currentTimeMillis() - started
                }
            }
            val pcm = bytes.toByteArray()
            if (pcm.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    current = CurrentRecording(pcm, WavFile.durationMs(pcm))
                    trimStart = 0f
                    trimEnd = WavFile.durationMs(pcm).toFloat()
                }
            }
        }
    }

    fun previewRecording() {
        val clip = current ?: return
        val trimmed = WavFile.trim(clip.pcm, trimStart.toLong(), trimEnd.toLong())
        val file = File(context.cacheDir, "preview.wav")
        file.writeBytes(WavFile.fromPcm(trimmed))
        player?.release()
        player = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener { it.release(); player = null; isPreviewing = false }
            prepare()
            start()
        }
        isPreviewing = true
    }

    fun stopPreview() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        isPreviewing = false
    }

    fun savePair() {
        val clip = current ?: run { message = "အရင်အသံသွင်းပါ။"; return }
        val name = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val id = voiceId.trim().ifBlank { name }
        val phrase = phrases.getOrNull(selectedPhrase) ?: return
        if (phrase.trim() in recordedTexts) {
            message = "ဒီစာသားကို အသံသွင်းပြီးသားဖြစ်လို့ ဖယ်ထားပါတယ်။"
            return
        }
        val trimmed = WavFile.trim(clip.pcm, trimStart.toLong(), trimEnd.toLong())
        if (trimmed.isEmpty()) { message = "Trim အပိုင်း မမှန်ပါ။"; return }
        scope.launch(Dispatchers.IO) {
            val directory = "Documents/VoiceRecorder/$name"
            val nextNumber = (readDatasetFiles(context, directory).mapNotNull { it.name.substringBeforeLast('.').toIntOrNull() }.maxOrNull() ?: 0) + 1
            val wavValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "%04d.wav".format(nextNumber))
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val txtValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "%04d.txt".format(nextNumber))
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val wavUri = resolver.insert(MediaStore.Files.getContentUri("external"), wavValues)
            val txtUri = resolver.insert(MediaStore.Files.getContentUri("external"), txtValues)
            if (wavUri == null || txtUri == null) {
                wavUri?.let { resolver.delete(it, null, null) }
                txtUri?.let { resolver.delete(it, null, null) }
                withContext(Dispatchers.Main) { message = "ဖိုင်သိမ်း၍မရပါ။" }
                return@launch
            }
            try {
                resolver.openOutputStream(wavUri)?.use { it.write(WavFile.fromPcm(trimmed)) } ?: error("WAV ကို မရေးနိုင်ပါ")
                resolver.openOutputStream(txtUri)?.use { it.write(phrase.toByteArray(Charsets.UTF_8)) } ?: error("TXT ကို မရေးနိုင်ပါ")
                resolver.update(wavUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                resolver.update(txtUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                val pairCount = exportDatasetFiles(context, name, id)
                withContext(Dispatchers.Main) {
                    rememberVoiceProfile()
                    recordedTexts = recordedTexts + phrase.trim()
                    savedCount = pairCount
                    message = "${"%04d".format(nextNumber)}.wav + .txt သိမ်းပြီး manifest.json, metadata.csv, $name-dataset.zip ကို update လုပ်ပြီးပါပြီ။"
                }
            } catch (error: Throwable) {
                resolver.delete(wavUri, null, null); resolver.delete(txtUri, null, null)
                withContext(Dispatchers.Main) { message = error.message ?: "ဖိုင်သိမ်း၍မရပါ။" }
            }
        }
    }

    fun refreshDatasetPackage() {
        val name = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val id = voiceId.trim().ifBlank { name }
        rememberVoiceProfile()
        scope.launch {
            try {
                val count = exportDatasetFiles(context, name, id)
                savedCount = count
                message = "Dataset package update ပြီးပါပြီ: $name-dataset.zip ($count pair(s))"
            } catch (error: Throwable) {
                message = error.message ?: "Dataset package update မအောင်မြင်ပါ။"
            }
        }
    }

    fun refreshHistory() {
        scope.launch {
            historyItems = readRecordedHistory(context, voiceName)
            recordedTexts = readRecordedPhraseTexts(context, voiceName)
        }
    }

    fun deleteHistoryPair(item: RecordedHistoryItem) {
        scope.launch(Dispatchers.IO) {
            val resolver = context.contentResolver
            resolver.delete(item.wavUri, null, null)
            resolver.delete(item.txtUri, null, null)
            val name = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val id = voiceId.trim().ifBlank { name }
            runCatching { exportDatasetFiles(context, name, id) }
            withContext(Dispatchers.Main) {
                historyDeleteCandidate = null
                historyItems = readRecordedHistory(context, voiceName)
                recordedTexts = readRecordedPhraseTexts(context, voiceName)
                savedCount = historyItems.size
                message = "${item.stem} WAV + TXT pair ကို ဖျက်ပြီးပါပြီ။"
            }
        }
    }

    fun generateAiPhrases() {
        val key = aiApiKey.trim()
        val model = aiModel.trim()
        val count = generationCountText.toIntOrNull()?.coerceIn(1, 100) ?: 25
        if (key.isBlank()) {
            showAiSettings = true
            message = "AI phrase generate လုပ်ရန် AI API key ကို ထည့်ပါ။"
            return
        }
        if (model.isBlank()) {
            showAiSettings = true
            message = "AI model name ကို ထည့်ပါ။"
            return
        }
        aiBusy = true
        message = "${selectedLevel.title} အတွက် AI စကားစုတွေ ရေးနေပါတယ်…"
        scope.launch {
            try {
                val generated = generateBurmesePhrases(aiEndpoint, key, model, selectedLevel, count)
                val merged = (generatedByLevel[selectedLevel].orEmpty() + generated).distinct()
                generatedByLevel = generatedByLevel + (selectedLevel to merged)
                phrases = phrasesFor(selectedLevel)
                aiPrefs.edit().putString("endpoint", aiEndpoint.trim()).putString("model", model).putString("api_key", key).apply()
                message = "${selectedLevel.title} အတွက် စကားစု ${generated.size} ခု ထည့်ပြီးပါပြီ။"
            } catch (error: Throwable) {
                message = error.message ?: "AI phrase generate မအောင်မြင်ပါ။"
            } finally {
                aiBusy = false
            }
        }
    }

    fun applyImportedPhrases(records: List<ImportedPhrase>) {
        val merged = (importedPhrases + records).distinctBy { "${it.category}|${it.subcategory}|${it.level.name}|${it.text}" }
        importedPhrases = merged
        saveImportedPhrases(aiPrefs, merged)
        backupImportedPhrases(context, merged)
        val updatedLibrary = categoryLibrary.toMutableMap()
        records.forEach { record ->
            updatedLibrary[record.category] = (updatedLibrary[record.category].orEmpty() + record.subcategory).distinct().sorted()
        }
        categoryLibrary = updatedLibrary
        saveCategoryLibrary(aiPrefs, updatedLibrary)
        backupCategoryLibrary(context, updatedLibrary)
        phrases = phrasesFor(selectedLevel)
        message = "အမျိုးအစားခွဲထားသော စကားစု ${records.size} ခု import လုပ်ပြီးပါပြီ။"
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val records = parseImportedPhrases(text, importCategory, importSubcategory, selectedLevel)
                withContext(Dispatchers.Main) {
                    if (records.isEmpty()) message = "Import ဖိုင်ထဲမှာ မှန်ကန်သော data မတွေ့ပါ။" else applyImportedPhrases(records)
                }
            } catch (error: Throwable) {
                withContext(Dispatchers.Main) { message = error.message ?: "Phrase import မအောင်မြင်ပါ။" }
            }
        }
    }

    val audioFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("အသံဖိုင်ကို မဖတ်နိုင်ပါ")
                val pcm = WavFile.pcmFromWav(raw)
                withContext(Dispatchers.Main) {
                    runCatching { player?.stop() }
                    runCatching { player?.release() }
                    player = null
                    isPreviewing = false
                    current = CurrentRecording(pcm, WavFile.durationMs(pcm))
                    trimStart = 0f
                    trimEnd = WavFile.durationMs(pcm).toFloat()
                    message = "အသံဖိုင်ကို ထည့်ပြီးပါပြီ။ Trim လုပ်ပြီး WAV + TXT သိမ်းနိုင်ပါပြီ။"
                }
            } catch (error: Throwable) {
                withContext(Dispatchers.Main) { message = error.message ?: "အသံဖိုင် import မအောင်မြင်ပါ။ WAV ဖိုင်ကို ရွေးပါ။" }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else message = "Microphone permission မရသေးပါ။"
    }

    DisposableEffect(Unit) { onDispose { stopRecording(); recorderJob?.cancel(); player?.release() } }
    LaunchedEffect(selectedLevel, selectedLevel1Group, importedPhrases, importCategory, importSubcategory, importedOnly, recordedTexts) {
        phrases = phrasesFor(selectedLevel)
        selectedPhrase = selectedPhrase.coerceIn(0, (phrases.lastIndex).coerceAtLeast(0))
    }
    LaunchedEffect(Unit) {
        loadLevelVoice(voicePrefs, selectedLevel)?.let {
            voiceName = it.name
            voiceId = it.id
        }
    }
    LaunchedEffect(voiceName) {
        recordedTexts = readRecordedPhraseTexts(context, voiceName)
        if (showHistory) historyItems = readRecordedHistory(context, voiceName)
        selectedPhrase = 0
        current = null
        trimStart = 0f
        trimEnd = 0f
    }

    val listState = rememberLazyListState()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val currentPhrase = phrases.getOrNull(selectedPhrase)
    val canPlay = current != null
    val canSave = current != null && currentPhrase != null
    val availableCategories = (categoryLibrary.keys + importedPhrases.filter { it.level == selectedLevel }.map { it.category })
        .distinct().sorted()
    val availableSubcategories = (categoryLibrary[importCategory].orEmpty() + importedPhrases.filter { it.level == selectedLevel && (importCategory.isBlank() || it.category == importCategory) }
        .map { it.subcategory }).distinct().sorted()

    LaunchedEffect(message) { message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    Surface(Modifier.fillMaxSize()) {
        if (showHistory) {
            RecordedHistoryPage(
                voiceName = voiceName,
                historyItems = historyItems,
                onBack = { showHistory = false },
                onRefresh = { refreshHistory() },
                onDelete = { historyDeleteCandidate = it }
            )
            historyDeleteCandidate?.let { item ->
                AlertDialog(
                    onDismissRequest = { historyDeleteCandidate = null },
                    title = { Text("Delete recorded pair?") },
                    text = { Text("${item.stem}.wav နဲ့ ${item.stem}.txt ကို အတူတကွ ဖျက်မလား? ဒီလုပ်ဆောင်ချက်ကို ပြန်မရနိုင်ပါ။") },
                    confirmButton = { TextButton(onClick = { deleteHistoryPair(item) }) { Text("Delete", color = Color(0xFFFF8A80)) } },
                    dismissButton = { TextButton(onClick = { historyDeleteCandidate = null }) { Text("Cancel") } }
                )
            }
        } else {
        // ONE scroll container for the whole screen. Everything below is an item of this LazyColumn,
        // including the phrase list (no nested LazyColumn, no weight(1f)).
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .testTag("screen_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset + 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 0 — header
            item(key = "header") {
                Column {
                    Text("Offline Voice Recorder", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("WAV + TXT dataset ကို တစ်ကြောင်းချင်း ဖန်တီးပါ", color = Color(0xFFB8C0D5), fontSize = 13.sp)
                    OutlinedButton(onClick = { showHistory = true; refreshHistory() }, enabled = !recording && current == null) {
                        Text("History / Management")
                    }
                }
            }

            // 1 — voice name / id
            item(key = "voice_fields") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        voiceName, {
                            voiceName = it
                            voiceProfiles.firstOrNull { profile -> profile.name.equals(it.trim(), ignoreCase = true) }?.let { profile ->
                                voiceId = profile.id
                            }
                        }, label = { Text("Voice name") },
                        modifier = Modifier.weight(1f).testTag("voice_name").bringIntoViewOnFocus(), singleLine = true
                    )
                    OutlinedTextField(
                        voiceId, { voiceId = it }, label = { Text("Voice ID") },
                        modifier = Modifier.weight(1f).testTag("voice_id").bringIntoViewOnFocus(), singleLine = true
                    )
                }
                if (voiceProfiles.isNotEmpty()) {
                    Box {
                        OutlinedButton(onClick = { voiceMenu = true }) { Text("Saved voices (${voiceProfiles.size})") }
                        DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }) {
                            voiceProfiles.forEach { profile ->
                                DropdownMenuItem(
                                    text = { Text("${profile.name}  ·  ${profile.id}") },
                                    onClick = {
                                        voiceName = profile.name
                                        voiceId = profile.id
                                        voiceMenu = false
                                        message = "${profile.name} voice ကို ရွေးပြီးပါပြီ။"
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedButton(onClick = {
                    rememberVoiceProfile()
                    message = "${selectedLevel.title} အတွက် $voiceName voice ကို သိမ်းပြီးပါပြီ။"
                }) { Text("ဒီ Level အတွက် Voice သိမ်းမည်") }
            }

            // 2 — update dataset package
            item(key = "update_package") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { refreshDatasetPackage() }, modifier = Modifier.testTag("update_package")) { Text("Update dataset package") }
                }
            }

            // 3 — level selector
            item(key = "level") {
                Column {
                    Box {
                        OutlinedButton(onClick = { levelMenu = true }, enabled = !recording && current == null, modifier = Modifier.testTag("level_selector")) { Text(selectedLevel.title) }
                        DropdownMenu(expanded = levelMenu, onDismissRequest = { levelMenu = false }) {
                            PhraseLevel.entries.forEach { level ->
                                DropdownMenuItem(enabled = !recording && current == null, text = { Text(level.title) }, onClick = { selectLevel(level); levelMenu = false })
                            }
                        }
                    }
                    if (selectedLevel == PhraseLevel.LEVEL_1) {
                        Box {
                            OutlinedButton(
                                onClick = { level1GroupMenu = true },
                                enabled = !recording && current == null,
                                modifier = Modifier.testTag("level1_group_selector")
                            ) {
                                Text(if (selectedLevel1Group == "အားလုံး") "Level 1 အုပ်စု: အားလုံး" else "Level 1 အုပ်စု: ${selectedLevel1Group}ကြီး")
                            }
                            DropdownMenu(expanded = level1GroupMenu, onDismissRequest = { level1GroupMenu = false }) {
                                listOf("အားလုံး", "က", "ခ", "ဂ", "င", "စ").forEach { group ->
                                    DropdownMenuItem(
                                        text = { Text(if (group == "အားလုံး") "အုပ်စုအားလုံး" else "$groupကြီး အုပ်စု") },
                                        onClick = {
                                            selectedLevel1Group = group
                                            selectedPhrase = 0
                                            current = null
                                            trimStart = 0f
                                            trimEnd = 0f
                                            level1GroupMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Text(selectedLevel.description, color = Color(0xFFB8C0D5), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = {
                                importedOnly = !importedOnly
                                selectedPhrase = 0
                                current = null
                                trimStart = 0f
                                trimEnd = 0f
                            },
                            enabled = !recording && current == null
                        ) {
                            Text(if (importedOnly) "Imported words only" else "All words")
                        }
                        Text(
                            if (importedOnly) "Import လုပ်ထားသောစာများကိုသာ ရွေးမည်" else "Built-in + Import စာများ",
                            color = Color(0xFFB8C0D5),
                            fontSize = 11.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("သိမ်းပြီး: $savedCount", color = Color(0xFF64E5FF), modifier = Modifier.weight(1f))
                        Text("စာကြောင်း ${if (phrases.isEmpty()) 0 else selectedPhrase + 1}/${phrases.size}", color = Color(0xFFB8C0D5))
                    }
                }
            }

            // 4 — current phrase + Record / Play-Stop   (RECORD_CARD_INDEX)
            item(key = "record_card") {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232A3B)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { selectPhrase(selectedPhrase - 1) }, enabled = selectedPhrase > 0) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Previous phrase")
                            }
                            Text(currentPhrase ?: "စာကြောင်းမရှိပါ", fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                            IconButton(onClick = { selectPhrase(selectedPhrase + 1) }, enabled = selectedPhrase < phrases.lastIndex) {
                                Icon(Icons.Default.ArrowForward, contentDescription = "Next phrase")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    if (recording) stopRecording()
                                    else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                modifier = Modifier.weight(1f).testTag("record_button")
                            ) {
                                Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic, null)
                                Spacer(Modifier.size(6.dp)); Text(if (recording) "Stop" else "Record")
                            }
                            OutlinedButton(
                                onClick = { if (isPreviewing) stopPreview() else previewRecording() },
                                enabled = canPlay,
                                modifier = Modifier.weight(1f).testTag("play_button")
                            ) {
                                Icon(if (isPreviewing) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                                Spacer(Modifier.size(6.dp)); Text(if (isPreviewing) "Stop" else "Play")
                            }
                        }
                        OutlinedButton(
                            onClick = { audioFileLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
                            modifier = Modifier.fillMaxWidth().testTag("audio_file_button")
                        ) {
                            Text("ဖုန်းထဲက WAV အသံဖိုင်ရွေးထည့်မည်")
                        }
                        if (recording) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("အသံသွင်းနေသည် ${elapsedMs / 1000}s", color = Color(0xFFFFB86B))
                        }
                    }
                }
            }

            // 5 — waveform trim editor (Canvas is draggable; nothing is layered on top of it)
            item(key = "waveform") {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232A3B)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        val clip = current
                        if (clip == null) {
                            Text("Audio trim", fontWeight = FontWeight.Bold)
                            Text("အသံသွင်းပြီးနောက် waveform ပေါ်မှာ Start/End handle များကို ဆွဲ၍ ဖြတ်နိုင်ပါမည်။", color = Color(0xFFB8C0D5), fontSize = 12.sp)
                        } else {
                            val peaks = remember(clip.pcm) { waveformPeaks(clip.pcm) }
                            Text("Audio trim — Start ${formatDurationMs(trimStart)}   End ${formatDurationMs(trimEnd)}   Total ${formatDurationMs(clip.durationMs.toFloat())}", color = Color(0xFFB8C0D5), fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(112.dp)
                                    .testTag("waveform_canvas")
                                    .pointerInput(clip.pcm) {
                                        var handle = 0
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val duration = clip.durationMs.toFloat().coerceAtLeast(1f)
                                                val startX = trimStart / duration * size.width
                                                val endX = trimEnd / duration * size.width
                                                handle = if (kotlin.math.abs(offset.x - startX) <= kotlin.math.abs(offset.x - endX)) 1 else 2
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val duration = clip.durationMs.toFloat().coerceAtLeast(1f)
                                                val delta = dragAmount.x / size.width * duration
                                                if (handle == 1) trimStart = (trimStart + delta).coerceIn(0f, (trimEnd - 20f).coerceAtLeast(0f))
                                                if (handle == 2) trimEnd = (trimEnd + delta).coerceIn((trimStart + 20f).coerceAtMost(duration), duration)
                                            }
                                        )
                                    }
                            ) {
                                val center = size.height / 2f
                                val barWidth = size.width / peaks.size
                                peaks.forEachIndexed { index, peak ->
                                    val x = index * barWidth + barWidth / 2f
                                    drawLine(Color(0xFF6073A5), Offset(x, center - peak * center * 0.82f), Offset(x, center + peak * center * 0.82f), strokeWidth = (barWidth * 0.55f).coerceAtLeast(2f), cap = StrokeCap.Round)
                                }
                                val duration = clip.durationMs.toFloat().coerceAtLeast(1f)
                                val startX = trimStart / duration * size.width
                                val endX = trimEnd / duration * size.width
                                val knob = 9.dp.toPx()
                                drawLine(Color(0xFF64E5FF), Offset(startX, 0f), Offset(startX, size.height), strokeWidth = 4f)
                                drawLine(Color(0xFFFFB86B), Offset(endX, 0f), Offset(endX, size.height), strokeWidth = 4f)
                                drawCircle(Color(0xFF64E5FF), knob, Offset(startX, knob))
                                drawCircle(Color(0xFFFFB86B), knob, Offset(endX, size.height - knob))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Start ${formatDurationMs(trimStart)}", color = Color(0xFF64E5FF), fontSize = 11.sp)
                                Text("End ${formatDurationMs(trimEnd)}", color = Color(0xFFFFB86B), fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = { savePair() }, enabled = canSave, modifier = Modifier.fillMaxWidth().testTag("save_button")) {
                            Icon(Icons.Default.Save, null); Spacer(Modifier.size(6.dp)); Text("Save WAV + TXT")
                        }
                        message?.let { Text(it, color = Color(0xFF9FE6B8), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    }
                }
            }

            // 6 — custom phrase
            item(key = "custom_phrase") {
                Column {
                    OutlinedTextField(
                        customPhrase, { customPhrase = it }, label = { Text("Custom phrase ထည့်ရန်") },
                        modifier = Modifier.fillMaxWidth().testTag("custom_phrase").bringIntoViewOnFocus(), singleLine = false
                    )
                    TextButton(onClick = {
                        val added = customPhrase.trim()
                        if (added.isNotBlank() && added !in phrases) {
                            phrases = phrases + added
                            selectedPhrase = phrases.lastIndex
                            current = null
                            trimStart = 0f
                            trimEnd = 0f
                            customPhrase = ""
                            message = "မိမိထည့်သော စာသားကို ${selectedLevel.title} phrase list ထဲ ထည့်ပြီးပါပြီ။"
                        }
                    }) { Text("စာကြောင်းထည့်မည်") }
                }
            }

            // 7 — import (category / subcategory filters + import button)
            item(key = "import_card") {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202738)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Phrase library Import", fontWeight = FontWeight.Bold)
                        Text("CSV/JSON စာသားများကို အောက်မှာရွေးထားသော Category, Subcategory, Level နေရာမှာ သိမ်းပါမည်။ Backup ကို Documents/VoiceRecorder ထဲ အလိုအလျောက်သိမ်းပါမည်။", fontSize = 11.sp, color = Color(0xFFB8C0D5))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(Modifier.weight(1f)) {
                                OutlinedButton(onClick = { categoryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(importCategory.ifBlank { "Category အားလုံး" }, maxLines = 1)
                                }
                                DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                                    DropdownMenuItem(text = { Text("Category အားလုံး") }, onClick = { importCategory = ""; importSubcategory = ""; saveLevelFilters(voicePrefs, selectedLevel, "", ""); categoryMenu = false })
                                    availableCategories.forEach { category ->
                                        DropdownMenuItem(text = { Text(category) }, onClick = { importCategory = category; importSubcategory = ""; saveLevelFilters(voicePrefs, selectedLevel, category, ""); categoryMenu = false })
                                    }
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                OutlinedButton(onClick = { subcategoryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(importSubcategory.ifBlank { "Subcategory အားလုံး" }, maxLines = 1)
                                }
                                DropdownMenu(expanded = subcategoryMenu, onDismissRequest = { subcategoryMenu = false }) {
                                    DropdownMenuItem(text = { Text("Subcategory အားလုံး") }, onClick = { importSubcategory = ""; saveLevelFilters(voicePrefs, selectedLevel, importCategory, ""); subcategoryMenu = false })
                                    availableSubcategories.forEach { subcategory ->
                                        DropdownMenuItem(text = { Text(subcategory) }, onClick = { importSubcategory = subcategory; saveLevelFilters(voicePrefs, selectedLevel, importCategory, subcategory); subcategoryMenu = false })
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { showAddCategoryDialog = true }, modifier = Modifier.weight(1f)) {
                                Text("+ Category Add")
                            }
                            OutlinedButton(onClick = { showAddSubcategoryDialog = true }, enabled = importCategory.isNotBlank(), modifier = Modifier.weight(1f)) {
                                Text("+ Subcategory Add")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                importCategory, { importCategory = it }, label = { Text("သိမ်းမည့် Category") },
                                modifier = Modifier.weight(1f).testTag("category_filter").bringIntoViewOnFocus(), singleLine = true
                            )
                            OutlinedTextField(
                                importSubcategory, { importSubcategory = it }, label = { Text("သိမ်းမည့် Subcategory") },
                                modifier = Modifier.weight(1f).testTag("subcategory_filter").bringIntoViewOnFocus(), singleLine = true
                            )
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/*", "application/json", "text/csv")) },
                            enabled = true,
                            modifier = Modifier.fillMaxWidth().testTag("import_button")
                        ) { Text("Import → ရွေးထားသောနေရာမှာ သိမ်းမည်") }
                    }
                }
            }

            // 8 — AI settings header + collapsible settings
            item(key = "ai_header") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("AI Burmese phrase generator", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAiSettings = !showAiSettings }, modifier = Modifier.testTag("ai_settings_toggle")) {
                        Text(if (showAiSettings) "ပိတ်မည်" else "Settings")
                    }
                }
            }
            if (showAiSettings) {
                item(key = "ai_settings") {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232A3B)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("OpenAI-compatible API သုံးပါ။ API key ကို ဒီဖုန်းထဲမှာသာ သိမ်းပါမည်။", fontSize = 12.sp, color = Color(0xFFB8C0D5))
                            OutlinedTextField(aiEndpoint, { aiEndpoint = it }, label = { Text("API URL (base သို့ chat/completions)") }, modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(), singleLine = true)
                            OutlinedTextField(aiApiKey, { aiApiKey = it }, label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(), singleLine = true)
                            OutlinedTextField(aiModel, { aiModel = it }, label = { Text("Model") }, modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(), singleLine = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(generationCountText, { generationCountText = it.filter(Char::isDigit).take(3) }, label = { Text("အရေအတွက် (1–100)") }, modifier = Modifier.weight(1f).bringIntoViewOnFocus(), singleLine = true)
                                Button(onClick = {
                                    aiPrefs.edit().putString("endpoint", aiEndpoint.trim()).putString("api_key", aiApiKey.trim()).putString("model", aiModel.trim()).apply()
                                    message = "AI settings ကို ဖုန်းထဲမှာ သိမ်းပြီးပါပြီ။"
                                }, modifier = Modifier.align(Alignment.CenterVertically)) { Text("Save") }
                            }
                        }
                    }
                }
            }
            // Generate is always reachable (it opens the settings panel itself if the key/model is missing).
            item(key = "ai_generate") {
                Button(onClick = { generateAiPhrases() }, enabled = !aiBusy, modifier = Modifier.fillMaxWidth().testTag("generate_button")) {
                    if (aiBusy) LinearProgressIndicator(Modifier.weight(1f)) else Text("${selectedLevel.title} — Generate with AI")
                }
            }

            // 9 — phrase list: items of the SAME root LazyColumn
            item(key = "phrase_list_header") {
                Text(
                    if (importedOnly) "${selectedLevel.title} · ${if (selectedLevel == PhraseLevel.LEVEL_1 && selectedLevel1Group != "အားလုံး") "${selectedLevel1Group}ကြီး · " else ""}Imported Words (${phrases.size})"
                    else "${selectedLevel.title} · Words (${phrases.size})",
                    fontWeight = FontWeight.Bold
                )
            }
            itemsIndexed(phrases) { index, phrase ->
                TextButton(
                    onClick = {
                        selectPhrase(index)
                        scope.launch { listState.animateScrollToItem(RECORD_CARD_INDEX) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${index + 1}. $phrase", color = if (index == selectedPhrase) Color(0xFF64E5FF) else Color.White, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (showAddCategoryDialog) {
            AlertDialog(
                onDismissRequest = { showAddCategoryDialog = false },
                title = { Text("Category Add") },
                text = {
                    OutlinedTextField(
                        value = newCategoryName,
                        onValueChange = { newCategoryName = it },
                        label = { Text("Category name") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = newCategoryName.trim()
                        if (name.isNotBlank()) {
                            val updated = categoryLibrary.toMutableMap()
                            updated.putIfAbsent(name, emptyList())
                            categoryLibrary = updated
                            saveCategoryLibrary(aiPrefs, updated)
                            backupCategoryLibrary(context, updated)
                            importCategory = name
                            importSubcategory = ""
                            saveLevelFilters(voicePrefs, selectedLevel, name, "")
                            newCategoryName = ""
                            showAddCategoryDialog = false
                            message = "Category '$name' ကို အရင်သိမ်းပြီးပါပြီ။ အခု Subcategory Add လုပ်နိုင်ပါပြီ။"
                        }
                    }) { Text("Add") }
                },
                dismissButton = { TextButton(onClick = { showAddCategoryDialog = false }) { Text("Cancel") } }
            )
        }
        if (showAddSubcategoryDialog) {
            AlertDialog(
                onDismissRequest = { showAddSubcategoryDialog = false },
                title = { Text("Subcategory Add — $importCategory") },
                text = {
                    OutlinedTextField(
                        value = newSubcategoryName,
                        onValueChange = { newSubcategoryName = it },
                        label = { Text("Subcategory name") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = newSubcategoryName.trim()
                        if (importCategory.isNotBlank() && name.isNotBlank()) {
                            val updated = categoryLibrary.toMutableMap()
                            updated[importCategory] = (updated[importCategory].orEmpty() + name).distinct().sorted()
                            categoryLibrary = updated
                            saveCategoryLibrary(aiPrefs, updated)
                            backupCategoryLibrary(context, updated)
                            importSubcategory = name
                            saveLevelFilters(voicePrefs, selectedLevel, importCategory, name)
                            newSubcategoryName = ""
                            showAddSubcategoryDialog = false
                            message = "${importCategory} အောက်မှာ Subcategory '$name' ကို သိမ်းပြီးပါပြီ။ အခု phrase file Import လုပ်နိုင်ပါပြီ။"
                        }
                    }) { Text("Add") }
                },
                dismissButton = { TextButton(onClick = { showAddSubcategoryDialog = false }) { Text("Cancel") } }
            )
        }
        }
    }
}
