<?php // Werbung für alle Apps: Banner aus OneAds und gebuchte Banner der Firmen aus OneStream. Keine Werbenetzwerke.
if (!defined('ABSPATH')) exit;

/**
 * Eigene Anzeigen aus OneAds, die auch in Apps laufen dürfen. Google-Werbung, YouTube und Code mit fremden Skripten bleiben draußen,
 * weil dafür eine Einwilligung nötig wäre. „alt“: läuft auch in älteren App-Fassungen, die nur ein Bild zeigen.
 */
function zhk_oneads() {
    $out = array();
    if (!function_exists('oneads_all_ads') || !class_exists('OneAds_Conditions')) return $out;
    $places = oneads_modules('positions'); $types = oneads_modules('types'); $now = new DateTimeImmutable('now', wp_timezone());
    foreach (oneads_all_ads() as $id => $ad) {
        if (!in_array($ad['type'], array('image', 'html', 'text', 'video'), true) || !isset($types[$ad['type']]) || oneads_needs_consent($ad)) continue;
        $over = ($places[$ad['position']]['group'] ?? '') === 'overlay';
        if (!isset($places[$ad['position']]) || !OneAds_Conditions::scheduled($ad['schedule'], $now) || oneads_limit_reached($ad)) continue;
        $f = $ad['f'][$ad['type']]; $code = $ad['type'] === 'html' ? do_shortcode((string) $f['code']) : (string) call_user_func(OneAds_Registry::$types[$ad['type']]['render'], $f, $ad);
        if (trim($code) === '' || preg_match('/<(iframe|object|embed|form)\b|<script\b[^>]*\ssrc\s*=/i', $code)) continue;
        if ($ad['type'] === 'video' && !zhk_own_files($code)) continue;
        $link = preg_match('/<a\b[^>]*?\shref\s*=\s*(["\'])(.*?)\1/is', $code, $m) ? html_entity_decode($m[2], ENT_QUOTES, 'UTF-8') : '';
        $link = zhk_full_link($link);
        preg_match_all('/<a\b[^>]*?\shref\s*=\s*(["\'])(.*?)\1/is', $code, $m);
        $links = array_values(array_unique(array_map(function ($u) { return html_entity_decode($u, ENT_QUOTES, 'UTF-8'); }, $m[2])));
        $out[$id] = array('id' => (int) $id, 'title' => (string) $ad['title'], 'link' => $link, 'links' => $links, 'weight' => max(0, (int) $ad['weight']),
            'code' => $code, 'image' => $ad['type'] === 'image' ? array('breit' => (string) wp_get_attachment_image_url((int) $f['image'], 'full'), 'handy' => (string) wp_get_attachment_image_url((int) ($f['image_mobile'] ?: $f['image']), 'full')) : null,
            'label' => $ad['label'] === 'none' ? '' : wp_strip_all_tags(oneads_label($ad)), 'over' => $over, 'ad' => $ad,
            'alt' => !$over && $ad['type'] !== 'video' && !preg_match('/<script\b|\son\w+\s*=/i', $code));
    }
    return $out;
}

function zhk_full_link($u) {
    if (strpos($u, '/') === 0 && strpos($u, '//') !== 0) $u = home_url($u);
    return preg_match('~^https?://~i', $u) ? $u : home_url('/');
}
/** „Eigenwerbung“ nur, wenn wirklich jeder Link des Banners auf die eigene Webseite führt. */
function zhk_label($a) {
    foreach ($a['links'] ?: array($a['link']) as $u) if (wp_parse_url(zhk_full_link($u), PHP_URL_HOST) !== wp_parse_url(home_url(), PHP_URL_HOST)) return 'Anzeige';
    return 'Eigenwerbung';
}
/** Kennung einer Auslieferung, damit Banner mit mehreren Zielen (wechselnde Werbung) das angetippte Ziel melden können. */
function zhk_token($r = '') { $r = $r ?: strtolower(wp_generate_password(8, false)); return $r . substr(wp_hash('zhk_ziel' . $r), 0, 10); }
function zhk_token_ok($t) { return is_string($t) && preg_match('/^[a-z0-9]{18}$/', $t) && hash_equals(zhk_token(substr($t, 0, 8)), $t); }

