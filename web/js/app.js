import { t, formatNumber, formatDate, formatShort, formatPercent, LANGS } from './i18n.js';
import { createStore, SIZES } from './store.js';
import { parse, summary, dataLag } from './exportstats.js';
import { bridge } from './bridge.js';
import { parseLog, visible } from './journal.js';
import { progress, diff, series, linePath, reference } from './progress.js';
import { directions, tracker, formatValue } from './trackers.js';
import { plan, manualKey } from './worlds.js';
import { hints, goalOptions, MODES } from './hints.js';
import { KEY as PINS_KEY, pinList, isPinned, togglePin, movePin, dropPins, resolvePins } from './pins.js';
import { RANKS, SHARDS, KEY as CARDS_KEY, infernalHow, cardSlug, cardId, cardList, counts, filterCards, setCard, parseText, merge, shardsFor, categories, fromScan, review, accept } from './cards.js';

const TABS = [
  { id: 'summary', icon: 'menu-stats' },
  { id: 'next', icon: 'skill-tree' },
  { id: 'worlds', icon: 'world-1' },
  { id: 'trackers', icon: 'up-pickaxe-damage' },
  { id: 'more', icon: 'menu-options' },
];

const SUBSCREENS = { history: 'summary', reference: 'summary', cards: 'more', journal: 'more' };

const state = { store: null, game: null, schema: null, manifest: null, toastTimer: 0, open: new Set(), ref: { query: '', kind: 'cards', world: 0, cat: '', limit: 40 }, cards: { query: '', cat: '', limit: 40, edit: '', paste: false, review: null }, journal: { bad: false, limit: 80, shot: '' } };

const lang = () => state.store.settings.lang;
const panelOn = () => bridge.platform === 'android';
const tr = (key, vars) => t(lang(), key, vars);

