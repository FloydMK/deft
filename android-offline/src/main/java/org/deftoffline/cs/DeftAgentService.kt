package org.deftoffline.cs

// Adapted from Deft plugins/android/DeftAgentService.kt (Bedda Tech, MIT).
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import java.util.concurrent.Executors

object Session {
    var status = "Spusť hlasový režim. První příprava modelu chvíli potrvá."
    var heard = ""
    var listener: (() -> Unit)? = null
    var overlay: (() -> Unit)? = null
    fun publish() { listener?.invoke(); overlay?.invoke() }
    fun status(text: String) { status = text; publish() }
}

class DeftAgentService : Service() {
    companion object {
        const val ACTION_START = "org.deftoffline.cs.START"
        const val ACTION_STOP = "org.deftoffline.cs.STOP"
        private const val NOTIFICATION_ID = 42
        private const val CHANNEL_ID = "deft_agent_channel"
        var current: DeftAgentService? = null
            private set
        // Serialise recognizer load/release even across a rapid stop/restart.
        private val worker = Executors.newSingleThreadExecutor()
    }
    private val ui = Handler(Looper.getMainLooper())
    private var engine: Fluid? = null // worker thread only
    private val ticket = Ticket()
    private var mic: Microphone? = null
    private var pending: Pair<Command, Target?>? = null
    private val clearText = Runnable { Session.heard = ""; Session.publish() }
    private val expire = Runnable { halt() }
    private val cancelDraft = Runnable { if (pending != null) cancel() }
    private val lock = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { if (i?.action == Intent.ACTION_SCREEN_OFF) halt() }
    }
    var ready = false; private set
    var active = false; private set
    val hasDraft get() = pending != null
    val recording get() = mic?.held == true
    val busy get() = mic != null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        registerReceiver(lock, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) { halt(); return START_NOT_STICKY }
        if (current === this) return START_NOT_STICKY
        try {
            createNotificationChannel()
            startForeground(NOTIFICATION_ID, buildRunningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: RuntimeException) {
            stopSelf()
            Session.status("Nelze spustit hlas. Zkontroluj oprávnění mikrofonu.")
            return START_NOT_STICKY
        }
        current = this
        renew()
        Session.status("Ověřuji a načítám model do telefonu…")
        worker.execute {
            val ok = try { engine = Fluid(applicationContext); true }
                catch (_: Exception) { false } catch (_: LinkageError) { false } catch (_: OutOfMemoryError) { false }
            ui.post {
                if (current === this) {
                    if (!ok) {
                        halt()
                        Session.status("Model nelze načíst. Ověř volné místo a instalaci.")
                    } else {
                        ready = true
                        Session.status("Připraveno. Podrž tlačítko a řekni povel.")
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun renew() { ui.removeCallbacks(expire); ui.postDelayed(expire, 10 * 60_000L) }
    fun enable(on: Boolean) {
        cancel()
        val a = AccessibilityControllerService.instance
        active = on && ready && a != null
        if (active) {
            try { a!!.show(this) } catch (_: Exception) { active = false; a?.hide() }
        } else a?.hide()
        Session.status(if (active) "Ovládání zapnuto. Mikrofon reaguje na podržení."
            else if (on) "Zkontroluj službu přístupnosti." else "Pouze zkouška bez provádění akcí.")
    }

    fun begin() {
        if (!ready || busy || hasDraft || current !== this) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            getSystemService(KeyguardManager::class.java).isDeviceLocked) { halt(); return }
        renew()
        val target = if (active) AccessibilityControllerService.instance?.target() else null
        val id = ticket.next()
        val capture = Microphone()
        mic = capture
        Session.heard = ""
        Session.status("Poslouchám. Puštěním dokončíš povel.")
        worker.execute {
            try {
                val audio = capture.capture()
                val start = SystemClock.elapsedRealtime()
                val text = try { engine!!.transcribe(audio) } finally { audio.fill(0f) }
                val ms = SystemClock.elapsedRealtime() - start
                ui.post {
                    if (current !== this || !ticket.valid(id)) return@post
                    mic = null
                    handle(text, target, ms)
                }
            } catch (e: Throwable) {
                ui.post {
                    if (current !== this || !ticket.valid(id)) return@post
                    mic = null
                    Session.status(if (e is Microphone.TooLong) "Přes 8 sekund. Povel zrušen."
                        else "Zvuk se nepodařilo rozpoznat. Nic neprovedeno.")
                }
            }
        }
    }

    fun end() {
        val capture = mic ?: return
        capture.held = false
        Session.status("Přepisuji v telefonu…")
    }
    private fun handle(raw: String, target: Target?, ms: Long?) {
        renew()
        Session.heard = raw.take(300)
        ui.removeCallbacks(clearText)
        ui.postDelayed(clearText, 15_000)
        val command = Commands.parse(raw)
        val suffix = if (ms == null) "" else " · přepis $ms ms"
        when {
            command == null -> Session.status("Povel nerozpoznán. Bez akce.$suffix")
            command.op == Op.STOP -> halt()
            !active -> Session.status("Zkouška · " + command.description() + suffix)
            command.op == Op.DRAFT || command.op == Op.SEARCH -> {
                if (target == null || (command.op == Op.DRAFT && target.pkg !in Commands.noteApps) ||
                    target.pkg !in Commands.readableApps) {
                    Session.status("Tady není tato akce povolená.")
                    return
                }
                if (command.op == Op.DRAFT && (target.emptyNote == null ||
                    target != AccessibilityControllerService.instance?.target())) {
                    Session.status("Nejdřív vyber prázdné pole a neměň ho během diktování.")
                    return
                }
                pending = command to target
                ui.postDelayed(cancelDraft, 12_000)
                Session.status(if (command.op == Op.DRAFT) "Vložit do právě vybraného prázdného pole?" else "Klepnout na hledání?")
            }
            else -> dispatch(command, target, suffix)
        }
    }
    fun confirm() {
        val (command, target) = pending ?: return
        pending = null
        ui.removeCallbacks(cancelDraft)
        dispatch(command, target, "")
    }
    private fun dispatch(command: Command, target: Target?, suffix: String) {
        if (current !== this || !active) return
        val answer = try { AccessibilityControllerService.instance?.execute(command, target) }
            catch (_: RuntimeException) { "Akci se nepodařilo ověřit." }
        Session.status((answer ?: "Služba přístupnosti je vypnutá.") + suffix)
    }

    fun cancel() {
        ticket.cancel()
        mic?.held = false
        mic = null
        pending = null
        ui.removeCallbacks(cancelDraft)
        Session.heard = ""
        Session.status("Zrušeno.")
    }
    fun halt() {
        if (current === this) {
            current = null
            ready = false
            active = false
            cancel()
            ui.removeCallbacksAndMessages(null)
            AccessibilityControllerService.instance?.hide()
            Session.status("Hlas je vypnutý.")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        if (current === this) halt()
        unregisterReceiver(lock)
        worker.execute { engine?.close(); engine = null }
        super.onDestroy()
    }
    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Ovládání hlasem", NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    private fun buildRunningNotification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, DeftAgentService::class.java).setAction(ACTION_STOP), flags)
        return Notification.Builder(this, CHANNEL_ID).setContentTitle("Deft CZ · místní rozpoznávání")
            .setContentText("Mikrofon jen při podržení. Po 10 minutách nečinnosti se vypne.")
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Vypnout", stop).build())
            .setOngoing(true).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
    }
}

fun Command.description() = when (op) {
    Op.HOME -> "Plocha"
    Op.BACK -> "Zpět"
    Op.RECENTS -> "Přehled aplikací"
    Op.NOTIFICATIONS -> "Oznámení"
    Op.QUICK -> "Rychlé nastavení"
    Op.UP -> "Posun nahoru"
    Op.DOWN -> "Posun dolů"
    Op.OPEN -> "Otevření aplikace"
    Op.SETTINGS -> "Nastavení"
    Op.SEARCH -> "Hledání"
    Op.DRAFT -> "Diktování poznámky"
    Op.STOP -> "Vypnutí"
}
