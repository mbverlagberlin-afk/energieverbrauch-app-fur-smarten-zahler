<?php // Einmalig: Zählerheld Plus im App-Store, in der Datenschutzerklärung und im Ratgeber nennen. Ersetzt nur genau diese Sätze und legt vorher eine Fassung zum Zurückholen an.
if (!defined('ABSPATH')) exit;
function zhk_page_texts() {
    global $wpdb;
    $all = array(
        'app-store' => array(
            '<h2>Zählerheld</h2><p>OneBerlinMedia<br>Werkzeuge · Kostenlos · Enthält Werbung</p>' => '<h2>Zählerheld</h2><p>OneBerlinMedia<br>Werkzeuge · Kostenlos, Plus ab 1,99 € · Enthält Werbung</p>',
            '<h3>Zählerheld</h3><p>Strom, Heizung und Wasser im Blick</p><small>Werkzeuge · Kostenlos</small>' => '<h3>Zählerheld</h3><p>Strom, Heizung und Wasser im Blick</p><small>Werkzeuge · Kostenlos, Plus ab 1,99 €</small>',
            'zaehlerheld-1.png|Monatsübersicht für Strom, Heizung und Wasser;zaehlerheld-2.png|Stromverbrauch pro Tag im Monat;zaehlerheld-3.png|Zählerstand fotografieren oder eintippen;zaehlerheld-4.png|Widgets für den Startbildschirm;zaehlerheld-5.png|Wochenübersicht im dunklen Design' => 'zaehlerheld-neu-1.png|Übersicht mit Verbrauch, Kosten und Monatsverlauf;zaehlerheld-neu-2.png|Statistik mit Vergleich zum Vorjahr;zaehlerheld-neu-3.png|Zähler für Strom, Gas und Wasser;zaehlerheld-neu-4.png|Verträge mit Kosten und Kündigungstermin;zaehlerheld-neu-5.png|Vergleich zweier Nebenkostenabrechnungen;zaehlerheld-4.png|Widgets für den Startbildschirm',
            'uploads/2026/12/zaehlerheld-1.png' => 'uploads/2026/12/zaehlerheld-neu-1.png',
            '<p>Mit vier Widgets siehst du deinen Verbrauch direkt auf dem Startbildschirm. Zählerheld ist' => '<p>Räume, Prognose und Statistik zeigen dir, wohin die Energie geht. Mit vier Widgets siehst du deinen Verbrauch direkt auf dem Startbildschirm.</p><p><strong>Zählerheld Plus</strong> kostet 1,99 € für einen Monat oder 19,99 € für ein Jahr und endet von selbst. Dazu gehören der Vergleich mit dem Vorjahr, weitere Wohnungen, Verträge mit Kündigungstermin, das Auslesen deiner Nebenkostenabrechnung, der Abgleich zwischen deinen Geräten und die App ohne Werbung. <a href="https://oneberlinmedia.de/zaehlerheld/#plus">Plus ansehen</a></p><p>Zählerheld ist',
            'bekommt deine Zählerdaten nicht. Sie werden auf deinem Handy gespeichert, deine Zugangsdaten verschlüsselt.' => 'bekommt deine Zählerdaten nur, wenn du mit Plus den Abgleich zwischen deinen Geräten einschaltest. Sonst bleiben sie auf deinem Handy. Deine Zugangsdaten werden dort verschlüsselt gespeichert.',
            '#zh-konto .zh-box{background:#12302b;border-radius:20px;' => '#zh-konto .zh-box{background:#0f4c5c;border-radius:12px;',
            '#zh-konto p{color:#b9cfc8;' => '#zh-konto p{color:#e2ece9;',
            'background:#fff;color:#12302b;border-radius:999px;padding:12px 22px;font-weight:600;' => 'background:#e36414;color:#1a1d20;border-radius:10px;padding:12px 22px;font-weight:700;',
            '<p>Lass deine Betriebskostenabrechnung aus dem PDF auslesen und sieh, was teurer geworden ist. Die erste Auslesung ist gratis.</p>' => '<p>Trage deine Betriebskostenabrechnungen ein und sieh, was teurer geworden ist. Mit Zählerheld Plus liest das Konto sie für dich aus dem PDF aus.</p>',
        ),
        'app-store/zaehlerheld-datenschutz-2' => array(
            'Die App ist kostenlos und enthält keine Analyse- oder Tracking-Dienste.' => 'Die App enthält keine Analyse- oder Tracking-Dienste.',
            'Mit einem Konto auf oneberlinmedia.de kannst du Nebenkostenabrechnungen auslesen lassen und sie' => 'Kaufst du Zählerheld Plus, speichern wir in deinem Konto, wie lange es läuft. Bestellung und Zahlung laufen über unseren Shop, dafür gilt die Datenschutzerklärung der Website. Mit Plus zeigt die App keine Werbung. Mit einem Konto auf oneberlinmedia.de kannst du Nebenkostenabrechnungen eintragen, mit Plus auslesen lassen und sie',
        ),
        'testmagazin/zaehlerheld-ratgeber' => array(
            'App, Konto und Auslesen sind kostenlos. Die App funktioniert auch ohne Konto. Ein Konto brauchen Sie, um Abrechnungen auslesen zu lassen und auf jedem Gerät anzusehen; möglich sind 20 Auslesungen in zwölf Monaten. Angemeldete Nutzer sehen Werbebanner:' => 'App und Konto sind in der Grundfassung kostenlos. Zählerheld Plus kostet 1,99 € für einen Monat oder 19,99 € für ein Jahr und endet von selbst. Dazu gehören unter anderem der Vergleich mit dem Vorjahr, Verträge und das Auslesen von Nebenkostenabrechnungen, bis zu 20-mal in zwölf Monaten. In der kostenlosen Fassung sehen Sie Werbebanner:',
        ),
    );
    foreach ($all as $path => $texts) {
        $p = get_page_by_path($path); if (!$p) continue;
        foreach (array_keys($texts) as $k => $t) if (strpos($p->post_content, $t) === false) error_log("Zählerheld: Text $k auf $path nicht gefunden.");
        $new = strtr($p->post_content, $texts);
        if ($new !== $p->post_content) {
            wp_save_post_revision($p->ID);
            // Direkt schreiben: wp_update_post würde ohne angemeldeten Verwalter Stile und Skripte der Seite entfernen.
            $wpdb->update($wpdb->posts, array('post_content' => $new, 'post_modified' => current_time('mysql'), 'post_modified_gmt' => current_time('mysql', true)), array('ID' => $p->ID, 'post_content' => $p->post_content));
        }
        clean_post_cache($p->ID);
    }
}