/** Lädt der Code nur Bilder, Schriften und Videos von der eigenen Webseite? Sonst bekämen Fremde die IP-Adresse der App-Nutzer. */
function zhk_own_files($code) {
    $own = preg_quote((string) wp_parse_url(home_url(), PHP_URL_HOST), '~');
    $code = preg_replace('~<a\b[^>]*>~i', '', $code); // Links laden nichts
    preg_match_all('~(?:\bsrc\s*=|\bsrcset\s*=|\bposter\s*=|\bhref\s*=|url\(|@import)\s*["\']?\s*((?:https?:)?//[^"\'\s)>]+)~i', $code, $m);
    foreach ($m[1] as $u) if (!preg_match('~^(https?:)?//(' . $own . '|i\d\.wp\.com/' . $own . ')(:\d+)?/~i', $u)) return false;
    return true;
}

/** Firmenbanner aus OneStream, die gerade laufen: Nummer => Angaben. */
function zhk_companies() {
    $out = array();
    if (is_callable(array('OneStream_Campaigns', 'running')) && function_exists('onestream_file_url')) foreach ((array) OneStream_Campaigns::running('web') as $c) {
        if (empty($c['link']) || !onestream_file_url($c['banner'])) continue;
        $name = html_entity_decode((string) $c['company'], ENT_QUOTES, 'UTF-8');
        $out[(int) $c['id']] = array('ad' => (int) $c['id'], 'label' => preg_match('/^(OneBerlin|OneMultimedia|HolDir)/i', $name) ? 'Eigenwerbung' : 'Anzeige', 'title' => $name, 'url' => add_query_arg('obs_click', (int) $c['id'], home_url('/')), 'image' => (string) onestream_file_url($c['banner']));
    }
    return $out;
}

function zhk_pick($all) {
    $sum = array_sum(array_column($all, 0)); if ($sum < 1) return null;
    $n = wp_rand(1, $sum);
    foreach ($all as $x) { $n -= $x[0]; if ($n <= 0) return $x[1]; }
    return null;
}

/**
 * Neue Fassung: Die Apps zeigen das echte Banner als kleine Seite, mit Bewegung und genau so, wie es angelegt wurde.
 * „banner“ steht fest im Platz der App. „fenster“ ist ein Popup, ein Einschub oder eine Leiste und kommt zusätzlich, wie auf der Webseite.
 * $not: Nummern, die auf der Seite schon zu sehen sind.
 * nach: Sekunden bis zum Erscheinen. pause: Minuten bis zum nächsten Mal, 0 immer, -1 einmal je Start, -2 nur einmal.
 */
function zhk_live($form, $not = array()) {
    $out = array('banner' => null, 'fenster' => null);
    if (!apply_filters('zhk_show_ads', true)) return $out;
    $device = $form === 'breit' || ($form === 'html' && !wp_is_mobile()) ? 'desktop' : 'mobile';
    $fixed = $over = array();
    foreach (zhk_oneads() as $id => $a) {
        if (in_array($id, $not, true) || !in_array($device, (array) $a['ad']['devices'], true)) continue;
        if (!$a['over'] && !zhk_own_files($a['code']) && empty(zhk_picture($a)[$form === 'breit' ? 'breit' : 'handy'])) continue; // Foto entsteht noch
        $b = array('ad' => $id, 'label' => zhk_label($a), 'title' => $a['title'], 'url' => add_query_arg('zhk_klick', $id, home_url('/')), 'seite' => zhk_live_url($id, $form, zhk_picture_hash($a)));
        if (count($a['links']) > 1) { $t = zhk_token(); $b['url'] = add_query_arg('t', $t, $b['url']); $b['seite'] = add_query_arg('t', $t, $b['seite']); }
        if (!$a['over']) { $fixed[] = array($a['weight'], $b); continue; }
        if ($form === 'html') continue; // Auf der Webseite zeigt OneAds diese selbst.
        $ad = $a['ad']; $wait = (int) ($ad['f'][$ad['trigger']]['seconds'] ?? 0); $day = 1440;
        $over[] = array($a['weight'], $b + array('art' => $ad['position'], 'seite_rechts' => ($ad['f']['slide_in']['side'] ?? 'right') === 'right', 'breite' => (int) ($ad['f'][$ad['position']]['width'] ?? 0),
            'nach' => $ad['trigger'] === 'immediate' ? 1 : max(1, $wait ?: 10),
            'pause' => array('always' => 0, 'session' => -1, 'once' => -2, 'day' => $day, 'days' => $day * max(1, (int) $ad['frequency_days']))[$ad['frequency']] ?? -1));
    }
    foreach (zhk_companies() as $id => $c) { unset($c['image']); $fixed[] = array(1, $c + array('seite' => zhk_live_url($id, $form, '1'))); }
    return array('banner' => zhk_pick($fixed), 'fenster' => zhk_pick($over));
}
function zhk_live_url($id, $form, $v) { return add_query_arg(array('zhk_live' => $id, 'form' => $form, 'v' => $v), home_url('/')); }

