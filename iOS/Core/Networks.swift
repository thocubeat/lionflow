import Foundation

/// Who runs a charger, as one name for each network: the maps spell them in many ways ("IONITY GmbH", "Ionity",
/// "Recharge AS"), and the trip planner lets the user pick the networks to charge at by name.
/// The same as in the Android app (plan/Networks.kt).
enum Networks {
    private struct Known {
        let name: String
        let words: [[Unicode.Scalar]]
        /** May also be told from the charger's own name. False for words that mean other things there ("sur Mer"). */
        let inName: Bool
        let northOnly: Bool
        init(_ name: String, _ words: [String], inName: Bool = true, northOnly: Bool = false) {
            self.name = name
            self.words = words.map { Array($0.unicodeScalars) }
            self.inName = inName
            self.northOnly = northOnly
        }
    }

    // The first that fits counts: longer names before the shorter ones inside them ("Shell Recharge" before "Recharge").
    private static let known: [Known] = [
        Known("Ionity", ["ionity"]), Known("Tesla", ["tesla", "supercharger"]),
        Known("Shell Recharge", ["shell"]), Known("Circle K", ["circle k"]), Known("OKQ8", ["okq8"]),
        Known("Eviny", ["eviny", "bkk"]), Known("Kople", ["kople"]), Known("Uno-X", ["uno-x", "unox", "uno x"]), Known("St1", ["st1"]),
        // "Recharge" is a Nordic network, and an everyday word in French.
        Known("Recharge", ["recharge", "fortum charge"], northOnly: true), Known("Mer", ["mer"], inName: false),
        Known("Clever", ["clever"]), Known("Norlys", ["norlys"]), Known("Fastned", ["fastned"]), Known("Allego", ["allego"]),
        Known("EnBW", ["enbw"]), Known("Aral pulse", ["aral"]), Known("EWE Go", ["ewe go", "ewe"]), Known("E.ON", ["e.on", "eon"]),
        Known("Vattenfall InCharge", ["incharge", "vattenfall"]), Known("TotalEnergies", ["totalenergies", "total energies"]),
        Known("Electra", ["electra"]), Known("Powerdot", ["powerdot", "power dot"]), Known("bp pulse", ["bp pulse", "bppulse"]),
        Known("Q8", ["q8"]), Known("Zunder", ["zunder"]), Known("Atlante", ["atlante"]), Known("Engie", ["engie"]),
        Known("Izivia", ["izivia"]), Known("Driveco", ["driveco"]), Known("Freshmile", ["freshmile"]), Known("Lidl", ["lidl"]),
        Known("Kaufland", ["kaufland"]), Known("Enel X Way", ["enel x", "enelx", "enel"]), Known("Plenitude", ["plenitude", "be charge", "becharge"]),
        Known("Free To X", ["free to x"]), Known("Ewiva", ["ewiva"]), Known("Iberdrola", ["iberdrola"]), Known("Repsol", ["repsol"]),
        Known("Endesa X Way", ["endesa"]), Known("Galp", ["galp"]), Known("EDP", ["edp"]), Known("GreenWay", ["greenway"]),
        Known("Orlen", ["orlen"]), Known("ČEZ", ["čez", "cez"]), Known("MOL Plugee", ["plugee"]), Known("Smatrics", ["smatrics"]),
        Known("Gridserve", ["gridserve"]), Known("InstaVolt", ["instavolt"]), Known("Osprey", ["osprey"]), Known("MFG", ["mfg"]),
    ]

    /** Company endings that say nothing about the network: "Westfalen AG", "Fastned Deutschland GmbH & Co. KG". */
    private static let company = try? NSRegularExpression(pattern:
        "(?i)[, ]+(asa?|ab|a/s|aps|gmbh(\\s*&.*)?|ag|kg|se|e\\.?v\\.?|sas?|s\\.a\\.?s?\\.?|b\\.?v\\.?|n\\.?v\\.?|ltd\\.?|limited|plc|s\\.?r\\.?l\\.?|s\\.?p\\.?a\\.?|oyj?|sp\\. z o\\.\\s?o\\.|s\\.r\\.o\\.|d\\.o\\.o\\.)$")

