package com.example.voicerecorder

import android.content.ContentValues
import android.content.Intent
import android.media.MediaCodecInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import java.io.File
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private val Ink = Color(0xFF152447)
private val Muted = Color(0xFF68758E)
private val Mint = Color(0xFF42D7C4)
private val Page = Color(0xFFF4F6FB)

@OptIn(UnstableApi::class)
class VideoSplitterActivity : ComponentActivity() {
    companion object {
        const val SEGMENT_SEC = 240.0
        const val TARGET_MB = 39.0
        const val MAX_OUTPUT_BYTES = 43_000_000L
        const val AUDIO_KBPS = 96
        const val MAX_VIDEO_KBPS = 3000
    }

    private val statusText = mutableStateOf("ဗီဒီယိုတစ်ခုရွေးပြီး စတင်လိုက်ပါ")
    private val selectedName = mutableStateOf("")
    private val busy = mutableStateOf(false)
    private val progress = mutableFloatStateOf(0f)
    private var transformer: Transformer? = null
    private val progressHandler = Handler(Looper.getMainLooper())
    private var progressTicker: Runnable? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedName.value = displayName(uri)
            startProcessing(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        showPreviousCrash()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme {
                VideoSplitterScreen(
                    selectedName = selectedName.value,
                    status = statusText.value,
                    isBusy = busy.value,
                    progress = progress.floatValue,
                    onChoose = { picker.launch(arrayOf("video/*")) }
                )
            }
        }
    }

    // App ပိတ်သွားရင် အကြောင်းရင်းကို သိမ်းထားပြီး နောက်တစ်ခါဖွင့်ရင် ပြပေးမယ်
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                File(filesDir, "crash.txt").writeText(Log.getStackTraceString(error).take(1500))
            } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun showPreviousCrash() {
        val file = File(filesDir, "crash.txt")
        if (!file.exists()) return
        val text = try { file.readText().lineSequence().take(6).joinToString("\n") } catch (_: Throwable) { "" }
        file.delete()
        statusText.value = "အမှား: ယခင်အကြိမ်မှာ app ပိတ်သွားခဲ့သည်\n$text"
    }

    private fun displayName(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        } ?: "ရွေးထားသော ဗီဒီယို"
    } catch (_: Throwable) {
        "ရွေးထားသော ဗီဒီယို"
    }

    private fun startProcessing(uri: Uri) {
        busy.value = true
        progress.floatValue = 0f
        statusText.value = "ဗီဒီယိုကို ဖတ်နေပါတယ်…"
        Thread {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                var width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                var height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) { val t = width; width = height; height = t }
                if (durationMs <= 0L || width <= 0 || height <= 0) {
                    showError("အမှား: ဗီဒီယိုအချက်အလက်ကို မဖတ်နိုင်ပါ။ အခြားဗီဒီယိုတစ်ခု ရွေးကြည့်ပါ။")
                    return@Thread
                }
                val total = ceil(durationMs / 1000.0 / SEGMENT_SEC).toInt()
                runOnUiThread { encodePart(uri, 0, total, durationMs, width, height) }
            } catch (t: Throwable) {
                showError("အမှား: ဗီဒီယိုကို ဖွင့်မရပါ: ${t.localizedMessage ?: t.javaClass.simpleName}")
            } finally {
                try { retriever.release() } catch (_: Throwable) { }
            }
        }.apply { name = "video-metadata-reader"; start() }
    }

    private fun encodePart(
        uri: Uri,
        index: Int,
        total: Int,
        durationMs: Long,
        sourceWidth: Int,
        sourceHeight: Int,
        retry: Int = 0,
        requestedVideoKbps: Int? = null
    ) {
        if (index >= total) {
            progress.floatValue = 1f
            statusText.value = "ပြီးပါပြီ — Movies/VideoSplitter ထဲမှာ ကြည့်ပါ"
            busy.value = false
            return
        }
        val startMs = (index * SEGMENT_SEC * 1000).toLong()
        val endMs = min(durationMs, ((index + 1) * SEGMENT_SEC * 1000).toLong())
        val lengthSec = (endMs - startMs) / 1000.0
        if (lengthSec < 1.0) {
            encodePart(uri, index + 1, total, durationMs, sourceWidth, sourceHeight)
            return
        }

        val videoKbps = requestedVideoKbps ?: ((TARGET_MB * 8000.0 / lengthSec) - AUDIO_KBPS)
            .toInt().coerceIn(150, MAX_VIDEO_KBPS)
        val name = "part_%03d.mp4".format(index + 1)
        val output = File(cacheDir, name)
        if (output.exists()) output.delete()

        statusText.value = "အပိုင်း ${index + 1}/$total ကို encode လုပ်နေပါတယ်… 0%"
        progress.floatValue = index.toFloat() / total.coerceAtLeast(1)

        try {
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build()
            val mediaItem = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
            // Media3 1.5.1: ချိုးအချိုးအစားမပျက်ဘဲ အတိုဘက် 720px၊ H.264 အတွက် အရှည်ဘက်ကို စုံကိန်းထားသည်။
            val landscape = sourceWidth >= sourceHeight
            val longSide = (((if (landscape) sourceWidth.toDouble() / sourceHeight else sourceHeight.toDouble() / sourceWidth) * 720).roundToInt() + 1) / 2 * 2
            val outputWidth = if (landscape) longSide else 720
            val outputHeight = if (landscape) 720 else longSide
            val presentation = Presentation.createForWidthAndHeight(outputWidth, outputHeight, Presentation.LAYOUT_SCALE_TO_FIT)
            val edited = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), listOf<Effect>(presentation)))
                .build()

            val encoderFactoryBuilder = DefaultEncoderFactory.Builder(this)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(videoKbps * 1000)
                        .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        .build()
                )
                .setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder().setBitrate(AUDIO_KBPS * 1000).build()
                )
            if (retry > 0) {
                encoderFactoryBuilder.setVideoEncoderSelector(EncoderSelector { mimeType ->
                    ImmutableList.copyOf(
                        EncoderUtil.getSupportedEncoders(mimeType).filterNot {
                            EncoderUtil.isHardwareAccelerated(it, mimeType)
                        }
                    )
                })
            }
            val encoderFactory = encoderFactoryBuilder.build()

            val t = Transformer.Builder(this)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        stopProgressUpdates()
                        if (output.length() > MAX_OUTPUT_BYTES) {
                            val actualBytes = output.length()
                            output.delete()
                            if (retry < 3) {
                                val lowerKbps = (videoKbps * MAX_OUTPUT_BYTES.toDouble() / actualBytes * 0.90)
                                    .toInt().coerceAtLeast(150)
                                statusText.value = "အပိုင်း ${index + 1}: 43 MB ကျော်နေ၍ bitrate လျှော့ပြီး ပြန်လုပ်နေပါတယ်…"
                                encodePart(uri, index, total, durationMs, sourceWidth, sourceHeight, retry + 1, lowerKbps)
                            } else {
                                showError("အမှား: အပိုင်း ${index + 1} ကို 43 MB အောက် မချနိုင်ပါ။ ဖိုင်ကြီးကို သိမ်းမထားပါ။")
                            }
                            return
                        }
                        Thread {
                            try {
                                if (!saveToMovies(output, name)) throw IllegalStateException("Movies folder ထဲသိမ်းမရပါ")
                                output.delete()
                                runOnUiThread { encodePart(uri, index + 1, total, durationMs, sourceWidth, sourceHeight) }
                            } catch (e: Throwable) {
                                output.delete()
                                showError("အမှား: ဖိုင်သိမ်းမရပါ: ${e.localizedMessage ?: e.javaClass.simpleName}")
                            }
                        }.start()
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        stopProgressUpdates()
                        output.delete()
                        showError("အမှား: အပိုင်း ${index + 1} မလုပ်နိုင်ပါ: ${exportException.errorCodeName} ${exportException.localizedMessage ?: ""}")
                    }
                })
                .build()
            transformer = t
            t.start(edited, output.absolutePath)
            startProgressUpdates(t, index, total)
        } catch (e: Throwable) {
            stopProgressUpdates()
            output.delete()
            showError("အမှား: Encoder ကို စတင်မရပါ: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun startProgressUpdates(activeTransformer: Transformer, index: Int, total: Int) {
        stopProgressUpdates()
        val ticker = object : Runnable {
            override fun run() {
                if (transformer !== activeTransformer || !busy.value) return
                val holder = ProgressHolder()
                if (activeTransformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val partProgress = holder.progress.coerceIn(0, 100)
                    progress.floatValue = (index + partProgress / 100f) / total.coerceAtLeast(1)
                    statusText.value = "အပိုင်း ${index + 1}/$total ကို encode လုပ်နေပါတယ်… $partProgress%"
                }
                progressHandler.postDelayed(this, 1000)
            }
        }
        progressTicker = ticker
        progressHandler.post(ticker)
    }

    private fun stopProgressUpdates() {
        progressTicker?.let(progressHandler::removeCallbacks)
        progressTicker = null
    }

    private fun saveToMovies(file: File, name: String): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VideoSplitter")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val destination = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            val stream = contentResolver.openOutputStream(destination) ?: throw IllegalStateException("Output stream မရပါ")
            stream.use { output -> file.inputStream().use { input -> input.copyTo(output) } }
            val ready = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            contentResolver.update(destination, ready, null, null) > 0
        } catch (e: Throwable) {
            contentResolver.delete(destination, null, null)
            throw e
        }
    }

    private fun showError(message: String) {
        runOnUiThread {
            statusText.value = message
            busy.value = false
        }
    }
}

