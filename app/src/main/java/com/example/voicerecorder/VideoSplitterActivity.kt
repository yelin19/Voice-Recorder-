package com.example.voicerecorder

import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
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
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import kotlin.math.ceil
import kotlin.math.min

private val Ink = Color(0xFF152447)
private val Muted = Color(0xFF68758E)
private val Mint = Color(0xFF42D7C4)
private val Page = Color(0xFFF4F6FB)

class VideoSplitterActivity : ComponentActivity() {
    companion object {
        const val SEGMENT_SEC = 240.0
        const val TARGET_MB = 41.0
        const val AUDIO_KBPS = 96
        const val MAX_VIDEO_KBPS = 3000
    }

    private val statusText = mutableStateOf("ဗီဒီယိုတစ်ခုရွေးပြီး စတင်လိုက်ပါ")
    private val selectedName = mutableStateOf("")
    private val busy = mutableStateOf(false)
    private val progress = mutableFloatStateOf(0f)

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedName.value = displayName(uri)
            startProcessing(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    private fun displayName(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        } ?: "ရွေးထားသော ဗီဒီယို"
    } catch (_: Exception) {
        "ရွေးထားသော ဗီဒီယို"
    }

    private fun startProcessing(uri: Uri) {
        busy.value = true
        progress.floatValue = 0f
        statusText.value = "ဗီဒီယိုကို ဖတ်နေပါတယ်…"
        Thread {
            var retriever: MediaMetadataRetriever? = null
            try {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) {
                    // The picker may grant a temporary read permission instead.
                }
                retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val durationSec = durationMs / 1000.0
                if (durationSec <= 0.0) {
                    showError("ဗီဒီယိုကြာချိန်ကို မဖတ်နိုင်ပါ။ အခြားဗီဒီယိုတစ်ခု ရွေးကြည့်ပါ။")
                    return@Thread
                }
                val input = FFmpegKitConfig.getSafParameterForRead(this, uri)
                val total = ceil(durationSec / SEGMENT_SEC).toInt()
                runOnUiThread { encodePart(input, 0, total, durationSec) }
            } catch (e: Exception) {
                showError("ဗီဒီယိုကို ဖွင့်မရပါ: ${e.localizedMessage ?: e.javaClass.simpleName}")
            } finally {
                try { retriever?.release() } catch (_: Exception) { }
            }
        }.apply { name = "video-metadata-reader"; start() }
    }

    private fun encodePart(input: String, index: Int, total: Int, durationSec: Double) {
        if (index >= total) {
            progress.floatValue = 1f
            statusText.value = "ပြီးပါပြီ — Movies/VideoSplitter ထဲမှာ ကြည့်ပါ"
            busy.value = false
            return
        }
        val start = index * SEGMENT_SEC
        val length = min(SEGMENT_SEC, durationSec - start)
        if (length < 1.0) {
            encodePart(input, index + 1, total, durationSec)
            return
        }

        val videoKbps = ((TARGET_MB * 8000.0 / length) - AUDIO_KBPS)
            .toInt().coerceIn(300, MAX_VIDEO_KBPS)
        val name = "part_%03d.mp4".format(index + 1)
        val output = File(cacheDir, name)
        val args = arrayOf(
            "-y", "-ss", start.toString(), "-i", input, "-t", length.toString(),
            "-vf", "scale=w='if(gt(iw,ih),-2,720)':h='if(gt(iw,ih),720,-2)'",
            "-c:v", "h264_mediacodec", "-b:v", "${videoKbps}k",
            "-maxrate", "${videoKbps}k", "-bufsize", "${videoKbps * 2}k",
            "-c:a", "aac", "-b:a", "${AUDIO_KBPS}k",
            "-movflags", "+faststart", output.absolutePath
        )
        statusText.value = "အပိုင်း ${index + 1}/$total ကို encode လုပ်နေပါတယ်…"
        progress.floatValue = index.toFloat() / total.coerceAtLeast(1)
        try {
            FFmpegKit.executeWithArgumentsAsync(args) { session ->
                try {
                    if (ReturnCode.isSuccess(session.returnCode)) {
                        if (!saveToMovies(output, name)) throw IllegalStateException("Movies folder ထဲသိမ်းမရပါ")
                        output.delete()
                        runOnUiThread { encodePart(input, index + 1, total, durationSec) }
                    } else {
                        output.delete()
                        val reason = session.failStackTrace?.lineSequence()?.lastOrNull()?.take(100)
                            ?: "Encoder (${session.returnCode})"
                        showError("အပိုင်း ${index + 1} မလုပ်နိုင်ပါ: $reason")
                    }
                } catch (e: Exception) {
                    output.delete()
                    showError("ဖိုင်သိမ်းမရပါ: ${e.localizedMessage ?: e.javaClass.simpleName}")
                }
            }
        } catch (e: Exception) {
            output.delete()
            showError("Encoder ကို စတင်မရပါ: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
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
        } catch (e: Exception) {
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
                SpecCard(Modifier.weight(1f), Icons.Default.Movie, "~41 MB", "ရည်မှန်း")
            }

            Spacer(Modifier.height(18.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(17.dp)) {
                    val hasError = status.contains("မရ") || status.contains("မလုပ်") || status.contains("မဖွင့်") || status.contains("Encoder")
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
