import { progress } from './progress.js';
import { tracker, directions } from './trackers.js';
import { plan } from './worlds.js';
import { cardList } from './cards.js';

export const MODES = ['goals', 'power', 'completion'];
export const LIMIT = 8;
export const STEPS = 5;
const NO_POINTS = new Set(['challenges']);
const DISCOVER_ONLY = new Set(['idols']);
const STATUE_SETS = [['set1', 1], ['set2', 3], ['set3', 4]];

function remaining(game, p, sectionId) {
  const sp = p.sections.get(sectionId);
  if (!sp) return [];
  const discover = DISCOVER_ONLY.has(sectionId);
  return sp.items
    .filter(i => !i.locked && i.cap !== null && (discover ? i.level === 0 : !i.done))
    .map(i => ({ name: i.name, level: i.level, cap: discover ? 1 : i.cap, gain: discover ? 1 : i.cap - i.level, world: i.world }));
}

function cheapest(steps) {
  return steps.slice().sort((a, b) => a.level - b.level || a.gain - b.gain || a.name.localeCompare(b.name));
}

function avgLevel(steps) {
  return steps.length ? steps.reduce((a, s) => a + s.level, 0) / steps.length : 0;
}

function statueHints(stats, worlds) {
  const out = [];
  for (const [set, world] of STATUE_SETS) {
    if (world > worlds) continue;
    const steps = [];
    for (let i = 0; i < 9; i++) {
      const lv = Math.max(0, Math.min(3, Math.round(Number(stats[`statue_${i}_${set}`]) || 0)));
      if (lv < 3) steps.push({ name: `#${i + 1}`, level: lv, cap: 3, gain: 3 - lv });
    }
    if (steps.length) out.push({ id: `c:statues:${world}`, kind: 'statues', world, points: steps.reduce((a, s) => a + s.gain, 0), steps: cheapest(steps), why: 'why.statues' });
  }
  return out;
}

function cardHints(game, stats, cards, worlds) {
  const groups = new Map();
  for (const c of cardList(game, stats, cards, worlds)) {
    const g = groups.get(c.category) || { known: false, steps: [] };
    if (c.src) g.known = true;
    if (!c.done) g.steps.push({ name: c.name, level: c.rank, cap: c.top, gain: c.top - c.rank, world: c.world });
    groups.set(c.category, g);
  }
  return [...groups.entries()].filter(([cat, g]) => g.known && g.steps.length && cat !== 'Fish' && cat !== 'Legendary Fish')
    .map(([category, g]) => ({ id: 'c:cards:' + category, kind: 'cards', category, points: g.steps.reduce((a, s) => a + s.gain, 0), steps: cheapest(g.steps), why: 'why.cards' }));
}

export function completionHints(game, stats, cards = {}) {
  const p = progress(game, stats);
  const out = [];
  for (const sec of game.progress?.sections || []) {
    if (NO_POINTS.has(sec.id)) continue;
    const steps = remaining(game, p, sec.id);
    if (!steps.length) continue;
    out.push({ id: 'c:' + sec.id, kind: 'section', section: sec.id, points: steps.reduce((a, s) => a + s.gain, 0), steps: cheapest(steps), why: DISCOVER_ONLY.has(sec.id) ? 'why.discover' : 'why.cheap' });
  }
  out.push(...statueHints(stats, p.ctx.worlds));
  out.push(...cardHints(game, stats, cards, p.ctx.worlds));
  out.sort((a, b) => avgLevel(a.steps.slice(0, STEPS)) - avgLevel(b.steps.slice(0, STEPS)) || b.points - a.points);
  return out.slice(0, LIMIT);
}

function bySection(next, dir) {
  const groups = new Map();
  for (const i of next) {
    const g = groups.get(i.section) || [];
    g.push({ name: i.name, level: i.level, cap: i.cap, gain: i.cap - i.level, effects: i.effects, world: i.world });
    groups.set(i.section, g);
  }
  return [...groups.entries()].map(([section, steps]) => ({ id: `p:${dir}:${section}`, kind: 'power', direction: dir, section, steps, why: 'why.power' }));
}

export function powerHints(game, stats, manual = {}) {
  const out = [];
  const w = plan(game, stats, manual);
  if (w && w.next) {
    const steps = w.checks.filter(c => !c.done && !c.manual).map(c => ({ name: c.ru, en: c.en, level: c.value, cap: c.need, gain: null }));
    if (steps.length) out.push({ id: 'p:world', kind: 'world', world: w.next, steps, why: 'why.world' });
  }
  const dmg = bySection(tracker(game, stats, 'damage').next, 'damage');
  const ore = bySection(tracker(game, stats, 'ore').next, 'ore');
  for (let i = 0; out.length < LIMIT && (i < dmg.length || i < ore.length); i++) {
    if (dmg[i]) out.push(dmg[i]);
    if (ore[i] && out.length < LIMIT) out.push(ore[i]);
  }
  return out.slice(0, LIMIT);
}

export function goalOptions(game, stats, manual = {}) {
  const out = [];
  const w = plan(game, stats, manual);
  if (w && w.next) out.push({ id: 'world', world: w.next });
  for (const d of directions(game)) out.push({ id: 'dir:' + d.id, direction: d.id });
  const p = progress(game, stats);
  for (const sec of game.progress?.sections || []) {
    if (remaining(game, p, sec.id).length) out.push({ id: 'sec:' + sec.id, section: sec.id });
  }
  return out;
}

export function goalHints(game, stats, manual = {}, goals = []) {
  const p = progress(game, stats);
  const out = [];
  for (const g of goals) {
    if (g === 'world') {
      const w = plan(game, stats, manual);
      if (!w || !w.next) continue;
      const steps = w.checks.filter(c => !c.done).map(c => ({ name: c.ru, en: c.en, level: c.value, cap: c.need, gain: null, manual: c.manual }));
      if (steps.length) out.push({ id: 'g:world', goal: g, kind: 'world', world: w.next, steps, why: 'why.goal' });
    } else if (g.startsWith('dir:')) {
      const t = tracker(game, stats, g.slice(4));
      if (t && t.next.length) out.push({ id: 'g:' + g, goal: g, kind: 'direction', direction: t.id, steps: t.next.map(i => ({ name: i.name, level: i.level, cap: i.cap, gain: i.cap - i.level, effects: i.effects, section: i.section, world: i.world })), why: 'why.goal' });
    } else if (g.startsWith('sec:')) {
      const id = g.slice(4);
      const steps = remaining(game, p, id);
      if (steps.length) out.push({ id: 'g:' + g, goal: g, kind: 'section', section: id, points: steps.reduce((a, s) => a + s.gain, 0), steps: cheapest(steps), why: 'why.goal' });
    }
  }
  return out;
}

export function hints(game, stats, mode, { manual = {}, goals = [] } = {}) {
  if (mode === 'completion') return completionHints(game, stats, manual.cards || {});
  if (mode === 'power') return powerHints(game, stats, manual);
  return goalHints(game, stats, manual, goals);
}
