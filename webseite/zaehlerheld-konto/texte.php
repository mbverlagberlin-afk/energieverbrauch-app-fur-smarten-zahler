<?php // Einmalig: Aussagen zur Werbung auf der Datenschutz- und der App-Seite anpassen. Ersetzt nur genau diese Sätze und legt vorher eine Fassung zum Zurückholen an.
if (!defined('ABSPATH')) exit;
function zhk_page_texts() {
    global $wpdb;
    $all = array(
        'app-store/zaehlerheld-datenschutz-2' => array(
            'Die App ist kostenlos, zeigt keine Werbung und enthält keine Analyse- oder Tracking-Dienste.' => 'Die App ist kostenlos und enthält keine Analyse- oder Tracking-Dienste. Nur wenn du mit einem Zählerheld-Konto angemeldet bist, siehst du darin Werbung, die von unserer Website kommt.',
            'den Zeitpunkt der Registrierung und dein Guthaben für Auslesungen.' => 'den Zeitpunkt der Registrierung und die Zeitpunkte deiner Auslesungen.',
            '<strong>Kauf weiterer Auslesungen:</strong> Der Kauf läuft über den Shop auf unserer Website. Dafür werden die Angaben verarbeitet, die du beim Bestellen machst. Der Zahlungsanbieter, den du auswählst, erhält die Daten, die er für die Zahlung braucht.' => '<strong>Werbung:</strong> Angemeldet siehst du im Konto und in der App Werbung für unsere eigenen Angebote und für Firmen, die direkt bei uns gebucht haben. Sie wird zufällig ausgewählt, nicht nach deinen Daten. Texte und Bilder kommen von unserer Website, Werbenetzwerke sind nicht beteiligt. Bei gebuchten Anzeigen zählen wir Einblendungen und Klicks. Gegen Mehrfachzählung merken wir uns für 30 Minuten einen Prüfwert deiner IP-Adresse. Die Firma sieht nur die Gesamtzahlen.',
            'Rechtsgrundlage für Konto, Abrechnungen, Auslesen und Kauf ist' => 'Rechtsgrundlage für Konto, Abrechnungen und Auslesen ist',
            'für den Schutz vor Missbrauch Art. 6 Abs. 1 Buchst. f DSGVO (unser berechtigtes Interesse an einem sicheren Betrieb) und für die Aufbewahrung von Bestelldaten Art. 6 Abs. 1 Buchst. c DSGVO.' => 'für den Schutz vor Missbrauch und für die Werbung Art. 6 Abs. 1 Buchst. f DSGVO (unser berechtigtes Interesse an einem sicheren Betrieb und daran, das kostenlose Angebot zu bezahlen).',
        ),
        'app-store' => array(
            '<p>Kostenlos und ohne Werbung in der App. Entwickelt von OneBerlinMedia.</p>' => '<p>Kostenlos. Entwickelt von OneBerlinMedia.</p>',
            '<h2>Zählerheld</h2><p>OneBerlinMedia<br>Werkzeuge · Kostenlos · Ohne Werbung</p>' => '<h2>Zählerheld</h2><p>OneBerlinMedia<br>Werkzeuge · Kostenlos · Enthält Werbung</p>',
        ),
    );
    foreach ($all as $path => $texts) {
        $p = get_page_by_path($path); if (!$p) continue;
        $new = strtr($p->post_content, $texts);
        if ($new !== $p->post_content) {
            wp_save_post_revision($p->ID);
            // Direkt schreiben: wp_update_post würde ohne angemeldeten Verwalter Stile und Skripte der Seite entfernen.
            $wpdb->update($wpdb->posts, array('post_content' => $new, 'post_modified' => current_time('mysql'), 'post_modified_gmt' => current_time('mysql', true)), array('ID' => $p->ID, 'post_content' => $p->post_content));
        }
        $seo = (string) get_post_meta($p->ID, 'advanced_seo_description', true);
        if ($path === 'app-store' && strpos($seo, 'Kostenlos und ohne Werbung in der App, von') !== false) update_post_meta($p->ID, 'advanced_seo_description', str_replace('Kostenlos und ohne Werbung in der App, von', 'Kostenlos, von', $seo));
        clean_post_cache($p->ID);
    }
}
