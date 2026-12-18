import { formatShort, formatNumber } from './i18n.js';
import { cardList, infernalHow, RANKS, SHARDS } from './cards.js';
import { tracker, formatValue } from './trackers.js';
import { plan } from './worlds.js';
import { hints } from './hints.js';

export const KEY = 'pins';

export function pinList(manual) {
  const list = manual && Array.isArray(manual[KEY]) ? manual[KEY] : [];
  return list.filter(x => typeof x === 'string');
}

export function isPinned(manual, ref) {
  return pinList(manual).includes(ref);
}

export function togglePin(manual, ref) {
  const list = pinList(manual);
  return list.includes(ref) ? list.filter(x => x !== ref) : [...list, ref];
}

export function movePin(list, from, to) {
  const next = list.slice();
  if (from < 0 || from >= next.length) return next;
  const [x] = next.splice(from, 1);
  next.splice(Math.max(0, Math.min(next.length, to)), 0, x);
  return next;
}

export function dropPins(list, refs) {
  const gone = new Set(refs);
  return list.filter(x => !gone.has(x));
}

function text(lang, o) {
  return (lang === 'en' ? o.en : o.ru) || o.ru || o.en || '';
}

function cardPin(ctx, id) {
  const { game, stats, manual, tr, lang } = ctx;
  const worlds = Math.max(1, Math.round(stats.worlds_unlocked || 1));
  const c = cardList(game, stats, manual.cards || {}, 99).find(x => x.id === id);
  if (!c) return null;
  const info = (game.cards[c.category] || []).find(x => x.name === c.name) || {};
  const odds = info.odds || {};
  const rank = c.rank ? tr('rank.' + RANKS[c.rank]) : tr('cards.none');
  const value = rank + (c.shards ? ` · ${c.shards}/${SHARDS}` : '');
  let note;
  if (c.done) note = c.full > c.top ? tr('infernal.locked', { how: infernalHow(game, c.category, tr) }) : tr('pin.card.done');
  else if (c.rank === 0) note = [odds.how ? tr('ref.how', { how: odds.how }) : null, odds.standard ? tr('pin.card.chance', { n: formatShort(lang, odds.standard) }) : null].filter(Boolean).join('. ');
  else if (c.rank === 1) {
    const g = info.gild || {};
    const cost = [g.gold ? formatShort(lang, g.gold) + ' ' + tr('ref.gold') : null, g.pp ? formatShort(lang, g.pp) + ' PP' : null, g.gems ? formatShort(lang, g.gems) + ' ' + tr('ref.gems') : null].filter(Boolean).join(' · ');
    note = cost ? tr('ref.gild', { cost }) : tr('pin.card.gild');
  } else {
    const n = c.rank === 2 ? odds.polychrome : odds.infernal;
    note = tr('pin.card.next', { rank: tr('rank.' + RANKS[c.rank + 1]), n: n ? formatShort(lang, n) : '?', m: SHARDS });
  }
  if (c.world && c.world > worlds) note = tr('pin.card.world', { w: c.world });
  return { title: tr('pin.card', { name: c.name }), value, note };
}

function trackerPin(ctx, id) {
  const { game, stats, tr, lang } = ctx;
  const tk = tracker(game, stats, id);
  if (!tk) return null;
  const f = tk.now[0];
  const fmt = { number: v => formatNumber(lang, v), short: v => formatShort(lang, v), sec: s => tr('unit.sec', { s }), minsec: (m, s) => tr('unit.minsec', { m, s }) };
  const value = f ? formatValue(f.value, f.fmt, fmt) : '';
  const n = tk.next[0];
  const note = n ? tr('pin.tracker.next', { name: n.name, level: formatNumber(lang, n.level), cap: formatNumber(lang, n.cap) }) : tr('tk.next.none');
  return { title: tr('pin.tracker', { name: tr('trackers.' + id) }), value, note };
}

function worldPin(ctx) {
  const { game, stats, manual, tr, lang } = ctx;
  const p = plan(game, stats, manual);
  if (!p) return null;
  if (!p.next) return { title: tr('pin.world.last', { w: p.world }), value: '', note: tr('worlds.last') };
  const left = p.checks.filter(c => !c.done);
  const note = left.length ? tr('pin.world.left', { what: text(lang, left[0]), n: left.length }) : tr('worlds.ready', { w: p.world, next: p.next });
  return { title: tr('pin.world', { w: p.world, next: p.next }), value: `${p.done}/${p.total}`, note };
}

function hintPin(ctx, mode, id) {
  const { game, stats, manual, tr, lang } = ctx;
  const goals = Array.isArray(manual.goals) ? manual.goals : [];
  const x = hints(game, stats, mode, { manual, goals }).find(h => h.id === id);
  if (!x) return { title: tr('pin.hint.gone'), value: '✓', note: tr('pin.hint.gone.note') };
  const st = x.steps[0];
  const name = st ? (lang === 'en' && st.en ? st.en : st.name) : '';
  const lv = st && st.level !== null && st.level !== undefined && st.cap !== null && st.cap !== undefined ? ` ${formatNumber(lang, st.level)}/${formatNumber(lang, st.cap)}` : '';
  return { title: ctx.hintTitle(x), value: String(x.steps.length), note: name ? tr('pin.hint.next', { name: name + lv }) : '' };
}

export function resolvePins(ctx, refs) {
  const out = [];
  for (const ref of refs) {
    const [kind, ...rest] = ref.split(':');
    let item = null;
    try {
      if (kind === 'card') item = cardPin(ctx, rest.join(':'));
      else if (kind === 'tracker') item = trackerPin(ctx, rest[0]);
      else if (kind === 'world') item = worldPin(ctx);
      else if (kind === 'hint') item = hintPin(ctx, rest[0], rest.slice(1).join(':'));
    } catch {
      item = null;
    }
    if (item) out.push({ ref, ...item });
  }
  return out;
}
