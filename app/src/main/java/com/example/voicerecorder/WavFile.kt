package com.example.voicerecorder

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavFile {
    const val SAMPLE_RATE = 24_000
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16

    fun fromPcm(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        out.write(ByteArray(44))
        out.write(pcm)
        val data = out.toByteArray()
        val header = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        header.put(0, 'R'.code.toByte()); header.put(1, 'I'.code.toByte()); header.put(2, 'F'.code.toByte()); header.put(3, 'F'.code.toByte())
        header.putInt(4, data.size - 8)
        header.put(8, 'W'.code.toByte()); header.put(9, 'A'.code.toByte()); header.put(10, 'V'.code.toByte()); header.put(11, 'E'.code.toByte())
        header.put(12, 'f'.code.toByte()); header.put(13, 'm'.code.toByte()); header.put(14, 't'.code.toByte()); header.put(15, ' '.code.toByte())
        header.putInt(16, 16); header.putShort(20, 1); header.putShort(22, CHANNELS.toShort())
        header.putInt(24, sampleRate); header.putInt(28, sampleRate * CHANNELS * BITS_PER_SAMPLE / 8)
        header.putShort(32, (CHANNELS * BITS_PER_SAMPLE / 8).toShort()); header.putShort(34, BITS_PER_SAMPLE.toShort())
        header.put(36, 'd'.code.toByte()); header.put(37, 'a'.code.toByte()); header.put(38, 't'.code.toByte()); header.put(39, 'a'.code.toByte())
        header.putInt(40, pcm.size)
        return data
    }

    fun trim(pcm: ByteArray, startMs: Long, endMs: Long, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val bytesPerSample = CHANNELS * BITS_PER_SAMPLE / 8
        val start = ((startMs.coerceAtLeast(0) * sampleRate / 1000) * bytesPerSample).toInt().coerceIn(0, pcm.size)
        val end = ((endMs.coerceAtLeast(startMs) * sampleRate / 1000) * bytesPerSample).toInt().coerceIn(start, pcm.size)
        return pcm.copyOfRange(start, end)
    }

    fun durationMs(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): Long = pcm.size * 1000L / (sampleRate * CHANNELS * BITS_PER_SAMPLE / 8)

    /** Reads a PCM WAV file and converts mono/stereo 16-bit audio to the app's 24 kHz mono format. */
    fun pcmFromWav(wav: ByteArray): ByteArray {
        require(wav.size >= 44 && String(wav, 0, 4, Charsets.US_ASCII) == "RIFF" && String(wav, 8, 4, Charsets.US_ASCII) == "WAVE") { "WAV ဖိုင်မဟုတ်ပါ" }
        val input = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var channels = 0
        var sampleRate = 0
        var bits = 0
        var audioFormat = 0
        var dataOffset = -1
        var dataSize = 0
        var position = 12
        while (position + 8 <= wav.size) {
            val chunk = String(wav, position, 4, Charsets.US_ASCII)
            val size = input.getInt(position + 4).coerceAtLeast(0)
            val content = position + 8
            if (chunk == "fmt " && size >= 16 && content + 16 <= wav.size) {
                audioFormat = input.getShort(content).toInt()
                channels = input.getShort(content + 2).toInt()
                sampleRate = input.getInt(content + 4)
                bits = input.getShort(content + 14).toInt()
            } else if (chunk == "data") {
                dataOffset = content
                dataSize = size.coerceAtMost(wav.size - content)
                break
            }
            position = content + size + (size and 1)
        }
        require(audioFormat == 1 && channels in 1..2 && bits == 16 && sampleRate > 0 && dataOffset >= 0) { "16-bit PCM WAV (mono/stereo) ကိုသာ import လုပ်နိုင်ပါသည်" }
        val frameCount = dataSize / (channels * 2)
        require(frameCount > 0) { "WAV ဖိုင်ထဲမှာ audio data မရှိပါ" }
        val source = ShortArray(frameCount)
        for (index in 0 until frameCount) {
            val offset = dataOffset + index * channels * 2
            var sum = 0
            repeat(channels) { channel -> sum += input.getShort(offset + channel * 2).toInt() }
            source[index] = (sum / channels).coerceIn(-32768, 32767).toShort()
        }
        if (sampleRate == SAMPLE_RATE) {
            val result = ByteBuffer.allocate(source.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            source.forEach { result.putShort(it) }
            return result.array()
        }
        val outputCount = (source.size.toLong() * SAMPLE_RATE / sampleRate).toInt().coerceAtLeast(1)
        val result = ByteBuffer.allocate(outputCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (index in 0 until outputCount) {
            val sourcePosition = index.toDouble() * sampleRate / SAMPLE_RATE
            val left = sourcePosition.toInt().coerceIn(0, source.lastIndex.coerceAtLeast(0))
            val right = (left + 1).coerceAtMost(source.lastIndex.coerceAtLeast(0))
            val fraction = sourcePosition - left
            val sample = (source[left] * (1.0 - fraction) + source[right] * fraction).toInt().coerceIn(-32768, 32767)
            result.putShort(sample.toShort())
        }
        return result.array()
    }
}
