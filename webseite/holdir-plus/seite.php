<?php // Seite „HolDir Plus“ und die Hinweise bei Anzeigen und Immobilien.
if (!defined('ABSPATH')) exit;

function hdp_price() { $p = wc_get_product((int) get_option('hdp_product')); return $p ? html_entity_decode(wp_strip_all_tags(wc_price(wc_get_price_to_display($p)))) : ''; }
function hdp_times($n) { return $n === 1 ? 'noch 1-mal frei' : ($n ? "noch $n-mal frei" : 'aufgebraucht'); }

add_action('template_redirect', function () {
    if (!hdp_test() || !isset($_POST['hdp_test']) || !is_user_logged_in() || !wp_verify_nonce(sanitize_text_field(wp_unslash($_POST['_hdp'] ?? '')), 'hdp_test')) return;
    update_user_meta(get_current_user_id(), 'hdp_until', hdp_active(get_current_user_id()) ? 0 : time() + HDP_DAYS * DAY_IN_SECONDS);
    wp_safe_redirect(hdp_url()); exit;
});

add_action('wp_enqueue_scripts', function () {
    $p = get_post(); if (!is_singular() || !$p || !preg_match('/\[(holdir_plus|obi_|obm_)/', $p->post_content)) return;
    wp_enqueue_style('holdir-plus', plugins_url('plus.css', __FILE__), array(), '1.1.1');
});

// Platzhalter erst ganz am Ende füllen, damit niemand Werbung mitten in die Seite setzt.
add_shortcode('holdir_plus', function () { return doing_filter('the_content') ? '<div id="hdp-platz"></div>' : hdp_page_html(); });
add_filter('the_content', function ($c) { return strpos($c, '<div id="hdp-platz"></div>') === false ? $c : str_replace('<div id="hdp-platz"></div>', hdp_page_html(), $c); }, PHP_INT_MAX);
/** Was die Leistungen aus Plus einzeln kosten würden, aus den aktuellen Preisen. */
function hdp_single() {
    $top = is_callable(array('OBM', 'opt')) ? (float) str_replace(',', '.', (string) OBM::opt('top30_preis')) : 0; $t = is_callable(array('OBI', 'tarife')) ? OBI::tarife() : array();
    $immo = (float) ($t['premium']['preis'] ?? 0); return $top && $immo ? array($top, $immo, HDP_QUOTA['plus:top'] * $top + HDP_QUOTA['plus:immo'] * $immo) : null;
}
function hdp_euro($x) { return number_format($x, 2, ',', '.') . ' €'; }
function hdp_buy_url() { return is_user_logged_in() ? add_query_arg('add-to-cart', (int) get_option('hdp_product'), wc_get_checkout_url()) : add_query_arg('hdp', 1, wc_get_page_permalink('myaccount')); }

// Nach dem Anmelden geht es gleich mit HolDir Plus an der Kasse weiter.
add_action('template_redirect', function () { if (isset($_GET['hdp']) && !is_user_logged_in() && !headers_sent()) setcookie('hdp_buy', '1', time() + 1800, '/', '', is_ssl(), true); });
foreach (array('woocommerce_login_redirect', 'woocommerce_registration_redirect') as $h) add_filter($h, function ($to) {
    if (empty($_COOKIE['hdp_buy'])) return $to;
    setcookie('hdp_buy', '', time() - 3600, '/', '', is_ssl(), true);
    return add_query_arg('add-to-cart', (int) get_option('hdp_product'), wc_get_checkout_url());
}, 99);

// Im Kundenkonto steht der eigene Stand.
add_action('woocommerce_account_dashboard', function () {
    if (!hdp_url()) return; $uid = get_current_user_id(); $on = hdp_active($uid); $l = hdp_left($uid);
    echo '<div style="border:1px solid #ddd;border-left:5px solid #d00000;border-radius:12px;padding:18px 20px;margin:20px 0"><strong style="font-size:18px">HolDir Plus</strong><p style="margin:6px 0 10px">' . esc_html($on ? 'Aktiv bis ' . wp_date('d.m.Y', hdp_until($uid)) . '. Top-Anzeigen: ' . hdp_times($l['plus:top']) . '. Immobilien-Premium: ' . hdp_times($l['plus:immo']) . '.' : 'Ein Jahr ohne Werbung, mit Top-Anzeigen und Immobilien-Premium für ' . hdp_price() . '.') . '</p><a href="' . esc_url(hdp_url()) . '">' . ($on ? 'Vorteile ansehen' : 'HolDir Plus kennenlernen') . '</a></div>';
});

