export const STATUES = 9;

export function manualKey(id) {
  return 'world:' + id;
}

function num(v) {
  const n = Number(v);
  return isFinite(n) ? n : 0;
}

export function check(cond, stats, manual = {}) {
  const base = { id: cond.id, ru: cond.ru, en: cond.en, src: cond.src, kind: cond.kind };
  if (Array.isArray(cond.steps) && cond.steps.length) {
    const steps = cond.steps.map(c => check(c, stats, manual));
    const value = steps.filter(c => c.done).length;
    return { ...base, steps, done: value === steps.length, manual: false, value, need: steps.length };
  }
  if (cond.kind === 'manual') {
    const done = manual[manualKey(cond.id)] === true;
    return { ...base, done, manual: true, value: null, need: null };
  }
  let value;
  let need = cond.min;
  if (cond.kind === 'statues') {
    value = 0;
    for (let i = 0; i < STATUES; i++) if (num(stats[`statue_${i}_${cond.set}`]) >= cond.min) value++;
    need = STATUES;
  } else if (cond.kind === 'obelisk') {
    value = Math.round(num(stats.obelisk_level));
  } else if (cond.kind === 'field') {
    value = Math.round(num(stats[cond.key]));
  } else if (cond.kind === 'level') {
    const arr = stats[cond.array];
    value = Array.isArray(arr) ? Math.round(num(arr[cond.index])) : 0;
  } else {
    return { ...base, done: false, manual: true, value: null, need: null };
  }
  return { ...base, done: value >= need, manual: false, value, need };
}

export function currentWorld(game, stats) {
  const last = Math.max(1, ...(game.worldPlan || []).map(w => w.world));
  return Math.min(last, Math.max(1, Math.round(num(stats.worlds_unlocked) || 1)));
}

export function plan(game, stats, manual = {}) {
  const plans = game.worldPlan || [];
  const world = currentWorld(game, stats);
  const here = plans.find(w => w.world === world);
  if (!here) return null;
  const next = plans.find(w => w.world === world + 1) || null;
  const checks = here.before.map(c => check(c, stats, manual));
  const done = checks.filter(c => c.done).length;
  return {
    world,
    next: next ? next.world : null,
    focus: here.focus.map(f => (f.steps ? check(f, stats, manual) : { ...f, done: false, value: null, need: null })),
    later: here.later,
    checks,
    done,
    total: checks.length,
    ready: checks.length > 0 && done === checks.length,
    opens: next ? next.opens : null,
    closed: plans.filter(w => w.world > world + 1).map(w => ({ world: w.world, opens: w.opens })),
  };
}
