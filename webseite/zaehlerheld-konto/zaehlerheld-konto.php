<?php
/**
 * Plugin Name: Zählerheld Konto
 * Description: Kundenkonto für die App Zählerheld auf eigener Seite (/zaehlerheld/): Nebenkostenabrechnungen eintragen oder aus dem PDF auslesen, Jahre vergleichen, mit der App abgleichen. Shortcode [zaehlerheld]. Nutzt WooCommerce für Konten und Bezahlung.
 * Version: 1.2.1
 * Author: OneBerlin Media
 * Requires PHP: 7.4
 */
defined('ABSPATH') || exit;

const ZHK_VERSION = '1.2.1';
require __DIR__ . '/auslesen.php';

/** Posten wie in der App (Bills.kt). Die Schlüssel stehen in gespeicherten Daten und dürfen sich nicht ändern. */
function zhk_posts() {
    return array(
        'HEIZUNG' => array('Heizung', 'kWh'), 'WARMWASSER' => array('Warmwasser', 'm³'), 'WASSER' => array('Kaltwasser', 'm³'), 'ABWASSER' => array('Abwasser', ''),
        'MUELL' => array('Müllabfuhr', ''), 'GRUNDSTEUER' => array('Grundsteuer', ''), 'VERSICHERUNG' => array('Versicherungen', ''), 'HAUSWART' => array('Hausmeister', ''),
        'REINIGUNG' => array('Gebäudereinigung', ''), 'WINTER' => array('Straßenreinigung und Winterdienst', ''), 'GARTEN' => array('Gartenpflege', ''),
        'AUFZUG' => array('Aufzug', ''), 'LICHT' => array('Allgemeinstrom', ''), 'SONSTIGES' => array('Sonstiges', ''),
    );
}
function zhk_table() { global $wpdb; return $wpdb->prefix . 'zhk_bills'; }

// ---------- Einrichten ----------
register_activation_hook(__FILE__, function () {
    global $wpdb;
    require_once ABSPATH . 'wp-admin/includes/upgrade.php';
    dbDelta('CREATE TABLE ' . zhk_table() . " (
        id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
        user_id bigint(20) unsigned NOT NULL,
        uid varchar(36) NOT NULL,
        data longtext NOT NULL,
        updated bigint(20) unsigned NOT NULL,
        deleted tinyint(1) NOT NULL DEFAULT 0,
        PRIMARY KEY  (id),
        UNIQUE KEY user_uid (user_id,uid)
    ) " . $wpdb->get_charset_collate());
    // Neue Konten dürfen nie Shop-Rechte bekommen.
    if (get_option('default_role') === 'shop_manager') update_option('default_role', get_role('customer') ? 'customer' : 'subscriber');
    if (!get_option('zhk_page') || !get_post(get_option('zhk_page'))) {
        $id = wp_insert_post(array('post_type' => 'page', 'post_status' => 'draft', 'post_title' => 'Zählerheld', 'post_name' => 'zaehlerheld', 'post_content' => "<!-- wp:shortcode -->\n[zaehlerheld]\n<!-- /wp:shortcode -->"));
        if ($id && !is_wp_error($id)) update_option('zhk_page', $id);
    }
    // Das Produkt bleibt ein Entwurf, bis der Preis feststeht.
    if (class_exists('WC_Product_Simple') && !get_option('zhk_product')) {
        $p = new WC_Product_Simple();
        $p->set_name('Zählerheld: Nebenkostenabrechnung auslesen'); $p->set_status('draft'); $p->set_virtual(true); $p->set_catalog_visibility('hidden');
        $p->set_short_description('Eine weitere Nebenkostenabrechnung automatisch auslesen lassen. Das Guthaben gilt für dein Konto.');
        update_option('zhk_product', $p->save());
    }
});

// Einmal je Version: Preis setzen, falls noch keiner feststeht. Ein von Hand geänderter Preis bleibt.
add_action('init', function () {
    if (get_option('zhk_version') === ZHK_VERSION || !function_exists('wc_get_product')) return;
    $p = wc_get_product((int) get_option('zhk_product'));
    if (!$p) return;
    if ((float) $p->get_regular_price() <= 0) { $p->set_regular_price('2.99'); $p->set_status('publish'); $p->save(); }
    update_option('zhk_version', ZHK_VERSION);
}, 20);

