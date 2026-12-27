<?php
/**
 * Plugin Name: HolDir Plus
 * Description: Zwei Pakete, eines für Privat und eines für Unternehmen (Werbung, Affiliate, Makler). Privat: ohne Werbung, dazu Top-Anzeigen und Immobilien-Premium. Gibt außerdem jedem Kunden seine kostenlosen Leistungen im Jahr und macht Rundumheld kostenlos. Verändert nur Preise im Warenkorb, freigeschaltet wird wie bisher durch OneBerlin Markt, OneBerlin Immobilien und den Lizenzserver. Shortcode [holdir_plus].
 * Version: 1.4.1
 * Author: OneBerlin Media
 * Requires PHP: 7.4
 */
if (!defined('ABSPATH')) exit;

const HDP_DAYS = 365;
/** Wie oft eine Leistung in zwölf Monaten nichts kostet. „free“ gilt für jedes Konto, „plus“ kommt für Mitglieder dazu. */
const HDP_QUOTA = array('free:top' => 1, 'free:immo' => 1, 'plus:top' => 3, 'plus:immo' => 1);

/** Testschalter gibt es nur auf der Testkopie. */
function hdp_test() { return (bool) preg_match('/staging|127\.0\.0\.1/', (string) wp_parse_url(home_url(), PHP_URL_HOST)); }
function hdp_ready() { return class_exists('WooCommerce'); }

// ---------- Einrichten ----------
register_activation_hook(__FILE__, function () {
    if (class_exists('WC_Product_Simple') && !(get_option('hdp_product') && get_post(get_option('hdp_product')))) {
        $p = new WC_Product_Simple();
        $p->set_name('HolDir Plus – 1 Jahr'); $p->set_regular_price('29.99'); $p->set_virtual(true); $p->set_sold_individually(true);
        $p->set_short_description('Ein Jahr ohne Werbung, 3 zusätzliche Top-Anzeigen und 1 zusätzliches Immobilien-Premium. Endet von selbst.');
        // Auf der echten Seite bleibt der Verkauf aus, bis ihn jemand bewusst veröffentlicht.
        $p->set_status(hdp_test() ? 'publish' : 'draft'); $p->set_catalog_visibility('hidden');
        update_option('hdp_product', $p->save());
    }
    if (!(get_option('hdp_page') && get_post(get_option('hdp_page')))) {
        $id = wp_insert_post(array('post_type' => 'page', 'post_status' => hdp_test() ? 'publish' : 'draft', 'post_title' => 'HolDir Plus', 'post_name' => 'holdir-plus', 'comment_status' => 'closed', 'post_content' => "<!-- wp:shortcode -->\n[holdir_plus]\n<!-- /wp:shortcode -->"));
        if ($id && !is_wp_error($id)) update_option('hdp_page', $id);
    }
});
function hdp_url() { $id = (int) get_option('hdp_page'); return $id && get_post_status($id) === 'publish' ? get_permalink($id) : ''; }

// ---------- Mitgliedschaft ----------
function hdp_until($user_id) { return (int) get_user_meta($user_id, 'hdp_until', true); }
function hdp_active($user_id) { return $user_id && hdp_until($user_id) > time(); }

function hdp_paid($order_id) {
    $o = wc_get_order($order_id);
    if (!$o || !$o->get_customer_id() || $o->get_meta('_hdp_done')) return;
    foreach ($o->get_items() as $i) if ((int) $i->get_product_id() === (int) get_option('hdp_product')) {
        $o->update_meta_data('_hdp_done', 1); $o->save();
        update_user_meta($o->get_customer_id(), 'hdp_until', max(time(), hdp_until($o->get_customer_id())) + HDP_DAYS * DAY_IN_SECONDS);
        return;
    }
}
function hdp_undo($order_id) {
    $o = wc_get_order($order_id);
    if (!$o || (int) $o->get_meta('_hdp_done') !== 1) return;
    $o->update_meta_data('_hdp_done', 2); $o->save();
    update_user_meta($o->get_customer_id(), 'hdp_until', hdp_until($o->get_customer_id()) - HDP_DAYS * DAY_IN_SECONDS);
}
foreach (array('woocommerce_payment_complete', 'woocommerce_order_status_processing', 'woocommerce_order_status_completed') as $h) add_action($h, 'hdp_paid');
foreach (array('woocommerce_order_status_refunded', 'woocommerce_order_status_cancelled') as $h) add_action($h, 'hdp_undo');
add_filter('woocommerce_add_to_cart_validation', function ($ok, $id) {
    if ((int) $id !== (int) get_option('hdp_product') || is_user_logged_in()) return $ok;
    wc_add_notice('Bitte melde dich zuerst an, damit HolDir Plus zu deinem Konto gehört.', 'error'); return false;
}, 10, 2);

