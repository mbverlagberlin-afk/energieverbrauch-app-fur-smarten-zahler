<?php // Werbung für alle Apps: Banner aus OneAds und gebuchte Banner der Firmen aus OneStream. Keine Werbenetzwerke.
if (!defined('ABSPATH')) exit;

/** Eigene Anzeigen aus OneAds, die auch in Apps laufen dürfen. AdSense, Videos, Fenster und Code mit fremden Skripten bleiben draußen. */
function zhk_oneads() {
    $out = array();
    if (!function_exists('oneads_all_ads') || !class_exists('OneAds_Conditions')) return $out;
    $places = oneads_modules('positions'); $types = oneads_modules('types'); $now = new DateTimeImmutable('now', wp_timezone());
    foreach (oneads_all_ads() as $id => $ad) {
        if (!in_array($ad['type'], array('image', 'html', 'text'), true) || !isset($types[$ad['type']]) || oneads_needs_consent($ad)) continue;
        if (($places[$ad['position']]['group'] ?? '') === 'overlay' || !OneAds_Conditions::scheduled($ad['schedule'], $now) || oneads_limit_reached($ad)) continue;
        $f = $ad['f'][$ad['type']]; $code = $ad['type'] === 'html' ? do_shortcode((string) $f['code']) : (string) call_user_func(OneAds_Registry::$types[$ad['type']]['render'], $f, $ad);
        if (trim($code) === '' || preg_match('/<(script|iframe|object|embed|form)\b|\son\w+\s*=/i', $code)) continue;
        $link = preg_match('/<a\b[^>]*?\shref\s*=\s*(["\'])(.*?)\1/is', $code, $m) ? html_entity_decode($m[2], ENT_QUOTES, 'UTF-8') : '';
        if (strpos($link, '/') === 0 && strpos($link, '//') !== 0) $link = home_url($link);
        $out[$id] = array('id' => (int) $id, 'title' => (string) $ad['title'], 'link' => preg_match('~^https?://~i', $link) ? $link : home_url('/'), 'weight' => max(0, (int) $ad['weight']),
            'code' => $code, 'image' => $ad['type'] === 'image' ? array('breit' => (string) wp_get_attachment_image_url((int) $f['image'], 'full'), 'handy' => (string) wp_get_attachment_image_url((int) ($f['image_mobile'] ?: $f['image']), 'full')) : null,
            'label' => $ad['label'] === 'none' ? '' : wp_strip_all_tags(oneads_label($ad)));
    }
    return $out;
}

/**
 * Ein laufendes Banner. $form: „handy“ oder „breit“ als Bild, „html“ für Apps, die Seiten der Webseite zeigen.
 * Freigabe, Laufzeit und Statistik regeln OneAds und OneStream selbst. Läuft keins, bleibt der Platz leer.
 */
function zhk_offer($form = 'handy') {
    // HolDir Plus schaltet die Werbung ab.
    if (!apply_filters('zhk_show_ads', true)) return null;
    $all = array(); $own = wp_parse_url(home_url(), PHP_URL_HOST);
    foreach (zhk_oneads() as $id => $a) {
        $b = array('ad' => $id, 'label' => wp_parse_url($a['link'], PHP_URL_HOST) === $own ? 'Eigenwerbung' : 'Anzeige', 'title' => $a['title'], 'url' => add_query_arg('zhk_klick', $id, home_url('/')));
        $img = $a['image'] ?: zhk_picture($a);
        if ($form === 'html' && !$a['image']) $b = array('html' => $a['code'], 'label' => $a['label']) + $b;
        elseif (!empty($img[$form === 'html' ? 'handy' : $form])) $b['image'] = $img[$form === 'html' ? 'handy' : $form];
        else continue;
        $all[] = array($a['weight'], $b);
    }
    if (is_callable(array('OneStream_Campaigns', 'running')) && function_exists('onestream_file_url')) foreach ((array) OneStream_Campaigns::running('web') as $c) {
        if (empty($c['link']) || !onestream_file_url($c['banner'])) continue;
        $name = html_entity_decode((string) $c['company'], ENT_QUOTES, 'UTF-8');
        $all[] = array(1, array('ad' => (int) $c['id'], 'label' => preg_match('/^(OneBerlin|OneMultimedia|HolDir)/i', $name) ? 'Eigenwerbung' : 'Anzeige', 'title' => $name, 'url' => add_query_arg('obs_click', (int) $c['id'], home_url('/')), 'image' => (string) onestream_file_url($c['banner'])));
    }
    $sum = array_sum(array_column($all, 0)); if ($sum < 1) return null;
    $n = wp_rand(1, $sum);
    foreach ($all as $x) { $n -= $x[0]; if ($n <= 0) return $x[1]; }
    return null;
}