// ---------- Konto ----------
function zhk_limited($what, $max, $secs, $add = true) {
    $key = 'zhk_' . md5($what . wp_salt());
    $n = (int) get_transient($key);
    if ($n >= $max) return true;
    if ($add) set_transient($key, $n + 1, $secs);
    return false;
}
function zhk_ip() { return isset($_SERVER['REMOTE_ADDR']) ? sanitize_text_field(wp_unslash($_SERVER['REMOTE_ADDR'])) : ''; }

/** Wer die Webseite verwaltet oder den Shop bearbeitet, bekommt hier keinen Zugang fürs Handy. */
function zhk_staff($user) { return user_can($user, 'edit_posts') || user_can($user, 'manage_woocommerce'); }

function zhk_register($email, $password, $agreed) {
    if (!is_email($email)) return new WP_Error('zhk', 'Bitte gib eine gültige E-Mail-Adresse ein.');
    if (strlen($password) < 10) return new WP_Error('zhk', 'Das Passwort braucht mindestens 10 Zeichen.');
    if (!$agreed) return new WP_Error('zhk', 'Bitte bestätige die Datenschutzerklärung.');
    if (email_exists($email)) return new WP_Error('zhk', 'Zu dieser E-Mail-Adresse gibt es schon ein Konto. Bitte melde dich an.');
    if (zhk_limited('reg' . zhk_ip(), 20, HOUR_IN_SECONDS)) return new WP_Error('zhk', 'Zu viele neue Konten. Bitte versuch es später noch einmal.');
    $role = get_role('customer') ? 'customer' : 'subscriber';
    // Nicht über WooCommerce: dort verlangt der Film-Bereich Angaben zur Firma.
    $id = wp_insert_user(array('user_login' => $email, 'user_email' => $email, 'user_pass' => $password, 'role' => $role));
    // So meldet sich der Spam-Schutz von WordPress.com, wenn er eine Anmeldung ablehnt.
    if (is_wp_error($id) && $id->get_error_code() === 'empty_data') return new WP_Error('zhk', 'Der Spam-Schutz hat die Anmeldung abgelehnt. Bitte versuch es mit einer anderen E-Mail-Adresse oder schreib uns über die Kontaktseite.');
    if (is_wp_error($id)) return $id;
    update_user_meta($id, 'zhk_agreed', time());
    return $id;
}

function zhk_check_login($email, $password) {
    $a = 'login' . zhk_ip(); $b = 'login' . strtolower($email);
    if (zhk_limited($a, 20, 15 * MINUTE_IN_SECONDS, false) || zhk_limited($b, 10, 15 * MINUTE_IN_SECONDS, false)) return new WP_Error('zhk', 'Zu viele Versuche. Bitte warte 15 Minuten.', array('status' => 429));
    $user = wp_authenticate($email, $password);
    if (is_wp_error($user)) {
        zhk_limited($a, 20, 15 * MINUTE_IN_SECONDS); zhk_limited($b, 10, 15 * MINUTE_IN_SECONDS);
        return new WP_Error('zhk', 'E-Mail-Adresse oder Passwort stimmt nicht.', array('status' => 401));
    }
    return $user;
}

add_action('template_redirect', function () {
    if (empty($_POST['zhk_action']) || !is_page((int) get_option('zhk_page'))) return;
    nocache_headers();
    $GLOBALS['zhk_error'] = '';
    if (!isset($_POST['_zhk']) || !wp_verify_nonce(sanitize_key($_POST['_zhk']), 'zhk_konto')) { $GLOBALS['zhk_error'] = 'Die Seite war zu lange offen. Bitte noch einmal versuchen.'; return; }
    if (!empty($_POST['webseite'])) return; // Feld ist für Menschen unsichtbar
    $email = sanitize_email(wp_unslash($_POST['email'] ?? '')); $password = (string) wp_unslash($_POST['passwort'] ?? '');
    if ($_POST['zhk_action'] === 'neu') { $GLOBALS['zhk_tab'] = 'neu'; $r = zhk_register($email, $password, !empty($_POST['datenschutz'])); }
    else { $r = zhk_check_login($email, $password); if (!is_wp_error($r)) $r = $r->ID; }
    if (is_wp_error($r)) { $GLOBALS['zhk_error'] = wp_strip_all_tags($r->get_error_message()); return; }
    wp_set_current_user($r); wp_set_auth_cookie($r, true);
    wp_safe_redirect(get_permalink((int) get_option('zhk_page'))); exit;
});

