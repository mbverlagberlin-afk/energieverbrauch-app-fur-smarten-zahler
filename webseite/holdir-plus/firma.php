<?php // Das Paket für Unternehmen: Werbung, Affiliate und Makler in einem. Freigeschaltet wird durch die vorhandenen Bereiche.
if (!defined('ABSPATH')) exit;

const HDP_FIRMA = array('m' => array('HolDir Plus Unternehmen – 1 Monat', '199', 30, 'oneberlin-partner-pro-1-monat-2'), 'y' => array('HolDir Plus Unternehmen – 1 Jahr', '1990', 365, 'oneberlin-partner-pro-12-monate-2'));

add_action('init', function () {
    if (get_option('hdp_firma') || !hdp_ready() || !add_option('hdp_firma', array('t' => time()))) return;
    $ids = array();
    foreach (HDP_FIRMA as $k => $x) {
        $p = new WC_Product_Simple();
        $p->set_name($x[0]); $p->set_regular_price($x[1]); $p->set_virtual(true); $p->set_sold_individually(true); $p->set_catalog_visibility('hidden');
        $p->set_short_description('Alles für Unternehmen in einem Paket: Werbung auf der Webseite, in der App Zählerheld, im Radio und im Streaming, Partnerprogramm mit Vermittlung von Werbepartnern und Makler Profi. Endet von selbst.');
        // So legt OneStream beim Bezahlen das Werbe-Abo an, oder verlängert ein laufendes der Stufe Komplett.
        foreach (array('_obs_package' => 'yes', '_obs_package_channels' => array('web', 'radio', 'stream'), '_obs_package_days' => $x[2], '_obs_tier' => 'komplett') as $m => $v) $p->update_meta_data($m, $v);
        $ids[$k] = $p->save();
    }
    update_option('hdp_firma', $ids);
}, 40);
function hdp_firma_id($k) { $o = get_option('hdp_firma'); return (int) ($o[$k] ?? 0); }
function hdp_firma_key($id) { foreach (array('m', 'y') as $k) if ($id && hdp_firma_id($k) === (int) $id) return $k; return ''; }

add_filter('woocommerce_add_to_cart_validation', function ($ok, $id) {
    if (!hdp_firma_key($id) || is_user_logged_in()) return $ok;
    wc_add_notice('Bitte melde dich zuerst an, damit das Paket zu deinem Konto gehört.', 'error'); return false;
}, 10, 2);

// OneBerlin Immobilien schaltet Makler Profi für 30 Tage frei.
add_action('woocommerce_checkout_create_order_line_item', function ($line, $key, $values) {
    if (hdp_firma_key($values['product_id'] ?? 0)) { $line->add_meta_data('_obi_schluessel', 'profi', true); $line->add_meta_data('_obi_objekt', 0, true); }
}, 30, 3);

