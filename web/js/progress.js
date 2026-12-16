export const GROUPS = [
  { id: 'skills', icon: 'menu-skill-tree', sections: ['skills'] },
  { id: 'workshop', icon: 'menu-workshop', sections: ['workshop'] },
  { id: 'challenges', icon: 'menu-challenges', sections: ['challenges'] },
  { id: 'stargazing', icon: 'menu-stargazing', sections: ['stars', 'stargazing', 'superstars'] },
  { id: 'pets', icon: 'menu-pets', sections: ['pets', 'petquests', 'petskins', 'petquestskins'] },
  { id: 'fishing', icon: 'menu-fishing', sections: ['fishing', 'enhance', 'notices', 'tributes'] },
  { id: 'cards', icon: 'menu-cards', sections: ['fishcards', 'legendarycards'] },
  { id: 'drones', icon: 'menu-drones', sections: ['drones', 'dronelevels'] },
  { id: 'archaeology', icon: 'menu-archaeology', sections: ['idols'] },
];

export const CARD_ORDER = ['Ores', 'Bars', 'Veins', 'Bombs', 'Misc', 'Stars', 'Pets', 'Drones', 'Fish', 'Legendary Fish', 'Archaeology', 'Essences', 'Orbs', 'Runes', 'Spells'];

export const KEY_FIELDS = ['current_floor', 'obelisk_level', 'worlds_unlocked', 'black_hole_level', 'world_4_quest_progress'];

function level(stats, array, index) {
  const arr = stats[array];
  const v = Array.isArray(arr) ? Number(arr[index]) : 0;
  return isFinite(v) && v > 0 ? Math.round(v) : 0;
}

export function context(stats) {
  return {
    obelisk: Math.round(stats.obelisk_level || 0),
    worlds: Math.max(1, Math.round(stats.worlds_unlocked || 1)),
  };
}

export function isLocked(item, ctx) {
  return (item.obelisk || 0) > ctx.obelisk || (item.world || 1) > ctx.worlds;
}

export function sectionProgress(section, stats, ctx = context(stats)) {
  const raw = section.items.map(item => ({ item, lv: level(stats, section.array, item.index) }));
  const untouched = raw.every(r => r.lv === 0) && !section.items.some(i => i.obelisk || i.world);
  const items = raw.map(({ item, lv }) => {
    const cap = typeof item.cap === 'number' && item.cap > 0 ? item.cap : null;
    const locked = lv === 0 && (untouched || isLocked(item, ctx));
    const done = cap !== null && lv >= cap;
    const share = cap !== null ? Math.min(lv, cap) / cap : lv > 0 ? 1 : 0;
    return { index: item.index, name: item.name, level: lv, cap, locked, done, share, world: item.world || null, obelisk: item.obelisk || null };
  });
  const open = items.filter(i => !i.locked);
  const out = { id: section.id, array: section.array, grows: section.grows, items, open: open.length, started: 0, done: 0, levels: 0, points: 0, total: open.length };
  for (const i of open) {
    out.levels += i.level;
    out.points += i.share;
    out.started += i.level > 0 ? 1 : 0;
    out.done += i.done ? 1 : 0;
  }
  out.ratio = out.total ? out.points / out.total : 0;
  return out;
}

export function progress(game, stats) {
  const ctx = context(stats);
  const sections = new Map((game.progress?.sections || []).map(s => [s.id, sectionProgress(s, stats, ctx)]));
  const groups = [];
  let points = 0;
  let total = 0;
  for (const g of GROUPS) {
    const parts = g.sections.map(id => sections.get(id)).filter(Boolean).filter(p => p.open > 0);
    if (!parts.length) continue;
    const gp = parts.reduce((a, p) => a + p.points, 0);
    const gt = parts.reduce((a, p) => a + p.total, 0);
    points += gp;
    total += gt;
    groups.push({ id: g.id, icon: g.icon, sections: parts, points: gp, total: gt, ratio: gt ? gp / gt : 0 });
  }
  return { groups, sections, ratio: total ? points / total : 0, ctx };
}

export function diff(game, before, after) {
  const fields = [];
  for (const key of KEY_FIELDS) {
    const a = Math.round(before.stats[key] || 0);
    const b = Math.round(after.stats[key] || 0);
    if (a !== b) fields.push({ key, before: a, after: b });
  }
  const items = [];
  for (const section of game.progress?.sections || []) {
    for (const item of section.items) {
      const a = level(before.stats, section.array, item.index);
      const b = level(after.stats, section.array, item.index);
      if (a !== b) items.push({ section: section.id, name: item.name, before: a, after: b, cap: item.cap ?? null });
    }
  }
  const pa = progress(game, before.stats).ratio;
  const pb = progress(game, after.stats).ratio;
  return { fields, items, ratio: { before: pa, after: pb } };
}

export function series(game, snapshots) {
  return snapshots.map(s => ({
    time: s.export.time || 0,
    floor: Math.round(s.export.stats.current_floor || 0),
    obelisk: Math.round(s.export.stats.obelisk_level || 0),
    worlds: Math.round(s.export.stats.worlds_unlocked || 0),
    ratio: progress(game, s.export.stats).ratio,
  }));
}

export function linePath(values, width, height, pad = 4) {
  if (!values.length) return '';
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  const step = values.length > 1 ? (width - pad * 2) / (values.length - 1) : 0;
  return values.map((v, i) => {
    const x = values.length > 1 ? pad + i * step : width / 2;
    const y = max === min ? height / 2 : height - pad - ((v - min) / span) * (height - pad * 2);
    return `${i ? 'L' : 'M'}${x.toFixed(1)} ${y.toFixed(1)}`;
  }).join(' ');
}

export function reference(game, worlds, query = '', world = 0, only = '') {
  const q = query.trim().toLowerCase();
  const visible = w => !w || w <= worlds;
  const match = (...texts) => !q || texts.some(t => t && String(t).toLowerCase().includes(q));
  const inWorld = w => !world || w === world;
  const out = { cards: [], ores: [], zones: [], skills: [], hidden: 0 };
  const cats = Object.keys(game.cards || {}).sort((a, b) => (CARD_ORDER.indexOf(a) + 1 || 99) - (CARD_ORDER.indexOf(b) + 1 || 99));
  out.categories = cats;
  for (const cat of cats) {
    for (const c of game.cards[cat]) {
      if (!visible(c.world)) { out.hidden++; continue; }
      if ((only && cat !== only) || !inWorld(c.world) || !match(c.name, cat, ...Object.values(c.effects || {}))) continue;
      out.cards.push({ category: cat, ...c, how: c.odds?.how || game.cardCategories?.[cat]?.how || null });
    }
  }
  for (const o of game.ores || []) {
    if (!visible(o.world)) { out.hidden++; continue; }
    if (inWorld(o.world) && match(o.name, o.effect)) out.ores.push(o);
  }
  for (const z of game.zones || []) {
    if (!visible(z.world)) { out.hidden++; continue; }
    if (inWorld(z.world) && match(z.name)) out.zones.push(z);
  }
  const skillSection = (game.progress?.sections || []).find(s => s.id === 'skills');
  const byIndex = new Map((skillSection?.items || []).map(i => [i.index, i]));
  for (const s of game.skills || []) {
    if (!match(s.source_id, s.effect)) continue;
    const item = byIndex.get(Number(s.json_index));
    out.skills.push({ name: s.source_id, effect: s.effect, cap: Number(s.base_cap) || 1, obelisk: Number(s.obeliskreq) || item?.obelisk || null });
  }
  return out;
}