/**
 * Löscht alles von Zählerheld. Das ganze Konto verschwindet nur, wenn es hier entstanden ist und sonst nichts daran hängt,
 * sonst wären Einkäufe oder Anzeigen auf der Webseite mit weg.
 */
function zhk_delete_account($u) {
    global $wpdb; $id = $u->ID;
    $own = get_user_meta($id, 'zhk_agreed', true) && array_values($u->roles) === array(get_role('customer') ? 'customer' : 'subscriber');
    $orders = function_exists('wc_get_orders') && wc_get_orders(array('customer_id' => $id, 'limit' => 1, 'return' => 'ids', 'status' => 'any'));
    $content = $wpdb->get_var($wpdb->prepare("SELECT ID FROM {$wpdb->posts} WHERE post_author=%d LIMIT 1", $id));
    $wpdb->delete(zhk_table(), array('user_id' => $id));
    delete_user_meta($id, 'zhk_tokens');
    if (!$own || $orders || $content) return 'data';
    require_once ABSPATH . 'wp-admin/includes/user.php';
    return wp_delete_user($id) ? 'account' : 'data';
}

/** Zugang der App: „Nutzer.Zufall“, gespeichert ist nur die Prüfsumme. */
function zhk_new_token($user_id) {
    $secret = wp_generate_password(43, false); $list = (array) get_user_meta($user_id, 'zhk_tokens', true);
    $list = array_filter($list, function ($t) { return is_array($t) && $t['until'] > time(); });
    $list[] = array('hash' => hash('sha256', $secret), 'until' => time() + YEAR_IN_SECONDS);
    update_user_meta($user_id, 'zhk_tokens', array_slice(array_values($list), -5));
    return $user_id . '.' . $secret;
}
function zhk_token_user($token) {
    $p = explode('.', (string) $token, 2);
    if (count($p) !== 2 || !ctype_digit($p[0])) return 0;
    foreach ((array) get_user_meta((int) $p[0], 'zhk_tokens', true) as $t)
        if (is_array($t) && $t['until'] > time() && hash_equals($t['hash'], hash('sha256', $p[1]))) return (int) $p[0];
    return 0;
}
// Ein neues Passwort meldet alle Handys ab.
add_action('after_password_reset', function ($u) { delete_user_meta($u->ID, 'zhk_tokens'); });
add_action('profile_update', function ($id, $old) { if ($old->user_pass !== get_userdata($id)->user_pass) delete_user_meta($id, 'zhk_tokens'); }, 10, 2);

// ---------- Abrechnungen ----------
function zhk_date($s) { $d = DateTime::createFromFormat('!Y-m-d', (string) $s); return $d && $d->format('Y-m-d') === $s ? $d : null; }
function zhk_number($v) { return is_int($v) || is_float($v) ? (is_finite((float) $v) && $v >= 0 && $v < 1e8 ? round((float) $v, 3) : false) : false; }

