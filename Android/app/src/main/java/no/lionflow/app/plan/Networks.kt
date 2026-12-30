package no.lionflow.app.plan

/**
 * Who runs a charger, as one name for each network: the maps spell them in many ways ("IONITY GmbH", "Ionity",
 * "Recharge AS"), and the trip planner lets the user pick the networks to charge at by name.
 */
object Networks {
    /** [inName]: may also be told from the charger's own name. False for words that mean other things there ("sur Mer"). */
    private class Known(val name: String, val words: List<String>, val inName: Boolean = true, val northOnly: Boolean = false)

    // The first that fits counts: longer names before the shorter ones inside them ("Shell Recharge" before "Recharge").
    private val KNOWN = listOf(
        Known("Ionity", listOf("ionity")), Known("Tesla", listOf("tesla", "supercharger")),
        Known("Shell Recharge", listOf("shell")), Known("Circle K", listOf("circle k")), Known("OKQ8", listOf("okq8")),
        Known("Eviny", listOf("eviny", "bkk")), Known("Kople", listOf("kople")), Known("Uno-X", listOf("uno-x", "unox", "uno x")), Known("St1", listOf("st1")),
        // "Recharge" is a Nordic network, and an everyday word in French.
        Known("Recharge", listOf("recharge", "fortum charge"), northOnly = true), Known("Mer", listOf("mer"), inName = false),
        Known("Clever", listOf("clever")), Known("Norlys", listOf("norlys")), Known("Fastned", listOf("fastned")), Known("Allego", listOf("allego")),
        Known("EnBW", listOf("enbw")), Known("Aral pulse", listOf("aral")), Known("EWE Go", listOf("ewe go", "ewe")), Known("E.ON", listOf("e.on", "eon")),
        Known("Vattenfall InCharge", listOf("incharge", "vattenfall")), Known("TotalEnergies", listOf("totalenergies", "total energies")),
        Known("Electra", listOf("electra")), Known("Powerdot", listOf("powerdot", "power dot")), Known("bp pulse", listOf("bp pulse", "bppulse")),
        Known("Q8", listOf("q8")), Known("Zunder", listOf("zunder")), Known("Atlante", listOf("atlante")), Known("Engie", listOf("engie")),
        Known("Izivia", listOf("izivia")), Known("Driveco", listOf("driveco")), Known("Freshmile", listOf("freshmile")), Known("Lidl", listOf("lidl")),
        Known("Kaufland", listOf("kaufland")), Known("Enel X Way", listOf("enel x", "enelx", "enel")), Known("Plenitude", listOf("plenitude", "be charge", "becharge")),
        Known("Free To X", listOf("free to x")), Known("Ewiva", listOf("ewiva")), Known("Iberdrola", listOf("iberdrola")), Known("Repsol", listOf("repsol")),
        Known("Endesa X Way", listOf("endesa")), Known("Galp", listOf("galp")), Known("EDP", listOf("edp")), Known("GreenWay", listOf("greenway")),
        Known("Orlen", listOf("orlen")), Known("ČEZ", listOf("čez", "cez")), Known("MOL Plugee", listOf("plugee")), Known("Smatrics", listOf("smatrics")),
        Known("Gridserve", listOf("gridserve")), Known("InstaVolt", listOf("instavolt")), Known("Osprey", listOf("osprey")), Known("MFG", listOf("mfg")),
    ).map { it to Regex("(^|[^\\p{L}\\p{N}])(" + it.words.joinToString("|") { w -> Regex.escape(w) } + ")($|[^\\p{L}\\p{N}])") }

    /** Company endings that say nothing about the network: "Westfalen AG", "Fastned Deutschland GmbH & Co. KG". */
    private val COMPANY = Regex("(?i)[, ]+(asa?|ab|a/s|aps|gmbh(\\s*&.*)?|ag|kg|se|e\\.?v\\.?|sas?|s\\.a\\.?s?\\.?|b\\.?v\\.?|n\\.?v\\.?|ltd\\.?|limited|plc|s\\.?r\\.?l\\.?|s\\.?p\\.?a\\.?|oyj?|sp\\. z o\\.\\s?o\\.|s\\.r\\.o\\.|d\\.o\\.o\\.)$")

    /** The network of a charger, or "" when nobody is named. The operator says it best; else the charger's own name. */
    fun of(name: String, operator: String, lat: Double): String {
        fun find(text: String, own: Boolean): String? {
            val t = text.lowercase()
            if (t.isBlank()) return null
            return KNOWN.firstOrNull { (k, re) -> (!own || k.inName) && (!k.northOnly || lat >= 54.5) && re.containsMatchIn(t) }?.first?.name
        }
        find(operator, false)?.let { return it }
        find(name, true)?.let { return it }
        var rest = operator.trim()
        repeat(2) { rest = rest.replace(COMPANY, "").trim() }
        return rest.take(32)
    }

    /** The networks to offer before any charger along the route is known, by the country the trip starts in. */
    fun usual(country: String): List<String> = when (country.uppercase()) {
        "NO" -> listOf("Ionity", "Tesla", "Recharge", "Eviny", "Mer", "Circle K", "Kople", "Uno-X", "St1")
        "SE" -> listOf("Ionity", "Tesla", "Recharge", "Mer", "Circle K", "OKQ8", "Vattenfall InCharge", "E.ON", "Allego")
        "DK" -> listOf("Ionity", "Tesla", "Clever", "Norlys", "Circle K", "E.ON", "Q8", "Uno-X")
        "FI" -> listOf("Ionity", "Tesla", "Recharge", "St1", "Shell Recharge")
        "DE", "AT" -> listOf("Ionity", "Tesla", "EnBW", "Aral pulse", "Allego", "Fastned", "EWE Go", "Shell Recharge", "E.ON", "Mer")
        "FR" -> listOf("Ionity", "Tesla", "Fastned", "TotalEnergies", "Electra", "Allego", "Powerdot", "Izivia", "Engie", "Atlante")
        "NL", "BE", "LU" -> listOf("Ionity", "Tesla", "Fastned", "Allego", "Shell Recharge", "TotalEnergies", "Vattenfall InCharge", "Electra")
        "ES", "PT" -> listOf("Ionity", "Tesla", "Iberdrola", "Repsol", "Endesa X Way", "Zunder", "Galp", "EDP", "Powerdot")
        "IT" -> listOf("Ionity", "Tesla", "Free To X", "Enel X Way", "Plenitude", "Ewiva", "Atlante", "Electra")
        "PL", "CZ", "HU", "SI" -> listOf("Ionity", "Tesla", "GreenWay", "Orlen", "ČEZ", "MOL Plugee", "E.ON", "Shell Recharge")
        "GB", "IE" -> listOf("Ionity", "Tesla", "Gridserve", "InstaVolt", "Osprey", "MFG", "bp pulse", "Shell Recharge", "Mer")
        else -> listOf("Ionity", "Tesla", "Allego", "Fastned", "Shell Recharge", "TotalEnergies")
    }

    /** A price in euros, roughly: only to tell which of two chargers on a trip over a border is the cheaper. */
    fun euros(price: Double?, currency: String): Double? = price?.let { it * when (currency) { "kr", "NOK", "SEK" -> 0.088; "DKK" -> 0.134; "£" -> 1.15; "CHF" -> 1.06; else -> 1.0 } }
}
