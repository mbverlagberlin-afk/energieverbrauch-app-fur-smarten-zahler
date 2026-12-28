<?php // „Zahl, was du willst“ für die gesamte Software. Shortcode [software_beitrag]. Bezahlt wird über die normale Kasse.
if (!defined('ABSPATH')) exit;

const HDP_BEITRAG = array(3, 5, 10, 20);
const HDP_BEITRAG_MIN = 1;
const HDP_BEITRAG_MAX = 500;

/** Verstecktes Produkt für die Kasse. Den Betrag bestimmt immer der Kunde. */
add_action('init', function () {
    if (get_option('hdp_beitrag') || !hdp_ready() || !add_option('hdp_beitrag', 'neu')) return;
    $p = new WC_Product_Simple();
    $p->set_name('Freiwillige Unterstützung für unsere Software'); $p->set_regular_price('5'); $p->set_virtual(true); $p->set_sold_individually(true); $p->set_catalog_visibility('hidden'); $p->set_reviews_allowed(false);
    $p->set_short_description('Einmaliger Betrag deiner Wahl für die Entwicklung unserer Software. Die Programme sind auch ohne Zahlung mit allen Funktionen nutzbar.');
    update_option('hdp_beitrag', $p->save());
}, 40);
function hdp_beitrag_id() { return (int) get_option('hdp_beitrag'); }

/** „7,50“, „7.5“ oder „7,50 €“ in eine Zahl. Außerhalb der Grenzen oder unverständlich: 0. */
function hdp_beitrag_zahl($text) {
    $t = preg_replace('/[\s€]|\x{00A0}/u', '', (string) $text);
    if (!is_string($t) || !preg_match('/^\d{1,3}([.,]\d{1,2})?$/', $t)) return 0;
    $x = round((float) str_replace(',', '.', $t), 2);
    return $x >= HDP_BEITRAG_MIN && $x <= HDP_BEITRAG_MAX ? $x : 0;
}

add_action('template_redirect', function () {
    if (!hdp_ready()) return;
    // Der Schlüssel für OnePC-App und HolDir Plus kostet nichts und läuft weiter über die Kasse.
    if (isset($_GET['rundumheld_schluessel'])) {
        nocache_headers(); $q = get_page_by_path('onepc-guard', OBJECT, 'product');
        wp_safe_redirect($q ? add_query_arg('add-to-cart', $q->ID, wc_get_checkout_url()) : home_url('/software/onepc-guard/')); exit;
    }
    // Rundumheld steht nicht mehr im Shop. Alte Links führen zur Software-Seite.
    if (is_product() && empty($_REQUEST['add-to-cart'])) {
        $p = wc_get_product(get_queried_object_id());
        if ($p && $p->get_id() === hdp_beitrag_id()) { wp_safe_redirect(home_url('/software/#unterstuetzen')); exit; }
        if (hdp_pc($p)) { wp_safe_redirect(home_url('/software/onepc-guard/')); exit; }
    }
    if (!isset($_POST['software_beitrag'])) return;
    $eigen = trim(sanitize_text_field(wp_unslash($_POST['eigener'] ?? '')));
    $x = hdp_beitrag_zahl($eigen !== '' ? $eigen : sanitize_text_field(wp_unslash($_POST['betrag'] ?? '')));
    if (!$x || !WC()->cart) { wp_safe_redirect(add_query_arg('betrag', 'falsch', home_url('/software/')) . '#unterstuetzen'); exit; }
    foreach (WC()->cart->get_cart() as $key => $item) if ((int) $item['product_id'] === hdp_beitrag_id()) WC()->cart->remove_cart_item($key);
    $ok = WC()->cart->add_to_cart(hdp_beitrag_id(), 1, 0, array(), array('hdp_beitrag' => $x));
    wp_safe_redirect($ok ? wc_get_checkout_url() : wc_get_cart_url()); exit;
}, 5);

/** Ohne gewählten Betrag kommt nichts in den Warenkorb, etwa über einen fremden Link. */
add_filter('woocommerce_add_to_cart_validation', function ($ok, $id) { return (int) $id === hdp_beitrag_id() && hdp_beitrag_id() ? false : $ok; }, 10, 2);
add_action('woocommerce_before_calculate_totals', function ($cart) {
    foreach ($cart->get_cart() as $item) if (!empty($item['hdp_beitrag'])) $item['data']->set_price($item['hdp_beitrag']);
}, 30);

