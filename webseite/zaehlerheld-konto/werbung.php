<?php // Werbung im Konto und in der App: nur Banner aus dem Werbebereich der Webseite, eigene und die der Firmen mit Werbe-Abo.
if (!defined('ABSPATH')) exit;

/** Ein laufendes Banner aus der Werbeverwaltung von OneStream. Freigabe, Laufzeit und Statistik regelt sie selbst. Läuft keins, bleibt der Platz leer. */
function zhk_offer() {
    // HolDir Plus schaltet die Werbung ab.
    if (!apply_filters('zhk_show_ads', true)) return null;
    if (!is_callable(array('OneStream_Campaigns', 'running')) || !function_exists('onestream_file_url')) return null;
    $all = array_filter((array) OneStream_Campaigns::running('web'), function ($c) { return !empty($c['link']) && onestream_file_url($c['banner']); });
    if (!$all) return null;
    $c = $all[array_rand($all)]; $name = html_entity_decode((string) $c['company'], ENT_QUOTES, 'UTF-8');
    return array('ad' => (int) $c['id'], 'label' => preg_match('/^(OneBerlin|OneMultimedia|HolDir)/i', $name) ? 'Eigenwerbung' : 'Anzeige', 'title' => $name, 'url' => add_query_arg('obs_click', (int) $c['id'], home_url('/')), 'image' => (string) onestream_file_url($c['banner']));
}