/** Lässt nur bekannte Felder mit gültigen Werten durch. */
function zhk_clean($in) {
    if (!is_array($in)) return null;
    $uid = strtolower((string) ($in['uid'] ?? '')); if (!preg_match('/^[0-9a-f-]{36}$/', $uid)) return null;
    $updated = (int) ($in['updated'] ?? 0); if ($updated <= 0) return null;
    // Eine falsch gehende Uhr darf spätere Änderungen nicht für immer blockieren.
    $updated = min($updated, (int) (microtime(true) * 1000));
    if (!empty($in['deleted'])) return array('uid' => $uid, 'updated' => $updated, 'deleted' => true);
    $from = zhk_date($in['from'] ?? ''); $to = zhk_date($in['to'] ?? '');
    if (!$from || !$to || $to <= $from || !is_array($in['items'] ?? null)) return null;
    $items = array();
    foreach (zhk_posts() as $k => $p) {
        if (!isset($in['items'][$k]['cost'])) continue;
        $cost = zhk_number($in['items'][$k]['cost']); if ($cost === false) return null;
        $use = isset($in['items'][$k]['usage']) && $p[1] ? zhk_number($in['items'][$k]['usage']) : null; if ($use === false) return null;
        $items[$k] = array('cost' => $cost, 'usage' => $use);
    }
    $pre = isset($in['prepaid']) ? zhk_number($in['prepaid']) : null;
    if (!$items || $pre === false) return null;
    return array('uid' => $uid, 'updated' => $updated, 'from' => $from->format('Y-m-d'), 'to' => $to->format('Y-m-d'), 'items' => $items, 'prepaid' => $pre);
}
function zhk_bills($user_id) {
    global $wpdb;
    $rows = $wpdb->get_results($wpdb->prepare('SELECT data FROM ' . zhk_table() . ' WHERE user_id=%d', $user_id));
    return array_map(function ($r) { return json_decode($r->data, true); }, $rows);
}
function zhk_store($user_id, $b) {
    global $wpdb;
    $old = $wpdb->get_row($wpdb->prepare('SELECT id,updated FROM ' . zhk_table() . ' WHERE user_id=%d AND uid=%s', $user_id, $b['uid']));
    if ($old && $old->updated >= $b['updated']) return; // Die neuere Fassung gewinnt.
    $row = array('user_id' => $user_id, 'uid' => $b['uid'], 'data' => wp_json_encode($b), 'updated' => $b['updated'], 'deleted' => empty($b['deleted']) ? 0 : 1);
    if ($old) $wpdb->update(zhk_table(), $row, array('id' => $old->id)); else $wpdb->insert(zhk_table(), $row);
}

// ---------- Guthaben ----------
function zhk_credits($user_id) { return (int) get_user_meta($user_id, 'zhk_credits', true) + (get_user_meta($user_id, 'zhk_free_used', true) ? 0 : 1); }
function zhk_spend($user_id) {
    global $wpdb;
    if (add_user_meta($user_id, 'zhk_free_used', time(), true)) return true;
    // In einem Schritt, damit zwei gleichzeitige Aufrufe nicht dasselbe Guthaben nutzen
    $ok = $wpdb->query($wpdb->prepare("UPDATE {$wpdb->usermeta} SET meta_value=meta_value-1 WHERE user_id=%d AND meta_key='zhk_credits' AND meta_value+0>0", $user_id));
    wp_cache_delete($user_id, 'user_meta');
    return (bool) $ok;
}
function zhk_buy_url() {
    $p = function_exists('wc_get_product') ? wc_get_product((int) get_option('zhk_product')) : null;
    return $p && $p->get_status() === 'publish' && $p->get_price() > 0 ? array('url' => add_query_arg('add-to-cart', $p->get_id(), wc_get_checkout_url()), 'price' => html_entity_decode(wp_strip_all_tags(wc_price(wc_get_price_to_display($p))))) : null;
}
function zhk_paid($order_id) {
    $o = wc_get_order($order_id); if (!$o || !$o->get_customer_id() || $o->get_meta('_zhk_done')) return;
    $n = 0; foreach ($o->get_items() as $i) if ((int) $i->get_product_id() === (int) get_option('zhk_product')) $n += $i->get_quantity();
    if (!$n) return;
    $o->update_meta_data('_zhk_done', $n); $o->save();
    update_user_meta($o->get_customer_id(), 'zhk_credits', (int) get_user_meta($o->get_customer_id(), 'zhk_credits', true) + $n);
}
add_action('woocommerce_payment_complete', 'zhk_paid');
add_action('woocommerce_order_status_completed', 'zhk_paid');
// Guthaben gehört zu einem Konto, ohne Anmeldung lässt es sich nicht kaufen.
add_filter('woocommerce_add_to_cart_validation', function ($ok, $id) {
    if ((int) $id !== (int) get_option('zhk_product') || is_user_logged_in()) return $ok;
    wc_add_notice('Bitte melde dich zuerst in deinem Zählerheld-Konto an.', 'error'); return false;
}, 10, 2);

