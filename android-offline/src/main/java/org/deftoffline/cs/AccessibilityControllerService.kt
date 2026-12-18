package org.deftoffline.cs

// Native adaptation of Bedda Tech's AccessibilityControllerService, AccessibilityControllerModule
// and ActionDispatcher (1.4.1, MIT). See NOTICE.md. No JS event bridge or coordinate taps.
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node

// Only retain a live accessibility handle for a blank, non-password note field.
// Android's node identity includes its source ID as well as the window.
data class Target(val pkg: String, val window: Int, val emptyNote: Node? = null)

class AccessibilityControllerService : AccessibilityService() {
    companion object {
        @Volatile var instance: AccessibilityControllerService? = null
            private set
    }
    private var overlay: Overlay? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        DeftAgentService.current?.takeIf { it.active }?.let { show(it) }
        Session.publish()
    }
    fun show(owner: DeftAgentService) {
        if (overlay == null) overlay = Overlay(this, owner).also { it.show() }
    }
    fun hide() { overlay?.hide(); overlay = null }
    override fun onInterrupt() { DeftAgentService.current?.cancel() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    private fun detach() {
        hide()
        if (instance === this) {
            instance = null
            DeftAgentService.current?.halt()
        }
    }
    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        detach()
        super.onDestroy()
    }
    private fun unlocked() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isDeviceLocked
    fun target(): Target? {
        if (!unlocked()) return null
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString() ?: return null
        val field = if (pkg in Commands.noteApps) root.findFocus(Node.FOCUS_INPUT)?.takeIf {
            it.isEditable && it.isEnabled && it.isVisibleToUser && it.isFocused && !it.isPassword &&
                it.packageName?.toString() == pkg && (it.text.isNullOrEmpty() || it.isShowingHintText)
        } else null
        return Target(pkg, root.windowId, field)
    }

    /** Re-resolve the foreground just before any action. Never claim completion on dispatch alone. */
    fun execute(cmd: Command, initial: Target?): String {
        if (instance !== this || initial == null || initial != target())
            return "Obrazovka se změnila nebo je zamčená. Zopakuj povel."
        val global = when (cmd.op) {
            Op.HOME -> GLOBAL_ACTION_HOME
            Op.BACK -> GLOBAL_ACTION_BACK
            Op.RECENTS -> GLOBAL_ACTION_RECENTS
            Op.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
            Op.QUICK -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> null
        }
        if (global != null) return result(performGlobalAction(global))
        if (cmd.op == Op.OPEN) {
            val pkg = Commands.uniquePackage(cmd.value) { packageManager.getLaunchIntentForPackage(it) != null }
                ?: return "Aplikace chybí nebo je výběr nejednoznačný."
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return "Aplikaci nelze otevřít."
            if (intent.component?.packageName != pkg) return "Cíl nelze ověřit."
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Požadavek na otevření předán."
        }
        if (cmd.op == Op.SETTINGS) {
            val action = when (cmd.value) {
                "main" -> Settings.ACTION_SETTINGS
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "sound" -> Settings.ACTION_SOUND_SETTINGS
                "display" -> Settings.ACTION_DISPLAY_SETTINGS
                "apps" -> Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS
                else -> return "Neznámá volba."
            }
            startActivity(Intent(action).setPackage("com.android.settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Požadavek na zobrazení nastavení předán."
        }
        if (initial.pkg !in Commands.readableApps) return "V této aplikaci je práce s obsahem vypnutá."
        val root = rootInActiveWindow ?: return "Obsah není dostupný."
        if (!root.matches(initial)) return "Okno se změnilo."
        if (cmd.op == Op.DRAFT) {
            if (initial.pkg !in Commands.noteApps) return "Diktování je povolené jen v poznámkách."
            val field = initial.emptyNote ?: return "Vyber prázdné pole před diktováním."
            if (!field.refresh() || !field.matches(initial) || !field.isEditable || !field.isFocused ||
                field.isPassword || !field.isEnabled || !field.isVisibleToUser ||
                (!field.text.isNullOrEmpty() && !field.isShowingHintText)) return "Vyber prázdné běžné pole."
            val args = Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cmd.value)
            }
            if (initial != target() || field != rootInActiveWindow?.findFocus(Node.FOCUS_INPUT))
                return "Změnilo se vybrané pole."
            return result(field.performAction(Node.ACTION_SET_TEXT, args))
        }
        // Never reuse a view ID or an identity hash from an old tree. Require one live node.
        val queue = ArrayDeque<Node>()
        queue.add(root)
        var budget = 600
        var selected: Node? = null
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (--budget < 0 || node.childCount > budget - queue.size) return "Příliš složité zobrazení."
            if (!node.isVisibleToUser || !node.matches(initial) || node.isPassword) continue
            if (node.isEnabled && eligible(node, cmd.op)) {
                if (selected != null) return "Našel jsem víc možností. Vyber ručně."
                selected = node
            }
            repeat(node.childCount) { i -> node.getChild(i)?.let { queue.add(it) } }
        }
        val node = selected ?: return "Jednoznačný prvek nenalezen."
        if (!node.refresh() || !node.matches(initial) || !node.isEnabled || !node.isVisibleToUser ||
            !eligible(node, cmd.op) || initial != target()) return "Prvek se změnil."
        val action = when (cmd.op) {
            Op.SEARCH -> Node.ACTION_CLICK
            Op.UP -> Node.ACTION_SCROLL_BACKWARD
            Op.DOWN -> Node.ACTION_SCROLL_FORWARD
            else -> return "Nepodporovaný povel."
        }
        return result(node.performAction(action))
    }

    private fun Node.matches(target: Target) = windowId == target.window && packageName?.toString() == target.pkg
    private fun eligible(node: Node, op: Op): Boolean {
        if (node.isPassword) return false
        if (op == Op.SEARCH) {
            val labels = listOfNotNull(node.text, node.contentDescription).map { Commands.normalise(it.toString()) }
                .filter { it.isNotBlank() }
            return node.isClickable && !node.isCheckable && !node.isEditable && labels.isNotEmpty() &&
                labels.all { it in setOf("search", "hledat", "vyhledat", "vyhledavani") }
        }
        if (op != Op.UP && op != Op.DOWN) return false
        val action = if (op == Op.DOWN) Node.ACTION_SCROLL_FORWARD else Node.ACTION_SCROLL_BACKWARD
        return node.isScrollable && node.actionList.any { it.id == action }
    }
    private fun result(ok: Boolean) = if (ok) "Android přijal povel." else "Android povel odmítl."
}