/** Zeigt dem Kunden nach einem falschen Betrag den Hinweis, auch wenn die Seite aus dem Zwischenspeicher kommt. */
function hdp_beitrag_html() {
    if (!hdp_ready() || !hdp_beitrag_id()) return '';
    static $n = 0; $n++;
    $wahl = '';
    foreach (HDP_BEITRAG as $x) $wahl .= '<label><input type="radio" name="betrag" value="' . $x . '"' . ($x === 5 ? ' checked' : '') . '><span>' . $x . ' €</span></label>';
    $css = $n > 1 ? '' : '<style>.rhb{background:#111;color:#fff;border-radius:18px;padding:clamp(24px,4vw,44px);display:grid;grid-template-columns:1fr 1fr;gap:32px 48px;align-items:center;font-size:17px;line-height:1.6;scroll-margin-top:24px;text-align:left}.rhb *{box-sizing:border-box}.rhb :is(h2,p,fieldset,legend){margin:0;padding:0;border:0}'
        . '.rhb h2:not(#x){color:#fff!important;font-size:clamp(28px,3.4vw,40px);line-height:1.1;margin:0 0 14px}.rhb p:not(#x){color:#ddd!important;font-size:17px}.rhb p.rhb-k:not(#x){font-size:14px;color:#c8c8c8!important}.rhb .rhb-t{display:grid;gap:14px}.rhb form{display:grid;gap:14px;background:#fff;color:#111;border-radius:14px;padding:24px;margin:0}'
        . '.rhb legend{font-weight:700;margin-bottom:10px}.rhb .rhb-w{display:grid;grid-template-columns:repeat(4,1fr);gap:8px}.rhb .rhb-w label{position:relative;display:block;margin:0}.rhb .rhb-w input{position:absolute;inset:0;width:100%;height:100%;opacity:0;margin:0;cursor:pointer}.rhb .rhb-w span{display:grid;place-items:center;min-height:52px;border:2px solid #ccc;border-radius:10px;font-weight:700;color:#111;white-space:nowrap}'
        . '.rhb .rhb-w input:checked+span{border-color:#d00000;background:#fff1f1}.rhb .rhb-w input:focus-visible+span{outline:3px solid #111;outline-offset:2px}.rhb .rhb-e{display:grid;gap:6px;font-weight:700}.rhb .rhb-e input{width:100%;min-height:50px;font:inherit;font-weight:400;border:2px solid #ccc;border-radius:10px;padding:8px 14px;background:#fff;color:#111}'
        . '.rhb button{min-height:54px;border:0;border-radius:999px;background:#d00000;color:#fff;font:inherit;font-weight:700;cursor:pointer;padding:0 24px}.rhb button:hover{background:#a80000}.rhb button:focus-visible{outline:3px solid #111;outline-offset:2px}.rhb .rhb-f{background:#fff1f1;border-left:4px solid #d00000;color:#111;padding:10px 12px}.rhb .rhb-f[hidden]{display:none}@media(max-width:800px){.rhb{grid-template-columns:1fr}.rhb form{padding:20px 16px}}</style>';
    return $css . '<div class="rhb"' . ($n === 1 ? ' id="unterstuetzen"' : '') . '><div class="rhb-t"><h2>Zahl, was du willst</h2><p>Unsere Software ist kostenlos, mit allen Funktionen. Gefällt sie dir? Dann unterstütze die Entwicklung mit einem Betrag deiner Wahl.</p><p>Einmalig und freiwillig, kein Abo.</p><p class="rhb-k">Du unterstützt damit OneBerlinMedia als Unternehmen. Eine Spendenbescheinigung fürs Finanzamt können wir nicht ausstellen.</p></div>'
        . '<form method="post" action="' . esc_url(home_url('/software/')) . '"><input type="hidden" name="software_beitrag" value="1"><div class="rhb-f" role="alert" hidden>Bitte gib einen Betrag zwischen ' . HDP_BEITRAG_MIN . ' und ' . HDP_BEITRAG_MAX . ' € ein.</div><fieldset><legend>Betrag wählen</legend><div class="rhb-w">' . $wahl . '</div></fieldset>'
        . '<label class="rhb-e">Oder eigener Betrag in Euro<input type="text" name="eigener" inputmode="decimal" autocomplete="off" maxlength="9" placeholder="zum Beispiel 7,50"></label><button type="submit">Weiter zur Bezahlung</button></form></div>'
        . ($n > 1 ? '' : '<script>if(/[?&]betrag=falsch/.test(location.search))document.querySelector(".rhb-f").hidden=false</script>');
}
add_shortcode('software_beitrag', function () { return doing_filter('the_content') ? '<div id="rhb-platz"></div>' : hdp_beitrag_html(); });
add_filter('the_content', function ($c) { return strpos($c, '<div id="rhb-platz"></div>') === false ? $c : preg_replace_callback('~<div id="rhb-platz"></div>~', 'hdp_beitrag_html', $c); }, PHP_INT_MAX);
