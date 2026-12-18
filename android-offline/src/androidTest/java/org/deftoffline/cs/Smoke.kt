package org.deftoffline.cs

import android.app.Instrumentation
import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.k2fsa.sherpa.onnx.*
import android.os.Build
import android.content.Intent

// Explicitly invoked on a disposable emulator. No speech is sent to the action dispatcher.
class Smoke : Instrumentation() {
    private var actions = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        actions = arguments?.getString("actions") == "qa-emulator"
        start()
    }
    override fun onStart() {
        val report = Bundle()
        try {
            val t = SystemClock.elapsedRealtime()
            val phrases = mutableMapOf<String, String>()
            Fluid(targetContext).use { asr ->
                report.putLong("loadMs", SystemClock.elapsedRealtime() - t)
                check(asr.transcribe(FloatArray(16000)).isEmpty())
                val names = context.assets.list("")!!.filter { it.matches(Regex("cz[0-9]+[.]pcm")) }
                for (file in names) {
                    val bytes = context.assets.open(file).use { it.readBytes() }
                    val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val audio = FloatArray(pcm.remaining()) { pcm.get() / 32768f }
                    val start = SystemClock.elapsedRealtime()
                    val text = asr.transcribe(audio)
                    phrases[file] = text
                    val elapsed = SystemClock.elapsedRealtime() - start
                    report.putString(file, "$text | ${Commands.parse(text)?.op} | ${elapsed}ms")
                }
                report.putInt("samples", names.size)
            }
            if ("base-tokens.txt" in context.assets.list("")!!) {
                val cfg = OfflineModelConfig().apply {
                    whisper = OfflineWhisperModelConfig().apply {
                        encoder = "base-encoder.int8.onnx"
                        decoder = "base-decoder.int8.onnx"
                        language = "cs"
                        task = "transcribe"
                    }
                    tokens = "base-tokens.txt"
                    numThreads = 3
                    modelType = "whisper"
                    debug = false
                }
                val base = OfflineRecognizer(context.assets, OfflineRecognizerConfig().apply { modelConfig = cfg })
                try {
                    for (file in context.assets.list("")!!.filter { it.matches(Regex("cz[0-9]+[.]pcm")) }) {
                        val bytes = context.assets.open(file).use { it.readBytes() }
                        val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val audio = FloatArray(pcm.remaining()) { pcm.get() / 32768f }
                        val start = SystemClock.elapsedRealtime()
                        val stream = base.createStream()
                        try {
                            stream.acceptWaveform(audio, 16000)
                            base.decode(stream)
                            val text = base.getResult(stream).text.trim()
                            val elapsed = SystemClock.elapsedRealtime() - start
                            report.putString("base-" + file, "$text | ${Commands.parse(text)?.op} | ${elapsed}ms")
                        } finally { stream.release() }
                    }
                } finally { base.release() }
            }
            if (actions) {
                check(Build.HARDWARE in setOf("ranchu", "goldfish") && Build.SUPPORTED_ABIS.contains("x86_64"))
                check(android.provider.Settings.Global.getInt(targetContext.contentResolver, "airplane_mode_on") == 1)
                // Only two explicitly chosen, non-mutating commands on the dedicated emulator.
                val settings = Commands.parse(phrases.getValue("cz7.pcm"))
                val home = Commands.parse(phrases.getValue("cz1.pcm"))
                check(settings == Command(Op.SETTINGS, "main") && home == Command(Op.HOME))
                // Explicit allow-list for the Google APIs and AOSP test images. Package visibility
                // can make resolveActivity(HOME) return a settings fallback inside this app.
                val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                val service = checkNotNull(AccessibilityControllerService.instance) { "Test accessibility service not bound" }
                fun observe(pkg: String): Target {
                    repeat(40) {
                        val target = service.target()
                        if (target?.pkg == pkg) return target
                        SystemClock.sleep(150)
                    }
                    error("Did not reach expected package: " + pkg)
                }
                // Change only the test process UI. The real app is deliberately absent from noteApps.
                val first = android.widget.EditText(activity)
                val second = android.widget.EditText(activity)
                runOnMainSync {
                    val group = android.widget.LinearLayout(activity)
                    group.orientation = android.widget.LinearLayout.VERTICAL
                    group.addView(first); group.addView(second)
                    activity.setContentView(group)
                    first.requestFocus()
                }
                fun focused(): android.view.accessibility.AccessibilityNodeInfo {
                    SystemClock.sleep(500)
                    return checkNotNull(service.rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT))
                }
                val app = observe(targetContext.packageName)
                val before = app.copy(emptyNote = focused())
                runOnMainSync { second.requestFocus() }
                val after = observe(app.pkg).copy(emptyNote = focused())
                check(before.window == after.window && before != after)
                report.putString("differentFields", "distinguished")
                runOnMainSync { report.putString("settingsRequest", service.execute(settings, app)) }
                val opened = observe("com.android.settings")
                report.putString("settingsObserved", opened.pkg)
                runOnMainSync {
                    report.putString("stale", service.execute(home, app))
                }
                check(observe(opened.pkg) == opened)
                runOnMainSync { report.putString("homeRequest", service.execute(home, opened)) }
                val homePackages = setOf("com.google.android.apps.nexuslauncher", "com.android.launcher3")
                val deadline = SystemClock.elapsedRealtime() + 6000L
                while (service.target()?.pkg !in homePackages && SystemClock.elapsedRealtime() < deadline)
                    SystemClock.sleep(120)
                val observed = checkNotNull(service.target()).pkg
                check(observed in homePackages)
                report.putString("homeObserved", observed)
            }
            finish(Activity.RESULT_OK, report)
        } catch (e: Throwable) {
            report.putString("failure", e.javaClass.name + " " + e.message?.take(160))
            finish(Activity.RESULT_CANCELED, report)
        }
    }
}
