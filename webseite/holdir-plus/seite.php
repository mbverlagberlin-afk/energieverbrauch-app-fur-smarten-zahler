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
    wp_enqueue_style('holdir-plus', plugins_url('plus.css', __FILE__), array(), '1.0.0');
});

// Platzhalter erst ganz am Ende füllen, damit niemand Werbung mitten in die Seite setzt.
add_shortcode('holdir_plus', function () { return doing_filter('the_content') ? '<div id="hdp-platz"></div>' : hdp_page_html(); });
add_filter('the_content', function ($c) { return strpos($c, '<div id="hdp-platz"></div>') === false ? $c : str_replace('<div id="hdp-platz"></div>', hdp_page_html(), $c); }, PHP_INT_MAX);
function hdp_page_html() {
    if (!hdp_ready()) return '';
    nocache_headers();
    $uid = get_current_user_id(); $on = hdp_active($uid); $left = $uid ? hdp_left($uid) : array(); $p = wc_get_product((int) get_option('hdp_product'));
    $sale = $p && $p->get_status() === 'publish'; $buy = add_query_arg('add-to-cart', (int) get_option('hdp_product'), wc_get_checkout_url());
    $link = function ($path) { $x = get_page_by_path($path); return $x ? get_permalink($x) : ''; };
    ob_start(); ?>
<div class="hdp">
  <section class="hdp-top"><h1>HolDir Plus</h1><p>Ein Paket für alles, was du bei uns privat nutzt. Ein Jahr lang, ohne Werbung und ohne Kündigung.</p>
    <?php if ($on) : ?><p class="hdp-on">Dein HolDir Plus läuft bis <?php echo esc_html(wp_date('d.m.Y', hdp_until($uid))); ?>.</p>
    <?php elseif ($sale) : ?><p class="hdp-price"><strong><?php echo esc_html(hdp_price()); ?></strong> für 1 Jahr</p>
      <a class="hdp-btn" href="<?php echo esc_url($uid ? $buy : wc_get_page_permalink('myaccount')); ?>"><?php echo $uid ? 'HolDir Plus holen' : 'Anmelden und holen'; ?></a><p class="hdp-small">Inkl. gesetzlicher Umsatzsteuer. Du zahlst einmal, das Paket endet nach einem Jahr von selbst.</p><?php endif; ?>
    <?php if (hdp_test() && $uid) : ?><form method="post" class="hdp-test"><?php wp_nonce_field('hdp_test', '_hdp'); ?><button name="hdp_test" value="1"><?php echo $on ? 'Test: Plus ausschalten' : 'Test: Plus ohne Bezahlung einschalten'; ?></button><small>Diesen Knopf gibt es nur auf der Testkopie.</small></form><?php endif; ?>
  </section>
  <div class="hdp-scroll"><table class="hdp-table"><thead><tr><th scope="col">Leistung</th><th scope="col">Kostenlos für alle</th><th scope="col">Mit HolDir Plus</th></tr></thead><tbody>
    <tr><th scope="row">Werbung auf der Webseite und in Zählerheld</th><td>ja</td><td>keine</td></tr>
    <tr><th scope="row">Top-Anzeige bei HolDirGebraucht</th><td>1 im Jahr für 7 Tage</td><td>3 weitere, auch für 30 Tage</td></tr>
    <tr><th scope="row">Premium bei HolDirImmo, 90 Tage</th><td>1 Objekt im Jahr</td><td>1 weiteres Objekt</td></tr>
    <tr><th scope="row">Rundumheld für 1 Windows-PC</th><td>enthalten</td><td>enthalten</td></tr>
    <tr><th scope="row">Nebenkosten auslesen mit Zählerheld</th><td>enthalten</td><td>enthalten</td></tr>
  </tbody></table></div>
  <?php if ($uid) : ?><section class="hdp-box"><h2>Dein Stand</h2><ul>
    <li><span>Top-Anzeige für 7 Tage, für alle</span><strong><?php echo esc_html(hdp_times($left['free:top'])); ?></strong></li>
    <li><span>Immobilien-Premium, für alle</span><strong><?php echo esc_html(hdp_times($left['free:immo'])); ?></strong></li>
    <?php if ($on) : ?><li><span>Top-Anzeigen aus HolDir Plus</span><strong><?php echo esc_html(hdp_times($left['plus:top'])); ?></strong></li><li><span>Immobilien-Premium aus HolDir Plus</span><strong><?php echo esc_html(hdp_times($left['plus:immo'])); ?></strong></li><?php endif; ?>
  </ul><p class="hdp-small">Gezählt werden die letzten zwölf Monate.</p></section><?php endif; ?>
  <section class="hdp-box"><h2>So löst du es ein</h2><p>Wähle bei deiner Anzeige oder deinem Objekt wie gewohnt Top-Anzeige oder Premium. An der Kasse steht dann 0,00 €. Wer mehr braucht, bucht einzeln zum normalen Preis dazu.</p>
    <p class="hdp-links"><?php foreach (array('markt/meine-anzeigen' => 'Meine Anzeigen', 'immobilien/tarife' => 'Immobilien-Tarife', 'software/onepc-guard' => 'Rundumheld', 'zaehlerheld' => 'Zählerheld') as $path => $name) if ($link($path)) echo '<a href="' . esc_url($link($path)) . '">' . esc_html($name) . '</a>'; ?></p>
    <p class="hdp-small">Für Makler, Händler und Werbekunden gelten eigene Pakete.</p></section>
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
