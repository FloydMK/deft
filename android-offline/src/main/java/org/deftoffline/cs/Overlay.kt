package org.deftoffline.cs

import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout

/** Deft's floating status and Stop control. The accessibility window never takes input focus. */
class Overlay(private val ctx: AccessibilityControllerService, private val service: DeftAgentService) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.px(5), ctx.px(5), ctx.px(5), ctx.px(5))
        background = rounded(ink, ctx.px(20))
    }
    private val status = ctx.label("", 14, Color.WHITE).apply {
        maxWidth = ctx.px(245); setPadding(12, 8, 12, 12)
    }
    private val speak = ctx.key("Hlas").apply { width = ctx.px(78); hold() }
    private val ok = ctx.key("Potvrdit") { service.confirm() }
    private val cancel = ctx.key("Zrušit", true) { service.cancel() }
    private val stop = ctx.key("Stop", true) { service.halt() }
    private val params = WindowManager.LayoutParams(
        -2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; x = ctx.px(6) }
    private val collapse = Runnable { if (!service.hasDraft && !service.busy) status.visibility = View.GONE }
    fun show() {
        val buttons = LinearLayout(ctx).apply {
            addView(speak); addView(ok); addView(cancel); addView(stop)
        }
        bar.addView(status); bar.addView(buttons)
        wm.addView(bar, params)
        Session.overlay = ::render
        render()
    }
    private fun render() {
        val pending = service.hasDraft
        bar.removeCallbacks(collapse)
        // Do not move the key under the finger during capture.
        if (service.recording) {
            speak.text = "Mluv…"
            return
        }
        status.visibility = View.VISIBLE
        status.text = if (pending) Session.status + "\n" + Session.heard else Session.status
        speak.visibility = if (pending) View.GONE else View.VISIBLE
        speak.text = if (service.recording) "Mluv…" else "Hlas"
        ok.visibility = if (pending) View.VISIBLE else View.GONE
        cancel.visibility = if (pending || (service.busy && !service.recording)) View.VISIBLE else View.GONE
        if (!pending && !service.busy) bar.postDelayed(collapse, 3500)
    }
    fun hide() {
        bar.removeCallbacks(collapse)
        Session.overlay = null
        if (bar.isAttachedToWindow) wm.removeViewImmediate(bar)
    }
}
