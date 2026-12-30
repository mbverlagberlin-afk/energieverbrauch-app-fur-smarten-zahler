(() => {
  'use strict';
  const Z = window.ZHK, root = document.getElementById('zhk-app'); if (!Z || !root) return;
  let state = { bills: [], credits: 0, offer: null }, chosen = null, place = '';

  // Text landet immer als Text auf der Seite, nie als HTML.
  const el = (tag, attrs = {}, ...kids) => {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) if (k.startsWith('on')) e.addEventListener(k.slice(2), v); else if (v !== null && v !== false) e.setAttribute(k, v === true ? '' : v);
    e.append(...kids.flat(Infinity).filter(k => k !== null && k !== undefined && k !== false)); return e;
  };
  const euro = v => v.toLocaleString('de-DE', { style: 'currency', currency: 'EUR' });
  const num = v => v.toLocaleString('de-DE', { maximumFractionDigits: 1 });
  const pct = v => { const p = Math.round(v * 100); return p > 0 ? `+${p} %` : p < 0 ? `−${-p} %` : 'gleich'; };
  const parse = s => { let t = s.trim().replace(/\s|€/g, ''); if (!t) return null; if (t.includes(',') || /^[1-9]\d{0,2}(\.\d{3})+$/.test(t)) t = t.replace(/\./g, '').replace(',', '.'); return /^\d+(\.\d+)?$/.test(t) ? Number(t) : NaN; };
  const show = v => v === null || v === undefined ? '' : String(v).replace('.', ',');
  const day = s => { const [y, m, d] = s.split('-').map(Number); return Date.UTC(y, m - 1, d) / 864e5; };
  const iso = n => new Date(n * 864e5).toISOString().slice(0, 10);
  const de = s => s.split('-').reverse().join('.');
  const days = b => day(b.to) - day(b.from) + 1;
  const total = b => Object.values(b.items).reduce((s, i) => s + i.cost, 0);
  const title = b => b.from.endsWith('-01-01') && b.to === b.from.slice(0, 4) + '-12-31' ? b.from.slice(0, 4) : `${b.from.slice(5, 7)}/${b.from.slice(2, 4)} – ${b.to.slice(5, 7)}/${b.to.slice(2, 4)}`;
  const uuid = () => crypto.randomUUID ? crypto.randomUUID() : '10000000-1000-4000-8000-100000000000'.replace(/[018]/g, c => (+c ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> +c / 4).toString(16));

  async function api(path, method = 'GET', body) {
    let r; try { r = await fetch(Z.api + path, { method, credentials: 'same-origin', headers: { 'X-WP-Nonce': Z.nonce, 'Content-Type': 'application/json' }, body: body && JSON.stringify(body) }); }
    catch (e) { throw new Error('Keine Verbindung. Bitte versuch es noch einmal.'); }
    const j = await r.json().catch(() => ({}));
    if (r.status === 401 || r.status === 403) throw new Error('Deine Anmeldung ist abgelaufen. Bitte lade die Seite neu.');
    if (!r.ok) throw Object.assign(new Error(j.message || 'Das hat nicht geklappt.'), { code: j.code });
    return j;
  }
  const set = s => { state = s; };
  // Abrechnungen verschiedener Wohnungen lassen sich nicht vergleichen, deshalb zeigt die Seite immer nur eine.
  const places = () => new Map(state.bills.filter(b => !b.deleted).sort((a, b) => a.updated - b.updated).map(b => [b.place || '', b.place ? b.placeName || 'Weitere Wohnung' : 'Mein Zuhause']).sort((a, b) => a[0].localeCompare(b[0])));
  const list = () => state.bills.filter(b => !b.deleted && (b.place || '') === place).sort((a, b) => b.from.localeCompare(a.from));

  // Wie in der App (Bills.kt): ältere Abrechnung auf gleich viele Tage umrechnen
  function compare(n, o) {
    const scaled = Math.abs(days(n) - days(o)) > 3, f = scaled ? days(n) / days(o) : 1;
    const rel = (a, b) => a !== null && b !== null && a !== undefined && b > 0 ? a / b - 1 : null, unit = i => i.usage > 0 ? i.cost / i.usage : null;
    const changes = Object.keys(n.items).filter(k => o.items[k]).map(k => {
      const a = n.items[k], b = o.items[k], old = b.cost * f, diff = a.cost - old;
      return { k, now: a.cost, old, diff, same: Math.abs(diff) < 1 || (old > 0 && Math.abs(diff / old) < .01), usage: rel(a.usage, b.usage === null ? null : b.usage * f), price: rel(unit(a), unit(b)) };
    }).sort((a, b) => b.diff - a.diff);
    return { scaled, changes, old: total(o) * f, added: Object.keys(n.items).filter(k => !o.items[k]), gone: Object.keys(o.items).filter(k => !n.items[k]) };
  }

  function home(note) {
    const homes = places(); if (!homes.has(place)) place = homes.size ? [...homes.keys()][0] : '';
    const bills = list(), b = bills.find(x => x.uid === chosen) || bills[0]; const out = [];
    if (note) out.push(el('p', { class: 'zhk-note', role: 'status' }, note));
    if (homes.size > 1) out.push(el('label', { class: 'zhk-card' }, 'Wohnung ', el('select', { onchange: e => { place = e.target.value; chosen = null; home(); } }, [...homes].map(([k, n]) => el('option', { value: k, selected: k === place }, n)))));
    if (!b) out.push(el('section', { class: 'zhk-hero' }, el('h2', {}, 'Deine erste Abrechnung'), el('p', {}, 'Trage sie von Hand ein. Mit Plus liest das Konto sie aus dem PDF aus. Ab der zweiten siehst du, was teurer geworden ist.')));
    else {
      const t = total(b), due = b.prepaid === null || b.prepaid === undefined ? null : t - b.prepaid;
      out.push(el('section', { class: 'zhk-hero' }, el('p', {}, 'Abrechnung ' + title(b)), el('div', { class: 'zhk-big' }, euro(t)), el('p', {}, euro(t / days(b) * 365.25 / 12) + ' im Monat'),
        due !== null && el('strong', {}, Math.abs(due) < .005 ? 'Genau ausgeglichen' : due > 0 ? 'Nachzahlung ' + euro(due) : 'Guthaben ' + euro(-due))));
      const o = bills[bills.indexOf(b) + 1]; if (o) out.push(comparison(b, o));
      if (bills.length > 1) out.push(years(bills, b));
      out.push(el('section', { class: 'zhk-card' }, el('h3', {}, 'Posten'), Object.entries(b.items).sort((x, y) => y[1].cost - x[1].cost).map(([k, i]) => row(Z.posts[k][0], i.usage !== null ? `${num(i.usage)} ${Z.posts[k][1]}` : null, euro(i.cost))),
        el('button', { class: 'zhk-btn zhk-ghost', onclick: () => form(b) }, 'Bearbeiten')));
    }
    out.push(actions(), plus(), offer());
    out.push(el('p', { class: 'zhk-small' }, 'Der Vergleich hilft beim Einordnen und ersetzt keine Rechtsberatung. ', el('br'), bills.length > 0 && el('button', { class: 'zhk-text', onclick: wipe }, 'Alle Abrechnungen löschen'), ' ', el('button', { class: 'zhk-text', onclick: leave }, 'Konto löschen')));
    root.replaceChildren(...out.filter(Boolean));
  }
  const row = (name, sub, value, sub2) => el('div', { class: 'zhk-row' }, el('div', {}, el('span', {}, name), sub && el('small', {}, sub)), el('div', {}, el('strong', {}, value), sub2 && el('small', {}, sub2)));

  function comparison(n, o) {
    const v = compare(n, o), d = total(n) - v.old;
    const group = (name, cls, l) => l.length ? [el('h4', { class: cls }, name), l.map(x => row(Z.posts[x.k][0], x.usage !== null && x.price !== null ? `Verbrauch ${pct(x.usage)}, Preis ${pct(x.price)}` : null,
      x.same ? euro(x.now) : (x.diff > 0 ? '+' : '−') + euro(Math.abs(x.diff)), !x.same && x.old > 0 ? pct(x.diff / x.old) : null))] : [];
    const names = l => l.map(k => Z.posts[k][0]).join(', ');
    return el('section', { class: 'zhk-card' }, el('h3', {}, 'Vergleich mit ' + title(o)), el('p', {}, el('strong', {}, Math.abs(d) < 1 ? 'Insgesamt gleich geblieben' : `Insgesamt ${euro(Math.abs(d))} ${d > 0 ? 'teurer' : 'günstiger'} (${pct(d / v.old)})`)),
      group('Teurer geworden', 'zhk-up', v.changes.filter(x => !x.same && x.diff > 0)), group('Günstiger geworden', 'zhk-down', v.changes.filter(x => !x.same && x.diff < 0).reverse()), group('Gleich geblieben', 'zhk-same', v.changes.filter(x => x.same)),
      v.added.length > 0 && el('p', {}, 'Neu dabei: ' + names(v.added)), v.gone.length > 0 && el('p', {}, 'Nicht mehr dabei: ' + names(v.gone)),
      v.scaled && el('p', { class: 'zhk-small' }, `Die Zeiträume sind verschieden lang. ${title(o)} ist auf ${days(n)} Tage umgerechnet.`));
  }
  function years(bills, cur) {
    const y = b => total(b) / days(b) * 365, max = Math.max(...bills.map(y));
    return el('section', { class: 'zhk-card' }, el('h3', {}, 'Alle Jahre'), bills.map(b => el('button', { class: 'zhk-year' + (b === cur ? ' zhk-on' : ''), 'aria-pressed': String(b === cur), onclick: () => { chosen = b.uid; home(); } },
      el('span', {}, title(b)), el('strong', {}, euro(total(b))), el('i', { style: `width:${max > 0 ? Math.max(2, y(b) / max * 100) : 2}%` }))), el('p', { class: 'zhk-small' }, 'Balken auf ein Jahr gerechnet.'));
  }
  function actions() {
    const file = el('input', { type: 'file', accept: 'application/pdf,.pdf', id: 'zhk-file', class: 'zhk-file', onchange: e => e.target.files[0] && read(e.target.files[0]) });
    return el('section', { class: 'zhk-card' }, el('h3', {}, 'Neue Abrechnung'), el('div', { class: 'zhk-buttons' }, el('button', { class: 'zhk-btn', onclick: () => form(null) }, 'Von Hand eintragen'),
      state.credits > 0 && [file, el('label', { for: 'zhk-file', class: 'zhk-btn zhk-ghost' }, 'PDF auslesen')]),
      el('p', { class: 'zhk-small' }, state.credits > 0 ? 'Die Datei bleibt auf deinem Gerät, nur der Text wird kurz ausgewertet und nicht gespeichert.' : state.plus ? 'Mehr Auslesungen sind in diesen zwölf Monaten nicht möglich. Von Hand eintragen geht weiter.' : 'Von Hand eintragen ist kostenlos. Mit Zählerheld Plus liest das Konto die Abrechnung für dich aus dem PDF aus.'));
  }
  function plus() {
    if (!state.plus && !Z.plus.length) return null;
    return el('section', { class: 'zhk-card', id: 'plus' }, el('h3', {}, 'Zählerheld Plus'), state.plus ? el('p', {}, 'Läuft bis ' + state.plus + ' und endet von selbst.') : el('ul', { class: 'zhk-perks' }, Z.perks.map(t => el('li', {}, t))),
      Z.plus.length > 0 && el('div', { class: 'zhk-buttons' }, Z.plus.map(x => el('a', { class: 'zhk-btn' + (state.plus ? ' zhk-ghost' : ''), href: x.url }, x.name + (state.plus ? ' verlängern, ' : ' für ') + x.price))),
      el('p', { class: 'zhk-small' }, 'Preise inkl. gesetzlicher Umsatzsteuer. Du zahlst einmal, nichts verlängert sich von selbst.'));
  }
  // Einblendungen gebuchter Banner zählen für die Statistik der Firma.
  let counted = 0;
  function offer() {
    const o = state.offer; if (!o) return null;
    if (counted !== o.ad) { counted = o.ad; fetch(Z.hit, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ kind: 'view', id: o.ad }) }).catch(() => {}); }
    return el('aside', { class: 'zhk-card zhk-ad', 'aria-label': o.label }, el('small', {}, o.label), el('a', { href: o.url, target: '_blank', rel: 'sponsored noopener' }, el('img', { src: o.image, alt: o.title, loading: 'lazy' })));
  }

  async function text(file) {
    const pdf = await import(Z.pdf); pdf.GlobalWorkerOptions.workerSrc = Z.worker;
    const doc = await pdf.getDocument({ data: await file.arrayBuffer(), isEvalSupported: false }).promise, lines = [];
    for (let p = 1; p <= Math.min(doc.numPages, 30); p++) {
      const items = (await (await doc.getPage(p)).getTextContent()).items.filter(i => i.str && i.str.trim()).map(i => ({ s: i.str, x: i.transform[4], y: i.transform[5] })).sort((a, b) => b.y - a.y || a.x - b.x);
      let cur = [], y = null; const flush = () => { if (cur.length) lines.push(cur.sort((a, b) => a.x - b.x).map(i => i.s).join(' ')); cur = []; };
      // Was auf gleicher Höhe steht, gehört in eine Zeile, auch wenn es im PDF weit auseinander liegt.
      for (const i of items) { if (y !== null && Math.abs(i.y - y) > 3) { flush(); y = i.y; } if (y === null) y = i.y; cur.push(i); }
      flush();
    }
    return lines.join('\n');
  }
  async function read(file) {
    if (file.size > 20e6) return home('Die Datei ist größer als 20 MB.');
    root.replaceChildren(el('p', { role: 'status' }, 'Abrechnung wird gelesen …'));
    let t; try { t = await text(file); } catch (e) { return home(e && e.name === 'PasswordException' ? 'Das PDF ist mit einem Passwort geschützt.' : 'Das PDF konnte nicht geöffnet werden.'); }
    if (t.replace(/\s/g, '').length < 100) return home('In diesem PDF steckt nur ein Bild, kein Text. Bitte trage die Werte von Hand ein.');
    try { const r = await api('/read', 'POST', { text: t }); state.credits = r.credits; form(null, r.bill); } catch (e) { home(e.message); }
  }

  function form(old, found) {
    const src = old || found || { items: {}, prepaid: null }, last = list()[0], y = new Date().getFullYear() - 1, f = {};
    const from = el('input', { type: 'date', value: src.from || (last && !old ? iso(day(last.to) + 1) : `${y}-01-01`), required: true }), to = el('input', { type: 'date', required: true });
    const end = s => { const [a, b, c] = s.split('-').map(Number); return iso(Date.UTC(a + 1, b - 1, c) / 864e5 - 1); };
    to.value = src.to || end(from.value); from.addEventListener('change', () => { if (from.value) to.value = end(from.value); });
    const sum = el('strong', {}), err = el('p', { class: 'zhk-error', role: 'alert', hidden: true });
    const input = (v, label) => el('input', { type: 'text', inputmode: 'decimal', value: show(v), 'aria-label': label, oninput: add });
    function add() { sum.textContent = euro(Object.values(f).reduce((s, x) => s + (parse(x.cost.value) || 0), 0)); }
    const rows = Object.entries(Z.posts).map(([k, [name, unit]]) => {
      const i = src.items[k] || {}; f[k] = { cost: input(i.cost, name + ' in Euro'), usage: unit ? input(i.usage, `${name}, Verbrauch in ${unit}`) : null };
      return el('div', { class: 'zhk-line' }, el('span', {}, name), el('label', {}, f[k].cost, '€'), unit ? el('label', {}, f[k].usage, unit) : el('span'));
    });
    const pre = input(src.prepaid, 'Vorauszahlungen in Euro');
    const fail = m => { err.textContent = m; err.hidden = false; err.scrollIntoView({ block: 'center' }); };
    const save = async e => {
      e.preventDefault(); const items = {};
      for (const [k, x] of Object.entries(f)) {
        const c = parse(x.cost.value), u = x.usage ? parse(x.usage.value) : null;
        if (Number.isNaN(c) || Number.isNaN(u)) return fail(`${Z.posts[k][0]}: Bitte nur Zahlen eintragen, zum Beispiel 1.234,56.`);
        if (c === null && u !== null) return fail(`${Z.posts[k][0]}: Bitte auch die Kosten eintragen.`);
        if (c !== null) items[k] = { cost: c, usage: u };
      }
      const p = parse(pre.value); if (Number.isNaN(p)) return fail('Vorauszahlungen: Bitte nur Zahlen eintragen.');
      if (!Object.keys(items).length) return fail('Bitte trage mindestens einen Posten ein.'); if (!(to.value > from.value)) return fail('Das Ende muss nach dem Anfang liegen.');
      await send({ uid: old ? old.uid : uuid(), updated: Date.now(), from: from.value, to: to.value, items, prepaid: p, ...(old ? old.place && { place: old.place, placeName: old.placeName } : place && { place, placeName: places().get(place) }) }, 'Gespeichert.');
    };
    const send = async (b, ok) => { try { set(await api('/bills', 'POST', { bills: [b] })); chosen = b.deleted ? null : b.uid; home(ok); scrollTo({ top: Math.max(0, root.getBoundingClientRect().top + scrollY - 120) }); } catch (e) { fail(e.message); } };
    root.replaceChildren(el('form', { class: 'zhk-card', onsubmit: save, novalidate: true }, el('h3', {}, old ? 'Abrechnung bearbeiten' : 'Neue Abrechnung'),
      found && el('p', { class: 'zhk-note', role: 'status' }, `${Object.keys(found.items).length} Posten erkannt. Bitte vergleiche alles mit deiner Abrechnung, bevor du speicherst.`),
      el('div', { class: 'zhk-dates' }, el('label', {}, 'Von', from), el('label', {}, 'Bis', to)), el('p', { class: 'zhk-small' }, 'Trage deinen Anteil ein, nicht die Kosten für das ganze Haus. Leere Felder zählen nicht mit.'),
      rows, el('div', { class: 'zhk-line' }, el('span', {}, 'Vorauszahlungen zusammen'), el('label', {}, pre, '€'), el('span')), el('p', {}, 'Summe ', sum), err,
      el('div', { class: 'zhk-buttons' }, el('button', { class: 'zhk-btn', type: 'submit' }, 'Speichern'), el('button', { class: 'zhk-btn zhk-ghost', type: 'button', onclick: () => home() }, 'Abbrechen'),
        old && el('button', { class: 'zhk-text', type: 'button', onclick: () => confirm(`Abrechnung ${title(old)} löschen?`) && send({ uid: old.uid, updated: Date.now(), deleted: true }, 'Gelöscht.') }, 'Löschen'))));
    add();
  }
  async function wipe() { if (confirm('Wirklich alle Abrechnungen löschen? Sie verschwinden auch in der App.')) try { set(await api('/bills', 'DELETE')); home('Alle Abrechnungen sind gelöscht.'); } catch (e) { home(e.message); } }

  function leave() {
    const pw = el('input', { type: 'password', autocomplete: 'current-password', required: true }), err = el('p', { class: 'zhk-error', role: 'alert' });
    root.replaceChildren(el('form', { class: 'zhk-card', onsubmit: async e => {
      e.preventDefault();
      try {
        const r = await api('/account', 'DELETE', { password: pw.value });
        root.replaceChildren(el('p', { class: 'zhk-note', role: 'status' }, r.deleted === 'account' ? 'Dein Konto ist gelöscht.' : 'Deine Zählerheld-Daten sind gelöscht. Dein Kundenkonto bleibt bestehen, weil Einkäufe oder andere Bereiche der Webseite daran hängen. Schreib uns, wenn es auch weg soll.'));
      } catch (x) { err.textContent = x.message; }
    } }, el('h3', {}, 'Konto löschen'), el('p', {}, 'Alle Abrechnungen und offene Auslesungen werden endgültig gelöscht. Was in der App auf deinem Handy steht, bleibt dort.'), el('label', {}, 'Zur Sicherheit dein Passwort', pw), err,
      el('div', { class: 'zhk-buttons' }, el('button', { class: 'zhk-btn' }, 'Endgültig löschen'), el('button', { class: 'zhk-btn zhk-ghost', type: 'button', onclick: () => home() }, 'Abbrechen'))));
  }

  api('/bills').then(s => { set(s); home(); }).catch(e => root.replaceChildren(el('p', { class: 'zhk-error' }, e.message)));
})();