function hdp_firma_paid($order_id) {
    $o = wc_get_order($order_id); if (!$o || !$o->get_customer_id() || $o->get_meta('_hdp_firma')) return;
    $k = ''; foreach ($o->get_items() as $i) $k = $k ?: hdp_firma_key($i->get_product_id());
    if (!$k) return;
    $o->update_meta_data('_hdp_firma', $k); $o->save();
    $uid = $o->get_customer_id(); $days = HDP_FIRMA[$k][2]; $todo = array();
    if ($days > 30) hdp_firma_makler($uid, $days - 30);
    // Affiliate Pro über das vorhandene Produkt buchen, als eigene Bestellung für 0 €.
    $q = get_page_by_path(HDP_FIRMA[$k][3], OBJECT, 'product'); $p = $q ? wc_get_product($q->ID) : null;
    if ($p) {
        $c = wc_create_order(array('customer_id' => $uid, 'created_via' => 'holdir-plus')); $c->add_product($p, 1, array('subtotal' => 0, 'total' => 0));
        $c->set_address($o->get_address('billing'), 'billing'); $c->update_meta_data('_hdp_parent', $o->get_id()); $c->calculate_totals(); $c->save();
        $c->update_status('completed', 'Enthalten in HolDir Plus Unternehmen, Bestellung ' . $o->get_order_number() . '.');
        $o->update_meta_data('_hdp_partner', $c->get_id()); $o->save();
    } else $todo[] = 'Affiliate Pro konnte nicht automatisch gebucht werden, das Produkt fehlt.';
    $o->add_order_note('HolDir Plus Unternehmen freigeschaltet für ' . $days . ' Tage. ' . implode(' ', $todo));
    wp_mail(get_option('admin_email'), 'Neuer Kunde: HolDir Plus Unternehmen', "Bestellung {$o->get_order_number()}, {$o->get_formatted_billing_full_name()} {$o->get_billing_company()}, $days Tage.\n\nBitte kurz prüfen:\n- Werbung: Material des Kunden freigeben\n- Affiliate: Pro ist beim Händlerkonto aktiv\n- Makler Profi ist aktiv\n\n" . implode("\n", $todo));
}
/** Makler Profi samt laufenden Objekten um Tage verschieben. */
function hdp_firma_makler($uid, $days) {
    $end = (int) get_user_meta($uid, '_obi_paket_bis', true); if (!$end) return;
    $end = max(time(), $end + $days * DAY_IN_SECONDS); update_user_meta($uid, '_obi_paket_bis', $end);
    if (class_exists('OBI')) foreach (get_posts(array('post_type' => OBI::CPT, 'author' => $uid, 'post_status' => 'publish', 'posts_per_page' => 200, 'fields' => 'ids', 'meta_query' => array(array('key' => '_obi_paket_obj', 'value' => '1')))) as $id) update_post_meta($id, '_obi_ablauf', $end);
}
foreach (array('woocommerce_order_status_processing', 'woocommerce_order_status_completed') as $h) add_action($h, 'hdp_firma_paid', 50);

foreach (array('woocommerce_order_status_refunded', 'woocommerce_order_status_cancelled') as $h) add_action($h, function ($id) {
    $o = wc_get_order($id); $k = $o ? $o->get_meta('_hdp_firma') : ''; if (!isset(HDP_FIRMA[$k])) return;
    $o->update_meta_data('_hdp_firma', 'zurück'); $o->save();
    hdp_firma_makler($o->get_customer_id(), -HDP_FIRMA[$k][2]);
    $c = wc_get_order((int) $o->get_meta('_hdp_partner')); if ($c) $c->update_status('refunded', 'Hauptbestellung zurückgenommen.');
    $o->add_order_note('HolDir Plus Unternehmen zurückgenommen. Bitte Werbung und Affiliate Pro von Hand beenden.');
    wp_mail(get_option('admin_email'), 'Zurückgenommen: HolDir Plus Unternehmen', 'Bestellung ' . $o->get_order_number() . ': Bitte Werbung und Affiliate Pro von Hand beenden.');
});
// Zur inneren 0-€-Bestellung bekommt der Kunde keine zweite E-Mail.
foreach (array('customer_completed_order', 'customer_refunded_order', 'new_order') as $m) add_filter('woocommerce_email_enabled_' . $m, function ($on, $o) { return $on && !($o instanceof WC_Order && $o->get_meta('_hdp_parent')); }, 10, 2);

/** Was die drei Pakete einzeln im Monat kosten. */
function hdp_firma_single() {
    $sum = 0; foreach (array('werbe-abo-komplett', 'oneberlin-partner-pro-1-monat-2') as $s) { $q = get_page_by_path($s, OBJECT, 'product'); $p = $q ? wc_get_product($q->ID) : null; if (!$p || !$p->get_price()) return 0; $sum += (float) $p->get_price(); }
    $m = is_callable(array('OBI', 'pakete')) ? (float) (OBI::pakete()['profi']['preis'] ?? 0) : 0; return $m ? $sum + $m : 0;
}