/**
 * Ein laufendes Banner für ältere Fassungen. $form: „handy“ oder „breit“ als Bild, „html“ für Apps, die Seiten der Webseite zeigen.
 * Freigabe, Laufzeit und Statistik regeln OneAds und OneStream selbst. Läuft keins, bleibt der Platz leer.
 */
function zhk_offer($form = 'handy') {
    // HolDir Plus schaltet die Werbung ab.
    if (!apply_filters('zhk_show_ads', true)) return null;
    $all = array();
    foreach (zhk_oneads() as $id => $a) {
        if (!$a['alt']) continue;
        $b = array('ad' => $id, 'label' => zhk_label($a), 'title' => $a['title'], 'url' => add_query_arg('zhk_klick', $id, home_url('/')));
        $img = $a['image'] ?: zhk_picture($a);
        if ($form === 'html' && !$a['image']) $b = array('html' => $a['code'], 'label' => $a['label']) + $b;
        elseif (!empty($img[$form === 'html' ? 'handy' : $form])) $b['image'] = $img[$form === 'html' ? 'handy' : $form];
        else continue;
        $all[] = array($a['weight'], $b);
    }
    foreach (zhk_companies() as $c) $all[] = array(1, $c);
    return zhk_pick($all);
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
    $a = zhk_oneads()[$id] ?? null; if (!$a || $a['image'] || $a['ad']['type'] === 'video') return;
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

// ---------- Das echte Banner als Seite ----------
/**
 * Durchsichtige Seite nur mit dem Banner. Höhe, Klick und Schließen meldet sie über den Seitentitel (Android) und per Nachricht (Rahmen).
 * Fremde Adressen sperrt der Browser über die Inhaltsregel.
 */
add_action('template_redirect', function () {
    if (!isset($_GET['zhk_live'])) return;
    $id = absint($_GET['zhk_live']); $form = in_array($_GET['form'] ?? '', array('breit', 'handy', 'html'), true) ? $_GET['form'] : 'handy';
    $a = zhk_oneads()[$id] ?? null; $c = $a ? null : (zhk_companies()[$id] ?? null); $over = $a && $a['over'];
    if (!$a && !$c) { status_header(404); nocache_headers(); exit; }
    if ($c) $body = '<img class="onx-img" src="' . esc_url($c['image']) . '" alt="' . esc_attr($c['title']) . '">';
    elseif ($over) {
        $ad = $a['ad']; $ad['closable'] = 1; // In einer App muss sich jedes Fenster schließen lassen.
        $body = str_replace(array('<template class="onx-consent">', '</template>'), '', oneads_render_ad($ad, 'overlay'));
    } else $body = '<div class="onx-body onx-type-' . esc_attr($a['ad']['type']) . '">' . $a['code'] . '</div>';
    // Fremde Bilder im Code: dann das fertige Foto des Banners zeigen.
    if ($a && !$over && !zhk_own_files($a['code'])) {
        $p = zhk_picture($a); $src = $p[$form === 'breit' ? 'breit' : 'handy'] ?? '';
        if (!$src) { status_header(404); nocache_headers(); exit; }
        $body = '<img class="onx-img" src="' . esc_url($src) . '" alt="' . esc_attr($a['title']) . '">';
    }
    $link = $c ? $c['url'] : add_query_arg('zhk_klick', $id, home_url('/')); $goal = $a && count($a['links']) > 1 && zhk_token_ok($_GET['t'] ?? '') ? $_GET['t'] : '';
    if ($goal) $link = add_query_arg('t', $goal, $link);
    $host = 'https://' . wp_parse_url(home_url(), PHP_URL_HOST) . ' https://*.wp.com';
    status_header(200); header('Content-Type: text/html; charset=utf-8'); header('X-Robots-Tag: noindex'); header('Cache-Control: public, max-age=300'); header_remove('X-Frame-Options');
    header("Content-Security-Policy: default-src 'none'; img-src 'self' $host data:; media-src 'self' $host; font-src 'self' $host data:; style-src 'self' $host 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; base-uri 'none'");
    echo '<!doctype html><html lang="de" class="' . ($over ? 'fenster ' . esc_attr($a['ad']['position']) : 'platz') . '"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Banner</title>';
    if (function_exists('oneads_settings') && defined('ONEADS_FILE')) echo '<link rel="stylesheet" href="' . esc_url(plugins_url('assets/front.css', ONEADS_FILE)) . '">';
    wp_print_font_faces();
    ?><style><?php echo wp_get_global_stylesheet(); ?>
html,body{margin:0!important;padding:0!important;background:transparent!important;overflow:hidden;-webkit-tap-highlight-color:transparent}
.platz body>*,.platz .onx-body>*{margin-top:0!important;margin-bottom:0!important}.platz .onx-body{display:flow-root}.platz img.onx-img,.platz video{width:100%;height:auto;display:block}
.fenster:not(.popup) .onx-overlay{position:relative!important;inset:auto!important}.slide_in .onx-overlay{width:auto;max-width:none;margin:16px}.fenster .onx-label{text-align:left}</style><body><?php echo $body; ?>
<script>(function(){var U=<?php echo wp_json_encode($link); ?>,N=<?php echo (int) $id; ?>,D=<?php echo (int) ($over ? $a['ad']['close_delay'] : 0); ?>,F=window.parent!==window,H=document.documentElement,o=document.querySelector(".onx-overlay"),last=0,
Z=<?php echo wp_json_encode($goal ? add_query_arg(array('zhk_ziel' => $id, 't' => $goal), home_url('/')) : ''); ?>,L=<?php echo wp_json_encode($goal ? $a['links'] : array()); ?>,known=-1;
// Bei mehreren Zielen vorab melden, welches gerade zu sehen ist. App und Webseite kennen nur eine Klickadresse.
function goal(a){var k=a&&Z?L.indexOf(a.getAttribute("href")):-1;if(k<0||k===known)return null;return fetch(Z+"&k="+k,{method:"POST",keepalive:true}).then(function(){known=k}).catch(function(){})}
function open(a){function g(){if(F)say("klick",1);else location.href=U}var p=goal(a);if(!p)return g();var d=0;function once(){if(!d++)g()}p.then(once);setTimeout(once,1500)}
if(Z){addEventListener("load",function(){goal([].find.call(document.querySelectorAll("a[href]"),function(x){return x.getClientRects().length}))});document.addEventListener("pointerdown",function(e){goal(e.target.closest("a"))})}
function say(k,v){if(F){var m={zhk:N};m[k]=v;parent.postMessage(m,"*")}else document.title=k+":"+v}
function size(){var e=o||document.body,h=Math.ceil(e.getBoundingClientRect().height)+(o&&H.classList.contains("slide_in")?32:0);if(h&&h!==last){last=h;say("hoehe",h)}}
document.addEventListener("click",function(e){var x=o&&e.target.closest(".onx-close"),w=o&&e.target===o;if(x||(w&&H.classList.contains("popup")&&!(o.querySelector(".onx-close")||{}).hidden)){e.preventDefault();o.classList.remove("onx-open");setTimeout(function(){say("zu",1)},250);return}
if(w)return;var l=e.target.closest("a");if(l||!document.querySelector("a[href]")){e.preventDefault();open(l)}});
if(o){o.hidden=false;var c=o.querySelector(".onx-close");if(c&&D){c.hidden=true;setTimeout(function(){c.hidden=false},D*1000)}requestAnimationFrame(function(){requestAnimationFrame(function(){o.classList.add("onx-open")})})}
new ResizeObserver(size).observe(o||document.body);addEventListener("load",size);size()})()</script></body></html><?php exit;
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
    if (!isset($_GET['zhk_ziel'])) return;
    nocache_headers(); $a = zhk_oneads()[absint($_GET['zhk_ziel'])] ?? null; $t = $_GET['t'] ?? ''; $k = absint($_GET['k'] ?? 0);
    if (!$a || !isset($a['links'][$k]) || !zhk_token_ok($t)) { status_header(400); exit; }
    set_transient('zhk_ziel_' . $t, $k, 2 * HOUR_IN_SECONDS); status_header(204); exit;
}, 0);
add_action('template_redirect', function () {
    if (!isset($_GET['zhk_klick'])) return;
    $id = absint($_GET['zhk_klick']); $a = zhk_oneads()[$id] ?? null; nocache_headers();
    if (!$a) { wp_safe_redirect(home_url('/')); exit; }
    if (oneads_settings()['tracking'] && zhk_once('c', $id)) oneads_count($id, 0, 1);
    $link = $a['link']; $t = $_GET['t'] ?? ''; $k = zhk_token_ok($t) ? get_transient('zhk_ziel_' . $t) : false;
    if ($k !== false && isset($a['links'][(int) $k])) $link = zhk_full_link($a['links'][(int) $k]);
    wp_redirect(esc_url_raw($link), 302); exit; // Ziel steht in der Anzeige, nicht in der Adresse.
}, 0);

// ---------- Webseite und Apps, die Seiten der Webseite zeigen ----------
/** Bannerplatz. Das Banner holt der Browser selbst, weil die Seiten zwischengespeichert sind. Jedes neue Banner läuft dort von allein mit. */
function zhk_place() {
    static $done = false; if ($done || !apply_filters('zhk_show_ads', true)) return '';
    $done = true; ob_start();
    ?><div id="zhk-ad" hidden></div><style>#zhk-ad{box-sizing:border-box;width:100%;max-width:1200px;margin:12px auto;padding:0 16px}#zhk-ad>small:not([hidden]){display:block}#zhk-ad>small{font-size:12px;opacity:.7;margin-bottom:4px}#zhk-ad>iframe{display:block;width:100%;height:0;border:0;background:transparent;color-scheme:normal}</style>
<script>(function(){var p=document.getElementById("zhk-ad"),J={"Content-Type":"application/json"},R=<?php echo wp_json_encode(rest_url()); ?>;
function go(){var n=[].map.call(document.querySelectorAll("[data-onx]"),function(e){try{return e.getClientRects().length?JSON.parse(e.getAttribute("data-onx")).id:0}catch(x){return 0}}).filter(Boolean);
fetch(R+"holdir-plus/v1/banner",{method:"POST",headers:J,body:JSON.stringify({form:"html",live:true,ohne:n})}).then(function(r){return r.json()}).then(function(d){var b=d.banner;if(!b||!b.seite)return;
var s=document.createElement("small"),f=document.createElement("iframe");s.textContent=b.label;s.hidden=true;f.title=b.title;f.setAttribute("scrolling","no");f.sandbox="allow-scripts allow-same-origin";
addEventListener("message",function(e){if(e.source!==f.contentWindow||!e.data||e.data.zhk!==b.ad)return;if(e.data.hoehe)s.hidden=!b.label,f.style.height=Math.min(900,Number(e.data.hoehe)||0)+"px";if(e.data.klick)location.href=b.url});
p.hidden=false;f.src=b.seite;p.append(s,f);
new IntersectionObserver(function(x,o){if(!x.some(function(y){return y.isIntersecting&&f.offsetHeight>10}))return;o.disconnect();fetch(R+"onestream/v1/hit",{method:"POST",headers:J,body:JSON.stringify({kind:"view",id:b.ad})}).catch(function(){})},{threshold:.5}).observe(f)}).catch(function(){})}
if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",go);else go()})()</script><?php
    return ob_get_clean();
}
add_shortcode('werbebanner', 'zhk_place');
/** Oben auf den Startseiten der Bereiche, im Browser und in den Apps. */
add_action('wp_body_open', function () {
    $path = trailingslashit((string) wp_parse_url((string) ($_SERVER['REQUEST_URI'] ?? ''), PHP_URL_PATH));
    if (in_array($path, array('/markt/', '/immobilien/', '/news/', '/partner/', '/shop/', '/medien/'), true)) echo zhk_place();
});