// ---------- Kontingent ----------
/** Verbrauchte Leistungen. Stornierte und liegen gebliebene Bestellungen zählen nicht. */
function hdp_used($user_id, $skip = array()) {
    $n = array();
    foreach ((array) get_user_meta($user_id, 'hdp_used', true) as $order_id => $u) {
        if (!is_array($u) || $u['t'] < time() - HDP_DAYS * DAY_IN_SECONDS || in_array((int) $order_id, $skip, true)) continue;
        $o = wc_get_order($order_id); $s = $o ? $o->get_status() : 'trash';
        if (in_array($s, array('cancelled', 'refunded', 'failed', 'trash'), true) || (in_array($s, array('pending', 'checkout-draft'), true) && $u['t'] < time() - DAY_IN_SECONDS)) continue;
        foreach ($u['k'] as $k) $n[$k] = ($n[$k] ?? 0) + 1;
    }
    return $n;
}
function hdp_left($user_id, $skip = array()) {
    $used = hdp_used($user_id, $skip); $left = array();
    foreach (HDP_QUOTA as $k => $max) $left[$k] = strpos($k, 'plus:') === 0 && !hdp_active($user_id) ? 0 : max(0, $max - ($used[$k] ?? 0));
    return $left;
}
/** Welches Kontingent passt? Die Top-Anzeige für alle gilt 7 Tage, 30 Tage gehören zu Plus. */
function hdp_kinds($item) {
    if (!empty($item['obm_anzeige'])) return (int) ($item['obm_tage'] ?? 0) === 7 ? array('free:top', 'plus:top') : array('plus:top');
    if (!empty($item['obi_objekt']) && ($item['obi_schluessel'] ?? '') === 'premium') return array('free:immo', 'plus:immo');
    return array();
}

add_action('woocommerce_before_calculate_totals', function ($cart) {
    $uid = get_current_user_id(); if (!$uid) return;
    $s = WC()->session; $skip = $s ? array_filter(array((int) $s->get('order_awaiting_payment'), (int) $s->get('store_api_draft_order'))) : array();
    $left = hdp_left($uid, $skip);
    foreach ($cart->get_cart() as $key => $item) {
        $kinds = hdp_kinds($item); if (!$kinds) continue;
        $hit = ''; foreach ($kinds as $k) if ($left[$k] > 0) { $hit = $k; $left[$k]--; break; }
        // Immer vom echten Preis ausgehen, falls die Summe mehrmals berechnet wird.
        $fresh = wc_get_product($item['data']->get_id());
        $item['data']->set_price($hit ? 0 : $fresh->get_price());
        $cart->cart_contents[$key]['hdp'] = $hit;
    }
}, 20);
add_filter('woocommerce_get_item_data', function ($data, $item) {
    if (!empty($item['hdp'])) $data[] = array('name' => strpos($item['hdp'], 'plus:') === 0 ? 'HolDir Plus' : 'Einmal im Jahr', 'value' => 'kostenlos');
    return $data;
}, 20, 2);
add_action('woocommerce_checkout_create_order_line_item', function ($line, $key, $values) {
    $k = WC()->cart ? (WC()->cart->cart_contents[$key]['hdp'] ?? '') : ($values['hdp'] ?? '');
    if ($k) $line->add_meta_data('_hdp', $k, true);
}, 20, 3);
/** Schon beim Bestellen vormerken, sonst ließe sich dasselbe Kontingent in zwei offenen Bestellungen nutzen. */
function hdp_note($order) {
    $o = wc_get_order($order); if (!$o || !$o->get_customer_id()) return;
    $k = array(); foreach ($o->get_items() as $i) if ($i->get_meta('_hdp')) $k[] = $i->get_meta('_hdp');
    $all = array_filter((array) get_user_meta($o->get_customer_id(), 'hdp_used', true), 'is_array');
    if ($k) $all[$o->get_id()] = array('t' => time(), 'k' => $k); else unset($all[$o->get_id()]);
    update_user_meta($o->get_customer_id(), 'hdp_used', $all);
}
add_action('woocommerce_checkout_order_processed', 'hdp_note', 5);
add_action('woocommerce_store_api_checkout_order_processed', 'hdp_note', 5);

