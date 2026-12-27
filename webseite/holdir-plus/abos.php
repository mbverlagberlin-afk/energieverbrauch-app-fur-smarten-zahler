<?php // Alte Links auf die frühere Seite „Abos“ führen zu HolDir Plus.
if (!defined('ABSPATH')) exit;
add_action('template_redirect', function () {
    if (hdp_url() && preg_match('~^/abos/?$~', (string) wp_parse_url($_SERVER['REQUEST_URI'] ?? '', PHP_URL_PATH))) { wp_safe_redirect(hdp_url(), 301); exit; }
}, 1);
