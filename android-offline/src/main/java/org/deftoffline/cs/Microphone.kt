package org.deftoffline.cs

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** One bounded, in-memory utterance. Do not execute a cut-off phrase. */
class Microphone {
    @Volatile var held = true
    @SuppressLint("MissingPermission") // Permission is checked immediately before scheduling.
    fun capture(): FloatArray {
        if (!held) return floatArrayOf()
        val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(size > 0)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(8192, size))
        val data = ShortArray(16000 * 8)
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED)
            if (!held) return floatArrayOf()
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            var end = 0
            val until = android.os.SystemClock.elapsedRealtime() + 8000
            while (held && end < data.size) {
                if (android.os.SystemClock.elapsedRealtime() >= until) throw TooLong()
                val n = record.read(data, end, minOf(640, data.size - end), AudioRecord.READ_NON_BLOCKING)
                check(n >= 0)
                if (n == 0) Thread.sleep(8)
                end += n
            }
            if (end == data.size) throw TooLong()
            return FloatArray(end) { data[it] / 32768f }
        } finally {
            data.fill(0)
            runCatching { record.stop() }
            record.release()
        }
    }
    class TooLong : Exception()
}
