<?php // Einmalig: Empfehlungslinks in den Werbehinweisen der Datenschutzseiten nennen. Ersetzt nur genau diese Sätze und legt vorher eine Fassung zum Zurückholen an.
if (!defined('ABSPATH')) exit;
function zhk_page_texts() {
    global $wpdb;
    $du = ' Nutzt du so ein Angebot, können wir dafür eine Vergütung oder einen Vorteil vom Anbieter erhalten. Nach dem Tippen auf das Banner öffnet sich dessen Seite, dort gelten seine Datenschutzhinweise.';
    $app = array('Werbebanner für unsere eigenen Angebote oder für Firmen, die direkt bei uns gebucht haben.' => 'Werbebanner für unsere eigenen Angebote, für Firmen, die direkt bei uns gebucht haben, oder mit Empfehlungslinks zu anderen Anbietern.' . $du);
    $all = array(
        'app-store/zaehlerheld-datenschutz-2' => $app + array('Werbung für unsere eigenen Angebote und für Firmen, die direkt bei uns gebucht haben.' => 'Werbung für unsere eigenen Angebote, für Firmen, die direkt bei uns gebucht haben, und Empfehlungslinks zu anderen Anbietern.' . $du),
        'app-store/schuldenblick-datenschutz' => str_replace('Nutzt du', 'Nutzen Sie', $app),
        'app-store/zechkumpel-datenschutz' => $app,
        'app-store/oneclean/datenschutz' => $app,
        'datenschutz' => $app,
        'testmagazin/zaehlerheld-ratgeber' => array('Werbebanner, eigene und von Firmen, die direkt bei uns gebucht haben.' => 'Werbebanner: eigene, von Firmen, die direkt bei uns gebucht haben, und Empfehlungslinks, für die wir eine Vergütung oder einen Vorteil erhalten können.'),
    );
    foreach ($all as $path => $texts) {
        $p = get_page_by_path($path); if (!$p) continue;
        $new = strtr($p->post_content, $texts);
        if ($new !== $p->post_content) {
            wp_save_post_revision($p->ID);
            // Direkt schreiben: wp_update_post würde ohne angemeldeten Verwalter Stile und Skripte der Seite entfernen.
            $wpdb->update($wpdb->posts, array('post_content' => $new, 'post_modified' => current_time('mysql'), 'post_modified_gmt' => current_time('mysql', true)), array('ID' => $p->ID, 'post_content' => $p->post_content));
        }
        clean_post_cache($p->ID);
    }
}