// ---------- Aus gestalteten Bannern ein Bild machen ----------
const ZHK_WIDTHS = array('handy' => array(480, 2), 'breit' => array(800, 1.5));

function zhk_picture_hash($a) { return substr(md5('2' . $a['code']), 0, 12); }
/** Fertige Bilder. Fehlen sie oder wurde das Banner geändert, entstehen sie im Hintergrund neu. */
function zhk_picture($a) {
    $p = get_post_meta($a['id'], '_zhk_bild', true); $p = is_array($p) ? $p : array();
    if (($p['hash'] ?? '') !== zhk_picture_hash($a)) zhk_picture_later($a['id']);
    return $p;
}
function zhk_picture_later($id, $try = 0) { if (!wp_next_scheduled('zhk_bild', array((int) $id, $try))) wp_schedule_single_event(time() + ($try ? 45 : 0), 'zhk_bild', array((int) $id, $try)); }
add_action('save_post_oneads_ad', function ($id) { if (get_post_status($id) === 'publish') zhk_picture_later($id); }, 99);
add_action('before_delete_post', function ($id) { foreach ((array) (get_post_meta($id, '_zhk_bild', true)['dateien'] ?? array()) as $f) wp_delete_file(zhk_picture_dir() . basename($f)); });
function zhk_picture_dir() { return trailingslashit(wp_upload_dir()['basedir']) . 'zaehlerheld-werbung/'; }

/** Den Bildschirmfoto-Dienst von WordPress.com fragen. Er braucht beim ersten Mal etwas, darum mehrere Versuche. */
add_action('zhk_bild', function ($id, $try = 0) {
    $a = zhk_oneads()[$id] ?? null; if (!$a || $a['image']) return;
    $hash = zhk_picture_hash($a); $old = get_post_meta($id, '_zhk_bild', true); $old = is_array($old) ? $old : array();
    if (($old['hash'] ?? '') === $hash) return;
    $new = array('hash' => $hash, 'dateien' => array()); $problem = '';
    foreach (ZHK_WIDTHS as $form => $w) {
        $px = (int) ($w[0] * $w[1]); $url = add_query_arg(array('zhk_bild' => $id, 'form' => $form, 'v' => $hash), home_url('/'));
        $r = wp_remote_get('https://s.wordpress.com/mshots/v1/' . rawurlencode($url) . '?w=' . $px . '&vpw=' . $px . '&vph=900', array('redirection' => 0, 'timeout' => 20));
        $img = !is_wp_error($r) && wp_remote_retrieve_response_code($r) === 200 && strpos((string) wp_remote_retrieve_header($r, 'content-type'), 'image/jpeg') === 0 ? zhk_trim(wp_remote_retrieve_body($r), $px) : '';
        if (!$img) { $problem = $form . ': ' . (is_wp_error($r) ? $r->get_error_message() : wp_remote_retrieve_response_code($r) . ' ' . wp_remote_retrieve_header($r, 'content-type')); break; }
        $name = $id . '-' . $hash . '-' . $form . '.jpg'; wp_mkdir_p(zhk_picture_dir());
        if (!file_put_contents(zhk_picture_dir() . $name, $img)) { $problem = 'speichern'; break; }
        $new['dateien'][] = $name; $new[$form] = trailingslashit(set_url_scheme(wp_upload_dir()['baseurl'], 'https')) . 'zaehlerheld-werbung/' . $name;
    }
    if ($problem) { update_post_meta($id, '_zhk_bild_problem', $try . ' ' . $problem); if ($try < 25) zhk_picture_later($id, $try + 1); return; }
    foreach (array_diff((array) ($old['dateien'] ?? array()), $new['dateien']) as $f) wp_delete_file(zhk_picture_dir() . basename($f));
    update_post_meta($id, '_zhk_bild', $new); delete_post_meta($id, '_zhk_bild_problem');
}, 10, 2);

