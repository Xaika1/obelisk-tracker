import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { directions, tracker, matcher, effects, formatValue, fieldValue } from '../js/trackers.js';
import { context } from '../js/progress.js';
import { STRINGS } from '../js/i18n.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const game = load(join(web, 'data', 'game.json'));
const schema = load(join(web, 'data', 'exportstats.schema.json'));
const fixture = name => load(join(web, '..', 'data', 'fixtures', 'exports', name + '.json'));
const PROFILES = ['start', 'world2', 'world2-late', 'world3', 'world4'];
const IDS = ['damage', 'gems', 'ore', 'modes', 'obelisk'];

test('five directions with names, known fields and labels', () => {
  assert.deepEqual(directions(game).map(d => d.id), IDS);
  for (const d of directions(game)) {
    for (const lang of ['ru', 'en']) assert.ok(STRINGS[lang]['trackers.' + d.id], d.id);
    assert.ok(d.fields.length >= 5, d.id);
    for (const f of d.fields) {
      assert.ok(schema.fields[f.key], f.key);
      assert.ok(f.ru && f.en, f.key);
      assert.ok(['pct', 'x', 'num', 'int', 'sec'].includes(f.fmt), f.key);
    }
    if (d.match) assert.doesNotThrow(() => new RegExp(d.match, 'i'));
  }
  assert.deepEqual(directions({}), []);
});

test('every direction has something to track', () => {
  const stats = fixture('world4').stats;
  for (const id of IDS) {
    const t = tracker(game, stats, id);
    assert.ok(t.now.length > 0, id);
    assert.ok(t.sources.length > 0, id);
  }
  assert.equal(tracker(game, stats, 'nope'), null);
});

test('next never lists done, locked or uncapped items', () => {
  for (const name of PROFILES) {
    const stats = fixture(name).stats;
    const ctx = context(stats);
    for (const id of IDS) {
      const t = tracker(game, stats, id);
      for (const i of t.next) {
        assert.ok(i.cap !== null && i.level < i.cap, `${name} ${id} ${i.name}`);
        assert.ok(!(i.obelisk > ctx.obelisk), `${name} ${id} ${i.name}`);
      }
      for (const s of t.sources) {
        assert.ok(s.ratio >= 0 && s.ratio <= 1);
        assert.ok(s.done <= s.total);
      }
      if (t.nearest !== null) assert.ok(t.nearest > ctx.obelisk);
    }
  }
});

test('start profile hides sections that are not open yet', () => {
  const stats = fixture('start').stats;
  const t = tracker(game, stats, 'modes');
  const ids = t.sources.map(s => s.section);
  assert.ok(!ids.includes('fishing'));
  assert.ok(!ids.includes('idols'));
  assert.ok(t.locked > 0);
});

test('matcher uses wiki stats, sections and exclusions', () => {
  const damage = matcher(directions(game).find(d => d.id === 'damage'));
  assert.ok(damage('skills', { name: 'Lucky Strikes', stats: [{ stat: 'Pickaxe Crit Chance' }] }));
  assert.ok(!damage('skills', { name: 'Pickaxe Damage', stats: [{ stat: 'Double Craft Chance' }] }));
  assert.ok(!damage('workshop', { name: 'Plenty Bomb Multi' }));
  assert.ok(damage('challenges', { name: 'Bomb Damage' }));
  const modes = matcher(directions(game).find(d => d.id === 'modes'));
  assert.ok(modes('fishing', { name: 'anything' }));
  assert.ok(!modes('skills', { name: 'Fish Multiplier' }));
  assert.equal(effects({ stats: [{ stat: 'Bomb Damage', effect: '+25%' }, { stat: 'X', effect: '' }] }), 'Bomb Damage +25% · X');
  assert.equal(effects({}), '');
});

