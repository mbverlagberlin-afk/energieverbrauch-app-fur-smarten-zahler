<?php // Zählerheld Plus: bezahlter Zeitraum über den Shop. Er endet von selbst, nichts verlängert sich automatisch.
if (!defined('ABSPATH')) exit;
/** Name, Startpreis und Tage. Den Preis bestimmt danach das Produkt im Shop. */
const ZHK_PLUS = array('m' => array('1 Monat', '1.99', 31), 'y' => array('1 Jahr', '19.99', 366));
const ZHK_PLUS_TEXT = array('Vergleich mit dem Vorjahr und Kosten nach Jahren', 'Weitere Wohnungen', 'Verträge mit Kündigungstermin', 'Nebenkostenabrechnungen auslesen lassen', 'Zähler auf allen Geräten', 'Keine Werbung in der App');

function zhk_plus_id($k) { return (int) get_option('zhk_plus_' . $k); }
/** Konten des Betreibers: Plus ohne Bezahlung bis 31.12.2099. */
const ZHK_PLUS_OWN = array(274965654, 274965657);
function zhk_plus_until($user_id) { return in_array((int) $user_id, ZHK_PLUS_OWN, true) ? 4102401600 : (int) get_user_meta($user_id, 'zhk_plus_until', true); }
/** Ende als Datum, leer ohne Plus. Laufende Zeiträume aus HolDir Plus zählen mit. */
function zhk_plus_end($user_id) { return (string) apply_filters('zhk_plus', '', $user_id); }
function zhk_plus_price($k) {
    $p = function_exists('wc_get_product') ? wc_get_product(zhk_plus_id($k)) : null;
    return $p && $p->is_purchasable() && $p->get_price() > 0 ? html_entity_decode(wp_strip_all_tags(wc_price(wc_get_price_to_display($p)))) : '';
}
function zhk_plus_url($k) { return add_query_arg('zhk_plus', $k, get_permalink((int) get_option('zhk_page'))); }

add_filter('zhk_plus', function ($end, $id) {
    $t = zhk_plus_until($id); if ($t <= time()) return $end;
    $other = $end ? DateTime::createFromFormat('!d.m.Y', $end, wp_timezone()) : null;
    return $other && $other->getTimestamp() > $t ? $end : wp_date('d.m.Y', $t);
}, 20, 2);
add_filter('zhk_show_ads', function ($show) { return $show && !(is_user_logged_in() && zhk_plus_until(get_current_user_id()) > time() && (zhk_is_page() || wp_is_serving_rest_request())); });

add_action('init', function () {
    if (!class_exists('WC_Product_Simple') || !add_option('zhk_plus_setup', time(), '', false)) return;
    foreach (ZHK_PLUS as $k => $x) {
        $p = new WC_Product_Simple();
        $p->set_name('Zählerheld Plus – ' . $x[0]); $p->set_regular_price($x[1]); $p->set_virtual(true); $p->set_sold_individually(true); $p->set_catalog_visibility('hidden'); $p->set_status('publish');
        $p->set_short_description('Schaltet in der App Zählerheld und im Zählerheld-Konto alle Plus-Funktionen frei. Gilt ' . $x[2] . ' Tage und endet von selbst.');
        update_option('zhk_plus_' . $k, $p->save());
    }
}, 20);

function zhk_plus_paid($order_id) {
    $o = wc_get_order($order_id); if (!$o || !$o->get_customer_id() || $o->get_meta('_zhk_plus_days')) return;
    $days = 0; foreach ($o->get_items() as $i) foreach (ZHK_PLUS as $k => $x) if ((int) $i->get_product_id() === zhk_plus_id($k)) $days += $x[2] * $i->get_quantity();
    if (!$days) return;
    $o->update_meta_data('_zhk_plus_days', $days); $o->save(); $u = $o->get_customer_id();
    update_user_meta($u, 'zhk_plus_until', max(time(), zhk_plus_until($u)) + $days * DAY_IN_SECONDS);
}
function zhk_plus_undo($order_id) {
    $o = wc_get_order($order_id); $days = $o ? (int) $o->get_meta('_zhk_plus_days') : 0; if ($days <= 0) return;
    $o->update_meta_data('_zhk_plus_days', -$days); $o->save(); $u = $o->get_customer_id();
    update_user_meta($u, 'zhk_plus_until', zhk_plus_until($u) - $days * DAY_IN_SECONDS);
}
foreach (array('woocommerce_payment_complete', 'woocommerce_order_status_processing', 'woocommerce_order_status_completed') as $h) add_action($h, 'zhk_plus_paid');
foreach (array('woocommerce_order_status_refunded', 'woocommerce_order_status_cancelled') as $h) add_action($h, 'zhk_plus_undo');

// Plus gehört zu einem Konto. Ohne Anmeldung führt der Knopf erst zum Formular und danach zur Kasse.
add_filter('woocommerce_add_to_cart_validation', function ($ok, $id) {
    if (is_user_logged_in() || !in_array((int) $id, array_map('zhk_plus_id', array_keys(ZHK_PLUS)), true)) return $ok;
    wc_add_notice('Bitte melde dich zuerst in deinem Zählerheld-Konto an.', 'error'); return false;
}, 10, 2);
function zhk_plus_wish() { $k = $_POST['zhk_kauf'] ?? $_GET['kauf'] ?? ''; return is_string($k) && isset(ZHK_PLUS[$k]) ? $k : ''; } // phpcs:ignore
add_action('template_redirect', function () {
    $k = $_GET['zhk_plus'] ?? ''; if (!is_string($k) || !isset(ZHK_PLUS[$k]) || !zhk_is_page()) return; // phpcs:ignore
    nocache_headers(); $page = get_permalink((int) get_option('zhk_page'));
    if (!zhk_plus_price($k)) { wp_safe_redirect($page); exit; }
    if (!is_user_logged_in()) { wp_safe_redirect(add_query_arg('kauf', $k, $page) . '#zhk-neu'); exit; }
    $cart = WC()->cart; $ids = array_map('zhk_plus_id', array_keys(ZHK_PLUS));
    foreach ($cart->get_cart() as $key => $i) if (in_array((int) $i['product_id'], $ids, true)) $cart->remove_cart_item($key);
    wp_safe_redirect($cart->add_to_cart(zhk_plus_id($k)) ? wc_get_checkout_url() : wc_get_cart_url()); exit;
}, 2);
add_action('woocommerce_thankyou', function ($id) {
    $o = wc_get_order($id); if (!$o) return;
    foreach ($o->get_items() as $i) if (in_array((int) $i->get_product_id(), array_map('zhk_plus_id', array_keys(ZHK_PLUS)), true)) {
        echo '<p><strong>Zählerheld Plus</strong> ' . ((int) $o->get_meta('_zhk_plus_days') > 0 ? 'ist freigeschaltet.' : 'wird freigeschaltet, sobald deine Zahlung da ist.') . ' Melde dich in der App unter „Mehr“ und „Konto“ mit derselben E-Mail-Adresse an.</p>'; return;
    }
}, 5);