// ---------- Schnittstelle für Seite und App ----------
function zhk_permission(WP_REST_Request $r) {
    $token = $r->get_header('X-Zaehlerheld-Token');
    if ($token) { $id = zhk_token_user($token); wp_set_current_user($id); }
    return is_user_logged_in() ? true : new WP_Error('zhk_login', 'Bitte neu anmelden.', array('status' => 401));
}
function zhk_state() { $id = get_current_user_id(); return array('bills' => zhk_bills($id), 'credits' => zhk_credits($id), 'buy' => zhk_buy_url(), 'email' => wp_get_current_user()->user_email); }

add_action('rest_api_init', function () {
    $route = function ($path, $method, $call, $open = false) {
        register_rest_route('zaehlerheld/v1', $path, array('methods' => $method, 'callback' => $call, 'permission_callback' => $open ? '__return_true' : 'zhk_permission'));
    };
    $route('/login', 'POST', function ($r) {
        $u = zhk_check_login((string) $r['email'], (string) $r['password']);
        if (is_wp_error($u)) return $u;
        if (zhk_staff($u)) return new WP_Error('zhk', 'Mit einem Verwalter-Konto geht das nicht. Bitte lege ein eigenes Kundenkonto an.', array('status' => 403));
        return array('token' => zhk_new_token($u->ID), 'email' => $u->user_email);
    }, true);
    $route('/logout', 'POST', function ($r) {
        $p = explode('.', (string) $r->get_header('X-Zaehlerheld-Token'), 2); $h = hash('sha256', $p[1] ?? '');
        $id = get_current_user_id();
        update_user_meta($id, 'zhk_tokens', array_values(array_filter((array) get_user_meta($id, 'zhk_tokens', true), function ($t) use ($h) { return is_array($t) && $t['hash'] !== $h; })));
        return array('ok' => true);
    });
    $route('/bills', 'GET', function () { return zhk_state(); });
    $route('/bills', 'POST', function ($r) {
        $list = $r['bills']; if (!is_array($list) || count($list) > 200) return new WP_Error('zhk', 'Ungültige Daten.', array('status' => 400));
        $clean = array();
        foreach ($list as $b) { $c = zhk_clean($b); if (!$c) return new WP_Error('zhk', 'Eine Abrechnung enthält ungültige Werte.', array('status' => 400)); $clean[] = $c; }
        $id = get_current_user_id();
        if (count(zhk_bills($id)) + count($clean) > 500) return new WP_Error('zhk', 'Zu viele Abrechnungen.', array('status' => 400));
        foreach ($clean as $c) zhk_store($id, $c);
        return zhk_state();
    });
    // Löschvermerke bleiben stehen, sonst lädt die App die Abrechnungen beim nächsten Abgleich wieder hoch.
    $route('/bills', 'DELETE', function () {
        $id = get_current_user_id();
        foreach (zhk_bills($id) as $b) if (empty($b['deleted'])) zhk_store($id, array('uid' => $b['uid'], 'updated' => max((int) (microtime(true) * 1000), $b['updated'] + 1), 'deleted' => true));
        return zhk_state();
    });
    $route('/account', 'DELETE', function ($r) {
        $u = wp_get_current_user();
        if (zhk_staff($u)) return new WP_Error('zhk', 'Dieses Konto lässt sich hier nicht löschen.', array('status' => 400));
        $ok = zhk_check_login($u->user_email, (string) $r['password']);
        if (is_wp_error($ok)) return new WP_Error('zhk_password', $ok->get_error_code() === 'zhk' && ($ok->get_error_data()['status'] ?? 0) === 429 ? $ok->get_error_message() : 'Das Passwort stimmt nicht.', array('status' => 400));
        return array('deleted' => zhk_delete_account($u));
    });
    $route('/read', 'POST', function ($r) {
        $id = get_current_user_id(); $text = $r['text'];
        if (!is_string($text) || strlen($text) > 300000) return new WP_Error('zhk', 'Das Dokument ist zu groß.', array('status' => 400));
        // Dasselbe Dokument kostet eine Woche lang nicht noch einmal, falls beim ersten Mal die Verbindung abriss. Gemerkt wird nur eine Prüfsumme.
        $seen = 'zhk_' . md5('text' . $id . $text . wp_salt()); $free = (bool) get_transient($seen);
        if (!$free && zhk_credits($id) < 1) return new WP_Error('zhk_credit', 'Dein Guthaben ist aufgebraucht.', array('status' => 402));
        if (zhk_limited('read' . $id, 30, HOUR_IN_SECONDS)) return new WP_Error('zhk', 'Zu viele Versuche. Bitte warte eine Stunde.', array('status' => 429));
        $b = zhk_read($text);
        // Zu wenig erkannt kostet nichts.
        if (count($b['items']) < 3) return new WP_Error('zhk_unreadable', 'In diesem Dokument waren zu wenige Posten zu erkennen. Das hat kein Guthaben gekostet. Bitte trage die Werte von Hand ein.', array('status' => 422));
        if (!$free && !zhk_spend($id)) return new WP_Error('zhk_credit', 'Dein Guthaben ist aufgebraucht.', array('status' => 402));
        set_transient($seen, 1, WEEK_IN_SECONDS);
        return array('bill' => $b, 'credits' => zhk_credits($id));
    });
});
add_filter('rest_post_dispatch', function ($res, $server, $req) {
    if (strpos($req->get_route(), '/zaehlerheld/v1') === 0) $res->header('Cache-Control', 'no-store');
    return $res;
}, 10, 3);

