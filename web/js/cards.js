import { CARD_ORDER } from './progress.js';

export const RANKS = ['none', 'standard', 'gilded', 'polychrome', 'infernal'];
export const SHARDS = 10;
export const KEY = 'cards';
const FROM_EXPORT = { Fish: 'fishing_regular_card_array', 'Legendary Fish': 'fishing_legendary_card_levels_array' };

export function cardId(category, name) {
  return category + '/' + name;
}

export function cardSlug(id) {
  return id.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
}

export function maxRank(card) {
  const inf = card.effects?.infernal;
  return !inf || /\{\{NA/i.test(inf) ? 3 : 4;
}

export function shardsFor(rank, top) {
  if (rank === 2 && top >= 3) return 'polychrome';
  if (rank === 3 && top >= 4) return 'infernal';
  return null;
}

function clampRank(v, top) {
  const n = Math.round(Number(v));
  return Number.isFinite(n) ? Math.max(0, Math.min(top, n)) : 0;
}

export function categories(game) {
  return Object.keys(game.cards || {}).sort((a, b) => (CARD_ORDER.indexOf(a) + 1 || 99) - (CARD_ORDER.indexOf(b) + 1 || 99));
}

export function cardList(game, stats = {}, saved = {}, worlds = 1) {
  const out = [];
  for (const category of categories(game)) {
    const list = game.cards[category];
    const arr = FROM_EXPORT[category] ? stats[FROM_EXPORT[category]] : null;
    list.forEach((c, i) => {
      if (c.world && c.world > worlds) return;
      const id = cardId(category, c.name);
      const top = maxRank(c);
      const s = saved[id];
      let rank = 0, shards = 0, src = null, at = null;
      if (Array.isArray(arr) && arr[i] !== undefined && arr[i] !== null) {
        rank = clampRank(arr[i], top);
        src = 'export';
      }
      if (s && (src === null || s.src === 'manual')) {
        rank = clampRank(s.rank, top);
        shards = Math.max(0, Math.min(SHARDS, Math.round(Number(s.shards) || 0)));
        src = s.src || 'manual';
        at = s.at || null;
      }
      if (!shardsFor(rank, top)) shards = 0;
      out.push({ id, category, name: c.name, world: c.world || null, rank, top, shards, src, at, done: rank >= top });
    });
  }
  return out;
}

export function counts(list) {
  const out = { total: list.length, owned: 0, done: 0, known: 0, byRank: [0, 0, 0, 0, 0] };
  for (const c of list) {
    out.byRank[c.rank]++;
    if (c.rank > 0) out.owned++;
    if (c.done) out.done++;
    if (c.src) out.known++;
  }
  return out;
}

export function filterCards(list, { query = '', category = '', hideDone = false } = {}) {
  const q = query.trim().toLowerCase();
  return list.filter(c => (!category || c.category === category) && (!hideDone || !c.done) && (!q || c.name.toLowerCase().includes(q)));
}

export function setCard(saved, id, rank, shards, src = 'manual', now = Date.now()) {
  const next = { ...saved };
  if (rank === null) delete next[id];
  else next[id] = { rank, shards: shards || 0, src, at: now };
  return next;
}

const RANK_WORDS = [
  [0, ['none', 'нет', '0', '-']],
  [1, ['standard', 'std', 'обычная', 'обычн', '1']],
  [2, ['gilded', 'gild', 'золотая', 'золот', '2']],
  [3, ['polychrome', 'poly', 'полихром', '3']],
  [4, ['infernal', 'inf', 'инфернал', '4']],
];

function rankWord(word) {
  const w = word.toLowerCase();
  for (const [r, words] of RANK_WORDS) if (words.some(x => w === x || (x.length > 2 && w.startsWith(x)))) return r;
  return null;
}

export function parseText(game, text) {
  const byName = new Map();
  for (const [category, list] of Object.entries(game.cards || {})) {
    for (const c of list) {
      const k = c.name.toLowerCase();
      byName.set(k, [...(byName.get(k) || []), { category, card: c }]);
    }
  }
  const found = [];
  const bad = [];
  for (const raw of String(text).split(/\r?\n/)) {
    const line = raw.trim();
    if (!line) continue;
    const m = line.match(/^(?:(.+?)\s*\/\s*)?(.+?)\s*[:;,\t=–—-]\s*([^\s\d:;,]+|\d)(?:\s+(\d+))?\s*$/u);
    if (!m) { bad.push(line); continue; }
    const rank = rankWord(m[3]);
    const hits = (byName.get(m[2].trim().toLowerCase()) || []).filter(x => !m[1] || x.category.toLowerCase() === m[1].trim().toLowerCase());
    if (rank === null || hits.length !== 1) { bad.push(line); continue; }
    const { category, card } = hits[0];
    const top = maxRank(card);
    const r = Math.min(rank, top);
    const shards = shardsFor(r, top) && m[4] ? Math.min(SHARDS, Number(m[4])) : 0;
    found.push({ id: cardId(category, card.name), rank: r, shards });
  }
  return { found, bad };
}

export function toText(list) {
  return list.filter(c => c.src && c.src !== 'export').map(c => `${c.category} / ${c.name}: ${RANKS[c.rank]}${c.shards ? ' ' + c.shards : ''}`).join('\n');
}

export function merge(saved, incoming, src = 'auto', now = Date.now()) {
  const next = { ...saved };
  const changes = [];
  const conflicts = [];
  for (const x of incoming) {
    const old = saved[x.id];
    if (old && old.rank === x.rank && (old.shards || 0) === (x.shards || 0)) continue;
    const change = { id: x.id, from: old ? { rank: old.rank, shards: old.shards || 0 } : null, to: { rank: x.rank, shards: x.shards || 0 } };
    if (old && old.src === 'manual' && src !== 'manual') { conflicts.push(change); continue; }
    next[x.id] = { rank: x.rank, shards: x.shards || 0, src, at: now };
    changes.push(change);
  }
  return { saved: next, changes, conflicts };
}

export function fromScan(game, list) {
  const known = new Map(cardList(game, {}, {}, 99).map(c => [c.id, c]));
  const incoming = [];
  let unknown = 0;
  for (const x of Array.isArray(list) ? list : []) {
    if (!x || FROM_EXPORT[x.category]) continue;
    const card = x.name ? known.get(cardId(x.category, x.name)) : null;
    if (!card) { unknown++; continue; }
    const rank = clampRank(x.rank, card.top);
    const shards = shardsFor(rank, card.top) ? Math.max(0, Math.min(SHARDS, Math.round(Number(x.shards) || 0))) : 0;
    incoming.push({ id: card.id, rank, shards, sure: x.sure !== false });
  }
  return { incoming, unknown };
}

export function review(saved, incoming, now = Date.now()) {
  const sure = incoming.filter(x => x.sure);
  const res = merge(saved, sure, 'auto', now);
  const doubtful = merge(saved, incoming.filter(x => !x.sure), 'auto', now);
  const ask = [...res.conflicts.map(c => ({ ...c, why: 'manual' })), ...doubtful.changes.map(c => ({ ...c, why: 'unsure' })), ...doubtful.conflicts.map(c => ({ ...c, why: 'manual' }))];
  const shown = res.changes.filter(c => c.from || c.to.rank > 0);
  return { saved: res.saved, changes: shown, quiet: res.changes.length - shown.length, ask };
}

export function accept(saved, picks, src = 'auto', now = Date.now()) {
  const next = { ...saved };
  for (const c of picks) next[c.id] = { rank: c.to.rank, shards: c.to.shards || 0, src, at: now };
  return next;
}
