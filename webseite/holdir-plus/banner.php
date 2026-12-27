<?php // Werbebanner für alle Apps. Welches läuft, entscheidet zhk_offer() in Zählerheld Konto. Mit HolDir Plus keins.
if (!defined('ABSPATH')) exit;

/** Konto zu einem Lizenzschlüssel: aus der Bestellung, sonst über die E-Mail-Adresse. */
function hdp_license_user($key) {
    if (!$key || !function_exists('opls_get_license')) return 0;
    $l = opls_get_license($key); if (!$l) return 0;
    $o = $l->order_id && function_exists('wc_get_order') ? wc_get_order($l->order_id) : null;
    if ($o && $o->get_customer_id()) return (int) $o->get_customer_id();
    $u = $l->email ? get_user_by('email', $l->email) : false;
    return $u ? (int) $u->ID : 0;
}
add_action('rest_api_init', function () {
    register_rest_route('holdir-plus/v1', '/banner', array('methods' => 'POST', 'permission_callback' => '__return_true',
        'args' => array('license_key' => array('type' => 'string', 'default' => '', 'maxLength' => 64), 'form' => array('type' => 'string', 'default' => 'breit', 'enum' => array('breit', 'handy', 'html')), 'live' => array('type' => 'boolean', 'default' => false), 'ohne' => array('type' => 'array', 'items' => array('type' => 'integer'), 'maxItems' => 50, 'default' => array())),
        'callback' => function ($r) {
            // Nur das Banner geht zurück. Ob es einen Schlüssel gibt, verrät die Antwort nicht.
            // Klangblick meldet sich mit dem Zugang aus oneberlin-app-api.
            $plus = hdp_active(hdp_license_user((string) $r['license_key'])) || (function_exists('obapi_auth') && hdp_active(obapi_auth($r)));
            // Neue Fassungen zeigen das echte Banner, ältere ein Bild.
            if ($r['live'] && function_exists('zhk_live')) $res = rest_ensure_response($plus ? array('banner' => null, 'fenster' => null) : zhk_live($r['form'], $r['ohne']));
            else $res = rest_ensure_response(array('banner' => $plus || !function_exists('zhk_offer') ? null : zhk_offer($r['form'])));
            $res->header('Cache-Control', 'no-store'); return $res;
        }));
});
