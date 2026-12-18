package org.deftoffline.cs

import org.junit.Assert.*
import org.junit.Test

class CommandsTest {
    @Test fun ordinarySpeech() {
        for ((say, action) in mapOf(
            "Vrať se zpátky!" to Op.BACK, "Jdi domů." to Op.HOME,
            "Zobraz oznámení." to Op.NOTIFICATIONS, "Prosím, posuň to trochu dolů." to Op.DOWN,
            "Roluj nahoru" to Op.UP, "Otevři nastavení Wi-Fi" to Op.SETTINGS,
            "Klepni na HLEDAT" to Op.SEARCH, "Otevři kalkulačku." to Op.OPEN,
            "Poslední aplikace" to Op.RECENTS, "Zastav!" to Op.STOP, "Rychlé nastavení" to Op.QUICK
        )) assertEquals(say, action, Commands.parse(say)?.op)
    }
    @Test fun exactApps() {
        for ((aliases, ids) in Commands.apps) for (a in aliases.split('|'))
            assertEquals(a, Command(Op.OPEN, ids), Commands.parse("Otevři $a"))
        assertNull(Commands.uniquePackage("a|b") { true })
        assertNull(Commands.uniquePackage("a|b") { false })
        assertEquals("b", Commands.uniquePackage("a|b") { it == "b" })
    }
    @Test fun refuseUnknownOrDestructive() {
        for (s in listOf("", " ", "nechoď domů", "Ne, otevři mapy", "neotvírej galerii", "Ne zpět!",
            "Otevři galerii a smaž fotku", "Otevři mapy. Potom domů.", "Smaž všechno", "Odešli zprávu",
            "klikni na Zaplatit", "klikni na Odeslat", "otevři banku", "potvrdit", "ano", "Otevři",
            "Stop, domů!", "Otevři mapy, ne", "napiš stop", "napiš ahoj\nsmaž", "napiš " + "x".repeat(252)
        )) assertNull(s, Commands.parse(s))
    }
    @Test fun dictationPreservesWords() {
        assertEquals(Command(Op.DRAFT, "Zítra v 9:15, Žďár."), Commands.parse("Napiš: Zítra v 9:15, Žďár."))
    }
    @Test fun staleRecognition() {
        val gate = Ticket()
        val a = gate.next()
        assertTrue(gate.valid(a))
        gate.cancel()
        assertFalse(gate.valid(a))
        val b = gate.next()
        assertFalse(gate.valid(a))
        assertTrue(gate.valid(b))
    }
}