// ---------- Datenschutz ----------
add_action('deleted_user', function ($id) { global $wpdb; $wpdb->delete(zhk_table(), array('user_id' => $id)); });
add_filter('wp_privacy_personal_data_exporters', function ($l) {
    $l['zaehlerheld'] = array('exporter_friendly_name' => 'Zählerheld', 'callback' => function ($email) {
        $u = get_user_by('email', $email); $out = array();
        foreach ($u ? zhk_bills($u->ID) : array() as $b) if (empty($b['deleted'])) $out[] = array('group_id' => 'zaehlerheld', 'group_label' => 'Nebenkostenabrechnungen', 'item_id' => $b['uid'], 'data' => array(array('name' => $b['from'] . ' bis ' . $b['to'], 'value' => wp_json_encode($b, JSON_UNESCAPED_UNICODE))));
        return array('data' => $out, 'done' => true);
    });
    return $l;
});
add_filter('wp_privacy_personal_data_erasers', function ($l) {
    $l['zaehlerheld'] = array('eraser_friendly_name' => 'Zählerheld', 'callback' => function ($email) {
        global $wpdb; $u = get_user_by('email', $email); $n = $u ? $wpdb->delete(zhk_table(), array('user_id' => $u->ID)) : 0;
        if ($u) delete_user_meta($u->ID, 'zhk_tokens');
        return array('items_removed' => (bool) $n, 'items_retained' => false, 'messages' => array(), 'done' => true);
    });
    return $l;
});

