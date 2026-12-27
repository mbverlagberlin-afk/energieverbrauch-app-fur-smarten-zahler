<?php // Teilen ohne Skripte fremder Anbieter: Erst beim Antippen öffnet sich der jeweilige Dienst.
if (!defined('ABSPATH')) exit;
$u = rawurlencode(get_permalink()); $t = rawurlencode('Zählerheld: Strom, Heizung und Wasser im Griff. Kostenlose Android-App.');
$icon = array(
    'whatsapp' => 'M17.472 14.382c-.297-.149-1.758-.867-2.03-.967-.273-.099-.471-.148-.67.15-.197.297-.767.966-.94 1.164-.173.199-.347.223-.644.075-.297-.15-1.255-.463-2.39-1.475-.883-.788-1.48-1.761-1.653-2.059-.173-.297-.018-.458.13-.606.134-.133.298-.347.446-.52.149-.174.198-.298.298-.497.099-.198.05-.371-.025-.52-.075-.149-.669-1.612-.916-2.207-.242-.579-.487-.5-.669-.51-.173-.008-.371-.01-.57-.01-.198 0-.52.074-.792.372-.272.297-1.04 1.016-1.04 2.479 0 1.462 1.065 2.875 1.213 3.074.149.198 2.096 3.2 5.077 4.487.709.306 1.262.489 1.694.625.712.227 1.36.195 1.871.118.571-.085 1.758-.719 2.006-1.413.248-.694.248-1.289.173-1.413-.074-.124-.272-.198-.57-.347m-5.421 7.403h-.004a9.87 9.87 0 01-5.031-1.378l-.361-.214-3.741.982.998-3.648-.235-.374a9.86 9.86 0 01-1.51-5.26c.001-5.45 4.436-9.884 9.888-9.884 2.64 0 5.122 1.03 6.988 2.898a9.825 9.825 0 012.893 6.994c-.003 5.45-4.437 9.884-9.885 9.884m8.413-18.297A11.815 11.815 0 0012.05 0C5.495 0 .16 5.335.157 11.892c0 2.096.547 4.142 1.588 5.945L.057 24l6.305-1.654a11.882 11.882 0 005.683 1.448h.005c6.554 0 11.89-5.335 11.893-11.893a11.821 11.821 0 00-3.48-8.413Z',
    'facebook' => 'M9.101 23.691v-7.98H6.627v-3.667h2.474v-1.58c0-4.085 1.848-5.978 5.858-5.978.401 0 .955.042 1.468.103a8.68 8.68 0 0 1 1.141.195v3.325a8.623 8.623 0 0 0-.653-.036 26.805 26.805 0 0 0-.733-.009c-.707 0-1.259.096-1.675.309a1.686 1.686 0 0 0-.679.622c-.258.42-.374.995-.374 1.752v1.297h3.919l-.386 2.103-.287 1.564h-3.246v8.245C19.396 23.238 24 18.179 24 12.044c0-6.627-5.373-12-12-12s-12 5.373-12 12c0 5.628 3.874 10.35 9.101 11.647Z',
    'x' => 'M18.901 1.153h3.68l-8.04 9.19L24 22.846h-7.406l-5.8-7.584-6.638 7.584H.474l8.6-9.83L0 1.154h7.594l5.243 6.932ZM17.61 20.644h2.039L6.486 3.24H4.298Z',
    'telegram' => 'M11.944 0A12 12 0 0 0 0 12a12 12 0 0 0 12 12 12 12 0 0 0 12-12A12 12 0 0 0 12 0a12 12 0 0 0-.056 0zm4.962 7.224c.1-.002.321.023.465.14a.506.506 0 0 1 .171.325c.016.093.036.306.02.472-.18 1.898-.962 6.502-1.36 8.627-.168.9-.499 1.201-.82 1.23-.696.065-1.225-.46-1.9-.902-1.056-.693-1.653-1.124-2.678-1.8-1.185-.78-.417-1.21.258-1.91.177-.184 3.247-2.977 3.307-3.23.007-.032.014-.15-.056-.212s-.174-.041-.249-.024c-.106.024-1.793 1.14-5.061 3.345-.48.33-.913.49-1.302.48-.428-.008-1.252-.241-1.865-.44-.752-.245-1.349-.374-1.297-.789.027-.216.325-.437.893-.663 3.498-1.524 5.83-2.529 6.998-3.014 3.332-1.386 4.025-1.627 4.476-1.635z',
    'mail' => 'M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2Zm0 4-8 5-8-5V6l8 5 8-5v2Z',
    'link' => 'M3.9 12A3.1 3.1 0 0 1 7 8.9h4V7H7a5 5 0 0 0 0 10h4v-1.9H7A3.1 3.1 0 0 1 3.9 12ZM8 13h8v-2H8v2Zm9-6h-4v1.9h4a3.1 3.1 0 0 1 0 6.2h-4V17h4a5 5 0 0 0 0-10Z',
    'share' => 'M18 16.1c-.8 0-1.4.3-2 .8l-7.100-4.200c.1-.2.1-.5.1-.7s0-.5-.1-.7L16 7.200A3 3 0 1 0 15 5c0 .2 0 .5.1.7L8 9.800a3 3 0 1 0 0 4.400l7.100 4.200c0 .2-.1.400-.1.600a2.900 2.900 0 1 0 3-2.900Z',
);
$svg = function ($n) use ($icon) { return '<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" focusable="false"><path fill="currentColor" d="' . $icon[$n] . '"/></svg>'; };
$to = array(
    array('whatsapp', 'WhatsApp', "https://wa.me/?text=$t%20$u"), array('facebook', 'Facebook', "https://www.facebook.com/sharer/sharer.php?u=$u"),
    array('x', 'X', "https://x.com/intent/post?text=$t&url=$u"), array('telegram', 'Telegram', "https://t.me/share/url?url=$u&text=$t"),
    array('mail', 'E-Mail', 'mailto:?subject=' . rawurlencode('Zählerheld') . "&body=$t%0A$u"),
);
// phpcs:disable WordPress.Security.EscapeOutput ?>
<section class="zl-share" id="zl-teilen" aria-labelledby="zl-teilen-t"><div class="zl-in">
  <h2 id="zl-teilen-t">Zählerheld weiterempfehlen</h2>
  <div class="zl-links">
    <button type="button" class="zl-soc" data-share hidden><?php echo $svg('share'); ?>Teilen</button>
    <?php foreach ($to as $x) echo '<a class="zl-soc" href="' . esc_url($x[2], array('https', 'mailto')) . '"' . ($x[0] === 'mail' ? '' : ' target="_blank" rel="noopener noreferrer nofollow"') . ' aria-label="Über ' . $x[1] . ' teilen">' . $svg($x[0]) . $x[1] . '</a>'; ?>
    <button type="button" class="zl-soc" data-copy><?php echo $svg('link'); ?><span aria-live="polite">Link kopieren</span></button>
  </div></div>
<script>(function(){var s=document.getElementById('zl-teilen'),u=<?php echo wp_json_encode(get_permalink()); ?>,b=s.querySelector('[data-share]'),c=s.querySelector('[data-copy]'),l=c.querySelector('span');
if(navigator.share){b.hidden=false;b.onclick=function(){navigator.share({title:'Zählerheld',text:'Strom, Heizung und Wasser im Griff. Kostenlose Android-App.',url:u}).catch(function(){})}}
c.onclick=function(){function ok(){l.textContent='Kopiert';setTimeout(function(){l.textContent='Link kopieren'},2500)}function no(){prompt('Link kopieren:',u)}navigator.clipboard?navigator.clipboard.writeText(u).then(ok,no):no()}})()</script></section>
