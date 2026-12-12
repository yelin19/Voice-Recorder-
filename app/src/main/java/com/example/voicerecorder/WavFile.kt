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
}
