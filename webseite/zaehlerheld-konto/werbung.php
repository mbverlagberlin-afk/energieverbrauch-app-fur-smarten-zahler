<?php // Eigenwerbung: nur eigene Angebote, ohne fremde Netzwerke, ohne Zählung und ohne Cookies.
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

/** Ein zufälliges Angebot. Produkte, die es nicht mehr gibt, fallen weg. */
function zhk_offer() {
    $all = zhk_offers(); shuffle($all);
    foreach ($all as $o) {
        list($title, $text, $path, $button, $id) = $o; $image = '';
        if ($id) {
            $p = function_exists('wc_get_product') ? wc_get_product($id) : null;
            if (!$p || $p->get_status() !== 'publish') continue;
            $image = $p->get_image_id() ? (string) wp_get_attachment_image_url($p->get_image_id(), 'medium') : '';
        }
        return array('title' => $title, 'text' => $text, 'button' => $button, 'url' => home_url($path), 'image' => $image);
    }
    return null;
}