// ---------- Seite ----------
// Mit „Zählerheld“ im Hauptmenü bräuchte es sonst eine zweite Zeile.
add_action('wp_head', function () { echo '<style>@media(min-width:1024px){body .ogs-header .ogs-navbar nav.primary-menu.primary-menu .wp-block-navigation__container{column-gap:14px}}</style>'; }, 99);
function zhk_is_page() { return is_page((int) get_option('zhk_page')); }
// Aus dem Zwischenspeicher kämen abgelaufene Formulare.
add_action('template_redirect', function () { if (zhk_is_page()) { if (!defined('DONOTCACHEPAGE')) define('DONOTCACHEPAGE', true); nocache_headers(); } }, 1);
foreach (array('sharing_show', 'wpl_is_likes_visible') as $f) add_filter($f, function ($on) { return zhk_is_page() ? false : $on; }, 99);
// Die Werbung der Webseite schiebt sich zwischen Absätze. Deshalb kommt der Inhalt erst, wenn alle anderen fertig sind.
add_shortcode('zaehlerheld', function () { return doing_filter('the_content') ? '<div id="zhk-platz"></div>' : zhk_page_html(); });
add_filter('the_content', function ($c) { return strpos($c, '<div id="zhk-platz"></div>') === false ? $c : str_replace('<div id="zhk-platz"></div>', zhk_page_html(), $c); }, PHP_INT_MAX);
function zhk_page_html() {
    $v = ZHK_VERSION; $url = plugins_url('assets/', __FILE__);
    wp_enqueue_style('zhk', $url . 'konto.css', array(), $v);
    $privacy = 'https://oneberlinmedia.de/app-store/zaehlerheld-datenschutz-2/';
    if (is_user_logged_in()) {
        wp_enqueue_script('zhk', $url . 'konto.js', array(), $v, true);
        wp_add_inline_script('zhk', 'window.ZHK=' . wp_json_encode(array(
            'api' => esc_url_raw(rest_url('zaehlerheld/v1')), 'nonce' => wp_create_nonce('wp_rest'), 'posts' => zhk_posts(),
            'pdf' => $url . 'pdf.min.js?ver=' . $v, 'worker' => $url . 'pdf.worker.min.js?ver=' . $v
        )) . ';', 'before');
        $out = wp_logout_url(get_permalink());
        return '<div class="zhk"><div class="zhk-bar"><strong>Zählerheld</strong><span>' . esc_html(wp_get_current_user()->user_email) . '</span><a href="' . esc_url($out) . '">Abmelden</a></div><div id="zhk-app"><p>Lädt …</p><noscript>Bitte schalte JavaScript ein.</noscript></div></div>';
    }
    $err = $GLOBALS['zhk_error'] ?? ''; $new = ($GLOBALS['zhk_tab'] ?? '') === 'neu'; $mail = isset($_POST['email']) ? sanitize_email(wp_unslash($_POST['email'])) : '';
    $nonce = '<input type="hidden" name="_zhk" value="' . esc_attr(wp_create_nonce('zhk_konto')) . '"><input type="text" name="webseite" class="zhk-hp" tabindex="-1" autocomplete="off" aria-hidden="true">';
    $msg = function ($on) use ($err) { return $on && $err ? '<p class="zhk-error" role="alert">' . esc_html($err) . '</p>' : ''; };
    $p = function_exists('wc_get_product') ? wc_get_product((int) get_option('zhk_product')) : null;
    $price = $p && $p->is_purchasable() && $p->get_price() > 0 ? html_entity_decode(wp_strip_all_tags(wc_price(wc_get_price_to_display($p)))) : '';
    ob_start(); ?>
<div class="zhk">
  <section class="zhk-hero"><div><h2>Was ist bei deinen Nebenkosten teurer geworden?</h2>
    <p>Trage deine Betriebskostenabrechnung ein oder lass sie aus dem PDF auslesen. Zählerheld vergleicht die Jahre Posten für Posten und zeigt dir, ob es am Verbrauch oder am Preis liegt.</p>
    <a class="zhk-btn zhk-light" href="#zhk-neu">Kostenloses Konto anlegen</a> <p class="zhk-links"><a class="zhk-link" href="#zhk-login">Anmelden</a> <a class="zhk-link" href="<?php echo esc_url(home_url('/app-store/#zaehlerheld')); ?>">Android-App holen</a></p></div>
    <img src="<?php echo esc_url($url . 'app.webp'); ?>" alt="Zählerheld zeigt mit Beispielwerten, welche Nebenkosten teurer und welche günstiger geworden sind" width="520" height="1118"></section>
  <section class="zhk-three">
    <div><h3>Jahre vergleichen</h3><p>Heizung, Wasser, Müll, Versicherungen: Du siehst sofort, was gestiegen und was gesunken ist.</p></div>
    <div><h3>PDF auslesen</h3><p>Die erste Abrechnung ist gratis. Deine Datei bleibt auf deinem Gerät, nur der Text wird kurz ausgewertet und nicht gespeichert.</p></div>
    <div><h3>Immer deine Daten</h3><p>Du kannst alles jederzeit ändern oder mit einem Klick löschen.</p></div>
  </section>
  <section class="zhk-block"><h2>So geht es</h2><ol class="zhk-steps">
    <li><h3>Konto anlegen</h3><p>E-Mail-Adresse und Passwort genügen.</p></li>
    <li><h3>Abrechnung hinzufügen</h3><p>PDF auswählen oder die Grunddaten von Hand eintragen. Vor dem Speichern prüfst du alle Werte.</p></li>
    <li><h3>Unterschiede sehen</h3><p>Ab der zweiten Abrechnung siehst du für jeden Posten, was sich geändert hat.</p></li></ol></section>
  <section class="zhk-block"><h2>Was es kostet</h2><div class="zhk-two">
    <div class="zhk-card"><h3>Kostenlos</h3><ul><li>Konto und Jahresvergleich</li><li>Abrechnungen von Hand eintragen, so viele du willst</li><li>Die erste Abrechnung automatisch auslesen</li></ul></div>
    <?php if ($price) : ?><div class="zhk-card"><h3><?php echo esc_html($price); ?> je weitere Auslesung</h3><ul><li>Einzeln kaufen, kein Abo</li><li>Bezahlt wird erst, wenn du eine weitere Abrechnung auslesen willst</li><li>Dieselbe Abrechnung kostet innerhalb einer Woche nicht noch einmal</li></ul></div><?php endif; ?>
  </div></section>
  <section class="zhk-two">
    <form method="post" action="<?php echo esc_url(get_permalink()); ?>#zhk-neu" id="zhk-neu" class="zhk-card"><h3>Konto anlegen</h3><?php echo $msg($new); // phpcs:ignore ?>
      <label>E-Mail-Adresse<input type="email" name="email" required autocomplete="email" value="<?php echo esc_attr($new ? $mail : ''); ?>"></label>
      <label>Passwort, mindestens 10 Zeichen<input type="password" name="passwort" required minlength="10" autocomplete="new-password"></label>
      <label class="zhk-check"><input type="checkbox" name="datenschutz" value="1" required> <span>Ich habe die <a href="<?php echo esc_url($privacy); ?>" target="_blank" rel="noopener">Datenschutzerklärung</a> gelesen.</span></label>
      <?php echo $nonce; // phpcs:ignore ?><button class="zhk-btn" name="zhk_action" value="neu">Konto anlegen</button></form>
    <form method="post" action="<?php echo esc_url(get_permalink()); ?>#zhk-login" id="zhk-login" class="zhk-card"><h3>Anmelden</h3><?php echo $msg(!$new); // phpcs:ignore ?>
      <label>E-Mail-Adresse<input type="email" name="email" required autocomplete="email" value="<?php echo esc_attr($new ? '' : $mail); ?>"></label>
      <label>Passwort<input type="password" name="passwort" required autocomplete="current-password"></label>
      <?php echo $nonce; // phpcs:ignore ?><button class="zhk-btn" name="zhk_action" value="login">Anmelden</button>
      <p><a href="<?php echo esc_url(wp_lostpassword_url(get_permalink())); ?>">Passwort vergessen?</a></p></form>
  </section>
  <section class="zhk-block zhk-faq"><h2>Häufige Fragen</h2>
    <details><summary>Welche Abrechnungen kann Zählerheld auslesen?</summary><p>Auf dieser Seite PDF-Dateien, in denen sich der Text markieren lässt. Eingescannte oder fotografierte Abrechnungen kannst du von Hand eintragen. In der Android-App geht das Auslesen ab Version 1.6.0 auch mit Fotos.</p></details>
    <details><summary>Was passiert mit meiner Datei?</summary><p>Sie bleibt auf deinem Gerät. Nur der Text daraus wird verschlüsselt übertragen, kurz ausgewertet und nicht gespeichert. Gespeichert werden Zeitraum, Kosten, Mengen und Vorauszahlungen, bis du sie löschst.</p></details>
    <details><summary>Brauche ich die App?</summary><p>Nein. Eintragen, auslesen und vergleichen kannst du auch hier. Die App prüft zusätzlich, ob die abgerechnete Menge zu deinem gemessenen Verbrauch passt.</p></details>
    <details><summary>Ersetzt das eine Rechtsberatung?</summary><p>Nein. Der Vergleich zeigt dir, wo sich Nachfragen lohnt. Ob eine Abrechnung rechtlich stimmt, prüfen zum Beispiel Mietervereine.</p></details>
  </section>
</div>
<?php return ob_get_clean();
}
