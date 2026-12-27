<?php // Trägt HolDir Plus einmalig auf der Seite „Abos“ ein. Der alte Stand bleibt als Revision erhalten.
if (!defined('ABSPATH')) exit;

add_action('init', function () {
    if (get_option('hdp_abos') || !hdp_url()) return;
    update_option('hdp_abos', 1);
    $p = get_page_by_path('abos'); if (!$p) return;
    $card = '<section class="ab-s" id="holdir-plus"><h2>HolDir Plus: alles für Privatkunden</h2><p>Ein Paket statt vieler Einzelpreise. Es endet nach einem Jahr von selbst.</p><div class="ab-g">' . "\n"
        . '<div class="ab-c ab-hot"><h3>HolDir Plus</h3><p class="ab-p"><strong>29,99 €</strong> für 1 Jahr</p><ul><li>Keine Werbung auf der Webseite und in Zählerheld</li><li>3 Top-Anzeigen bei HolDirGebraucht, für 7 oder 30 Tage</li><li>1 Objekt mit Premium bei HolDirImmo</li></ul><div class="ab-bs"><a class="ab-b" href="/holdir-plus/">HolDir Plus ansehen</a></div></div>' . "\n"
        . '<div class="ab-c"><h3>Kostenlos für alle</h3><p class="ab-p"><strong>0 €</strong> mit Werbung</p><ul><li>Rundumheld für 1 Windows-PC</li><li>1 Top-Anzeige im Jahr für 7 Tage</li><li>1 Objekt mit Premium im Jahr</li><li>Nebenkosten auslesen mit Zählerheld</li></ul><div class="ab-bs"><a class="ab-b ab-b2" href="/holdir-plus/">Vergleichen</a></div></div>' . "\n</div></section>\n";
    $new = str_replace(array(
        '<a href="#holdirimmo">HolDirImmo</a>', '<section class="ab-s" id="holdirimmo">', '<li>Premium: 24,90 € für 90 Tage</li>',
        '<h2>Rundumheld: Jahreslizenz</h2>', '<h3>Jahreslizenz</h3><p class="ab-p"><strong>9,99 €</strong> im Jahr für 1 PC</p>', '<li>14 Tage kostenlos testen</li></ul><div class="ab-bs"><a class="ab-b" href="/shop/onepc-guard/">Jahreslizenz kaufen</a>',
        'Bei HolDirGebraucht buchst du auf Wunsch eine Top-Anzeige: 4,99 € für 7 Tage',
    ), array(
        '<a href="#holdir-plus">HolDir Plus</a><a href="#holdirimmo">HolDirImmo</a>', $card . '<section class="ab-s" id="holdirimmo">', '<li>Premium: 24,90 € für 90 Tage, 1 Objekt im Jahr kostenlos</li>',
        '<h2>Rundumheld: kostenlos</h2>', '<h3>Lizenz für 1 PC</h3><p class="ab-p"><strong>0 €</strong> für 1 Jahr, danach wieder kostenlos</p>', '<li>In den ersten 14 Tagen ohne Lizenz nutzbar</li></ul><div class="ab-bs"><a class="ab-b" href="/shop/onepc-guard/">Kostenlose Lizenz holen</a>',
        'Bei HolDirGebraucht ist eine Top-Anzeige für 7 Tage im Jahr kostenlos. Weitere kosten 4,99 € für 7 Tage',
    ), $p->post_content);
    if ($new === $p->post_content) return;
    wp_save_post_revision($p->ID);
    global $wpdb; $wpdb->update($wpdb->posts, array('post_content' => $new, 'post_modified' => current_time('mysql'), 'post_modified_gmt' => current_time('mysql', true)), array('ID' => $p->ID)); clean_post_cache($p->ID);
}, 30);