function hdp_page_html() {
    if (!hdp_ready()) return '';
    nocache_headers();
    $uid = get_current_user_id(); $on = hdp_active($uid); $left = $uid ? hdp_left($uid) : array(); $p = wc_get_product((int) get_option('hdp_product')); $sale = $p && $p->get_status() === 'publish'; $sum = hdp_single();
    $link = function ($path) { $x = get_page_by_path($path); return $x ? get_permalink($x) : ''; };
    $icon = function ($d) { return '<svg viewBox="0 0 24 24" width="30" height="30" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' . $d . '</svg>'; };
    $cta = $on ? '<p class="hdp-on">Dein HolDir Plus läuft bis ' . esc_html(wp_date('d.m.Y', hdp_until($uid))) . '.</p>' : ($sale ? '<a class="hdp-btn" href="' . esc_url(hdp_buy_url()) . '">HolDir Plus holen</a>' : '');
    $perks = array(
        array('<circle cx="12" cy="12" r="9"/><path d="M5.7 5.7l12.6 12.6"/>', 'Keine Werbung', 'Auf unserer Webseite und in der App Zählerheld verschwinden die Werbebanner, solange du angemeldet bist.', 'zaehlerheld', 'Zählerheld ansehen'),
        array('<path d="M12 19V5M6 11l6-6 6 6"/>', '3 Top-Anzeigen', 'Deine Anzeige steht bei HolDirGebraucht ganz oben, auf Wunsch 30 Tage lang.' . ($sum ? ' Einzeln kostet das ' . hdp_euro($sum[0]) . ' je Anzeige.' : ''), 'markt', 'Zu HolDirGebraucht'),
        array('<path d="M4 11l8-7 8 7M6 9.5V20h12V9.5M10 20v-6h4v6"/>', '1 Immobilien-Premium', 'Dein Objekt ist 90 Tage online, hervorgehoben und mit bis zu 8 Fotos.' . ($sum ? ' Einzeln kostet das ' . hdp_euro($sum[1]) . '.' : ''), 'immobilien', 'Zu HolDirImmo'),
    );
    $rows = array(array('Werbung', 'ja', 'keine'), array('Top-Anzeigen bei HolDirGebraucht', '1 im Jahr, 7 Tage', '3 weitere, bis 30 Tage'), array('Premium bei HolDirImmo', '1 Objekt im Jahr', '1 weiteres Objekt'), array('Rundumheld für 1 Windows-PC', 'enthalten', 'enthalten'), array('Nebenkosten auslesen mit Zählerheld', 'enthalten', 'enthalten'), array('Preis', '0 €', hdp_price() . ' im Jahr'));
    $faq = array(
        'Verlängert sich HolDir Plus von selbst?' => 'Nein. Du zahlst einmal, und nach einem Jahr ist Schluss. Du musst nichts kündigen. Wenn du weitermachen möchtest, holst du es neu.',
        'Wie löse ich eine Top-Anzeige oder Premium ein?' => 'Wähle bei deiner Anzeige oder deinem Objekt wie gewohnt Top-Anzeige oder Premium. An der Kasse steht dann 0,00 €.',
        'Was passiert, wenn ich mehr brauche?' => 'Dann buchst du einzeln zum normalen Preis dazu.',
        'Wo sehe ich, was noch frei ist?' => 'Auf dieser Seite und in deinem Kundenkonto, sobald du angemeldet bist.',
        'Gilt HolDir Plus auch für Makler und Händler?' => 'HolDir Plus ist für Privatkunden gedacht. Für Makler, Händler und Werbekunden gibt es eigene Pakete auf der Seite Abos.',
    );
    ob_start(); ?>
<div class="hdp">
  <section class="hdp-top"><div><h1>HolDir Plus</h1><p>Ein Jahr lang keine Werbung. Dazu stehen deine Anzeigen ganz oben, und dein Immobilien-Angebot fällt auf.</p><?php echo $cta; // phpcs:ignore ?><p class="hdp-small">Einmal zahlen. Endet nach einem Jahr von selbst.</p></div>
    <div class="hdp-price"><strong><?php echo esc_html(hdp_price()); ?></strong><span>für 1 Jahr, inkl. Umsatzsteuer</span><?php if ($sum) : ?><p>Einzeln gebucht kosten die Top-Anzeigen und Premium zusammen bis zu <?php echo esc_html(hdp_euro($sum[2])); ?>.</p><?php endif; ?></div></section>
  <?php if (hdp_test() && $uid) : ?><form method="post" class="hdp-test"><?php wp_nonce_field('hdp_test', '_hdp'); ?><button name="hdp_test" value="1"><?php echo $on ? 'Test: Plus ausschalten' : 'Test: Plus ohne Bezahlung einschalten'; ?></button><small>Diesen Knopf gibt es nur auf der Testkopie.</small></form><?php endif; ?>
  <?php if ($uid) : ?><section class="hdp-box"><h2>Dein Stand</h2><ul><?php foreach (array_merge(array('free:top' => 'Kostenlose Top-Anzeige für 7 Tage', 'free:immo' => 'Kostenloses Immobilien-Premium'), $on ? array('plus:top' => 'Top-Anzeigen aus HolDir Plus', 'plus:immo' => 'Immobilien-Premium aus HolDir Plus') : array()) as $k => $n) echo '<li><span>' . esc_html($n) . '</span><strong>' . esc_html(hdp_times($left[$k])) . '</strong></li>'; ?></ul><p class="hdp-small">Gezählt werden die letzten zwölf Monate.</p></section><?php endif; ?>
  <section><h2>Das ist drin</h2><div class="hdp-perks"><?php foreach ($perks as $x) echo '<article>' . $icon($x[0]) . '<h3>' . esc_html($x[1]) . '</h3><p>' . esc_html($x[2]) . '</p>' . ($link($x[3]) ? '<a href="' . esc_url($link($x[3])) . '">' . esc_html($x[4]) . '</a>' : '') . '</article>'; // phpcs:ignore ?></div></section>
  <section><h2>Kostenlos oder mit Plus</h2><table class="hdp-table"><thead><tr><th scope="col">Leistung</th><th scope="col">Kostenlos</th><th scope="col">HolDir Plus</th></tr></thead><tbody><?php foreach ($rows as $r) echo '<tr><th scope="row">' . esc_html($r[0]) . '</th><td>' . esc_html($r[1]) . '</td><td>' . esc_html($r[2]) . '</td></tr>'; ?></tbody></table></section>
  <section><h2>So kommst du zu Plus</h2><ol class="hdp-steps"><li><strong>Anmelden</strong><span>Mit deinem Kundenkonto. Neu hier? Du legst es dabei an.</span></li><li><strong>Bezahlen</strong><span>Einmal <?php echo esc_html(hdp_price()); ?> an unserer Kasse.</span></li><li><strong>Nutzen</strong><span>Nach der Zahlung ist die Werbung weg, und deine Leistungen sind frei.</span></li></ol></section>
  <section><h2>Häufige Fragen</h2><div class="hdp-faq"><?php foreach ($faq as $q => $t) echo '<details><summary>' . esc_html($q) . '</summary><p>' . esc_html($t) . '</p></details>'; ?></div></section>
  <section class="hdp-end"><h2><?php echo $on ? 'Danke, dass du dabei bist' : 'Ein Jahr HolDir Plus für ' . esc_html(hdp_price()); ?></h2><?php echo $cta; // phpcs:ignore ?><p class="hdp-small"><?php if ($link('agb-widerrufsbelehrung')) echo '<a href="' . esc_url($link('agb-widerrufsbelehrung')) . '">AGB und Widerrufsbelehrung</a>'; if ($link('abos')) echo ' <a href="' . esc_url($link('abos')) . '">Alle Abos</a>'; ?></p></section>
</div><?php
    return preg_replace('/\s*\n\s*/', '', ob_get_clean());
}

