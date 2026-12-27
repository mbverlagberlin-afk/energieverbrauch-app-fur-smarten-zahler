<?php // Werbung im Konto: eigene Angebote und die Banner der Firmen, die unter „Werben“ gebucht haben. Keine fremden Netzwerke.
if (!defined('ABSPATH')) exit;

/** Titel, Text, Seite, Beschriftung des Knopfs und wahlweise das Produkt, von dem Bild und Verfügbarkeit kommen. */
function zhk_offers() {
    return apply_filters('zhk_offers', array(
        array('Rundumheld für deinen Windows-PC', 'Prüfen, aufräumen, reparieren und sichern in einem Programm.', '/software/onepc-guard/', 'Rundumheld ansehen', 289860),
        array('Stilles Wasser', 'Ein Fall für Kommissarin Halim. Der Krimi aus dem OneBerlin Verlag.', '/shop/stilles-wasser/', 'Zum Buch', 478418),
        array('Wenn links und die Mitte blockiert sind, bleibt nur noch rechts', 'Politischer Stillstand und die Suche nach einem Ausweg. Sachbuch aus dem OneBerlin Verlag.', '/shop/wenn-links-und-die-mitte-blockiert-sind-bleibt-nur-noch-rechts/', 'Zum Buch', 478416),
        array('HolDirGebraucht', 'Kleinanzeigen kaufen und verkaufen, kostenlos einstellen.', '/markt/', 'Zum Marktplatz', 0),
        array('HolDirImmo', 'Wohnungen und Häuser finden oder selbst anbieten.', '/immobilien/', 'Zu den Immobilien', 0),
        array('Klangblick', 'Radio, Alben und Hörbücher zum Anhören, als App und im Browser.', '/stream/', 'Reinhören', 0),
    ));
}

/** Laufende Firmenbanner aus der Werbeverwaltung von OneStream. Freigabe, Laufzeit und Statistik regelt sie selbst. */
function zhk_campaign() {
    if (!is_callable(array('OneStream_Campaigns', 'running')) || !function_exists('onestream_file_url')) return null;
    $all = array_filter((array) OneStream_Campaigns::running('web'), function ($c) { return !empty($c['link']); });
    if (!$all) return null;
    $c = $all[array_rand($all)];
    return array('ad' => (int) $c['id'], 'label' => 'Anzeige', 'title' => html_entity_decode($c['company'], ENT_QUOTES, 'UTF-8'), 'text' => '', 'button' => 'Zur Webseite', 'url' => add_query_arg('obs_click', (int) $c['id'], home_url('/')), 'image' => (string) onestream_file_url($c['banner']));
}

/** Läuft Firmenwerbung, wechselt sie sich mit eigenen Angeboten ab. Produkte, die es nicht mehr gibt, fallen weg. */
function zhk_offer() {
    // HolDir Plus schaltet die Werbung ab.
    if (!apply_filters('zhk_show_ads', true)) return null;
    $c = zhk_campaign(); if ($c && wp_rand(0, 1)) return $c;
    $all = zhk_offers(); shuffle($all);
    foreach ($all as $o) {
        list($title, $text, $path, $button, $id) = $o; $image = '';
        if ($id) {
            $p = function_exists('wc_get_product') ? wc_get_product($id) : null;
            if (!$p || $p->get_status() !== 'publish') continue;
            $image = $p->get_image_id() ? (string) wp_get_attachment_image_url($p->get_image_id(), 'medium') : '';
        }
        return array('ad' => 0, 'label' => 'Eigenwerbung', 'title' => $title, 'text' => $text, 'button' => $button, 'url' => home_url($path), 'image' => $image);
    }
    return $c;
}
