import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { plan, check, currentWorld, manualKey, STATUES } from '../js/worlds.js';
import { early, stats as real, allWorlds, exportsList } from './real.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const game = load(join(web, 'data', 'game.json'));
const schema = load(join(web, 'data', 'exportstats.schema.json'));
function empty(worlds) {
  const s = early();
  for (const [k, v] of Object.entries(schema.fields)) if (v.kind !== 'levels' && !Array.isArray(s[k])) s[k] = v.kind === 'flag' ? false : 0;
  s.worlds_unlocked = worlds;
  return s;
}

function satisfy(stats, cond) {
  if (cond.kind === 'statues') for (let i = 0; i < STATUES; i++) stats[`statue_${i}_${cond.set}`] = cond.min;
  if (cond.kind === 'obelisk') stats.obelisk_level = Math.max(stats.obelisk_level, cond.min);
  if (cond.kind === 'field') stats[cond.key] = cond.min;
  if (cond.kind === 'level') stats[cond.array][cond.index] = cond.min;
}

test('plan for every world uses real export fields and has texts', () => {
  assert.equal(game.worldPlan.length, game.worlds.length);
  for (const w of game.worldPlan) {
    assert.ok(w.focus.length >= 3, `world ${w.world}`);
    for (const t of [...w.focus, ...w.later]) assert.ok(t.ru && t.en);
    for (const c of w.before) {
      assert.ok(c.ru && c.en && ['game', 'guide'].includes(c.src), c.id);
      if (c.kind === 'field') assert.ok(schema.fields[c.key], c.key);
      if (c.kind === 'level') assert.ok(schema.fields[c.array] && c.index < schema.fields[c.array].length, c.id);
      if (c.kind === 'statues') for (let i = 0; i < STATUES; i++) assert.ok(schema.fields[`statue_${i}_${c.set}`], c.id);
    }
    if (w.world > 1) assert.equal(w.opens.veins.length, 3, `monument ${w.world}`);
  }
  assert.ok(game.worldPlan.slice(0, 3).every(w => w.before.length >= 4));
});

for (const w of [1, 2, 3]) {
  test(`world ${w}: not ready on an empty export, ready when everything is done`, () => {
    const stats = empty(w);
    let p = plan(game, stats);
    assert.equal(p.world, w);
    assert.equal(p.next, w + 1);
    assert.equal(p.ready, false);
    assert.equal(p.done, 0);
    const manual = {};
    for (const c of game.worldPlan[w - 1].before) {
      if (c.kind === 'manual') manual[manualKey(c.id)] = true;
      else satisfy(stats, c);
    }
    p = plan(game, stats, manual);
    assert.equal(p.ready, true);
    assert.equal(p.done, p.total);
    const one = game.worldPlan[w - 1].before.find(c => c.kind !== 'manual');
    satisfy(stats, { ...one, min: one.kind === 'statues' ? 0 : 0 });
    if (one.kind === 'statues') stats[`statue_0_${one.set}`] = one.min - 1;
    assert.equal(plan(game, stats, manual).ready, false);
  });
}

test('world 4 is the last one and closed worlds show only the monument', () => {
  const p4 = plan(game, empty(4));
  assert.equal(p4.next, null);
  assert.equal(p4.total, 0);
  assert.equal(p4.ready, false);
  const p1 = plan(game, empty(1));
  assert.deepEqual(p1.closed.map(c => c.world), [3, 4]);
  for (const c of p1.closed) assert.ok(c.opens.gems > 0);
  assert.equal(p1.opens.gems, 2000);
});

test('checks read statues, levels and manual marks', () => {
  const stats = empty(2);
  stats.statue_0_set1 = 3;
  stats.statue_1_set1 = 2;
  const c = check({ id: 's', kind: 'statues', set: 'set1', min: 2 }, stats);
  assert.equal(c.value, 2);
  assert.equal(c.need, STATUES);
  assert.equal(c.done, false);
  assert.equal(check({ id: 'm', kind: 'manual' }, stats, { [manualKey('m')]: true }).done, true);
  assert.equal(check({ id: 'm', kind: 'manual' }, stats, {}).done, false);
  assert.equal(check({ id: 'x', kind: 'weird' }, stats).manual, true);
  assert.equal(check({ id: 'l', kind: 'level', array: 'nope', index: 0, min: 1 }, stats).value, 0);
  assert.equal(check({ id: 'f', kind: 'field', key: 'black_hole_level', min: 1 }, { black_hole_level: 'x' }).value, 0);
});

test('current world is clamped and real exports get a plan', () => {
  assert.equal(currentWorld(game, { worlds_unlocked: 9 }), 4);
  assert.equal(currentWorld(game, {}), 1);
  assert.equal(plan({ worldPlan: [] }, {}), null);
  for (const [name, stats] of [early(), real(), allWorlds(), ...exportsList().map(e => e.stats)].entries()) {
    const p = plan(game, stats);
    assert.ok(p && p.done <= p.total, name);
  }
});

test('focus items with sub-steps get their own marks', () => {
  const stats = empty(2);
  let p = plan(game, stats);
  const pets = p.focus.find(f => f.steps && f.steps.length === 8);
  assert.ok(pets);
  assert.equal(pets.value, 0);
  assert.equal(pets.done, false);
  const sec = game.progress.sections.find(s => s.id === 'pets');
  for (let i = 0; i < 3; i++) stats[sec.array][i] = 1;
  p = plan(game, stats);
  assert.equal(p.focus.find(f => f.steps && f.steps.length === 8).value, 3);
  for (let i = 0; i < 8; i++) stats[sec.array][i] = 1;
  p = plan(game, stats);
  assert.equal(p.focus.find(f => f.steps && f.steps.length === 8).done, true);
  assert.ok(p.focus.some(f => !f.steps && f.done === false));
  const nested = check({ id: 'n', steps: [{ id: 'a', kind: 'manual' }, { id: 'b', kind: 'obelisk', min: 1 }] }, { obelisk_level: 2 }, { [manualKey('a')]: true });
  assert.equal(nested.done, true);
  assert.equal(nested.need, 2);
});