@Composable
private fun VideoSplitterScreen(
    selectedName: String,
    status: String,
    isBusy: Boolean,
    progress: Float,
    onChoose: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Page),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_video_splitter),
                    contentDescription = "Video Splitter logo",
                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit
                )
                Column(Modifier.padding(start = 12.dp)) {
                    Text("VIDEO SPLITTER", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.3.sp)
                    Text("လွယ်ကူ၊ မြန်ဆန်၊ ရှင်းလင်း", color = Muted, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(24.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF14264D), Color(0xFF315B8F))))) {
                    Column(Modifier.fillMaxWidth().padding(24.dp)) {
                        Surface(color = Color.White.copy(alpha = 0.12f), shape = CircleShape) {
                            Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Movie, null, tint = Mint, modifier = Modifier.size(16.dp))
                                Text("  VIDEO TOOL", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("ဗီဒီယိုကို\nအပိုင်းခွဲပါ", color = Color.White, fontSize = 31.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text("၄ မိနစ်စီ၊ 720p — ဖုန်းထဲမှာပဲ လုပ်ဆောင်ပေးပါတယ်", color = Color(0xFFD8E3F5), fontSize = 14.sp, lineHeight = 21.sp)
                        Spacer(Modifier.height(22.dp))
                        Button(
                            onClick = onChoose,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(17.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink)
                        ) {
                            if (isBusy) CircularProgressIndicator(Modifier.size(20.dp), color = Ink, strokeWidth = 2.dp)
                            else Icon(Icons.Default.VideoFile, null, modifier = Modifier.size(21.dp))
                            Text(if (isBusy) "  လုပ်ဆောင်နေပါတယ်" else "  ဗီဒီယိုရွေးရန်", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
            }

            if (selectedName.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VideoFile, null, tint = Color(0xFF4771B7), modifier = Modifier.size(25.dp))
                        Text(selectedName, Modifier.padding(start = 11.dp), color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(Modifier.height(19.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("လုပ်ဆောင်ပုံ", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.Settings, null, tint = Muted, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SpecCard(Modifier.weight(1f), Icons.Default.Schedule, "၄ မိနစ်", "တစ်ပိုင်း")
                SpecCard(Modifier.weight(1f), Icons.Default.VideoFile, "720p", "အတိုဘက်")
                SpecCard(Modifier.weight(1f), Icons.Default.Movie, "~39 MB", "ရည်မှန်း")
            }

            Spacer(Modifier.height(18.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(17.dp)) {
                    val hasError = status.startsWith("အမှား") || status.contains("မရ") || status.contains("မလုပ်") || status.contains("မဖွင့်") || status.contains("Encoder")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (status.startsWith("ပြီးပါပြီ")) Icons.Default.CheckCircle else Icons.Default.FolderOpen,
                            null, tint = if (status.startsWith("ပြီးပါပြီ")) Color(0xFF1A9B82) else if (hasError) Color(0xFFBE4B49) else Color(0xFF5475AE), modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f).padding(start = 11.dp)) {
                            Text(if (isBusy || hasError) "အခြေအနေ" else "သိမ်းမည့်နေရာ", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (isBusy || hasError) status else "Movies/VideoSplitter", color = if (hasError) Color(0xFFBE4B49) else Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                    if (isBusy) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().clip(CircleShape), color = Mint, trackColor = Color(0xFFE5EBF4))
                        Text(status, modifier = Modifier.padding(top = 7.dp), color = Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else if (status.startsWith("ပြီးပါပြီ")) {
                        Text(status, modifier = Modifier.padding(start = 33.dp, top = 5.dp), color = Color(0xFF1A9B82), fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("မူရင်းဗီဒီယိုကို မပြောင်းလဲဘဲ သိမ်းထားပါတယ်", color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun SpecCard(modifier: Modifier, icon: ImageVector, value: String, caption: String) {
    Card(
        modifier = modifier.height(93.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.fillMaxSize().padding(11.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Color(0xFF5475AE), modifier = Modifier.size(19.dp))
            Spacer(Modifier.height(5.dp))
            Text(value, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(caption, color = Muted, fontSize = 10.sp)
        }
    }
}
