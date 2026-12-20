import { progress } from './progress.js';

export const ORDER = ['skills', 'workshop', 'stars', 'stargazing', 'superstars', 'fishing', 'enhance', 'notices'];

export function unpack(row, currencies) {
  if (!row) return [];
  return row.split(' ').filter(Boolean).map(part => {
    const [v, c] = part.split(':');
    return { value: Number(v), currency: currencies[Number(c)] || '?' };
  });
}

export function sectionIds(game) {
  const have = game.costs?.sections || {};
  return ORDER.filter(id => have[id] && Object.keys(have[id]).length);
}

function effects(item) {
  return (item.stats || []).map(s => (s.effect ? `${s.stat} ${s.effect}` : s.stat)).join(' · ');
}

function skillEffect(game, index) {
  const s = (game.skills || []).find(x => Number(x.json_index) === index);
  return s && s.effect ? s.effect.replace(/\n/g, ' · ') : '';
}

function addTo(totals, list) {
  for (const c of list) totals.set(c.currency, (totals.get(c.currency) || 0) + c.value);
}

export function upgrades(game, stats, id) {
  const sec = (game.progress?.sections || []).find(s => s.id === id);
  const table = game.costs?.sections?.[id];
  if (!sec || !table) return null;
  const currencies = game.costs.currencies || [];
  const advice = new Set(game.costs.advice?.[id] || []);
  const sp = progress(game, stats).sections.get(id);
  const items = [];
  const totals = new Map();
  let done = 0;
  let locked = 0;
  sp.items.forEach((st, i) => {
    const raw = sec.items[i];
    if (st.locked) { locked++; return; }
    if (st.done) { done++; return; }
    if (st.cap === null) return;
    const rows = table[String(st.index)];
    if (!rows) return;
    const next = unpack(rows[st.level], currencies);
    const left = new Map();
    for (let lv = st.level; lv < Math.min(st.cap, rows.length); lv++) addTo(left, unpack(rows[lv], currencies));
    for (const [cur, v] of left) totals.set(cur, (totals.get(cur) || 0) + v);
    items.push({
      index: st.index,
      name: st.name,
      level: st.level,
      cap: st.cap,
      next,
      toMax: [...left].map(([currency, value]) => ({ currency, value })),
      advice: advice.has(st.index),
      effects: id === 'skills' ? skillEffect(game, st.index) : effects(raw),
    });
  });
  items.sort((a, b) => (b.advice - a.advice) || ((a.next[0]?.value ?? Infinity) - (b.next[0]?.value ?? Infinity)) || a.index - b.index);
  return {
    id,
    items,
    done,
    locked,
    totals: [...totals].map(([currency, value]) => ({ currency, value })).sort((a, b) => a.currency.localeCompare(b.currency)),
  };
}
