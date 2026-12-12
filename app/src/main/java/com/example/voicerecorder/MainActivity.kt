package com.example.voicerecorder

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceRecorderScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var voiceName by remember { mutableStateOf("") }
    var voiceId by remember { mutableStateOf("") }
    var selectedLevel by remember { mutableStateOf(PhraseLevel.LEVEL_1) }
    var levelMenu by remember { mutableStateOf(false) }
    var selectedPhrase by remember { mutableStateOf(0) }
    var customPhrase by remember { mutableStateOf("") }
    var phrases by remember { mutableStateOf(PhraseCatalog.byLevel.getValue(PhraseLevel.LEVEL_1)) }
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

    fun selectLevel(level: PhraseLevel) {
        selectedLevel = level
        phrases = PhraseCatalog.byLevel.getValue(level)
        selectedPhrase = 0
        current = null
        trimStart = 0f
        trimEnd = 0f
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
            setOnCompletionListener { release() }
            prepare()
            start()
        }
    }

    fun savePair() {
        val clip = current ?: run { message = "အရင်အသံသွင်းပါ။"; return }
        val name = voiceName.trim().ifBlank { "unnamed-voice" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val id = voiceId.trim().ifBlank { name }
        val phrase = phrases.getOrNull(selectedPhrase) ?: return
        val trimmed = WavFile.trim(clip.pcm, trimStart.toLong(), trimEnd.toLong())
        if (trimmed.isEmpty()) { message = "Trim အပိုင်း မမှန်ပါ။"; return }
        scope.launch(Dispatchers.IO) {
            val directory = "Documents/VoiceRecorder/$name"
            val wavValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "%04d.wav".format(selectedPhrase + 1))
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val txtValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "%04d.txt".format(selectedPhrase + 1))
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
            runCatching {
                resolver.openOutputStream(wavUri)?.use { it.write(WavFile.fromPcm(trimmed)) }
                resolver.openOutputStream(txtUri)?.use { it.write(phrase.toByteArray(Charsets.UTF_8)) }
                resolver.update(wavUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                resolver.update(txtUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    savedCount++
                    message = "${"%04d".format(selectedPhrase)}.wav နဲ့ .txt ကို Documents/VoiceRecorder/$name ထဲသိမ်းပြီးပါပြီ။"
                }
            }.onFailure { error ->
                resolver.delete(wavUri, null, null); resolver.delete(txtUri, null, null)
                withContext(Dispatchers.Main) { message = error.message ?: "ဖိုင်သိမ်း၍မရပါ။" }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else message = "Microphone permission မရသေးပါ။"
    }

    DisposableEffect(Unit) { onDispose { stopRecording(); recorderJob?.cancel(); player?.release() } }
    LaunchedEffect(selectedLevel) { phrases = PhraseCatalog.byLevel.getValue(selectedLevel) }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Offline Voice Recorder", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("WAV + TXT dataset ကို တစ်ကြောင်းချင်း ဖန်တီးပါ", color = Color(0xFFB8C0D5), fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(voiceName, { voiceName = it }, label = { Text("Voice name") }, modifier = Modifier.weight(1f), singleLine = true)
                OutlinedTextField(voiceId, { voiceId = it }, label = { Text("Voice ID") }, modifier = Modifier.weight(1f), singleLine = true)
            }
            Spacer(Modifier.height(8.dp))
            Box {
                OutlinedButton(onClick = { levelMenu = true }) { Text(selectedLevel.title) }
                DropdownMenu(expanded = levelMenu, onDismissRequest = { levelMenu = false }) {
                    PhraseLevel.entries.forEach { level -> DropdownMenuItem(text = { Text(level.title) }, onClick = { selectLevel(level); levelMenu = false }) }
                }
            }
            Text(selectedLevel.description, color = Color(0xFFB8C0D5), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("သိမ်းပြီး: $savedCount", color = Color(0xFF64E5FF), modifier = Modifier.weight(1f))
                Text("စာကြောင်း ${selectedPhrase + 1}/${phrases.size}", color = Color(0xFFB8C0D5))
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF232A3B)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(phrases.getOrNull(selectedPhrase) ?: "စာကြောင်းမရှိပါ", fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = {
                            if (recording) stopRecording() else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }, modifier = Modifier.weight(1f)) {
                            Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic, null)
                            Spacer(Modifier.size(6.dp)); Text(if (recording) "Stop" else "Record")
                        }
                        OutlinedButton(onClick = { previewRecording() }, enabled = current != null, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.size(6.dp)); Text("Preview")
                        }
                    }
                    if (recording) {
                        Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("အသံသွင်းနေသည် ${elapsedMs / 1000}s", color = Color(0xFFFFB86B))
                    }
                    current?.let { clip ->
                        Spacer(Modifier.height(12.dp))
                        Text("Trim: ${trimStart.toLong()} ms – ${trimEnd.toLong()} ms", color = Color(0xFFB8C0D5), fontSize = 12.sp)
                        Text("Start", color = Color(0xFFB8C0D5), fontSize = 11.sp)
                        Slider(value = trimStart, onValueChange = { trimStart = it.coerceAtMost(trimEnd - 20f) }, valueRange = 0f..clip.durationMs.toFloat())
                        Text("End", color = Color(0xFFB8C0D5), fontSize = 11.sp)
                        Slider(value = trimEnd, onValueChange = { trimEnd = it.coerceAtLeast(trimStart + 20f) }, valueRange = 0f..clip.durationMs.toFloat())
                        Button(onClick = { savePair() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Save, null); Spacer(Modifier.size(6.dp)); Text("Save WAV + TXT") }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(customPhrase, { customPhrase = it }, label = { Text("Custom phrase ထည့်ရန်") }, modifier = Modifier.fillMaxWidth(), singleLine = false)
            TextButton(onClick = { if (customPhrase.isNotBlank()) { phrases = phrases + customPhrase.trim(); customPhrase = "" } }) { Text("စာကြောင်းထည့်မည်") }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(phrases) { index, phrase ->
                    TextButton(onClick = { selectedPhrase = index; current = null; trimStart = 0f; trimEnd = 0f }, modifier = Modifier.fillMaxWidth()) {
                        Text("${index + 1}. $phrase", color = if (index == selectedPhrase) Color(0xFF64E5FF) else Color.White, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            message?.let { Text(it, color = Color(0xFF9FE6B8), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}