    private static func isWord(_ s: Unicode.Scalar) -> Bool {
        if s.value < 0x80 { return (s.value >= 48 && s.value <= 57) || (s.value >= 97 && s.value <= 122) || (s.value >= 65 && s.value <= 90) }
        switch s.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber, .letterNumber, .otherNumber: return true
        default: return false
        }
    }

    /** `word` stands in `text` as a word of its own, not as a part of another one. */
    private static func has(_ text: [Unicode.Scalar], _ word: [Unicode.Scalar]) -> Bool {
        if word.isEmpty || word.count > text.count { return false }
        for i in 0...(text.count - word.count) where text[i] == word[0] {
            let end = i + word.count
            if (i == 0 || !isWord(text[i - 1])) && (end == text.count || !isWord(text[end])) && text[i..<end].elementsEqual(word) { return true }
        }
        return false
    }

    private static func find(_ text: String, _ lat: Double, ownName: Bool) -> String? {
        let t = Array(text.lowercased().unicodeScalars)
        if t.isEmpty { return nil }
        return known.first { k in (!ownName || k.inName) && (!k.northOnly || lat >= 54.5) && k.words.contains { has(t, $0) } }?.name
    }

    /** The network of a charger, or "" when nobody is named. The operator says it best; else the charger's own name. */
    static func of(_ name: String, _ operatorName: String, _ lat: Double) -> String {
        if let n = find(operatorName, lat, ownName: false) { return n }
        if let n = find(name, lat, ownName: true) { return n }
        var rest = operatorName.trimmingCharacters(in: .whitespacesAndNewlines)
        for _ in 0..<2 where !rest.isEmpty {
            if let re = company { rest = re.stringByReplacingMatches(in: rest, range: NSRange(location: 0, length: (rest as NSString).length), withTemplate: "") }
            rest = rest.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return String(rest.prefix(32))
    }

    /** The networks to offer before any charger along the route is known, by the country the trip starts in. */
    static func usual(_ country: String) -> [String] {
        switch country.uppercased() {
        case "NO": return ["Ionity", "Tesla", "Recharge", "Eviny", "Mer", "Circle K", "Kople", "Uno-X", "St1"]
        case "SE": return ["Ionity", "Tesla", "Recharge", "Mer", "Circle K", "OKQ8", "Vattenfall InCharge", "E.ON", "Allego"]
        case "DK": return ["Ionity", "Tesla", "Clever", "Norlys", "Circle K", "E.ON", "Q8", "Uno-X"]
        case "FI": return ["Ionity", "Tesla", "Recharge", "St1", "Shell Recharge"]
        case "DE", "AT": return ["Ionity", "Tesla", "EnBW", "Aral pulse", "Allego", "Fastned", "EWE Go", "Shell Recharge", "E.ON", "Mer"]
        case "FR": return ["Ionity", "Tesla", "Fastned", "TotalEnergies", "Electra", "Allego", "Powerdot", "Izivia", "Engie", "Atlante"]
        case "NL", "BE", "LU": return ["Ionity", "Tesla", "Fastned", "Allego", "Shell Recharge", "TotalEnergies", "Vattenfall InCharge", "Electra"]
        case "ES", "PT": return ["Ionity", "Tesla", "Iberdrola", "Repsol", "Endesa X Way", "Zunder", "Galp", "EDP", "Powerdot"]
        case "IT": return ["Ionity", "Tesla", "Free To X", "Enel X Way", "Plenitude", "Ewiva", "Atlante", "Electra"]
        case "PL", "CZ", "HU", "SI": return ["Ionity", "Tesla", "GreenWay", "Orlen", "ČEZ", "MOL Plugee", "E.ON", "Shell Recharge"]
        case "GB", "IE": return ["Ionity", "Tesla", "Gridserve", "InstaVolt", "Osprey", "MFG", "bp pulse", "Shell Recharge", "Mer"]
        default: return ["Ionity", "Tesla", "Allego", "Fastned", "Shell Recharge", "TotalEnergies"]
        }
    }

    /** A price in euros, roughly: only to tell which of two chargers on a trip over a border is the cheaper. */
    static func euros(_ price: Double?, _ currency: String) -> Double? {
        guard let price = price else { return nil }
        switch currency {
        case "kr", "NOK", "SEK": return price * 0.088
        case "DKK": return price * 0.134
        case "£": return price * 1.15
        case "CHF": return price * 1.06
        default: return price
        }
    }
}
