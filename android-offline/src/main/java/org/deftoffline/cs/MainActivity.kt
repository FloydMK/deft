package org.deftoffline.cs

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*

internal val ink = Color.rgb(16, 54, 49)
internal val mint = Color.rgb(159, 241, 199)
internal val paper = Color.rgb(244, 246, 240)
internal fun Context.px(n: Int) = (resources.displayMetrics.density * n).toInt()
internal fun rounded(color: Int, r: Int) = GradientDrawable().apply {
    setColor(color); cornerRadius = r.toFloat()
}
internal fun Context.label(t: String, size: Int, color: Int = ink, bold: Boolean = false) =
    TextView(this).apply {
        text = t; textSize = size.toFloat(); setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(px(2).toFloat(), 1f)
    }
internal fun Context.key(t: String, dark: Boolean = false, onClick: () -> Unit = {}) =
    Button(this).apply {
        text = t; isAllCaps = false; textSize = 15f; minWidth = 0; minimumWidth = 0
        setTextColor(if (dark) Color.WHITE else ink)
        background = rounded(if (dark) ink else mint, px(18))
        setPadding(px(12), px(9), px(12), px(9)); minHeight = px(48)
        filterTouchesWhenObscured = true
        setOnClickListener { onClick() }
    }

internal fun Button.hold() {
    setOnTouchListener { v, e ->
        val service = DeftAgentService.current ?: return@setOnTouchListener true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { v.parent.requestDisallowInterceptTouchEvent(true); service.begin() }
            MotionEvent.ACTION_UP -> {
                if (e.x < 0 || e.y < 0 || e.x >= v.width || e.y >= v.height) service.cancel()
                else service.end()
                v.parent.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> service.cancel()
        }
        true
    }
}

class MainActivity : Activity() {
    private val service get() = DeftAgentService.current
    private val title by lazy { label("", 13, mint, true) }
    private val state by lazy { label("", 17, Color.WHITE) }
    private val heard by lazy { label("", 21, mint, true) }
    private val ptt by lazy { key("Podrž a mluv").apply { hold() } }
    private val start by lazy { key("Spustit hlas") { if (service != null) service?.halt() else startVoice() } }
    private val access by lazy { key("Otevřít přístupnost", true) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
    private val mode by lazy { key("") { service?.let { it.enable(!it.active) } } }
    private val cancel by lazy { key("Zrušit povel") { service?.cancel() } }
    private val input by lazy { EditText(this).apply {
        hint = "Napiš zkušební povel"; setTextColor(ink); setHintTextColor(Color.DKGRAY)
        isSingleLine = true; isSaveEnabled = false; importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    } }
    private val tryText by lazy { key("Vyzkoušet", true) {
        val raw = input.text.toString()
        input.text.clear()
        if (service?.active == true) return@key
        Session.heard = ""
        Session.status(Commands.parse(raw)?.let { "Zkouška · " + it.description() } ?: "Neznámý povel. Bez akce.")
    } }
    private fun LinearLayout.add(v: View, top: Int = 10) {
        addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(top) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = true; setBackgroundColor(paper); addView(root)
            setOnApplyWindowInsetsListener { v, w ->
                val bars = w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(px(22), bars.top + px(18), px(22), bars.bottom + px(28)); w
            }
        }
        root.add(label("DEFT CZ     /     0.2     ·     OFFLINE", 13, ink, true), 0)
        root.add(label("České povely", 32, ink, true), 6)
        root.add(label("Stačí podržet tlačítko, říct jeden povel a pustit. Bez nahrávání na disk.", 16), 5)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(ink, px(24))
            setPadding(px(18), px(16), px(18), px(18))
            add(title, 0); add(state); add(heard); add(ptt, 14); add(cancel); add(start)
        }
        root.add(panel, 18)
        root.add(label("Vyzkoušet bez akce", 20, ink, true), 20)
        root.add(input, 3); root.add(tryText, 3)
        root.add(label("Ovládání telefonu", 20, ink, true), 22)
        root.add(label("Jen pokud chceš provádět povely, zapni v Přístupnosti službu Deft CZ. Android jí dovolí vidět obsah oken a ovládat telefon. Pak se vrať a zapni ovládání. Nad aplikacemi se objeví tlačítko Hlas.", 15))
        root.add(access); root.add(mode)
        root.add(label("Relaci ukončíš tlačítkem Stop, vypnutím displeje nebo po 10 minutách bez povelu. Službu přístupnosti vypneš zvlášť v nastavení Androidu.", 14))
        root.add(label("Zkus říct", 20, ink, true), 22)
        listOf("„Otevři kalkulačku.“" to "Také Mapy, Galerie, Spotify, Kalendář, Gmail, Todoist nebo Hodiny.",
            "„Vrať se zpátky.“" to "Domů, poslední aplikace, oznámení, rychlé nastavení.",
            "„Otevři nastavení Bluetooth.“" to "Zobrazí nastavení. Nic nepřepíná.",
            "„Posuň dolů.“" to "V podporované aplikaci s jedním posuvným seznamem.",
            "„Klepni na hledat.“" to "Jen jednoznačné tlačítko po potvrzení.",
            "„Napiš koupit čaj.“" to "Po potvrzení jen do prázdného pole v Samsung Notes, Keep nebo Obsidianu. Cílová aplikace může poznámku synchronizovat."
        ).forEach { (a,b) -> root.add(label(a,17,ink,true),14); root.add(label(b,15),2) }
        root.add(label("Fluid Speech Pro by FluidVoice. Built on NVIDIA Parakeet TDT 0.6B v3 and Moondream Parakeet Ultra. CC BY 4.0 · sherpa-onnx · Deft / Bedda Tech.", 12), 26)
        setContentView(scroll)
    }
    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 81)
            return
        }
        try {
            startForegroundService(Intent(this, DeftAgentService::class.java).setAction(DeftAgentService.ACTION_START))
        } catch (_: RuntimeException) { Session.status("Nelze spustit hlas. Zkontroluj oprávnění.") }
    }
    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,p,results)
        if (code == 81) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoice()
            else Session.status("Mikrofon nepovolen. Příkazy můžeš zkoušet písemně.")
        }
    }
    override fun onResume() { super.onResume(); Session.listener = ::render; render() }
    override fun onPause() {
        Session.listener = null
        service?.takeIf { !it.active && it.busy }?.cancel()
        super.onPause()
    }
    private fun render() {
        val svc = service
        val live = svc?.active == true
        val connected = AccessibilityControllerService.instance != null
        title.text = if (live) "OVLÁDÁNÍ ZAPNUTO" else "JEN VYZKOUŠET"
        if (svc?.recording != true) {
            state.text = Session.status
            heard.text = Session.heard
            heard.visibility = if (Session.heard.isEmpty()) View.GONE else View.VISIBLE
        }
        start.text = if (svc == null) "Spustit hlas" else "Vypnout hlas"
        ptt.visibility = if (svc?.ready == true && !live) View.VISIBLE else View.GONE
        ptt.text = if (svc?.recording == true) "Poslouchám…" else "Podrž a mluv"
        cancel.visibility = if (svc?.busy == true) View.VISIBLE else View.GONE
        access.text = if (connected) "Spravovat přístupnost" else "Otevřít přístupnost"
        mode.visibility = if (connected && svc?.ready == true) View.VISIBLE else View.GONE
        mode.text = if (live) "Zpět do zkušebního režimu" else "Zapnout ovládání"
        tryText.isEnabled = !live && svc?.busy != true && (svc == null || svc.ready)
        input.isEnabled = tryText.isEnabled
    }
}
