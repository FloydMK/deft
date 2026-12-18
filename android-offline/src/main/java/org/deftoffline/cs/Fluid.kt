package org.deftoffline.cs

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File
import java.security.MessageDigest

/** Owned exclusively by the speech worker. No URI loader, system recognizer or network fallback. */
class Fluid(context: Context) : AutoCloseable {
    private val recognizer: OfflineRecognizer
    init {
        // ORT needs the adjacent .onnx.data files. Verify at each session before JNI loads them.
        val folder = File(context.noBackupFilesDir, "fluid-fa588e9").apply { mkdirs() }
        val assets = context.assets
        val buf = ByteArray(256 * 1024)
        fun digest(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        val required = setOf("encoder-model", "decoder", "joiner").flatMap {
            listOf("$it.int8.onnx", "$it.int8.onnx.data")
        }.toMutableSet().apply { add("vocab.txt") }
        assets.open("sha256.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                val (hash, name) = line.trim().split("  ")
                if (!name.endsWith(".onnx") && !name.endsWith(".data") && name != "vocab.txt") continue
                require(required.remove(name))
                val target = File(folder, name)
                if (target.isFile && digest(target) == hash) continue
                val part = File(folder, "$name.partial")
                assets.open("fluid/$name").use { src -> part.outputStream().use { src.copyTo(it, buf.size) } }
                check(digest(part) == hash && part.renameTo(target))
            }
        }
        check(required.isEmpty())
        fun path(name: String) = File(folder, name).absolutePath
        val model = OfflineModelConfig().apply {
            transducer = OfflineTransducerModelConfig().apply {
                encoder = path("encoder-model.int8.onnx")
                decoder = path("decoder.int8.onnx")
                joiner = path("joiner.int8.onnx")
            }
            tokens = path("vocab.txt")
            modelType = "nemo_transducer"
            numThreads = 3
            debug = false
        }
        recognizer = OfflineRecognizer(null, OfflineRecognizerConfig().apply { modelConfig = model })
    }

    fun transcribe(samples: FloatArray): String {
        if (samples.size < 3200 || samples.none { kotlin.math.abs(it) > .008f }) return ""
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, 16000)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally { stream.release() }
    }

    override fun close() { recognizer.release() }
}