function h(tag, attrs = {}, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c === null || c === undefined || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

function icon(name, cls = 'icon') {
  return h('img', { class: cls, src: `icons/${name}.png`, alt: '', loading: 'lazy', onerror: e => e.target.classList.add('missing') });
}

function toast(text, kind = 'ok') {
  const el = document.getElementById('toast');
  el.textContent = text;
  el.className = 'toast show ' + kind;
  clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(() => (el.className = 'toast'), 3500);
}

function applySettings() {
  const s = state.store.settings;
  const root = document.documentElement;
  root.lang = s.lang;
  root.dataset.theme = s.theme;
  root.dataset.font = s.font;
  root.style.setProperty('--scale', String(s.size / 100));
  bridge.setLang(s.lang);
}

function importText(text, source = 'manual') {
  const result = parse(text, state.schema);
  if (!result.ok) {
    toast(tr('data.error.' + result.error), 'error');
    return false;
  }
  const { added } = state.store.addSnapshot(result.export, source);
  const lag = dataLag(state.schema, result.export);
  if (!added) toast(tr('data.same'));
  else if (lag) toast(tr('data.warn.newer', lag), 'warn');
  else if (result.problems.some(p => !p.startsWith('older '))) toast(tr('data.warn.fields', { n: result.problems.filter(p => !p.startsWith('older ')).length }), 'warn');
  else toast(tr('data.added'));
  render();
  return true;
}

async function importClipboard() {
  let text = '';
  try {
    text = await bridge.clipboard();
  } catch {
    text = '';
  }
  if (!text || !text.trim()) {
    toast(tr('data.error.empty'), 'error');
    return;
  }
  importText(text);
}

function checkPending() {
  const text = bridge.takePending();
  if (text === null || text === undefined) return;
  const ok = text.trim() ? importText(text, 'bot') : (toast(tr('data.error.empty'), 'error'), false);
  bridge.importDone(ok);
}

function exportStats() {
  const status = bridge.freebieStatus();
  if (!status || !status.enabled) {
    importClipboard();
    return;
  }
  const res = bridge.exportStats();
  if (res === 'started') toast(tr('export.started'));
  else if (res === 'busy') toast(tr('export.busy'), 'warn');
  else importClipboard();
}

function pickFile(onText) {
  const input = h('input', { type: 'file', accept: '.json,.txt,application/json,text/plain' });
  input.addEventListener('change', async () => {
    const file = input.files && input.files[0];
    if (file) onText(await file.text());
  });
  input.click();
}

function pinBtn(ref) {
  if (!panelOn()) return null;
  const on = isPinned(state.store.manual(), ref);
  return h('button', { class: 'link pin' + (on ? ' active' : ''), 'aria-pressed': on ? 'true' : 'false', onclick: () => {
    const next = togglePin(state.store.manual(), ref);
    state.store.setManual(PINS_KEY, next.length ? next : null);
    toast(tr(on ? 'pin.removed' : 'pin.done'));
    render();
  } }, tr(on ? 'pin.remove' : 'pin.add'));
}

function cardPic(id) {
  return h('img', { class: 'icon', src: `img/cards/${cardSlug(id)}.png`, alt: '', loading: 'lazy', onerror: e => e.target.classList.add('missing') });
}

function itemPic(name) {
  if (!name) return null;
  return h('img', { class: 'icon sm', src: `img/items/${cardSlug(name)}.png`, alt: '', loading: 'lazy', onerror: e => e.target.remove() });
}

function card(...children) {
  return h('section', { class: 'card' }, ...children);
}

function soon(textKey) {
  return card(h('div', { class: 'card-title' }, tr('soon.title')), h('p', { class: 'muted' }, tr(textKey)));
}

function emptyExport() {
  return card(
    h('div', { class: 'card-title' }, tr('summary.empty.title')),
    h('p', { class: 'muted' }, tr(bridge.platform === 'desktop' ? 'summary.empty.desktop' : 'summary.empty.text')),
    h('button', { class: 'btn primary', onclick: importClipboard }, tr('data.clipboard')),
  );
}

function tile(iconName, label, value, note) {
  return h('div', { class: 'tile' }, icon(iconName), h('div', { class: 'tile-label' }, label), h('div', { class: 'tile-value' }, value), h('div', { class: 'tile-note' }, note));
}

function bar(ratio) {
  const pct = Math.round(Math.max(0, Math.min(1, ratio)) * 100);
  const fill = h('span');
  fill.style.width = pct + '%';
  return h('div', { class: 'bar', role: 'progressbar', 'aria-valuenow': String(pct), 'aria-valuemin': '0', 'aria-valuemax': '100' }, fill);
}

function toggle(key) {
  return () => {
    if (state.open.has(key)) state.open.delete(key);
    else state.open.add(key);
    render();
  };
}

function itemLevel(i) {
  return i.cap !== null ? `${i.level}/${i.cap}` : String(i.level);
}

function sectionBlock(sec) {
  const left = sec.items.filter(i => !i.locked && !i.done);
  const key = 'sec:' + sec.id;
  const shown = state.open.has(key) ? left : left.slice(0, 6);
  return h('div', { class: 'sub' },
    h('div', { class: 'row small' },
      h('span', { class: 'grow' }, tr('sec.' + sec.id)),
      h('span', { class: 'muted' }, tr('progress.done', { done: sec.done, total: sec.open }))),
    ...shown.map(i => h('div', { class: 'item-row small' }, h('span', { class: 'grow' }, i.name), h('span', { class: i.level ? '' : 'muted' }, i.level ? itemLevel(i) : tr('progress.notstarted')))),
    left.length > shown.length ? h('button', { class: 'link', onclick: toggle(key) }, tr('progress.more', { n: left.length - shown.length })) : null,
    !left.length ? h('div', { class: 'small green' }, tr('progress.all')) : null,
  );
}

function progressCard(p) {
  return card(
    h('div', { class: 'row' }, h('span', { class: 'card-title grow' }, tr('progress.title')), h('span', { class: 'big-pct' }, h('span', { class: 'approx' }, '≈'), ' ' + formatPercent(lang(), p.ratio))),
    h('p', { class: 'muted small' }, tr('progress.note')),
    ...p.groups.map(g => {
      const key = 'grp:' + g.id;
      const open = state.open.has(key);
      return h('div', { class: 'group' },
        h('button', { class: 'group-row', 'aria-expanded': open ? 'true' : 'false', onclick: toggle(key) },
          icon(g.icon),
          h('div', { class: 'grow' }, h('div', { class: 'row' }, h('span', { class: 'grow' }, tr('grp.' + g.id)), h('span', { class: 'muted small' }, formatPercent(lang(), g.ratio))), bar(g.ratio)),
          h('span', { class: 'chev' }, open ? '▴' : '▾')),
        open ? h('div', { class: 'stack' }, ...g.sections.map(sectionBlock)) : null);
    }),
  );
}

function fieldName(key) {
  return tr('field.' + key);
}

function changeList(d, limit) {
  const rows = [];
  for (const f of d.fields) rows.push(h('div', { class: 'item-row small' }, h('span', { class: 'grow' }, fieldName(f.key)), h('span', {}, `${formatNumber(lang(), f.before)} → ${formatNumber(lang(), f.after)}`)));
  const items = d.items.slice().sort((a, b) => (b.after - b.before) - (a.after - a.before));
  const shown = limit ? items.slice(0, limit) : items;
  for (const i of shown) {
    rows.push(h('div', { class: 'item-row small' },
      h('span', { class: 'grow' }, `${i.name} `, h('span', { class: 'muted' }, '· ' + tr('sec.' + i.section))),
      h('span', { class: i.after > i.before ? 'green' : 'warn' }, `${i.before} → ${i.after}${i.cap ? '/' + i.cap : ''}`)));
  }
  if (items.length > shown.length) rows.push(h('div', { class: 'muted small' }, tr('changes.more', { n: items.length - shown.length })));
  if (!rows.length) rows.push(h('p', { class: 'muted small' }, tr('changes.none')));
  return rows;
}

function changesCard() {
  const snaps = state.store.snapshots();
  if (snaps.length < 2) return card(h('div', { class: 'card-title' }, tr('changes.title')), h('p', { class: 'muted small' }, tr('changes.first')));
  const [before, after] = snaps.slice(-2);
  const d = diff(state.game, before.export, after.export);
  const delta = d.ratio.after - d.ratio.before;
  return card(
    h('div', { class: 'card-title' }, tr('changes.title')),
    h('p', { class: 'muted small' }, tr('changes.since', { date: formatDate(lang(), summary(before.export, state.game).date) }) + (Math.abs(delta) >= 0.0005 ? ' · ' + (delta > 0 ? '+' : '−') + formatPercent(lang(), Math.abs(delta)) : '')),
    ...changeList(d, 8),
  );
}

function go(tab) {
  return () => { state.store.setSetting('tab', tab); render(); };
}

function lagCard() {
  const snap = state.store.latest();
  const lag = snap ? dataLag(state.schema, snap.export) : null;
  if (!lag) return null;
  return h('section', { class: 'card lag' },
    h('div', { class: 'card-title' }, tr('lag.title')),
    h('p', { class: 'small' }, tr('lag.text', lag)),
    bridge.platform === 'android' ? h('p', { class: 'muted small' }, tr('lag.auto')) : null,
    bridge.platform === 'android' ? h('button', { class: 'btn', onclick: () => bridge.checkUpdate() }, tr('lag.check')) : null,
  );
}

function screenSummary() {
  const snap = state.store.latest();
  if (!snap) return [emptyExport(), h('div', { class: 'row gap' }, h('button', { class: 'btn ghost', onclick: go('reference') }, tr('reference.title')))];
  const s = summary(snap.export, state.game);
  const world = s.floorWorld || s.worldsUnlocked;
  const p = progress(state.game, snap.export.stats);
  return [
    lagCard(),
    card(
      h('div', { class: 'muted small' }, tr('summary.exported', { date: formatDate(lang(), s.date) }) + (s.version ? ' · ' + s.version : '')),
      h('p', { class: 'lead' }, tr('summary.where', { world, zone: s.zone || '—', floor: s.floor })),
    ),
    h('section', { class: 'tiles' },
      tile(`world-${Math.min(4, Math.max(1, world))}`, tr('summary.world'), world, tr('summary.worlds.open', { n: s.worldsUnlocked })),
      tile('up-pickaxe-damage', tr('summary.floor'), formatNumber(lang(), s.floor), s.zone || ''),
      tile('obelisk', tr('summary.obelisk'), formatNumber(lang(), s.obelisk), tr('summary.level')),
    ),
    worldSummaryCard(),
    progressCard(p),
    changesCard(),
    h('div', { class: 'row gap' },
      h('button', { class: 'btn', onclick: go('cards') }, tr('cards.title')),
      h('button', { class: 'btn', onclick: go('history') }, tr('history.title')),
      h('button', { class: 'btn', onclick: go('reference') }, tr('reference.title'))),
  ];
}

function chart(title, values, fmt, dates) {
  const w = 300;
  const hgt = 80;
  const last = values[values.length - 1];
  const min = Math.min(...values);
  const max = Math.max(...values);
  return h('div', { class: 'chart' },
    h('div', { class: 'row small' }, h('span', { class: 'grow' }, title), h('span', { class: 'accent' }, fmt(last))),
    h('div', { class: 'muted tiny-text' }, min === max ? tr('history.flat', { v: fmt(min) }) : tr('history.range', { min: fmt(min), max: fmt(max) })),
    svg(w, hgt, linePath(values, w, hgt)),
    h('div', { class: 'row muted tiny-text' }, h('span', { class: 'grow' }, formatDate(lang(), dates[0])), h('span', {}, formatDate(lang(), dates[dates.length - 1]))));
}

function svg(w, hgt, d) {
  const ns = 'http://www.w3.org/2000/svg';
  const el = document.createElementNS(ns, 'svg');
  el.setAttribute('viewBox', `0 0 ${w} ${hgt}`);
  el.setAttribute('preserveAspectRatio', 'none');
  el.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS(ns, 'path');
  path.setAttribute('d', d);
  el.append(path);
  return el;
}

function screenHistory() {
  const snaps = state.store.snapshots();
  if (!snaps.length) return [emptyExport()];
  const out = [];
  if (snaps.length >= 2) {
    const ser = series(state.game, snaps);
    const dates = snaps.map(sn => summary(sn.export, state.game).date);
    out.push(card(
      h('div', { class: 'card-title' }, tr('history.charts')),
      chart(tr('field.current_floor'), ser.map(x => x.floor), v => formatNumber(lang(), v), dates),
      chart(tr('field.obelisk_level'), ser.map(x => x.obelisk), v => formatNumber(lang(), v), dates),
      chart(tr('progress.title'), ser.map(x => x.ratio), v => formatPercent(lang(), v), dates),
    ));
  } else {
    out.push(card(h('p', { class: 'muted small' }, tr('history.one'))));
  }
  const rows = [];
  for (let i = snaps.length - 1; i >= 0; i--) {
    const sn = snaps[i];
    const s = summary(sn.export, state.game);
    const key = 'snap:' + sn.id;
    const open = state.open.has(key);
    const d = i > 0 ? diff(state.game, snaps[i - 1].export, sn.export) : null;
    rows.push(h('div', { class: 'group' },
      h('button', { class: 'group-row', 'aria-expanded': open ? 'true' : 'false', onclick: toggle(key), disabled: d ? null : true },
        h('div', { class: 'grow' },
          h('div', {}, formatDate(lang(), s.date)),
          h('div', { class: 'muted small' }, `${tr('summary.world')} ${s.floorWorld || s.worldsUnlocked} · ${tr('summary.floor')} ${s.floor} · ${tr('summary.obelisk')} ${s.obelisk}`)),
        h('span', { class: 'badge' }, d ? tr('history.changes', { n: d.fields.length + d.items.length }) : tr('history.firstone'))),
      open && d ? h('div', { class: 'stack' }, ...changeList(d, 0)) : null));
  }
  out.push(card(h('div', { class: 'card-title' }, tr('history.list')), ...rows));
  return out;
}

function odds(n) {
  return n ? tr('ref.odds', { n: formatShort(lang(), n) }) : null;
}

function cardRow(c) {
  const eff = c.effects || {};
  const g = c.gild || {};
  const o = c.odds || {};
  const gild = [g.gold ? formatShort(lang(), g.gold) + ' ' + tr('ref.gold') : null, g.pp ? formatShort(lang(), g.pp) + ' PP' : null, g.gems ? formatShort(lang(), g.gems) + ' ' + tr('ref.gems') : null].filter(Boolean).join(' · ');
  const chances = [['standard', o.standard], ['polychrome', o.polychrome], ['infernal', o.infernal]].filter(x => x[1]).map(([r, n]) => tr('rank.' + r) + ' ' + odds(n)).join(' · ');
  return h('div', { class: 'ref-row' },
    h('div', { class: 'row' }, cardPic(cardId(c.category, c.name)), h('span', { class: 'grow' }, c.name), h('span', { class: 'badge' }, tr('cat.' + c.category)), c.world ? h('span', { class: 'badge' }, `${tr('summary.world')} ${c.world}`) : null),
    eff.standard ? h('div', { class: 'small' }, eff.standard + (eff.gilded ? ` · ${tr('rank.gilded')} ${eff.gilded}` : '') + (eff.polychrome ? ` · ${tr('rank.polychrome')} ${eff.polychrome}` : '')) : null,
    c.how ? h('div', { class: 'small muted' }, tr('ref.how', { how: c.how })) : null,
    chances ? h('div', { class: 'small muted' }, chances) : null,
    gild ? h('div', { class: 'small muted' }, tr('ref.gild', { cost: gild })) : null);
}

function refResults() {
  const snap = state.store.latest();
  const worlds = snap ? Math.max(1, Math.round(snap.export.stats.worlds_unlocked || 1)) : 1;
  const r = reference(state.game, worlds, state.ref.query, state.ref.world, state.ref.kind === 'cards' ? state.ref.cat : '');
  const kind = state.ref.kind;
  let rows = [];
  let maxed = 0;
  if (kind === 'cards') {
    const done = state.store.settings.hideMaxed ? new Set(allCards().filter(c => c.done).map(c => c.id)) : new Set();
    const shown = r.cards.filter(c => !done.has(cardId(c.category, c.name)));
    maxed = r.cards.length - shown.length;
    rows = shown.map(cardRow);
  }
  else if (kind === 'ores') {
    rows = [
      ...r.zones.map(z => h('div', { class: 'ref-row' }, h('div', { class: 'row' }, h('span', { class: 'grow' }, tr('ref.zone', { name: z.name })), h('span', { class: 'badge' }, `${tr('summary.world')} ${z.world}`)), h('div', { class: 'small muted' }, tr('worlds.floors', { from: z.floors[0], to: z.floors[1] })))),
      ...r.ores.map(o => h('div', { class: 'ref-row' }, h('div', { class: 'row' }, cardPic(cardId('Ores', o.name + ' Ore')), h('span', { class: 'grow' }, o.name), h('span', { class: 'badge' }, `${tr('summary.world')} ${o.world}`)), h('div', { class: 'small muted' }, (o.floors ? tr('worlds.floors', { from: o.floors[0], to: o.floors[1] }) : '') + (o.effect ? ' · ' + o.effect : '')))),
    ];
  } else {
    rows = r.skills.map(sk => h('div', { class: 'ref-row' }, h('div', { class: 'row' }, itemPic(sk.name), h('span', { class: 'grow' }, sk.name), sk.obelisk ? h('span', { class: 'badge' }, tr('ref.obelisk', { n: sk.obelisk })) : null), h('div', { class: 'small pre' }, sk.effect), h('div', { class: 'small muted' }, tr('ref.cap', { n: sk.cap }))));
  }
  const shown = rows.slice(0, state.ref.limit);
  return [
    h('div', { class: 'muted small' }, tr('ref.found', { n: rows.length }) + (r.hidden ? ' · ' + tr('ref.hidden', { n: r.hidden }) : '') + (maxed ? ' · ' + tr('ref.maxed', { n: maxed }) : '')),
    ...shown,
    rows.length > shown.length ? h('button', { class: 'btn ghost', onclick: () => { state.ref.limit += 40; drawRef(); } }, tr('progress.more', { n: rows.length - shown.length })) : null,
  ];
}

function drawRef() {
  const box = document.getElementById('ref-results');
  if (box) box.replaceChildren(...refResults().filter(Boolean));
}

function screenReference() {
  const snap = state.store.latest();
  const worlds = snap ? Math.max(1, Math.round(snap.export.stats.worlds_unlocked || 1)) : 1;
  if (state.ref.world > worlds) state.ref.world = 0;
  const pick = (field, value) => () => { state.ref[field] = value; state.ref.limit = 40; render(); };
  const search = h('input', { class: 'search', type: 'search', placeholder: tr('ref.search'), value: state.ref.query, 'aria-label': tr('ref.search') });
  search.addEventListener('input', () => { state.ref.query = search.value; state.ref.limit = 40; drawRef(); });
  const seg = (field, options) => h('div', { class: 'seg' }, ...options.map(([v, label]) => h('button', { class: 'seg-btn' + (state.ref[field] === v ? ' active' : ''), 'aria-pressed': state.ref[field] === v ? 'true' : 'false', onclick: pick(field, v) }, label)));
  const worldOptions = [[0, tr('ref.all')]];
  for (let w = 1; w <= worlds; w++) worldOptions.push([w, String(w)]);
  return [
    card(
      search,
      seg('kind', [['cards', tr('ref.cards')], ['ores', tr('ref.ores')], ['skills', tr('ref.skills')]]),
      state.ref.kind !== 'skills' ? h('div', { class: 'field' }, h('div', { class: 'field-label' }, tr('ref.world')), seg('world', worldOptions)) : null,
      state.ref.kind === 'cards' ? h('div', { class: 'chips' }, ...[['', tr('ref.all')], ...reference(state.game, worlds).categories.map(c => [c, tr('cat.' + c)])].map(([v, label]) => h('button', { class: 'chip' + (state.ref.cat === v ? ' active' : ''), 'aria-pressed': state.ref.cat === v ? 'true' : 'false', onclick: pick('cat', v) }, label))) : null,
      state.ref.kind === 'cards' ? h('label', { class: 'row small' }, (() => { const cb = h('input', { type: 'checkbox' }); cb.checked = state.store.settings.hideMaxed; cb.addEventListener('change', () => { state.store.setSetting('hideMaxed', cb.checked); state.ref.limit = 40; drawRef(); }); return cb; })(), h('span', {}, tr('cards.hidedone'))) : null,
      snap ? null : h('p', { class: 'muted small' }, tr('ref.nodata')),
    ),
    h('section', { class: 'card', id: 'ref-results' }, ...refResults().filter(Boolean)),
  ];
}

function savedCards() {
  const m = state.store.manual()[CARDS_KEY];
  return m && typeof m === 'object' ? m : {};
}

function allCards() {
  const snap = state.store.latest();
  const stats = snap ? snap.export.stats : {};
  const worlds = snap ? Math.max(1, Math.round(stats.worlds_unlocked || 1)) : 1;
  return cardList(state.game, stats, savedCards(), worlds);
}

function saveCards(next) {
  state.store.setManual(CARDS_KEY, Object.keys(next).length ? next : null);
}

function rankName(r) {
  return r ? tr('rank.' + RANKS[r]) : tr('cards.none');
}

function cardEditor(c) {
  const set = (rank, shards) => () => { saveCards(setCard(savedCards(), c.id, rank, shards)); drawCards(); };
  const kind = shardsFor(c.rank, c.top);
  return h('div', { class: 'stack' },
    h('div', { class: 'chips wrap' }, ...RANKS.slice(0, c.top + 1).map((_, r) => h('button', { class: 'chip' + (c.rank === r ? ' active' : ''), 'aria-pressed': c.rank === r ? 'true' : 'false', onclick: set(r, r === c.rank ? c.shards : 0) }, rankName(r)))),
    kind ? h('div', { class: 'row gap' },
      h('span', { class: 'grow small' }, tr('cards.shards.' + kind, { n: c.shards, m: SHARDS })),
      h('button', { class: 'btn tiny', 'aria-label': tr('cards.minus'), onclick: set(c.rank, Math.max(0, c.shards - 1)) }, '−'),
      h('button', { class: 'btn tiny', 'aria-label': tr('cards.plus'), onclick: set(c.rank, Math.min(SHARDS, c.shards + 1)) }, '+')) : null,
    c.src === 'manual' ? h('button', { class: 'link', onclick: set(null) }, c.category in { Fish: 1, 'Legendary Fish': 1 } ? tr('cards.reset.export') : tr('cards.reset')) : null,
    c.full > c.top ? h('p', { class: 'muted small' }, tr('infernal.locked', { how: infernalHow(state.game, c.category, tr) })) : null,
    pinBtn('card:' + c.id));
}

function cardLine(c) {
  const open = state.cards.edit === c.id;
  const kind = shardsFor(c.rank, c.top);
  return h('div', { class: 'ref-row' },
    h('button', { class: 'group-row', 'aria-expanded': open ? 'true' : 'false', onclick: () => { state.cards.edit = open ? '' : c.id; drawCards(); } },
      cardPic(c.id),
      h('span', { class: 'grow' }, c.name, h('span', { class: 'muted small' }, ' · ' + tr('cat.' + c.category) + (c.world ? ` · ${tr('summary.world')} ${c.world}` : ''))),
      h('span', { class: c.rank ? (c.done ? 'ok' : '') : 'muted' }, rankName(c.rank) + (kind && c.shards ? ` · ${c.shards}/${SHARDS}` : '')),
      c.src ? h('span', { class: 'badge' }, tr('cards.src.' + c.src)) : null),
    open ? cardEditor(c) : null);
}

function cardsResults() {
  const list = filterCards(allCards(), { query: state.cards.query, category: state.cards.cat, hideDone: state.store.settings.hideMaxed });
  const shown = list.slice(0, state.cards.limit);
  return [
    h('div', { class: 'muted small' }, tr('ref.found', { n: list.length })),
    ...shown.map(cardLine),
    list.length > shown.length ? h('button', { class: 'btn ghost', onclick: () => { state.cards.limit += 40; drawCards(); } }, tr('progress.more', { n: list.length - shown.length })) : null,
  ];
}

function drawCards() {
  const box = document.getElementById('cards-list');
  if (box) box.replaceChildren(...cardsResults().filter(Boolean));
  const top = document.getElementById('cards-count');
  if (top) top.replaceChildren(...cardsCount());
}

function cardsCount() {
  const n = counts(allCards());
  return [
    h('div', { class: 'row' }, h('span', { class: 'grow' }, tr('cards.owned', { n: n.owned, m: n.total })), h('span', { class: 'muted small' }, tr('cards.max', { n: n.done }))),
    h('div', { class: 'muted small' }, RANKS.slice(1).map((r, i) => `${tr('rank.' + r)} ${n.byRank[i + 1]}`).join(' · ')),
  ];
}

function pasteCards(text) {
  const { found, bad } = parseText(state.game, text);
  const res = merge(savedCards(), found, 'manual');
  saveCards(res.saved);
  if (!found.length) toast(tr('cards.paste.none'), 'error');
  else if (bad.length) toast(tr('cards.paste.some', { n: res.changes.length, bad: bad.length }), 'warn');
  else toast(tr('cards.paste.ok', { n: res.changes.length }));
  if (found.length) state.cards.paste = false;
  render();
}

function scanCards() {
  const status = bridge.freebieStatus();
  if (!status || !status.enabled) {
    toast(tr('cards.auto.off'), 'warn');
    return;
  }
  const res = bridge.scanCards();
  if (res === 'started') toast(tr('cards.auto.started'));
  else if (res === 'busy') toast(tr('cards.auto.busy'), 'warn');
  else toast(tr('cards.auto.off'), 'warn');
}

function checkCards() {
  if (!state.game) return;
  const got = bridge.takeCards();
  if (!got) return;
  state.store.setSetting('tab', 'cards');
  if (!Array.isArray(got.cards)) {
    state.cards.review = null;
    render();
    toast(tr('cards.auto.fail', { why: got.message || '' }), 'error');
    return;
  }
  const { incoming, unknown } = fromScan(state.game, got.cards);
  const r = review(savedCards(), incoming);
  state.cards.review = { ...r, unknown, message: got.message || '', pick: new Set() };
  render();
}

function changeText(c) {
  const name = c.id.split('/').slice(1).join('/');
  const side = x => x ? rankName(x.rank) + (x.shards ? ` ${x.shards}/${SHARDS}` : '') : tr('cards.none');
  return `${name}: ${side(c.from)} → ${side(c.to)}`;
}

function reviewCard() {
  const r = state.cards.review;
  if (!r) return null;
  const save = () => {
    saveCards(accept(r.saved, r.ask.filter(c => r.pick.has(c.id))));
    const n = r.changes.length + r.pick.size;
    state.cards.review = null;
    toast(tr('cards.paste.ok', { n }));
    render();
  };
  const cancel = () => { state.cards.review = null; render(); };
  const askRow = c => {
    const cb = h('input', { type: 'checkbox' });
    cb.checked = r.pick.has(c.id);
    cb.addEventListener('change', () => { if (cb.checked) r.pick.add(c.id); else r.pick.delete(c.id); });
    return h('label', { class: 'row small' }, cb, h('span', { class: 'grow' }, changeText(c)), h('span', { class: 'badge' }, tr('cards.review.' + c.why)));
  };
  return card(
    h('h2', {}, tr('cards.review.title')),
    h('p', { class: 'muted small' }, tr('cards.review.sum', { n: r.changes.length, q: r.quiet, u: r.unknown })),
    r.message ? h('p', { class: 'muted small' }, r.message) : null,
    ...r.changes.slice(0, 60).map(c => h('div', { class: 'small' }, changeText(c))),
    r.changes.length > 60 ? h('p', { class: 'muted small' }, tr('progress.more', { n: r.changes.length - 60 })) : null,
    r.ask.length ? h('p', { class: 'small' }, tr('cards.review.ask')) : null,
    ...r.ask.map(askRow),
    h('div', { class: 'row gap' },
      h('button', { class: 'btn primary', onclick: save }, tr('cards.review.save')),
      h('button', { class: 'btn ghost', onclick: cancel }, tr('cards.review.cancel'))),
  );
}

function screenCards() {
  const cats = categories(state.game);
  const pick = v => () => { state.cards.cat = v; state.cards.limit = 40; render(); };
  const search = h('input', { class: 'search', type: 'search', placeholder: tr('cards.search'), value: state.cards.query, 'aria-label': tr('cards.search') });
  search.addEventListener('input', () => { state.cards.query = search.value; state.cards.limit = 40; drawCards(); });
  const area = h('textarea', { class: 'paste', rows: '5', placeholder: tr('cards.paste.hint') });
  return [
    reviewCard(),
    card(h('div', { id: 'cards-count', class: 'stack' }, ...cardsCount()),
      h('div', { class: 'row gap' },
        h('button', { class: 'btn', onclick: scanCards }, tr('cards.auto')),
        h('button', { class: 'btn ghost', onclick: () => { state.cards.paste = !state.cards.paste; render(); } }, tr('cards.manual'))),
      h('p', { class: 'muted small' }, tr('cards.auto.note')),
      state.cards.paste ? h('div', { class: 'stack' },
        h('p', { class: 'small' }, tr('cards.paste.note')),
        area,
        h('div', { class: 'row gap' },
          h('button', { class: 'btn primary', onclick: () => pasteCards(area.value) }, tr('cards.paste.add')),
          h('button', { class: 'btn ghost', onclick: () => pickFile(pasteCards) }, tr('cards.paste.file')))) : null),
    card(search,
      h('div', { class: 'chips' }, ...[['', tr('ref.all')], ...cats.map(c => [c, tr('cat.' + c)])].map(([v, label]) => h('button', { class: 'chip' + (state.cards.cat === v ? ' active' : ''), 'aria-pressed': state.cards.cat === v ? 'true' : 'false', onclick: pick(v) }, label))),
      h('label', { class: 'row small' }, (() => { const cb = h('input', { type: 'checkbox' }); cb.checked = state.store.settings.hideMaxed; cb.addEventListener('change', () => { state.store.setSetting('hideMaxed', cb.checked); state.cards.limit = 40; drawCards(); }); return cb; })(), h('span', {}, tr('cards.hidedone'))),
      h('p', { class: 'muted small' }, tr('cards.tap'))),
    h('section', { class: 'card', id: 'cards-list' }, ...cardsResults().filter(Boolean)),
  ];
}

function hintTitle(x) {
  if (x.kind === 'statues') return tr('hint.statues', { w: x.world });
  if (x.kind === 'world') return tr('hint.world', { w: x.world });
  if (x.kind === 'cards') return tr('hint.cards', { cat: tr('cat.' + x.category) });
  if (x.kind === 'power') return `${tr('trackers.' + x.direction)}: ${tr('sec.' + x.section)}`;
  if (x.kind === 'direction') return tr('trackers.' + x.direction);
  return tr('sec.' + x.section);
}

function hintSub(x) {
  if (x.points) return tr('hint.points', { n: formatNumber(lang(), x.points), m: x.steps.length });
  if (x.kind === 'world') return tr('hint.left', { n: x.steps.length });
  return tr('hint.items', { n: x.steps.length });
}

function stepLine(st) {
  const name = lang() === 'en' && st.en ? st.en : st.name;
  const lv = st.level !== null && st.cap !== null && st.level !== undefined ? `${formatNumber(lang(), st.level)}/${formatNumber(lang(), st.cap)}` : '';
  return h('div', { class: 'ref-row' },
    h('div', { class: 'row small' }, h('span', { class: 'muted' }, '○'), itemPic(st.en || st.name), h('span', { class: 'grow' }, name, st.section ? h('span', { class: 'muted' }, ' · ' + tr('sec.' + st.section)) : null), h('span', { class: st.level ? '' : 'muted' }, st.manual ? tr('hint.manual') : lv || '')),
    st.effects ? h('div', { class: 'small muted steps-pad' }, st.effects) : null);
}

function hintCard(x, n, mode) {
  const key = 'hint:' + x.id;
  const open = state.open.has(key);
  const why = state.open.has(key + ':why');
  const shown = open ? x.steps : x.steps.slice(0, 3);
  return card(
    h('div', { class: 'row' }, h('span', { class: 'hint-num' }, String(n)), h('div', { class: 'grow' }, h('div', {}, hintTitle(x)), h('div', { class: 'muted small' }, hintSub(x)))),
    h('div', { class: 'steps' }, ...shown.map(stepLine)),
    x.steps.length > shown.length ? h('button', { class: 'link', onclick: toggle(key) }, tr('progress.more', { n: x.steps.length - shown.length })) : null,
    h('button', { class: 'link', onclick: toggle(key + ':why') }, tr('hint.why')),
    why ? h('p', { class: 'muted small' }, tr(x.why)) : null,
    pinBtn(`hint:${mode}:${x.id}`));
}

function goalPicker(stats, goals) {
  const options = goalOptions(state.game, stats, state.store.manual());
  const label = o => (o.id === 'world' ? tr('hint.world', { w: o.world }) : o.direction ? tr('trackers.' + o.direction) : tr('sec.' + o.section));
  const flip = id => () => {
    const next = goals.includes(id) ? goals.filter(g => g !== id) : [...goals, id];
    state.store.setManual('goals', next.length ? next : null);
    render();
  };
  return card(h('div', { class: 'card-title' }, tr('hint.goals.pick')),
    h('p', { class: 'muted small' }, tr('hint.goals.note')),
    h('div', { class: 'chips wrap' }, ...options.map(o => h('button', { class: 'chip' + (goals.includes(o.id) ? ' active' : ''), 'aria-pressed': goals.includes(o.id) ? 'true' : 'false', onclick: flip(o.id) }, label(o)))));
}

function screenNext() {
  const mode = MODES.includes(state.store.settings.hint) ? state.store.settings.hint : 'power';
  const seg = h('div', { class: 'seg' }, ...MODES.map(m => h('button', {
    class: 'seg-btn' + (m === mode ? ' active' : ''),
    'aria-pressed': m === mode ? 'true' : 'false',
    onclick: () => { state.store.setSetting('hint', m); render(); },
  }, tr('hint.mode.' + m))));
  const snap = state.store.latest();
  if (!snap) return [seg, emptyExport()];
  const stats = snap.export.stats;
  const manual = state.store.manual();
  const goals = Array.isArray(manual.goals) ? manual.goals : [];
  const list = hints(state.game, stats, mode, { manual, goals });
  const out = [seg];
  if (mode === 'goals') out.push(goalPicker(stats, goals));
  if (mode === 'power') out.push(h('p', { class: 'muted small' }, tr('hint.power.note')));
  list.forEach((x, i) => out.push(hintCard(x, i + 1, mode)));
  if (!list.length) out.push(card(h('p', { class: 'muted' }, mode === 'goals' ? (goals.length ? tr('hint.goals.done') : tr('hint.goals.empty')) : tr('hint.none'))));
  out.push(h('p', { class: 'muted small' }, tr('hint.hidden')));
  return out;
}

function txt(o) {
  return (lang() === 'en' ? o.en : o.ru) || o.ru || '';
}

function monumentText(opens) {
  if (!opens) return '';
  const parts = [];
  if (opens.gems) parts.push(tr('tk.gems.cost', { n: formatShort(lang(), opens.gems) }));
  for (const v of opens.veins || []) parts.push(`${v.count} ${v.name}`);
  return parts.join(' · ');
}

function checkRow(c, sub = false) {
  if (c.steps) return stepsRow(c);
  const mark = c.done ? '✓' : '○';
  const value = c.value !== null && c.need !== null ? `${formatNumber(lang(), c.value)}/${formatNumber(lang(), c.need)}` : '';
  return h('div', { class: 'item-row small' + (c.done ? ' done-row' : '') },
    h('span', { class: c.done ? 'green' : 'muted' }, mark),
    h('span', { class: 'grow' }, txt(c), c.src && !sub ? h('span', { class: 'muted' }, ' · ' + tr('worlds.src.' + c.src)) : null),
    c.manual
      ? h('button', { class: 'chip' + (c.done ? ' active' : ''), 'aria-pressed': c.done ? 'true' : 'false', onclick: () => { state.store.setManual(manualKey(c.id), c.done ? null : true); render(); } }, c.done ? tr('worlds.manual.undo') : tr('worlds.manual.mark'))
      : h('span', { class: c.done ? 'green' : '' }, value));
}

function stepsRow(c) {
  const key = 'steps:' + (c.id || c.ru);
  const open = state.open.has(key);
  return h('div', { class: 'ref-row' },
    h('button', { class: 'group-row', 'aria-expanded': open ? 'true' : 'false', onclick: toggle(key) },
      h('span', { class: c.done ? 'green' : 'muted' }, c.done ? '✓' : '○'),
      h('span', { class: 'grow small' }, txt(c)),
      h('span', { class: 'small ' + (c.done ? 'green' : 'accent') }, `${c.value}/${c.need}`),
      h('span', { class: 'chev' }, open ? '▴' : '▾')),
    open ? h('div', { class: 'steps' }, ...c.steps.map(x => checkRow(x, true))) : null);
}

function focusRow(f) {
  if (f.steps) return stepsRow(f);
  return h('div', { class: 'item-row small' }, h('span', { class: 'muted' }, '•'), h('span', { class: 'grow' }, txt(f)));
}

function worldPlanCards(p) {
  const out = [];
  const verdict = !p.next ? tr('worlds.last')
    : p.ready ? tr('worlds.ready', { w: p.world, next: p.next })
      : tr('worlds.left', { n: p.total - p.done, next: p.next });
  out.push(card(
    h('div', { class: 'row' }, icon(`world-${p.world}`, 'icon big'), h('div', { class: 'grow' }, h('div', { class: 'card-title' }, `${tr('summary.world')} ${p.world}`), h('div', { class: 'muted small' }, tr('worlds.frontier')))),
    p.next ? h('div', { class: 'row small' }, h('span', { class: 'grow' }, tr('worlds.readiness', { next: p.next })), h('span', { class: 'accent' }, `${p.done} / ${p.total}`)) : null,
    p.next ? bar(p.total ? p.done / p.total : 0) : null,
    h('p', { class: p.ready ? 'green' : 'small' }, verdict),
    pinBtn('world')));
  const focusTodo = p.focus.filter(f => !f.done);
  const focusDone = p.focus.filter(f => f.done);
  out.push(card(h('div', { class: 'card-title' }, tr('worlds.focus')),
    ...focusTodo.map(focusRow),
    focusDone.length ? h('button', { class: 'link', onclick: toggle('focus:done') }, tr(state.open.has('focus:done') ? 'worlds.done.hide' : 'worlds.done.show', { n: focusDone.length })) : null,
    ...(state.open.has('focus:done') ? focusDone.map(focusRow) : [])));
  if (p.next) {
    const key = 'worlds:done';
    const todo = p.checks.filter(c => !c.done);
    const done = p.checks.filter(c => c.done);
    out.push(card(
      h('div', { class: 'card-title' }, tr('worlds.before', { next: p.next })),
      h('p', { class: 'muted small' }, tr('worlds.before.note')),
      ...todo.map(c => checkRow(c)),
      done.length ? h('button', { class: 'link', onclick: toggle(key) }, tr(state.open.has(key) ? 'worlds.done.hide' : 'worlds.done.show', { n: done.length })) : null,
      ...(state.open.has(key) ? done.map(c => checkRow(c)) : []),
      p.opens ? h('p', { class: 'small' }, tr('worlds.monument', { next: p.next, cost: monumentText(p.opens) })) : null));
  }
  out.push(card(h('div', { class: 'card-title' }, tr('worlds.keep')),
    h('p', { class: 'small' }, tr('worlds.keep.text')),
    ...p.later.map(l => h('div', { class: 'item-row small' }, h('span', { class: 'grow muted' }, txt(l))))));
  return out;
}

function screenWorlds() {
  const snap = state.store.latest();
  const s = snap ? summary(snap.export, state.game) : null;
  const out = [];
  if (!s) out.push(card(h('p', { class: 'muted' }, tr('worlds.nodata'))));
  const p = snap ? plan(state.game, snap.export.stats, state.store.manual()) : null;
  if (p) out.push(...worldPlanCards(p));
  const opens = new Map((state.game.worldPlan || []).map(w => [w.world, w.opens]));
  for (const w of state.game.worlds) {
    const open = s ? w.world <= s.worldsUnlocked : w.world === 1;
    const here = s && s.floorWorld === w.world;
    const zones = state.game.zones.filter(z => z.world === w.world).map(z => z.name);
    out.push(h('section', { class: 'card world' + (open ? '' : ' closed') + (here ? ' here' : '') },
      h('div', { class: 'row' },
        icon(`world-${w.world}`, 'icon big'),
        h('div', { class: 'grow' },
          h('div', { class: 'card-title' }, `${tr('summary.world')} ${w.world}`),
          h('div', { class: 'muted small' }, tr('worlds.floors', { from: w.floors[0], to: w.floors[1] })),
        ),
        h('span', { class: 'badge' + (here ? ' gold' : open ? ' green' : '') }, here ? tr('worlds.current') : open ? tr('worlds.open') : tr('worlds.closed')),
      ),
      open ? h('p', { class: 'small' }, tr('worlds.zones', { list: zones.join(', ') }))
        : h('p', { class: 'muted small' }, opens.get(w.world) ? tr('worlds.closed.cost', { cost: monumentText(opens.get(w.world)) }) : tr('worlds.closed.text')),
    ));
  }
  return out;
}

function worldSummaryCard() {
  const snap = state.store.latest();
  const p = snap ? plan(state.game, snap.export.stats, state.store.manual()) : null;
  if (!p || !p.next) return null;
  return card(
    h('div', { class: 'row small' }, h('span', { class: 'grow' }, tr('worlds.readiness', { next: p.next })), h('span', { class: 'accent' }, `${p.done} / ${p.total}`)),
    bar(p.total ? p.done / p.total : 0),
    h('button', { class: 'link', onclick: go('worlds') }, p.ready ? tr('worlds.ready', { w: p.world, next: p.next }) : tr('worlds.left', { n: p.total - p.done, next: p.next })));
}

const fmt = {
  number: v => formatNumber(lang(), v),
  short: v => formatShort(lang(), v),
  sec: s => tr('unit.sec', { s }),
  minsec: (m, s) => tr('unit.minsec', { m, s }),
};

function trackerNow(tk) {
  const label = f => (lang() === 'en' ? f.en : f.ru) || f.key;
  const rows = tk.now.map(f => h('div', { class: 'item-row small' }, h('span', { class: 'grow' }, label(f)), h('span', { class: 'accent' }, formatValue(f.value, f.fmt, fmt))));
  if (tk.freebiesPerHour) rows.push(h('div', { class: 'item-row small' }, h('span', { class: 'grow' }, tr('tk.freebies.hour')), h('span', { class: 'accent' }, formatNumber(lang(), Math.round(tk.freebiesPerHour * 10) / 10))));
  return card(h('div', { class: 'card-title' }, tr('tk.now')), ...rows, tk.id === 'gems' ? h('p', { class: 'muted small' }, tr('tk.gems.note')) : null);
}

function trackerSources(tk) {
  if (tk.groups) {
    return card(h('div', { class: 'card-title' }, tr('tk.sources')),
      ...tk.groups.map(g => h('div', { class: 'group-row static' }, icon(g.icon), h('div', { class: 'grow' }, h('div', { class: 'row' }, h('span', { class: 'grow' }, tr('grp.' + g.id)), h('span', { class: 'muted small' }, formatPercent(lang(), g.ratio))), bar(g.ratio)))));
  }
  if (!tk.sources.length) return card(h('div', { class: 'card-title' }, tr('tk.sources')), h('p', { class: 'muted small' }, tr('tk.sources.none')));
  return card(h('div', { class: 'card-title' }, tr('tk.sources')),
    h('p', { class: 'muted small' }, tr('tk.sources.note')),
    ...tk.sources.map(s => h('div', { class: 'src' },
      h('div', { class: 'row small' }, h('span', { class: 'grow' }, tr('sec.' + s.section)), h('span', { class: 'muted' }, tr(s.capped ? 'progress.done' : 'tk.started', { done: s.done, total: s.total }))),
      bar(s.ratio))));
}

function trackerNext(tk) {
  const key = 'tk:' + tk.id;
  const shown = state.open.has(key) ? tk.next : tk.next.slice(0, 8);
  const rows = shown.map(i => h('div', { class: 'ref-row' },
    h('div', { class: 'row small' }, itemPic(i.name), h('span', { class: 'grow' }, i.name, ' ', h('span', { class: 'muted' }, '· ' + tr('sec.' + i.section))), h('span', { class: i.level ? '' : 'muted' }, i.level ? itemLevel(i) : tr('progress.notstarted'))),
    i.effects ? h('div', { class: 'small muted' }, i.effects) : null));
  return card(h('div', { class: 'card-title' }, tr('tk.next')),
    ...rows,
    tk.next.length > shown.length ? h('button', { class: 'link', onclick: toggle(key) }, tr('progress.more', { n: tk.next.length - shown.length })) : null,
    !tk.next.length ? h('p', { class: 'small green' }, tr('tk.next.none')) : null,
    tk.locked ? h('p', { class: 'muted small' }, tk.nearest ? tr('tk.locked.at', { n: tk.locked, ob: tk.nearest }) : tr('tk.locked', { n: tk.locked })) : null);
}

function gemStep(r, i) {
  const key = `gp:${r.obelisk[0]}:${i}`;
  const open = state.open.has(key);
  const mark = r.status === 'done' ? '✓ ' : '';
  return h('div', { class: 'ref-row' },
    h('button', { class: 'group-row', 'aria-expanded': open ? 'true' : 'false', onclick: toggle(key) },
      h('div', { class: 'grow' }, h('div', { class: 'small' + (r.status === 'done' ? ' green' : '') }, mark + r.what), h('div', { class: 'muted small' }, r.where)),
      h('span', { class: 'muted small' }, r.gems ? tr('tk.gems.cost', { n: formatShort(lang(), r.gems) }) : '')),
    open && r.note ? h('p', { class: 'muted small' }, r.note) : null);
}

function trackerGemPath(tk) {
  const p = tk.path;
  if (!p || !p.range) return null;
  return card(h('div', { class: 'card-title' }, tr('tk.path')),
    h('p', { class: 'muted small' }, tr('tk.path.note', { from: p.range[0], to: p.range[1] })),
    ...p.earlier.map((r, i) => gemStep(r, 1000 + i)),
    ...p.steps.map(gemStep));
}

function trackerUnlocks(tk) {
  if (!tk.unlocks?.length) return null;
  return card(h('div', { class: 'card-title' }, tr('tk.unlocks')),
    ...tk.unlocks.map(u => h('div', { class: 'ref-row' },
      h('div', { class: 'row small' }, h('span', { class: 'grow' }, tr('tk.unlocks.level', { ob: u.level })), h('span', { class: 'muted' }, tr('tk.unlocks.items', { n: u.count }))),
      h('div', { class: 'small muted' }, [...u.sections.map(s => tr('sec.' + s)), ...u.names].join(', ') + (u.count > u.names.length + u.sections.length ? '…' : '')))));
}

function screenTrackers() {
  const dirs = directions(state.game);
  const current = dirs.some(d => d.id === state.store.settings.tracker) ? state.store.settings.tracker : dirs[0]?.id;
  const chips = h('div', { class: 'chips' }, ...dirs.map(d => h('button', {
    class: 'chip' + (d.id === current ? ' active' : ''),
    'aria-pressed': d.id === current ? 'true' : 'false',
    onclick: () => { state.store.setSetting('tracker', d.id); render(); },
  }, tr('trackers.' + d.id))));
  const snap = state.store.latest();
  if (!snap) return [chips, emptyExport()];
  const tk = tracker(state.game, snap.export.stats, current);
  if (!tk) return [chips];
  return [
    chips,
    pinBtn('tracker:' + current),
    trackerNow(tk),
    tk.id === 'gems' ? trackerGemPath(tk) : null,
    tk.id === 'obelisk' ? trackerUnlocks(tk) : null,
    trackerSources(tk),
    trackerNext(tk),
  ].filter(Boolean);
}

function choice(key, options, current, labelKey) {
  return h('div', { class: 'field' },
    h('div', { class: 'field-label' }, tr(labelKey)),
    h('div', { class: 'seg' }, ...options.map(([value, label]) => h('button', {
      class: 'seg-btn' + (current === value ? ' active' : ''),
      'aria-pressed': current === value ? 'true' : 'false',
      onclick: () => { state.store.setSetting(key, value); applySettings(); render(); },
    }, label))),
  );
}

function freebieCard() {
  const status = bridge.freebieStatus();
  const children = [h('div', { class: 'row' }, icon('freebie'), h('span', { class: 'card-title grow' }, tr('freebie.title')),
    status ? h('span', { class: 'badge' + (status.running ? ' green' : '') }, status.running ? tr('freebie.on') : tr('freebie.off')) : null)];
  if (!status) {
    children.push(h('p', { class: 'muted small' }, tr('freebie.phone.only')));
    return card(...children);
  }
  if (!status.enabled) children.push(h('p', { class: 'warn small' }, tr('freebie.disabled')));
  const act = action => () => {
    const res = bridge.freebie(action);
    if (res && res.error === 'disabled') toast(tr('freebie.disabled'), 'error');
    render();
  };
  children.push(h('div', { class: 'stack' },
    h('button', { class: 'btn primary', onclick: act('start') }, tr('freebie.start')),
    h('button', { class: 'btn ghost', onclick: act('stop') }, tr('freebie.stop')),
  ));
  const snap = state.store.latest();
  const cd = snap ? snap.export.stats.freebie_cooldown_seconds : 0;
  if (cd > 0) {
    const cap = Math.round(snap.export.stats.freebie_bank_cap || 0);
    const every = Math.max(Math.min(cd, 1800), Math.min(1800, cd * Math.max(1, Math.floor(cap / 2))));
    children.push(h('p', { class: 'muted small' }, tr('freebie.timer', { m: Math.round(every / 60), cd: tr('unit.minsec', { m: Math.floor(cd / 60), s: Math.round(cd % 60) }), cap })));
  }
  children.push(h('p', { class: 'muted small' }, tr('freebie.tip')));
  return card(...children);
}

function panelContext() {
  const snap = state.store.latest();
  return { game: state.game, stats: snap ? snap.export.stats : {}, manual: state.store.manual(), tr, lang: lang(), hintTitle };
}

function savePins(list) {
  state.store.setManual(PINS_KEY, list.length ? list : null);
  render();
}

function pinRow(item, i, list) {
  const row = h('div', { class: 'list-row pin-row', 'data-i': String(i) },
    h('span', { class: 'drag', 'aria-hidden': 'true' }, '⠿'),
    h('div', { class: 'grow' }, h('div', { class: 'small' }, item.title, item.value ? h('span', { class: 'accent' }, ' · ' + item.value) : null), item.note ? h('div', { class: 'muted small' }, item.note) : null),
    h('button', { class: 'btn ghost tiny', 'aria-label': tr('pin.up'), disabled: i === 0 ? true : null, onclick: () => savePins(movePin(list, i, i - 1)) }, '↑'),
    h('button', { class: 'btn ghost tiny', 'aria-label': tr('pin.down'), disabled: i === list.length - 1 ? true : null, onclick: () => savePins(movePin(list, i, i + 1)) }, '↓'),
    h('button', { class: 'btn ghost tiny', 'aria-label': tr('pin.remove'), onclick: () => savePins(list.filter(x => x !== item.ref)) }, '✕'));
  const handle = row.firstChild;
  handle.addEventListener('pointerdown', e => {
    e.preventDefault();
    handle.setPointerCapture(e.pointerId);
    row.classList.add('dragging');
    const startY = e.clientY;
    const move = ev => { row.style.transform = `translateY(${ev.clientY - startY}px)`; };
    const up = ev => {
      handle.removeEventListener('pointermove', move);
      handle.removeEventListener('pointerup', up);
      handle.removeEventListener('pointercancel', up);
      row.classList.remove('dragging');
      row.style.transform = '';
      const rows = [...row.parentNode.querySelectorAll('.pin-row')];
      let to = rows.filter(r => r !== row && r.getBoundingClientRect().top + r.offsetHeight / 2 < ev.clientY).length;
      if (to !== i) savePins(movePin(list, i, to));
    };
    handle.addEventListener('pointermove', move);
    handle.addEventListener('pointerup', up);
    handle.addEventListener('pointercancel', up);
  });
  return row;
}

function pinsCard() {
  if (!panelOn()) return null;
  const refs = pinList(state.store.manual());
  const items = resolvePins(panelContext(), refs);
  const list = items.map(x => x.ref);
  return card(h('div', { class: 'card-title' }, tr('pin.title')),
    h('p', { class: 'muted small' }, tr(items.length ? 'pin.note' : 'pin.empty')),
    h('div', { class: 'stack' }, ...items.map((x, i) => pinRow(x, i, list))));
}

let lastPanel = null;

function syncPanel() {
  if (!panelOn()) return;
  const ctx = panelContext();
  const pins = resolvePins(ctx, pinList(ctx.manual));
  const freebie = { cooldown: Math.round(ctx.stats.freebie_cooldown_seconds || 0), cap: Math.round(ctx.stats.freebie_bank_cap || 0) };
  const text = JSON.stringify({ pins, freebie });
  if (text === lastPanel) return;
  lastPanel = text;
  bridge.panel(text);
}

function takeUnpinned() {
  if (!panelOn()) return;
  const gone = bridge.takeUnpinned();
  if (!Array.isArray(gone) || !gone.length) return;
  const next = dropPins(pinList(state.store.manual()), gone);
  state.store.setManual(PINS_KEY, next.length ? next : null);
}

function dataCard() {
  const area = h('textarea', { class: 'paste', rows: '3', placeholder: tr('data.paste') });
  const snaps = state.store.snapshots().slice().reverse();
  return card(
    h('div', { class: 'card-title' }, tr('data.title')),
    h('button', { class: 'btn primary', onclick: importClipboard }, tr('data.clipboard')),
    area,
    h('div', { class: 'row gap' },
      h('button', { class: 'btn', onclick: () => { if (importText(area.value)) area.value = ''; } }, tr('data.paste.save')),
      h('button', { class: 'btn', onclick: () => pickFile(importText) }, tr('data.file')),
    ),
    h('div', { class: 'row gap' },
      h('button', { class: 'btn ghost', onclick: () => bridge.saveFile('obelisk-tracker-backup.json', state.store.backup()) }, tr('data.backup')),
      h('button', { class: 'btn ghost', onclick: () => pickFile(text => {
        try { state.store.restore(text); applySettings(); toast(tr('data.restored')); render(); } catch { toast(tr('data.error.backup'), 'error'); }
      }) }, tr('data.restore')),
    ),
    snaps.length ? h('div', { class: 'field-label' }, tr('data.list')) : null,
    ...snaps.map(sn => {
      const s = summary(sn.export, state.game);
      return h('div', { class: 'list-row' },
        h('span', { class: 'grow small' }, `${formatDate(lang(), s.date)} · ${tr('summary.world')} ${s.worldsUnlocked} · ${tr('summary.floor')} ${s.floor}`),
        h('button', { class: 'btn ghost tiny', onclick: () => { state.store.removeSnapshot(sn.id); render(); } }, tr('data.delete')));
    }),
  );
}

function screenMore() {
  const s = state.store.settings;
  const i = SIZES.indexOf(s.size);
  const size = d => () => {
    const next = SIZES[Math.min(SIZES.length - 1, Math.max(0, (i < 0 ? 1 : i) + d))];
    state.store.setSetting('size', next); applySettings(); render();
  };
  return [
    freebieCard(),
    pinsCard(),
    h('div', { class: 'row gap' },
      h('button', { class: 'btn', onclick: go('cards') }, tr('cards.title')),
      h('button', { class: 'btn', onclick: go('history') }, tr('history.title')),
      h('button', { class: 'btn', onclick: go('reference') }, tr('reference.title')),
      bridge.platform === 'android' ? h('button', { class: 'btn', onclick: go('journal') }, tr('journal.title')) : null),
    card(
      h('div', { class: 'card-title' }, tr('settings.title')),
      choice('lang', LANGS.map(l => [l, l === 'ru' ? 'Русский' : 'English']), s.lang, 'settings.lang'),
      choice('font', [['pixel', tr('settings.font.pixel')], ['regular', tr('settings.font.regular')]], s.font, 'settings.font'),
      h('div', { class: 'field row' }, h('span', { class: 'field-label grow' }, `${tr('settings.size')} · ${s.size}%`),
        h('button', { class: 'btn tiny', 'aria-label': tr('settings.smaller'), onclick: size(-1) }, 'A−'),
        h('button', { class: 'btn tiny', 'aria-label': tr('settings.bigger'), onclick: size(1) }, 'A+')),
      choice('theme', [['game', tr('settings.theme.game')], ['dark', tr('settings.theme.dark')], ['light', tr('settings.theme.light')]], s.theme, 'settings.theme'),
    ),
    dataCard(),
    card(
      h('div', { class: 'card-title' }, tr('about.title')),
      h('p', { class: 'small' }, tr('about.version', { v: bridge.version() })),
      state.manifest ? h('p', { class: 'muted small' }, tr('about.data', { game: state.manifest.game || '—', date: formatDate(lang(), new Date(state.manifest.updated)) })) : null,
      bridge.platform === 'android' ? h('div', { class: 'row gap' },
        h('button', { class: 'btn ghost', onclick: () => bridge.checkUpdate() }, tr('about.update')),
        h('button', { class: 'btn ghost', onclick: () => bridge.accessibility() }, tr('about.accessibility'))) : null,
      h('p', { class: 'muted small' }, tr('about.source')),
    ),
  ];
}

function screenJournal() {
  const j = bridge.journal();
  if (!j) return [card(h('p', { class: 'muted' }, tr('journal.na')))];
  const js = state.journal;
  const lines = parseLog(j.log);
  const v = visible(lines, js.bad, js.limit);
  const set = (k, val) => () => { js[k] = val; render(); };
  return [
    card(
      h('div', { class: 'row' }, h('span', { class: 'card-title grow' }, tr('journal.memory')), h('button', { class: 'btn ghost tiny', onclick: () => render() }, tr('journal.refresh'))),
      h('p', { class: 'small' }, tr('journal.memory.text', j.memory)),
    ),
    card(
      h('div', { class: 'card-title' }, tr('journal.shots')),
      j.shots.length ? h('div', { class: 'shots' }, ...j.shots.map(sh => h('button', {
        class: 'shot' + (js.shot === sh.name ? ' open' : ''),
        'aria-pressed': js.shot === sh.name ? 'true' : 'false',
        onclick: set('shot', js.shot === sh.name ? '' : sh.name),
      }, h('img', { src: `/debug/${encodeURIComponent(sh.name)}?t=${sh.time}`, alt: sh.name, loading: 'lazy' }),
        h('span', { class: 'small' }, `${sh.name.replace(/\.png$/, '')} · ${formatDate(lang(), new Date(sh.time))} ${new Date(sh.time).toLocaleTimeString(lang(), { hour: '2-digit', minute: '2-digit' })}`)))) : h('p', { class: 'muted small' }, tr('journal.shots.none')),
      j.shots.length ? h('button', { class: 'btn ghost', onclick: () => { toast(tr('journal.shots.cleared', { n: bridge.clearShots() })); js.shot = ''; render(); } }, tr('journal.shots.clear')) : null,
    ),
    card(
      h('div', { class: 'card-title' }, tr('journal.log')),
      h('div', { class: 'chips' },
        h('button', { class: 'chip' + (!js.bad ? ' active' : ''), 'aria-pressed': !js.bad ? 'true' : 'false', onclick: set('bad', false) }, tr('journal.all')),
        h('button', { class: 'chip' + (js.bad ? ' active' : ''), 'aria-pressed': js.bad ? 'true' : 'false', onclick: set('bad', true) }, tr('journal.only'))),
      v.total ? h('div', { class: 'log' }, ...v.shown.map(l => h('div', { class: 'log-line' + (l.bad ? ' bad' : '') }, h('span', { class: 'muted' }, l.time), ' ', l.text))) : h('p', { class: 'muted small' }, tr('journal.log.none')),
      v.left ? h('button', { class: 'link', onclick: set('limit', js.limit + 200) }, tr('journal.more', { n: v.left })) : null,
      lines.length ? h('button', { class: 'btn ghost', onclick: () => bridge.saveFile('obelisk-tracker-log.txt', j.log) }, tr('journal.save')) : null,
    ),
  ];
}

const SCREENS = { summary: screenSummary, next: screenNext, worlds: screenWorlds, trackers: screenTrackers, more: screenMore, history: screenHistory, reference: screenReference, cards: screenCards, journal: screenJournal };

function render() {
  takeUnpinned();
  const tab = SCREENS[state.store.settings.tab] ? state.store.settings.tab : 'summary';
  document.title = tr('app.title');
  const header = document.getElementById('header');
  const parent = SUBSCREENS[tab];
  header.replaceChildren(...[
    parent
      ? h('div', { class: 'row' }, h('button', { class: 'btn tiny back', 'aria-label': tr('action.back'), onclick: go(parent) }, '‹'), h('div', { class: 'brand' }, tr(tab + '.title')))
      : h('div', { class: 'brand' }, tr('app.title')),
    bridge.platform === 'desktop' ? null : h('button', { class: 'btn primary small-btn', onclick: exportStats, title: tr('action.import') }, 'EXPORTSTATS'),
  ].filter(Boolean));
  const main = document.getElementById('main');
  const top = main.scrollTop;
  main.replaceChildren(...SCREENS[tab]().filter(Boolean));
  main.scrollTop = main.dataset.tab === tab ? top : 0;
  main.dataset.tab = tab;
  document.getElementById('nav').replaceChildren(...TABS.map(x => h('button', {
    class: 'nav-btn' + (x.id === (parent || tab) ? ' active' : ''),
    'aria-current': x.id === (parent || tab) ? 'page' : null,
    onclick: () => { state.store.setSetting('tab', x.id); render(); },
  }, icon(x.icon, 'nav-icon'), h('span', {}, tr('tab.' + x.id)))));
  syncPanel();
}

async function loadJson(path) {
  const res = await fetch(path);
  if (!res.ok) throw new Error(path + ' ' + res.status);
  return res.json();
}

async function loadData() {
  const [game, schema, manifest] = await Promise.all([
    loadJson('data/game.json'),
    loadJson('data/exportstats.schema.json'),
    loadJson('data/manifest.json').catch(() => null),
  ]);
  state.game = game;
  state.schema = schema;
  state.manifest = manifest;
}

async function dataUpdated() {
  try {
    await loadData();
    toast(tr('data.updated', { game: (state.manifest && state.manifest.game) || state.schema.version || '—' }));
    render();
  } catch {
    location.reload();
  }
}

async function start() {
  state.store = createStore(window.localStorage);
  applySettings();
  await loadData();
  render();
  window.OT = { importText, refresh: render, checkPending, checkCards, dataUpdated };
  checkPending();
  checkCards();
  document.addEventListener('visibilitychange', () => { if (!document.hidden) render(); });
}

start().catch(err => {
  document.getElementById('main').textContent = 'Error: ' + err.message;
});