// Bei Anzeigen und Immobilien steht, was gerade nichts kostet.
add_filter('do_shortcode_tag', function ($html, $tag) {
    if (!is_string($html) || !hdp_ready() || !in_array($tag, array('obm_meine_anzeigen', 'obi_tarife', 'obi_einstellen'), true)) return $html;
    $uid = get_current_user_id(); $left = $uid ? hdp_left($uid) : array('free:top' => 1, 'free:immo' => 1, 'plus:top' => 0, 'plus:immo' => 0); $more = hdp_url() ? ' <a href="' . esc_url(hdp_url()) . '">Mehr zu HolDir Plus</a>' : '';
    if ($tag === 'obm_meine_anzeigen') {
        if (!$uid) return $html;
        if ($left['free:top'] + $left['plus:top'] > 0) $html = preg_replace('/(Top 7 Tage · )[\d.,]+ €/u', '$1kostenlos', $html);
        if ($left['plus:top'] > 0) $html = preg_replace('/(Top 30 Tage · )[\d.,]+ €/u', '$1kostenlos', $html);
        $text = $left['plus:top'] > 0 ? 'Top-Anzeigen aus HolDir Plus: ' . hdp_times($left['plus:top']) . '.' . ($left['free:top'] ? ' Dazu kommt eine kostenlose Top-Anzeige für 7 Tage.' : '') : ($left['free:top'] ? 'Eine Top-Anzeige für 7 Tage ist im Jahr kostenlos.' : 'Deine kostenlose Top-Anzeige für dieses Jahr ist aufgebraucht.');
        return '<p class="hdp-hint">' . esc_html($text) . $more . '</p>' . $html;
    }
    $n = $left['free:immo'] + $left['plus:immo'];
    if ($n > 0) $html = preg_replace('~(<strong>Premium</strong><span class="obi-tp">)[^<]*~u', '$1Kostenlos', $html, 1);
    return '<p class="hdp-hint">' . esc_html($n > 1 ? "Premium ist für dich noch $n-mal kostenlos." : ($n ? 'Premium ist für Privatanbieter einmal im Jahr kostenlos.' : 'Dein kostenloses Premium für dieses Jahr ist aufgebraucht.')) . $more . '</p>' . $html;
}, 20, 2);

// Mit dem Menüpunkt HolDir Plus bleibt das Hauptmenü am Computer in einer Zeile.
add_action('wp_head', function () { echo '<style>@media(min-width:1000px){header nav.primary-menu ul:has(a[href$="/holdir-plus/"]){column-gap:9px!important;row-gap:4px!important}}@media(min-width:1200px){header nav.primary-menu ul:has(a[href$="/holdir-plus/"]) a{font-size:min(1.08vw,13.8px)!important}}</style>'; }, 99);
