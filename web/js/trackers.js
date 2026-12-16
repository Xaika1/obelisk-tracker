import { progress } from './progress.js';

export function directions(game) {
  return game.trackers?.directions || [];
}

export function fieldValue(stats, key) {
  const v = Number(stats[key]);
  return isFinite(v) ? v : null;
}

function itemText(item) {
  const stats = (item.stats || []).map(s => s.stat);
  return stats.length ? stats.join(' | ') : item.name;
}

export function matcher(dir) {
  const re = dir.match ? new RegExp(dir.match, 'i') : null;
  const ex = dir.exclude ? new RegExp(dir.exclude, 'i') : null;
  const secs = new Set(dir.sections || []);
  return (sectionId, item) => {
    if (secs.has(sectionId)) return true;
    if (!re) return false;
    const text = itemText(item);
    return re.test(text) && !(ex && ex.test(text));
  };
}

export function effects(item) {
  return (item.stats || []).map(s => (s.effect ? `${s.stat} ${s.effect}` : s.stat)).join(' · ');
}

function gemPath(game, stats, p) {
  const ob = p.ctx.obelisk;
  const rows = game.trackers?.gemPath || [];
  const skills = p.sections.get('skills');
  const ranges = [...new Set(rows.map(r => r.obelisk.join('-')))].map(k => k.split('-').map(Number));
  let range = ranges.find(([a, b]) => ob >= a && ob <= b) || ranges.filter(([a]) => a <= ob).pop() || ranges[0];
  if (!range) return { range: null, steps: [], earlier: 0 };
  const status = r => {
    if (r.skill === undefined || !skills) return 'unknown';
    const it = skills.items.find(i => i.index === r.skill);
    return it && it.done ? 'done' : 'todo';
  };
  const steps = rows.filter(r => r.obelisk[0] === range[0]).map(r => ({ ...r, status: status(r) }));
  const earlier = rows.filter(r => r.obelisk[1] < range[0] && status(r) === 'todo').map(r => ({ ...r, status: 'todo' }));
  return { range, steps, earlier };
}

function unlocks(game, p) {
  const ob = p.ctx.obelisk;
  const levels = new Map();
  for (const sec of game.progress?.sections || []) {
    for (const item of sec.items) {
      if ((item.obelisk || 0) > ob && (item.world || 1) <= p.ctx.worlds) {
        const list = levels.get(item.obelisk) || [];
        list.push({ section: sec.id, name: item.name, opens: (sec.obelisk || 0) === item.obelisk });
        levels.set(item.obelisk, list);
      }
    }
  }
  return [...levels.entries()].sort((a, b) => a[0] - b[0]).slice(0, 4).map(([level, items]) => ({
    level,
    sections: [...new Set(items.filter(i => i.opens).map(i => i.section))],
    names: items.filter(i => !i.opens).map(i => i.name).slice(0, 3),
    count: items.length,
  }));
}

export function tracker(game, stats, id) {
  const dir = directions(game).find(d => d.id === id);
  if (!dir) return null;
  const p = progress(game, stats);
  const fits = matcher(dir);
  const now = dir.fields.map(f => ({ ...f, value: fieldValue(stats, f.key) })).filter(f => f.value !== null);
  const sources = [];
  const next = [];
  let locked = 0;
  let nearest = null;
  for (const sec of game.progress?.sections || []) {
    const sp = p.sections.get(sec.id);
    if (!sp) continue;
    const rows = sec.items.map((item, i) => ({ raw: item, st: sp.items[i] })).filter(r => fits(sec.id, r.raw));
    if (!rows.length) continue;
    const open = rows.filter(r => !r.st.locked);
    for (const r of rows) {
      if (r.st.locked) {
        locked++;
        if (r.raw.obelisk && r.raw.obelisk > p.ctx.obelisk) nearest = nearest === null ? r.raw.obelisk : Math.min(nearest, r.raw.obelisk);
      }
    }
    if (!open.length) continue;
    const points = open.reduce((a, r) => a + r.st.share, 0);
    const capped = open.some(r => r.st.cap !== null);
    sources.push({ section: sec.id, total: open.length, done: open.filter(r => (capped ? r.st.done : r.st.level > 0)).length, capped, ratio: points / open.length });
    for (const r of open) {
      if (r.st.done || r.st.cap === null) continue;
      next.push({ section: sec.id, name: r.st.name, level: r.st.level, cap: r.st.cap, share: r.st.share, obelisk: r.raw.obelisk || 0, world: r.raw.world || null, effects: effects(r.raw) });
    }
  }
  next.sort((a, b) => a.obelisk - b.obelisk || a.share - b.share || a.level - b.level);
  sources.sort((a, b) => b.total - a.total);
  const out = { id, icon: dir.icon, now, sources, next, locked, nearest };
  if (id === 'gems') {
    const cd = fieldValue(stats, 'freebie_cooldown_seconds');
    out.freebiesPerHour = cd && cd > 0 ? 3600 / cd : null;
    out.path = gemPath(game, stats, p);
  }
  if (id === 'obelisk') out.unlocks = unlocks(game, p);
  if (id === 'modes') out.groups = p.groups.filter(g => g.sections.some(s => (dir.sections || []).includes(s.id)));
  return out;
}

export function formatValue(value, fmt, f) {
  if (value === null || value === undefined) return '—';
  if (fmt === 'pct') return f.number(Math.round(value * 10) / 10) + '%';
  if (fmt === 'x') return '×' + f.short(value);
  if (fmt === 'int') return f.number(Math.round(value));
  if (fmt === 'sec') {
    const s = Math.round(value);
    const m = Math.floor(s / 60);
    return m ? f.minsec(m, s % 60) : f.sec(s);
  }
  return f.short(value);
}
