<?php
defined('ABSPATH') || exit;

/** Woran ein Posten zu erkennen ist. Die Reihenfolge zählt: „Warmwasser“ muss vor „Wasser“ geprüft werden. */
function zhk_words() {
    return array(
        'WARMWASSER' => 'warm\s*-?wasser', 'ABWASSER' => 'abwasser|entwässerung|schmutzwasser|niederschlagswasser|regenwasser|kanalgeb', 'WASSER' => 'kalt-?wasser|wasserversorgung|frischwasser|trinkwasser|wasserkosten|wassergeld|^\W*(\d+[.)]?\s*)?wasser\b',
        'WINTER' => 'straßenreinigung|strassenreinigung|winterdienst|schneeräum|gehwegreinigung', 'HEIZUNG' => 'heizkosten|heizung|fernwärme|\bwärme', 'MUELL' => 'müll|abfall|\bbsr\b|wertstoff',
        'GRUNDSTEUER' => 'grundsteuer', 'VERSICHERUNG' => 'versicherung|haftpflicht', 'HAUSWART' => 'hauswart|hausmeister', 'AUFZUG' => 'aufzug|fahrstuhl',
        'LICHT' => 'allgemeinstrom|hausstrom|beleuchtung|hausbeleuchtung', 'GARTEN' => 'garten|grünpflege|grünanlage|außenanlage', 'REINIGUNG' => 'gebäudereinigung|hausreinigung|treppenreinigung|treppenhausreinigung|ungeziefer',
        'SONSTIGES' => 'sonstige|schornstein|kaminkehrer|kabelanschluss|breitband|rauchmelder|rauchwarnmelder|dachrinne|wartung',
    );
}
function zhk_de($s) { return (float) str_replace(array('.', ','), array('', '.'), $s); }

/**
 * Liest eine Abrechnung aus dem Text des PDFs. In der Zeile eines Posten steht der eigene Anteil fast immer als letzter Betrag.
 * Das Ergebnis ist ein Vorschlag, die Seite legt es vor dem Speichern zur Kontrolle vor.
 */
function zhk_read($text) {
    $out = array('from' => null, 'to' => null, 'items' => array(), 'prepaid' => null); $seen = array(); $money = '/(?<![\d.,])(\d{1,3}(?:\.\d{3})+|\d+),(\d{2})(?![\d])(?!\s*(?:%|kwh|mwh|m²|qm|m³|m3|cbm|m2))/iu';
    foreach (preg_split('/\R/u', (string) $text) as $line) {
        $line = trim(preg_replace('/\s+/u', ' ', $line)); if ($line === '') continue; $low = mb_strtolower($line);
        if (!$out['from'] && preg_match('/(\d{1,2})\.(\d{1,2})\.(\d{4})\s*(?:-|–|—|bis(?:\s+zum)?)\s*(\d{1,2})\.(\d{1,2})\.(\d{4})/u', $line, $d) && checkdate((int) $d[2], (int) $d[1], (int) $d[3]) && checkdate((int) $d[5], (int) $d[4], (int) $d[6])) {
            $a = new DateTime("$d[3]-$d[2]-$d[1]"); $b = new DateTime("$d[6]-$d[5]-$d[4]"); $days = $a->diff($b)->days;
            if ($b > $a && $days > 25 && $days < 370) { $out['from'] = $a->format('Y-m-d'); $out['to'] = $b->format('Y-m-d'); }
        }
        preg_match_all($money, $line, $m);
        if (!$m[0]) continue;
        $last = zhk_de(end($m[0]));
        if (preg_match('/vorauszahlung|vorschüsse|abschläge/u', $low)) { if ($out['prepaid'] === null && !preg_match('/neue|künftig|zukünftig|monatlich|ab \d/u', $low)) $out['prepaid'] = $last; continue; }
        if (preg_match('/^(gesamt|summe|zwischensumme|übertrag)|gesamtsumme|gesamtbetrag|gesamtkosten|nachzahlung|guthaben|saldo/u', $low)) continue;
        foreach (zhk_words() as $key => $words) {
            if (!preg_match("/$words/u", $low)) continue;
            // Dieselbe Zeile steht oft noch einmal in der Zusammenfassung.
            if (isset($seen["$key|$last"])) break; $seen["$key|$last"] = true;
            $i = $out['items'][$key] ?? array('cost' => 0.0, 'usage' => null); $i['cost'] = round($i['cost'] + $last, 2);
            $unit = zhk_posts()[$key][1];
            if ($unit && preg_match_all($unit === 'kWh' ? '/(\d[\d.]*(?:,\d+)?)\s*kwh/iu' : '/(\d[\d.]*(?:,\d+)?)\s*(?:m³|m3|cbm)/iu', $line, $u)) $i['usage'] = round(($i['usage'] ?? 0) + zhk_de(end($u[1])), 3);
            $out['items'][$key] = $i; break;
        }
    }
    return $out;
}