/** Weißen Rand abschneiden. Ein leeres oder zu kleines Foto zählt nicht. */
function zhk_trim($bytes, $px) {
    $i = @imagecreatefromstring($bytes); if (!$i || imagesx($i) < $px * .9) return '';
    // Zeilen und Spalten mit nur einzelnen dunklen Punkten sind Bildstörungen am Rand, kein Banner.
    $w = imagesx($i); $h = imagesy($i); $rows = $cols = array();
    for ($y = 0; $y < $h; $y++) for ($x = 0; $x < $w; $x += 2) {
        $c = imagecolorat($i, $x, $y); if (min(($c >> 16) & 255, ($c >> 8) & 255, $c & 255) > 235) continue;
        $rows[$y] = ($rows[$y] ?? 0) + 1; $cols[$x] = ($cols[$x] ?? 0) + 1;
    }
    $rows = array_keys(array_filter($rows, function ($n) use ($w) { return $n >= $w * .01; })); $cols = array_keys(array_filter($cols, function ($n) { return $n >= 4; }));
    if (!$rows || !$cols) return '';
    sort($cols); $x0 = $cols[0]; $x1 = end($cols); $y0 = $rows[0]; $y1 = end($rows);
    if ($x1 - $x0 < $px * .3 || $y1 - $y0 < 40) return '';
    $k = imagecrop($i, array('x' => $x0, 'y' => $y0, 'width' => min($w - $x0, $x1 - $x0 + 2), 'height' => $y1 - $y0 + 1));
    ob_start(); imagejpeg($k, null, 90); return ob_get_clean();
}

/** Seite nur mit dem Banner, für das Foto. Innen in echter Handybreite, außen vergrößert, damit es scharf wird. */
add_action('template_redirect', function () {
    if (!isset($_GET['zhk_bild'])) return;
    $a = zhk_oneads()[absint($_GET['zhk_bild'])] ?? null; $form = isset(ZHK_WIDTHS[$_GET['form'] ?? '']) ? $_GET['form'] : 'handy';
    if (!$a) { status_header(404); exit; }
    list($w, $z) = ZHK_WIDTHS[$form]; status_header(200); header('Content-Type: text/html; charset=utf-8'); header('X-Robots-Tag: noindex');
    echo '<!doctype html><html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Banner</title>';
    if (empty($_GET['innen'])) {
        $src = add_query_arg(array('zhk_bild' => $a['id'], 'form' => $form, 'v' => zhk_picture_hash($a), 'innen' => 1), home_url('/'));
        echo '<style>html,body{margin:0;background:#fff;overflow:hidden}iframe{border:0;display:block;width:' . (int) $w . 'px;height:' . (int) (900 / $z) . 'px;transform:scale(' . (float) $z . ');transform-origin:0 0}</style><iframe src="' . esc_url($src) . '"></iframe></html>'; exit;
    }
    wp_print_font_faces();
    echo '<style>' . wp_get_global_stylesheet() . 'html,body{margin:0;padding:0;background:#fff}body>*{margin-top:0!important;margin-bottom:0!important}img{max-width:100%}.onx-text{padding:20px;border:2px solid #ddd;border-radius:12px}.onx-text-button{display:inline-block;padding:10px 16px;border-radius:8px;background:var(--onx-color);color:#fff;text-decoration:none}</style><body>' . $a['code']
        // Bewegung anhalten, sobald alles eingeblendet ist.
        . '<script>addEventListener("load",function(){document.getAnimations().forEach(function(a){a.pause();a.currentTime=1500})})</script></body></html>'; exit;
}, 0);

