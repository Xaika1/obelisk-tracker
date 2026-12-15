import { t, formatNumber, formatDate, LANGS } from './i18n.js';
import { createStore, SIZES } from './store.js';
import { parse, summary } from './exportstats.js';
import { bridge } from './bridge.js';

const TABS = [
  { id: 'summary', icon: 'menu-stats' },
  { id: 'next', icon: 'skill-tree' },
  { id: 'worlds', icon: 'world-1' },
  { id: 'trackers', icon: 'up-pickaxe-damage' },
  { id: 'more', icon: 'menu-options' },
];

const state = { store: null, game: null, schema: null, toastTimer: 0 };

const lang = () => state.store.settings.lang;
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
}

function importText(text, source = 'manual') {
  const result = parse(text, state.schema);
  if (!result.ok) {
    toast(tr('data.error.' + result.error), 'error');
    return false;
  }
  const { added } = state.store.addSnapshot(result.export, source);
  if (!added) toast(tr('data.same'));
  else if (result.problems.length) toast(tr('data.warn.fields', { n: result.problems.length }), 'warn');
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

function card(...children) {
  return h('section', { class: 'card' }, ...children);
}

function soon(textKey) {
  return card(h('div', { class: 'card-title' }, tr('soon.title')), h('p', { class: 'muted' }, tr(textKey)));
}

function emptyExport() {
  return card(
    h('div', { class: 'card-title' }, tr('summary.empty.title')),
    h('p', { class: 'muted' }, tr('summary.empty.text')),
    h('button', { class: 'btn primary', onclick: importClipboard }, tr('data.clipboard')),
  );
}

function tile(iconName, label, value, note) {
  return h('div', { class: 'tile' }, icon(iconName), h('div', { class: 'tile-label' }, label), h('div', { class: 'tile-value' }, value), h('div', { class: 'tile-note' }, note));
}

function screenSummary() {
  const snap = state.store.latest();
  if (!snap) return [emptyExport()];
  const s = summary(snap.export, state.game);
  const world = s.floorWorld || s.worldsUnlocked;
  return [
    card(
      h('div', { class: 'muted small' }, tr('summary.exported', { date: formatDate(lang(), s.date) }) + (s.version ? ' · ' + s.version : '')),
      h('p', { class: 'lead' }, tr('summary.where', { world, zone: s.zone || '—', floor: s.floor })),
    ),
    h('section', { class: 'tiles' },
      tile(`world-${Math.min(4, Math.max(1, world))}`, tr('summary.world'), world, tr('summary.worlds.open', { n: s.worldsUnlocked })),
      tile('up-pickaxe-damage', tr('summary.floor'), formatNumber(lang(), s.floor), s.zone || ''),
      tile('obelisk', tr('summary.obelisk'), formatNumber(lang(), s.obelisk), tr('summary.level')),
    ),
    h('p', { class: 'muted small center' }, tr('summary.snapshots', { n: state.store.snapshots().length })),
  ];
}

function screenNext() {
  return [soon('soon.next')];
}

function screenWorlds() {
  const snap = state.store.latest();
  const s = snap ? summary(snap.export, state.game) : null;
  const out = [];
  if (!s) out.push(card(h('p', { class: 'muted' }, tr('worlds.nodata'))));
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
      open ? h('p', { class: 'small' }, tr('worlds.zones', { list: zones.join(', ') })) : h('p', { class: 'muted small' }, tr('worlds.closed.text')),
    ));
  }
  return out;
}

function screenTrackers() {
  const items = [
    ['trackers.damage', 'up-pickaxe-damage'],
    ['trackers.gems', 'res-gem'],
    ['trackers.ore', 'ore-tin'],
    ['trackers.modes', 'menu-fishing'],
    ['trackers.obelisk', 'obelisk'],
  ];
  return [
    card(...items.map(([key, ic]) => h('div', { class: 'list-row' }, icon(ic), h('span', {}, tr(key))))),
    soon('soon.trackers'),
  ];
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
    if (res && res.error === 'background-soon') toast(tr('freebie.background.soon'), 'warn');
    else if (res && res.error === 'disabled') toast(tr('freebie.disabled'), 'error');
    render();
  };
  children.push(h('div', { class: 'stack' },
    h('button', { class: 'btn primary', onclick: act('start') }, tr('freebie.start')),
    h('button', { class: 'btn', onclick: act('background') }, tr('freebie.background')),
    h('button', { class: 'btn ghost', onclick: act('stop') }, tr('freebie.stop')),
  ));
  return card(...children);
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
      bridge.platform === 'android' ? h('div', { class: 'row gap' },
        h('button', { class: 'btn ghost', onclick: () => bridge.checkUpdate() }, tr('about.update')),
        h('button', { class: 'btn ghost', onclick: () => bridge.accessibility() }, tr('about.accessibility'))) : null,
      h('p', { class: 'muted small' }, tr('about.source')),
    ),
  ];
}

const SCREENS = { summary: screenSummary, next: screenNext, worlds: screenWorlds, trackers: screenTrackers, more: screenMore };

function render() {
  const tab = SCREENS[state.store.settings.tab] ? state.store.settings.tab : 'summary';
  document.title = tr('app.title');
  const header = document.getElementById('header');
  header.replaceChildren(
    h('div', { class: 'brand' }, tr('app.title')),
    h('button', { class: 'btn primary small-btn', onclick: exportStats, title: tr('action.import') }, 'EXPORTSTATS'),
  );
  const main = document.getElementById('main');
  const top = main.scrollTop;
  main.replaceChildren(...SCREENS[tab]());
  main.scrollTop = main.dataset.tab === tab ? top : 0;
  main.dataset.tab = tab;
  document.getElementById('nav').replaceChildren(...TABS.map(x => h('button', {
    class: 'nav-btn' + (x.id === tab ? ' active' : ''),
    'aria-current': x.id === tab ? 'page' : null,
    onclick: () => { state.store.setSetting('tab', x.id); render(); },
  }, icon(x.icon, 'nav-icon'), h('span', {}, tr('tab.' + x.id)))));
}

async function loadJson(path) {
  const res = await fetch(path);
  if (!res.ok) throw new Error(path + ' ' + res.status);
  return res.json();
}

async function start() {
  state.store = createStore(window.localStorage);
  applySettings();
  [state.game, state.schema] = await Promise.all([loadJson('data/game.json'), loadJson('data/exportstats.schema.json')]);
  render();
  window.OT = { importText, refresh: render, checkPending };
  checkPending();
  document.addEventListener('visibilitychange', () => { if (!document.hidden) render(); });
}

start().catch(err => {
  document.getElementById('main').textContent = 'Error: ' + err.message;
});
