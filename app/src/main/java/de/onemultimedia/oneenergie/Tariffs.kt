package de.onemultimedia.oneenergie

import java.time.LocalDate

/** Preis ab einem Tag, alles mit Mehrwertsteuer. Bei dynamischen Tarifen ist [perUnit] nur der feste Teil, der Börsenpreis kommt dazu. */
class Step(val from: LocalDate, val perUnit: Double, val basePerMonth: Double)

class Tariff(
    val id: String, val kind: Kind, val group: String, val title: String, val steps: List<Step>,
    val note: String? = null, val dynamic: Boolean = false
) {
    /** Vor dem ersten bekannten Preis gilt der älteste, den die App kennt. */
    fun at(day: LocalDate) = steps.lastOrNull { it.from <= day } ?: steps.first()
    fun next(day: LocalDate) = steps.firstOrNull { it.from > day }
}

/**
 * Preise für Berlin, geprüft am 26. Dezember 2026.
 * Neue Preise kommen als weiterer [Step] dazu, alte bleiben stehen, damit frühere Kosten richtig bleiben. Die id nie ändern.
 */
object Tariffs {
    val checked: LocalDate = LocalDate.of(2026, 12, 26)
    /** Eigener dynamischer Tarif: Aufschlag und Grundpreis trägt man selbst ein. */
    const val OWN_DYNAMIC = "dyn_eigen"

    private val y26 = LocalDate.of(2026, 1, 1)
    private val y27 = LocalDate.of(2027, 1, 1)

    /**
     * Fester Teil je kWh in Berlin, netto in ct. Netzentgelt und Konzessionsabgabe: Preisblatt Stromnetz Berlin vom 15.12.2026,
     * Umlagen: Übertragungsnetzbetreiber, Stromsteuer: 2027 befristet auf 0,1 ct gesenkt.
     */
    internal val berlin26 = (7.46 + 2.39 + .446 + .941 + 1.559 + 2.05) * 1.19 / 100
    internal val berlin27 = (8.18 + 2.39 + .451 + 1.143 + 2.027 + .10) * 1.19 / 100
    /** Grundpreis des Netzes 39,70 € und Smart Meter 30 € im Jahr. */
    private const val GRID = (39.70 + 30.0) / 12

    private fun ct(from: LocalDate, ct: Double, base: Double) = Step(from, ct / 100, base)
    private fun dyn(id: String, title: String, fee: Double, m26: Double, m27: Double, note: String) = Tariff(
        id, Kind.STROM, "Dynamische Tarife", title,
        listOf(Step(y26, berlin26 + m26 / 100, fee + GRID), Step(y27, berlin27 + m27 / 100, fee + GRID)), note, dynamic = true
    )
    private const val COMPARED = "Aufschlag aus Vergleichsportalen. Bitte mit deinem Vertrag vergleichen."

    /** Grundgebühr für den kleinen Zähler (Q3 4) am Tag, Trinkwasser und Schmutzwasser zusammen */
    private fun water(day: Double) = day * 365 / 12

    val all: List<Tariff> = listOf(
        dyn("dyn_tibber", "Tibber Smart Dynamic", 5.99, 2.15, 2.49, "Aufschlag und Gebühr laut Tibber."),
        dyn("dyn_octopus", "Octopus Energy dynamisch", 3.90, 1.79, 1.79, COMPARED),
        dyn("dyn_rabot", "Rabot Energy", 4.99, 1.79, 1.79, COMPARED),
        dyn("dyn_ostrom", "Ostrom SimplyDynamic", 6.00, 2.49, 2.49, COMPARED),
        dyn("dyn_tado", "tado° Energy (früher aWATTar)", 4.58, 1.785, 1.785, COMPARED),
        Tariff("strom_grund", Kind.STROM, "Feste Tarife", "Vattenfall Berlin Basis (Grundversorgung)",
            listOf(ct(LocalDate.of(2026, 4, 1), 37.93, 14.39), ct(LocalDate.of(2027, 2, 1), 42.44, 14.39)), "Grundpreis mit Zählerentgelt."),
        Tariff("strom_bsw_flex", Kind.STROM, "Feste Tarife", "Berliner Stadtwerke, monatlich kündbar", listOf(ct(y26, 38.40, 12.50))),
        Tariff("strom_bsw_12", Kind.STROM, "Feste Tarife", "Berliner Stadtwerke, 12 Monate", listOf(ct(y26, 37.00, 12.50)), "Preis für neue Verträge."),
        Tariff("strom_bsw_24", Kind.STROM, "Feste Tarife", "Berliner Stadtwerke Öko24, 24 Monate", listOf(ct(y26, 35.50, 12.50)), "Preis für neue Verträge."),

        Tariff("gas_grund_1", Kind.HEIZUNG, "Gas", "GASAG Grundversorgung bis 15.000 kWh im Jahr", listOf(ct(y26, 11.64, 9.52), ct(y27, 14.61, 11.90)), "Typisch für eine Wohnung mit eigener Therme."),
        Tariff("gas_grund_2", Kind.HEIZUNG, "Gas", "GASAG Grundversorgung ab 15.001 kWh im Jahr", listOf(ct(y26, 11.16, 15.47), ct(y27, 14.14, 17.85)), "Typisch für ein Haus."),
        Tariff("fern_bew", Kind.HEIZUNG, "Fernwärme", "BEW Stadtwärme Klassik Plus", listOf(ct(y26, 9.812, 0.0), ct(y27, 9.669, 0.0)),
            "Ohne Grundpreis: Der hängt vom Anschluss des Hauses ab und steht in deiner Heizkostenabrechnung."),

        Tariff("wasser_wohnung", Kind.WASSER, "Berliner Wasserbetriebe", "Kaltwasser mit Abwasser, Wohnung im Mehrfamilienhaus",
            listOf(Step(y26, 1.813 + 2.155, 0.0), Step(y27, 1.870 + 2.204, 0.0)), "Ohne Grundgebühr, die zahlt das Haus gemeinsam."),
        Tariff("wasser_haus_1", Kind.WASSER, "Berliner Wasserbetriebe", "Kaltwasser mit Abwasser, eigener Anschluss bis 100 m³ im Jahr",
            listOf(Step(y26, 1.813 + 2.155, water(.093)), Step(y27, 1.870 + 2.204, water(.093)))),
        Tariff("wasser_haus_2", Kind.WASSER, "Berliner Wasserbetriebe", "Kaltwasser mit Abwasser, eigener Anschluss 101 bis 200 m³ im Jahr",
            listOf(Step(y26, 1.813 + 2.155, water(.124)), Step(y27, 1.870 + 2.204, water(.124)))),
        Tariff("wasser_garten", Kind.WASSER, "Berliner Wasserbetriebe", "Nur Trinkwasser ohne Abwasser (Gartenzähler)",
            listOf(Step(y26, 1.813, 0.0), Step(y27, 1.870, 0.0)))
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }
}