// ---------- Zählen ----------
function zhk_once($kind, $id) {
    $key = 'zhk_z_' . md5($kind . $id . wp_hash((string) ($_SERVER['REMOTE_ADDR'] ?? '')));
    if (get_transient($key)) return false;
    set_transient($key, 1, 30 * MINUTE_IN_SECONDS); return true;
}
/** Die Apps melden Einblendungen bei OneStream. Banner aus OneAds zählen dort nicht, darum hier in deren Statistik. */
add_filter('rest_request_before_callbacks', function ($res, $handler, $r) {
    if ($res !== null || $r->get_route() !== '/onestream/v1/hit' || $r->get_param('kind') !== 'view') return $res;
    $id = absint($r->get_param('id')); if (!$id || get_post_type($id) !== 'oneads_ad' || !isset(zhk_oneads()[$id])) return $res;
    if (oneads_settings()['tracking'] && zhk_once('i', $id)) oneads_count($id, 1, 0);
    return rest_ensure_response(array('ok' => true));
}, 10, 3);
add_action('template_redirect', function () {
    if (!isset($_GET['zhk_klick'])) return;
    $id = absint($_GET['zhk_klick']); $a = zhk_oneads()[$id] ?? null; nocache_headers();
    if (!$a) { wp_safe_redirect(home_url('/')); exit; }
    if (oneads_settings()['tracking'] && zhk_once('c', $id)) oneads_count($id, 0, 1);
    wp_redirect(esc_url_raw($a['link']), 302); exit; // Ziel steht in der Anzeige, nicht in der Adresse.
}, 0);

// ---------- Apps, die Seiten der Webseite zeigen ----------
/** Oben auf der Startseite jeder App. Das Banner holt der Browser selbst, weil die Seiten zwischengespeichert sind. */
add_action('wp_body_open', function () {
    $path = trailingslashit((string) wp_parse_url((string) ($_SERVER['REQUEST_URI'] ?? ''), PHP_URL_PATH));
    if (!in_array($path, array('/markt/', '/immobilien/', '/news/', '/partner/', '/shop/', '/medien/'), true) || !apply_filters('zhk_show_ads', true)) return;
    ?><div id="zhk-ad" hidden></div><style>#zhk-ad{box-sizing:border-box;max-width:1200px;margin:12px auto;padding:0 16px}#zhk-ad>small{display:block;font-size:12px;opacity:.7;margin-bottom:4px}#zhk-ad>a>img{display:block;width:100%;height:auto;border-radius:12px}#zhk-ad>div>*{margin-top:0!important;margin-bottom:0!important}</style>
<script>(function(){if(!/HolDir(Gebraucht|Immo|News|Partner|Shop|Medien)App/.test(navigator.userAgent))return;var p=document.getElementById("zhk-ad"),J={"Content-Type":"application/json"};
fetch(<?php echo wp_json_encode(rest_url('holdir-plus/v1/banner')); ?>,{method:"POST",headers:J,body:'{"form":"html"}'}).then(function(r){return r.json()}).then(function(d){var b=d.banner;if(!b)return;
if(b.label){var s=document.createElement("small");s.textContent=b.label;p.appendChild(s)}var e;
if(b.html){e=document.createElement("div");e.innerHTML=b.html;[].forEach.call(e.querySelectorAll("a"),function(a){a.href=b.url})}else{e=document.createElement("a");e.href=b.url;var i=new Image();i.src=b.image;i.alt=b.title;e.appendChild(i)}
p.appendChild(e);p.hidden=false;new IntersectionObserver(function(x,o){if(!x.some(function(y){return y.isIntersecting}))return;o.disconnect();fetch(<?php echo wp_json_encode(rest_url('onestream/v1/hit')); ?>,{method:"POST",headers:J,body:JSON.stringify({kind:"view",id:b.ad})}).catch(function(){})},{threshold:.5}).observe(p)}).catch(function(){})})()</script><?php
});
