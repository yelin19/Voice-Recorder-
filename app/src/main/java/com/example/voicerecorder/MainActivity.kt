package com.example.voicerecorder

import android.content.ContentValues
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import kotlin.math.ceil
import kotlin.math.min

class MainActivity : ComponentActivity() {

    companion object {
        const val SEGMENT_SEC = 240.0      // 4 မိနစ်
        const val TARGET_MB = 41.0         // 43 MB limit အောက် margin ထားရန်
        const val AUDIO_KBPS = 96
        const val MAX_VIDEO_KBPS = 3000    // အပိုင်းတိုရင် bitrate အရမ်းမမြင့်အောင်
    }

    private lateinit var status: TextView

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) startProcessing(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val button = Button(this).apply {
            text = "Video ရွေးပါ"
            setOnClickListener { picker.launch(arrayOf("video/*")) }
        }
        status = TextView(this).apply { text = "Video ရွေးပါ"; textSize = 16f }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(button)
            addView(status)
        })
    }

    private fun startProcessing(uri: Uri) {
        val mmr = MediaMetadataRetriever()
        mmr.setDataSource(this, uri)
        val durSec = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLong() ?: 0L) / 1000.0
        mmr.release()
        if (durSec <= 0) { setStatus("Video ဖတ်မရပါ"); return }

        val parts = ceil(durSec / SEGMENT_SEC).toInt()
        val input = FFmpegKitConfig.getSafParameterForRead(this, uri)
        encodePart(input, 0, parts, durSec)
    }

    private fun encodePart(input: String, index: Int, total: Int, durSec: Double) {
        if (index >= total) { setStatus("ပြီးပါပြီ ✅  Movies/VideoSplitter ထဲမှာ ကြည့်ပါ"); return }

        val start = index * SEGMENT_SEC
        val len = min(SEGMENT_SEC, durSec - start)
        if (len < 1.0) { encodePart(input, index + 1, total, durSec); return }

        val videoKbps = ((TARGET_MB * 8000.0 / len) - AUDIO_KBPS)
            .toInt().coerceIn(300, MAX_VIDEO_KBPS)
        val name = "part_%03d.mp4".format(index + 1)
        val out = File(cacheDir, name)

        val args = arrayOf(
            "-y", "-ss", start.toString(), "-i", input, "-t", len.toString(),
            // portrait/landscape နှစ်မျိုးလုံးမှာ အတိုဘက်ကို 720 ဖြစ်စေတယ်
            "-vf", "scale=w='if(gt(iw,ih),-2,720)':h='if(gt(iw,ih),720,-2)'",
            "-c:v", "h264_mediacodec",
            "-b:v", "${videoKbps}k", "-maxrate", "${videoKbps}k",
            "-bufsize", "${videoKbps * 2}k",
            "-c:a", "aac", "-b:a", "${AUDIO_KBPS}k",
            "-movflags", "+faststart", out.absolutePath
        )

        setStatus("Encode လုပ်နေသည် ${index + 1}/$total ($videoKbps kbps)")
        FFmpegKit.executeWithArgumentsAsync(args) { session ->
            if (ReturnCode.isSuccess(session.returnCode)) {
                saveToMovies(out, name)
                out.delete()
                encodePart(input, index + 1, total, durSec)
            } else {
                setStatus("အမှား ❌ အပိုင်း ${index + 1}")
            }
        }
    }

    private fun saveToMovies(file: File, name: String) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VideoSplitter")
        }
        val dest = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return
        contentResolver.openOutputStream(dest)?.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    private fun setStatus(msg: String) = runOnUiThread { status.text = msg }
}