// ---------- Rundumheld ist für alle kostenlos ----------
function hdp_pc($product) { return $product && $product->get_meta('_opls_enabled') === 'yes' && ($product->get_meta('_opls_product') ?: 'onepc-guard') === 'onepc-guard'; }
foreach (array('woocommerce_product_get_price', 'woocommerce_product_get_regular_price') as $h) add_filter($h, function ($price, $product) { return hdp_pc($product) && !is_admin() ? '0' : $price; }, 20, 2);
add_filter('woocommerce_product_get_sale_price', function ($price, $product) { return hdp_pc($product) && !is_admin() ? '' : $price; }, 20, 2);
add_filter('woocommerce_get_price_html', function ($html, $product) { return hdp_pc($product) && !is_admin() ? 'Kostenlos' : $html; }, 20, 2);
add_filter('woocommerce_is_sold_individually', function ($one, $product) { return hdp_pc($product) ? true : $one; }, 20, 2);

/** Die Preisangaben auf den Programmseiten beim Anzeigen anpassen. Der gespeicherte Text bleibt, ohne dieses Plugin steht alles wie vorher da. */
add_filter('the_content', function ($c) {
    if (is_admin() || !preg_match('/Rundumheld|OnePC Guard/', $c) || !preg_match('/Jahreslizenz/', $c)) return $c;
    $price = '(?:9,99|19,99)(?:\s|&nbsp;|\x{00A0})*€';
    $new = preg_replace(array(
        '~Sie testen alle Funktionen 14 Tage kostenlos\. Danach bleiben [^<.]*? gratis, alles Weitere kostet ' . $price . ' im Jahr\.~u',
        '~Sicherheitscheck und Schnellprüfung sind kostenlos, mit der Jahreslizenz kommen vollständige Virenprüfung, Aufräumen und Sicherung dazu\.~u',
        '~Jahreslizenz kaufen – ' . $price . '~u', '~Kostenlos starten, mit Lizenz alles freischalten~u', '~14 Tage kostenlos testen~u', '~Alle Funktionen 14 Tage lang nutzen~u', '~(>\s*)Lizenz kaufen(\s*<)~u',
        '~Sie testen (Rundumheld|OnePC Guard) 14 Tage lang kostenlos mit allen Funktionen\. Danach .*?(?=</p>)~us',
        '~Sie kaufen die Jahreslizenz \(' . $price . ' für 1 PC\) im OneBerlin-Shop und erhalten~u', '~Nach einem Jahr verlängern Sie die Lizenz; ohne Verlängerung~u',
        '~Danach bleiben Sicherheitscheck, Schnellprüfung, Wiederherstellung und alle Anzeigen kostenlos~u', '~(>\s*)' . $price . '(\s*<)~u',
    ), array(
        'Alle Funktionen sind kostenlos.', 'Alle Funktionen sind kostenlos.',
        'Kostenlose Lizenz holen', 'Alle Funktionen kostenlos', 'Sofort nutzen', 'Alle Funktionen gleich nach dem Start nutzen', '$1Kostenlose Lizenz holen$2',
        'In den ersten 14 Tagen laufen alle Funktionen ohne Lizenz. Danach tragen Sie eine kostenlose Lizenz ein.',
        'Sie bestellen die Lizenz für 1 PC für 0 € im OneBerlin-Shop und erhalten', 'Nach einem Jahr holen Sie sich die Lizenz wieder kostenlos; ohne Lizenz',
        'Nach 14 Tagen eine kostenlose Lizenz eintragen', '${1}0 €$2',
    ), $c);
    return is_string($new) ? $new : $c;
}, 9990);

// ---------- Ohne Werbung ----------
add_filter('zhk_plus', function ($until, $id) { return hdp_active($id) ? wp_date('d.m.Y', hdp_until($id)) : $until; }, 10, 2);
add_filter('zhk_show_ads', function ($show) { return $show && !hdp_active(get_current_user_id()); });
add_action('init', function () {
    if (!hdp_active(get_current_user_id())) return;
    foreach (array('wordads_content_disable', 'wordads_excerpt_disable', 'wordads_inpost_disable', 'wordads_header_disable', 'wordads_iponweb_bottom_sticky_ad_disable', 'wordads_iponweb_sidebar_sticky_right_ad_disable', 'googlesitekit_adsense_tag_blocked') as $f) add_filter($f, '__return_true', 99);
    // Partnerbanner: leere Auswahl heißt keine Banner, auch keine Einblendung.
    add_filter('pre_transient_obbs_pool', '__return_empty_array', 99);
    // OneAds zählt und öffnet nur, was auf der Seite steht. Deshalb vor seinem Skript entfernen.
    add_action('wp_head', function () { echo '<style>.onx-slot,.onx-overlay,.onx-rotate{display:none!important}</style><script>document.addEventListener("DOMContentLoaded",function(){document.querySelectorAll(".onx-slot,.onx-overlay,.onx-rotate").forEach(function(e){e.remove()})},true)</script>'; }, 1);
});

require __DIR__ . '/firma.php';
require __DIR__ . '/seite.php';
require __DIR__ . '/abos.php';
require __DIR__ . '/banner.php';