test('wiki stats are attached to skills and workshop', () => {
  const skills = game.progress.sections.find(s => s.id === 'skills');
  assert.ok(skills.items.filter(i => i.stats).length > skills.items.length / 2);
  const lucky = skills.items.find(i => i.name === 'Lucky Strikes');
  assert.deepEqual(lucky.stats.map(s => s.stat), ['Pickaxe Crit Chance', 'Pickaxe Crit Damage']);
});

test('gems: freebies per hour and the guide path for the current obelisk', () => {
  const stats = { ...fixture('world2').stats, freebie_cooldown_seconds: 600 };
  const t = tracker(game, stats, 'gems');
  assert.equal(t.freebiesPerHour, 6);
  const ob = Math.round(stats.obelisk_level);
  assert.ok(t.path.range[0] <= ob);
  assert.ok(t.path.steps.length > 0);
  for (const s of t.path.steps) assert.ok(['done', 'todo', 'unknown'].includes(s.status));
  for (const s of t.path.earlier) assert.equal(s.status, 'todo');
  const none = tracker(game, { ...stats, freebie_cooldown_seconds: 0 }, 'gems');
  assert.equal(none.freebiesPerHour, null);
});

test('gems: skills from the guide are marked done from the export', () => {
  const step = game.trackers.gemPath.find(r => r.skill !== undefined && r.obelisk[0] === 0);
  const skills = game.progress.sections.find(s => s.id === 'skills');
  const stats = { ...fixture('world2').stats, obelisk_level: 5 };
  const arr = new Array(stats.skill_tree_nodes_array.length).fill(0);
  stats.skill_tree_nodes_array = arr;
  let t = tracker(game, stats, 'gems');
  assert.equal(t.path.steps.find(s => s.what === step.what).status, 'todo');
  const cap = skills.items.find(i => i.index === step.skill).cap || 1;
  arr[step.skill] = cap;
  t = tracker(game, stats, 'gems');
  assert.equal(t.path.steps.find(s => s.what === step.what).status, 'done');
  const later = tracker(game, { ...stats, obelisk_level: 40 }, 'gems');
  assert.ok(later.path.earlier.every(s => s.what !== step.what));
});

test('gem path without guide data', () => {
  const g = { ...game, trackers: { ...game.trackers, gemPath: [] } };
  const t = tracker(g, fixture('world2').stats, 'gems');
  assert.equal(t.path.range, null);
});

test('obelisk lists upcoming unlocks in order', () => {
  const t = tracker(game, fixture('start').stats, 'obelisk');
  assert.ok(t.unlocks.length > 0 && t.unlocks.length <= 4);
  const ob = Math.round(fixture('start').stats.obelisk_level);
  for (let i = 0; i < t.unlocks.length; i++) {
    assert.ok(t.unlocks[i].level > ob);
    if (i) assert.ok(t.unlocks[i].level > t.unlocks[i - 1].level);
  }
  assert.ok(t.unlocks.some(u => u.sections.length > 0));
});

test('modes shows groups of side modes', () => {
  const t = tracker(game, fixture('world4').stats, 'modes');
  const ids = t.groups.map(g => g.id);
  assert.ok(ids.includes('fishing') && ids.includes('pets'));
  assert.ok(!ids.includes('skills'));
});

test('values are formatted by kind', () => {
  const f = { number: v => String(v), short: v => 'S' + v, sec: s => s + 's', minsec: (m, s) => `${m}m${s}s` };
  assert.equal(formatValue(88.25, 'pct', f), '88.3%');
  assert.equal(formatValue(2.5, 'x', f), '×S2.5');
  assert.equal(formatValue(11.6, 'int', f), '12');
  assert.equal(formatValue(474, 'sec', f), '7m54s');
  assert.equal(formatValue(45, 'sec', f), '45s');
  assert.equal(formatValue(1e20, 'num', f), 'S100000000000000000000');
  assert.equal(formatValue(null, 'num', f), '—');
  assert.equal(fieldValue({ a: 'x' }, 'a'), null);
  assert.equal(fieldValue({ a: 3 }, 'a'), 3);
});
