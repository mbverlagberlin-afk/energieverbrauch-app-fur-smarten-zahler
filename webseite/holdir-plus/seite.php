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
    wp_enqueue_style('holdir-plus', plugins_url('plus.css', __FILE__), array(), '1.4.0');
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
/** k: p = Privat, m und y = Unternehmen für einen Monat oder ein Jahr. */
function hdp_buy_id($k) { return $k === 'm' || $k === 'y' ? hdp_firma_id($k) : (int) get_option('hdp_product'); }
function hdp_buy_url($k = 'p') { return is_user_logged_in() ? add_query_arg('add-to-cart', hdp_buy_id($k), wc_get_checkout_url()) : add_query_arg('hdp', $k, wc_get_page_permalink('myaccount')); }

// Nach dem Anmelden geht es gleich mit dem gewählten Paket an der Kasse weiter.
add_action('template_redirect', function () { if (isset($_GET['hdp']) && in_array($_GET['hdp'], array('p', 'm', 'y'), true) && !is_user_logged_in() && !headers_sent()) setcookie('hdp_buy', $_GET['hdp'], time() + 1800, '/', '', is_ssl(), true); });
foreach (array('woocommerce_login_redirect', 'woocommerce_registration_redirect') as $h) add_filter($h, function ($to) {
    if (empty($_COOKIE['hdp_buy'])) return $to;
    setcookie('hdp_buy', '', time() - 3600, '/', '', is_ssl(), true);
    return add_query_arg('add-to-cart', hdp_buy_id($_COOKIE['hdp_buy']), wc_get_checkout_url());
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
    $m = wc_get_product(hdp_firma_id('m')); $y = wc_get_product(hdp_firma_id('y')); $one = hdp_firma_single();
    $link = function ($path) { $x = get_page_by_path($path); return $x && $x->post_status === 'publish' ? get_permalink($x) : ''; };
    $list = function ($a) { return '<ul><li>' . implode('</li><li>', array_map('esc_html', $a)) . '</li></ul>'; };
    $rows = array(array('Werbung', 'ja', 'keine'), array('Top-Anzeigen bei HolDirGebraucht', '1 im Jahr, 7 Tage', '3 weitere, bis 30 Tage'), array('Premium bei HolDirImmo', '1 Objekt im Jahr', '1 weiteres Objekt'), array('Rundumheld für Windows', 'mit Werbung', 'ohne Werbung'), array('Nebenkosten auslesen mit Zählerheld', 'enthalten', 'enthalten'), array('Preis', '0 €', hdp_price() . ' im Jahr'));
    $biz = array(
        array('Deine Werbung', 'Du lädst dein Banner selbst hoch. Es erscheint auf unserer Webseite, in unserer App Zählerheld und im Windows-Programm Rundumheld.'),
        array('Radio und Streaming', 'Du lädst deinen Spot hoch. Er läuft in unserem Radioprogramm und im Streaming.'),
        array('Partner finden', 'Wir bringen dich mit Partnern zusammen, die deine Produkte bewerben. Du legst dein Partnerprogramm und die Provision selbst fest. Tracking, Berichte und unbegrenzt viele Produkte sind dabei.'),
        array('Makler Profi', 'Bis zu 50 Immobilien gleichzeitig bei HolDirImmo, alle mit Premium-Platz.'),
    );
    $faq = array(
        'Verlängert sich das Paket von selbst?' => 'Nein. Du zahlst einmal für die gewählte Laufzeit. Du musst nichts kündigen. Wenn du weitermachen möchtest, holst du es neu.',
        'Privat: Wie löse ich eine Top-Anzeige oder Premium ein?' => 'Wähle bei deiner Anzeige oder deinem Objekt wie gewohnt Top-Anzeige oder Premium. An der Kasse steht dann 0,00 €. Was noch frei ist, siehst du in deinem Kundenkonto.',
        'Privat: Wie wird Rundumheld werbefrei?' => 'Hol dir auf der Rundumheld-Seite den kostenlosen Schlüssel. Bestelle ihn mit demselben Kundenkonto wie HolDir Plus und trage ihn im Programm unter „Unterstützen“ ein.',
        'Unternehmen: Wie geht es nach dem Kauf weiter?' => 'Du lädst Banner und Spot in deinem Kundenkonto unter „Meine Werbung“ hoch. Wir prüfen das Material und schalten es frei. Die Laufzeit der Werbung beginnt mit der Freigabe.',
        'Unternehmen: Wie funktioniert das Partnerprogramm?' => 'Wir vermitteln zwischen dir und den Partnern. Verkäufer bleibst du, und du gibst die Verkäufe selbst frei. Du brauchst dafür ein kostenloses Händlerkonto. Nutze dabei dieselbe E-Mail-Adresse wie bei der Bestellung.',
        'Ich habe schon ein einzelnes Paket gebucht. Was passiert damit?' => 'Es läuft ganz normal bis zum Ende der bezahlten Zeit weiter.',
    );
    ob_start(); ?>
<div class="hdp">
  <section class="hdp-top"><h1>HolDir Plus</h1><p>Alles in einem Paket. Einmal für Privat, einmal für Unternehmen.</p></section>
  <div class="hdp-two">
    <section class="hdp-m" id="privat"><h2>Privat</h2><p class="hdp-pr"><strong><?php echo esc_html(hdp_price()); ?></strong> für 1 Jahr</p><?php echo $list(array('Keine Werbung auf der Webseite, in Zählerheld und in Rundumheld', '3 Top-Anzeigen bei HolDirGebraucht, bis 30 Tage', '1 Immobilien-Premium für 90 Tage', 'Nebenkosten auslesen mit Zählerheld')); // phpcs:ignore
      if ($sum) echo '<p class="hdp-small">Top-Anzeigen und Premium kosten einzeln bis zu ' . esc_html(hdp_euro($sum[2])) . '.</p>';
      if ($on) echo '<p class="hdp-on">Läuft bis ' . esc_html(wp_date('d.m.Y', hdp_until($uid))) . '</p>'; elseif ($sale) echo '<a class="hdp-btn" href="' . esc_url(hdp_buy_url()) . '">Privat holen</a>'; ?></section>
    <?php if ($m && $y) : ?><section class="hdp-m hdp-dark" id="unternehmen"><h2>Unternehmen</h2><p class="hdp-pr"><strong><?php echo esc_html(hdp_euro((float) $m->get_price())); ?></strong> für 1 Monat</p><p class="hdp-small">oder <?php echo esc_html(hdp_euro((float) $y->get_price())); ?> für 1 Jahr, das sind 12 Monate zum Preis von 10</p><?php echo $list(array('Banner auf der Webseite, in Zählerheld und in Rundumheld', 'Spot im Radio und im Streaming', 'Partnerprogramm: Wir vermitteln dir Werbepartner', 'Makler Profi für bis zu 50 Immobilien', 'Statistik im Kundenkonto')); // phpcs:ignore
      if ($one > (float) $m->get_price()) echo '<p class="hdp-small">Einzeln kostet das ' . esc_html(hdp_euro($one)) . ' im Monat.</p>'; ?><div class="hdp-btns"><a class="hdp-btn" href="<?php echo esc_url(hdp_buy_url('m')); ?>">1 Monat holen</a><a class="hdp-btn hdp-btn2" href="<?php echo esc_url(hdp_buy_url('y')); ?>">1 Jahr holen</a></div></section><?php endif; ?>
  </div>
  <p class="hdp-small hdp-c">Preise inkl. gesetzlicher Umsatzsteuer. Du zahlst einmal, jedes Paket endet von selbst.</p>
  <?php if (hdp_test() && $uid) : ?><form method="post" class="hdp-test"><?php wp_nonce_field('hdp_test', '_hdp'); ?><button name="hdp_test" value="1"><?php echo $on ? 'Test: Plus ausschalten' : 'Test: Plus ohne Bezahlung einschalten'; ?></button><small>Diesen Knopf gibt es nur auf der Testkopie.</small></form><?php endif; ?>
  <?php if ($uid) : ?><section class="hdp-box"><h2>Dein Stand</h2><ul><?php foreach (array_merge(array('free:top' => 'Kostenlose Top-Anzeige für 7 Tage', 'free:immo' => 'Kostenloses Immobilien-Premium'), $on ? array('plus:top' => 'Top-Anzeigen aus HolDir Plus', 'plus:immo' => 'Immobilien-Premium aus HolDir Plus') : array()) as $k => $n) echo '<li><span>' . esc_html($n) . '</span><strong>' . esc_html(hdp_times($left[$k])) . '</strong></li>'; ?></ul><p class="hdp-small">Gezählt werden die letzten zwölf Monate.</p></section><?php endif; ?>
  <section><h2>Privat: kostenlos oder mit Plus</h2><table class="hdp-table"><thead><tr><th scope="col">Leistung</th><th scope="col">Kostenlos</th><th scope="col">Mit Plus</th></tr></thead><tbody><?php foreach ($rows as $r) echo '<tr><th scope="row">' . esc_html($r[0]) . '</th><td>' . esc_html($r[1]) . '</td><td>' . esc_html($r[2]) . '</td></tr>'; ?></tbody></table></section>
  <section><h2>Unternehmen: das steckt im Paket</h2><div class="hdp-perks"><?php foreach ($biz as $x) echo '<article><h3>' . esc_html($x[0]) . '</h3><p>' . esc_html($x[1]) . '</p></article>'; ?></div></section>
  <section><h2>Häufige Fragen</h2><div class="hdp-faq"><?php foreach ($faq as $q => $t) echo '<details><summary>' . esc_html($q) . '</summary><p>' . esc_html($t) . '</p></details>'; ?></div>
  <p class="hdp-small hdp-c"><?php if ($link('agb-widerrufsbelehrung')) echo '<a href="' . esc_url($link('agb-widerrufsbelehrung')) . '">AGB und Widerrufsbelehrung</a>'; if ($link('partner-werden')) echo ' <a href="' . esc_url($link('partner-werden')) . '">Händlerkonto anlegen</a>'; ?></p></section>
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
add_action('wp_head', function () { echo '<style>@media(min-width:1000px){header nav.primary-menu ul:has(a[href$="/holdir-plus/"]){column-gap:11px!important}}@media(min-width:1200px){header nav.primary-menu ul:has(a[href$="/holdir-plus/"]) a{font-size:min(1.14vw,14.6px)!important}}</style>'; }, 99);
