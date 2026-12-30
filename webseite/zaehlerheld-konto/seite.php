<?php // Seite für Besucher ohne Anmeldung. Wird von zhk_page_html() eingebunden und nutzt deren Variablen.
if (!defined('ABSPATH')) exit;
wp_enqueue_style('zhk-seite', $url . 'seite.css', array('zhk'), $v);
$app = esc_url(add_query_arg('zhk_app', 1, get_permalink())); $here = esc_url(get_permalink());
$img = function ($file, $alt, $w, $h, $class = '', $lazy = true) use ($url) {
    return '<img class="' . esc_attr($class) . '" src="' . esc_url($url . $file) . '" alt="' . esc_attr($alt) . '" width="' . (int) $w . '" height="' . (int) $h . '"' . ($lazy ? ' loading="lazy"' : '') . ' decoding="async" data-no-lazy="1">';
};
// phpcs:disable WordPress.Security.EscapeOutput ?>
<div class="zhk zl">
  <section class="zl-hero"><div class="zl-in">
    <div class="zl-copy">
      <p class="zl-name"><?php echo $img('symbol.webp', '', 48, 48, '', false); ?>Zählerheld für Android</p>
      <h1>Strom, Heizung und Wasser endlich im Griff</h1>
      <p class="zl-lead">Zählerheld zeigt dir jeden Tag, was du verbrauchst, was es kostet und wie es zum Vorjahr steht. Mit smartem Stromzähler automatisch, sonst per Foto oder von Hand.</p>
      <div class="zl-cta"><a class="zhk-btn zl-main" href="<?php echo $app; ?>">App kostenlos holen</a><a class="zhk-btn zl-second" href="#zhk-neu">Konto anlegen</a></div>
      <p class="zl-note">Ab Android 8. Schon ein Konto? <a href="#zhk-login">Anmelden</a></p>
    </div>
    <div class="zl-phones"><?php echo $img('app2-nebenkosten.webp', 'Vergleich zweier Nebenkostenabrechnungen in der App', 520, 1118, 'zl-phone zl-back', false), $img('app2-verbrauch.webp', 'Übersicht der App mit aktuellem Verbrauch, Kosten und Monatsverlauf', 520, 1118, 'zl-phone', false); ?></div>
  </div></section>

  <?php require __DIR__ . '/teilen.php'; ?>

  <section class="zl-sec"><div class="zl-in">
    <h2>Das kann die App</h2>
    <div class="zl-grid">
      <article class="zl-tile zl-green"><div><h3>Sehen, was gerade läuft</h3><p>Aktueller Verbrauch, Zählerstand und Kosten pro Stunde. Dazu Tag, Woche, Monat und Jahr im Vergleich.</p></div><?php echo $img('app2-strom.webp', 'Stromverbrauch pro Tag im Monat', 520, 1118, 'zl-crop'); ?></article>
      <article class="zl-tile zl-orange"><div><h3>Mit dem Vorjahr vergleichen</h3><p>Zwölf Monate neben dem Jahr davor. Bei der Heizung siehst du auch, ob es draußen kälter war.</p></div><?php echo $img('app2-statistik.webp', 'Heizung der letzten zwölf Monate im Vergleich zum Jahr davor, dazu die Außentemperatur', 520, 1118, 'zl-crop'); ?></article>
      <article class="zl-tile zl-white"><div><h3>Jeden Zähler an seinem Platz</h3><p>Strom, Solar, Gas, Fernwärme, Öl, Pellets und Wasser, nach Räumen geordnet. Den Zählerstand liest die App vom Foto ab.</p></div><?php echo $img('app2-zaehler.webp', 'Zähler für Wasser, Strom und Gas, nach Räumen geordnet', 520, 1118, 'zl-crop'); ?></article>
      <article class="zl-tile zl-blue"><div><h3>Alles auf dem Startbildschirm</h3><p>Mit vier Widgets siehst du deinen Verbrauch, ohne die App zu öffnen.</p></div><div class="zl-widgets"><?php echo $img('widget-breit.webp', 'Widget mit Strom, Heizung und Wasser', 680, 300), $img('widget-strom.webp', 'Widget für Strom', 340, 340), $img('widget-wasser.webp', 'Widget für Wasser', 340, 340); ?></div></article>
      <article class="zl-tile zl-dark"><div><h3>Wissen, was auf dich zukommt</h3><p>Die Prognose rechnet zwölf Monate voraus. Trägst du deinen Abschlag ein, siehst du, ob er reicht.</p></div><?php echo $img('app-prognose.webp', 'Prognose für zwölf Monate mit Kosten für Strom, Heizung und Wasser', 730, 482, 'zl-card'); ?></article>
      <article class="zl-tile zl-white"><div><h3>Wohnung und Verträge im Blick</h3><p>Trage Miete, Strom und Internet ein. Du siehst die Summe im Monat und bis wann du kündigen kannst.</p></div><?php echo $img('app2-wohnung.webp', 'Verträge einer Wohnung mit monatlichen Kosten und Kündigungstermin', 520, 1118, 'zl-crop'); ?></article>
    </div>
    <div class="zl-with"><h3>Verbindet sich mit</h3><ul><li>Inexogy <small>früher Discovergy</small></li><li>Tibber</li><li>Powerfox</li><li>Home Assistant</li></ul><p>Kein smarter Zähler? Dann fotografierst du den Zählerstand oder tippst ihn ein. Zählerheld ist unabhängig und kein Angebot der genannten Anbieter.</p></div>
  </div></section>

  <section class="zl-sec zl-tint"><div class="zl-in zl-split">
    <div class="zl-shot"><?php echo $img('app2-nebenkosten.webp', 'Die App zeigt mit Beispielwerten, welche Nebenkosten teurer und welche günstiger geworden sind', 520, 1118, 'zl-phone'); ?></div>
    <div><h2>Nebenkosten prüfen, in der App und hier</h2>
      <p class="zl-text">Lass deine Betriebskostenabrechnung aus dem PDF auslesen oder trage sie von Hand ein. Zählerheld vergleicht die Jahre Posten für Posten und zeigt, ob es am Verbrauch oder am Preis liegt.</p>
      <dl class="zl-price"><div><dt>Eintragen und vergleichen</dt><dd>kostenlos</dd></div><div><dt>Abrechnung auslesen</dt><dd>kostenlos</dd></div><div><dt>Auf jedem Gerät ansehen</dt><dd>kostenlos</dd></div></dl>
      <p class="zl-text">Deine Datei bleibt auf deinem Gerät, nur der Text daraus wird kurz ausgewertet und nicht gespeichert.</p>
      <a class="zhk-btn" href="#zhk-neu">Kostenloses Konto anlegen</a></div>
  </div></section>

  <section class="zl-sec"><div class="zl-in">
    <h2>So holst du dir die App</h2>
    <div class="zl-get"><ol class="zl-steps">
      <li><h3>Herunterladen</h3><p>Öffne diese Seite auf deinem Android-Handy und tippe auf „App kostenlos holen“.</p></li>
      <li><h3>Installieren</h3><p>Öffne die Datei. Fragt Android nach, erlaube die Installation aus dieser Quelle.</p></li>
      <li><h3>Zähler hinzufügen</h3><p>Verbinde deinen Anbieter oder lies den ersten Stand ab. Updates meldet dir die App selbst.</p></li></ol>
      <div class="zl-qr"><?php echo $img('qr.svg', 'QR-Code zu dieser Seite', 148, 148); ?><p>Mit dem Handy scannen</p></div></div>
    <a class="zhk-btn" href="<?php echo $app; ?>">App kostenlos holen</a>
  </div></section>

  <section class="zl-sec zl-tint" id="zl-konto"><div class="zl-in">
    <h2>Dein Zählerheld-Konto</h2>
    <p class="zl-text">Die App funktioniert auch ohne. Mit Konto kannst du Abrechnungen auslesen lassen und auf jedem Gerät ansehen. Auf Wunsch zeigen Handy und Tablet auch dieselben Zähler.</p>
    <div class="zhk-two">
    <form method="post" action="<?php echo $here; ?>#zhk-neu" id="zhk-neu" class="zhk-card"><h3>Konto anlegen</h3><?php echo $msg($new); ?>
      <label>E-Mail-Adresse<input type="email" name="email" required autocomplete="email" value="<?php echo esc_attr($new ? $mail : ''); ?>"></label>
      <label>Passwort, mindestens 10 Zeichen<input type="password" name="passwort" required minlength="10" autocomplete="new-password"></label>
      <label class="zhk-check"><input type="checkbox" name="datenschutz" value="1" required> <span>Ich habe die <a href="<?php echo esc_url($privacy); ?>" target="_blank" rel="noopener">Datenschutzerklärung</a> gelesen.</span></label>
      <?php echo $nonce; ?><button class="zhk-btn" name="zhk_action" value="neu">Konto anlegen</button></form>
    <form method="post" action="<?php echo $here; ?>#zhk-login" id="zhk-login" class="zhk-card"><h3>Anmelden</h3><?php echo $msg(!$new); ?>
      <label>E-Mail-Adresse<input type="email" name="email" required autocomplete="email" value="<?php echo esc_attr($new ? '' : $mail); ?>"></label>
      <label>Passwort<input type="password" name="passwort" required autocomplete="current-password"></label>
      <?php echo $nonce; ?><button class="zhk-btn" name="zhk_action" value="login">Anmelden</button>
      <p><a href="<?php echo esc_url(wp_lostpassword_url(get_permalink())); ?>">Passwort vergessen?</a></p></form>
    </div>
  </div></section>

  <section class="zl-sec"><div class="zl-in zl-faq"><h2>Häufige Fragen</h2><div>
    <details><summary>Was kostet Zählerheld?</summary><p>Nichts. App, Konto und Auslesen sind kostenlos. Dafür zeigen wir angemeldeten Nutzern in Konto und App Werbebanner: eigene, von Firmen, die direkt bei uns gebucht haben, und Empfehlungslinks, für die wir eine Vergütung oder einen Vorteil erhalten können. Werbenetzwerke, die dich verfolgen, gibt es nicht. Pro Konto sind 20 Auslesungen in zwölf Monaten möglich.</p></details>
    <details><summary>Brauche ich einen smarten Zähler?</summary><p>Nein. Ohne smarten Zähler fotografierst du den Stand oder tippst ihn ein. Verbrauch und Kosten rechnet die App aus.</p></details>
    <details><summary>Kann ich mehrere Wohnungen eintragen?</summary><p>Ja. Jede Wohnung hat eigene Zähler, Räume, Preise, Verträge und Nebenkosten. Du wechselst mit einem Tipp.</p></details>
    <details><summary>Was passiert bei einem neuen Handy?</summary><p>Speichere in der App eine Sicherung und spiele sie auf dem neuen Handy ein. Oder schalte auf beiden Geräten den Abgleich im Konto ein, dann kommen deine Zähler von selbst mit. Smarte Zähler verbindest du danach neu.</p></details>
    <details><summary>Gibt es die App auch fürs iPhone?</summary><p>Nein, bisher nur für Android. Deine Nebenkostenabrechnungen kannst du aber auf dieser Seite mit jedem Gerät verwalten.</p></details>
    <details><summary>Welche Abrechnungen kann Zählerheld auslesen?</summary><p>Auf dieser Seite PDF-Dateien, in denen sich der Text markieren lässt. Eingescannte Abrechnungen trägst du hier von Hand ein. In der Android-App geht das Auslesen ab Version 1.6.0 auch mit Fotos.</p></details>
    <details><summary>Wo liegen meine Daten?</summary><p>Zählerstände und Verbrauch bleiben auf deinem Handy. Nur wenn du ein Konto anlegst, speichern wir dort die Werte deiner Nebenkostenabrechnungen, bis du sie löschst. Zählerdaten kommen erst dazu, wenn du in der App den Abgleich für mehrere Geräte einschaltest. Auch die kannst du jederzeit löschen. Mehr dazu in der <a href="<?php echo esc_url($privacy); ?>">Datenschutzerklärung</a>.</p></details>
    <details><summary>Ersetzt der Vergleich eine Rechtsberatung?</summary><p>Nein. Er zeigt dir, wo sich Nachfragen lohnt. Ob eine Abrechnung rechtlich stimmt, prüfen zum Beispiel Mietervereine.</p></details>
  </div></div></section>
</div>
