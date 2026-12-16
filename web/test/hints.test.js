import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { hints, goalOptions, completionHints, powerHints, goalHints, MODES, LIMIT } from '../js/hints.js';
import { STRINGS } from '../js/i18n.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const game = load(join(web, 'data', 'game.json'));
const fixture = name => load(join(web, '..', 'data', 'fixtures', 'exports', name + '.json'));
const PROFILES = ['start', 'world2', 'world2-late', 'world3', 'world4'];
const clone = o => JSON.parse(JSON.stringify(o));

function itemIndex(sectionId, name) {
  const sec = game.progress.sections.find(s => s.id === sectionId);
  return { sec, item: sec.items.find(i => i.name === name) };
}

test('every mode gives 1..LIMIT tips on every profile, with texts', () => {
  for (const name of PROFILES) {
    const stats = fixture(name).stats;
    for (const mode of ['power', 'completion']) {
      const list = hints(game, stats, mode);
      assert.ok(list.length >= 1 && list.length <= LIMIT, `${name} ${mode} ${list.length}`);
      for (const x of list) {
        assert.ok(x.steps.length > 0, x.id);
        for (const lang of ['ru', 'en']) assert.ok(STRINGS[lang][x.why], x.why);
      }
    }
  }
  for (const lang of ['ru', 'en']) for (const m of MODES) assert.ok(STRINGS[lang]['hint.mode.' + m]);
});

test('locked worlds never appear in tips', () => {
  const stats = clone(fixture('world2').stats);
  stats.worlds_unlocked = 1;
  for (const mode of ['power', 'completion']) {
    for (const x of hints(game, stats, mode)) {
      if (x.kind === 'statues') assert.equal(x.world, 1);
      for (const st of x.steps) assert.ok(!st.world || st.world <= 1, `${mode} ${x.id} ${st.name} world ${st.world}`);
    }
  }
  assert.ok(!completionHints(game, stats).some(x => x.kind === 'statues' && x.world > 1));
});

test('an item disappears after a new export where it is maxed', () => {
  const stats = clone(fixture('world3').stats);
  const first = completionHints(game, stats)[0];
  const step = first.steps[0];
  const { sec, item } = itemIndex(first.section, step.name);
  stats[sec.array][item.index] = item.cap;
  const again = completionHints(game, stats);
  const same = again.find(x => x.id === first.id);
  assert.ok(!same || !same.steps.some(s => s.name === step.name));
});

test('completion ignores challenge rewards and counts idols only once', () => {
  const stats = fixture('world4').stats;
  const list = completionHints(game, stats);
  assert.ok(!list.some(x => x.section === 'challenges'));
  const idols = goalHints(game, stats, {}, ['sec:idols'])[0];
  if (idols) for (const s of idols.steps) { assert.equal(s.level, 0); assert.equal(s.gain, 1); }
});

test('statue tips count up to 3 points per statue', () => {
  const stats = clone(fixture('world3').stats);
  for (let i = 0; i < 9; i++) { stats[`statue_${i}_set1`] = 3; stats[`statue_${i}_set2`] = 0; }
  stats.statue_0_set2 = 2;
  const g = { ...game, progress: { sections: [] } };
  const list = completionHints(g, stats);
  const w3 = list.find(x => x.kind === 'statues' && x.world === 3);
  assert.equal(w3.points, 8 * 3 + 1);
  assert.ok(!list.some(x => x.kind === 'statues' && x.world === 1));
});

test('power puts the next world first and alternates damage and ore', () => {
  const list = powerHints(game, fixture('world2').stats);
  assert.equal(list[0].kind, 'world');
  const dirs = list.filter(x => x.kind === 'power').map(x => x.direction);
  assert.ok(dirs.includes('damage') && dirs.includes('ore'));
  const last = powerHints(game, { ...fixture('world4').stats, worlds_unlocked: 4 });
  assert.ok(!last.some(x => x.kind === 'world'));
});

test('goals: options, steps and done goals vanish', () => {
  const stats = clone(fixture('world2').stats);
  const ids = goalOptions(game, stats).map(o => o.id);
  assert.ok(ids.includes('world') && ids.includes('dir:damage'));
  assert.deepEqual(hints(game, stats, 'goals'), []);
  const list = hints(game, stats, 'goals', { goals: ['world', 'dir:damage', 'sec:pets', 'nope'] });
  assert.ok(list.find(x => x.id === 'g:world'));
  const sec = game.progress.sections.find(s => s.id === 'petquests');
  for (const i of sec.items) stats[sec.array][i.index] = i.cap;
  assert.ok(!goalOptions(game, stats).some(o => o.id === 'sec:petquests'));
  assert.deepEqual(goalHints(game, stats, {}, ['sec:petquests']), []);
  assert.deepEqual(goalHints(game, { ...stats, worlds_unlocked: 4 }, {}, ['world']), []);
});

test('real exports (local only): tips skip locked worlds and done items', async t => {
  const { readdirSync, existsSync } = await import('node:fs');
  const dir = process.env.OBELISK_EXPORTS || join(web, '..', '..', 'exports');
  if (!existsSync(dir)) return t.skip('no local exports');
  const files = readdirSync(dir).filter(f => f.endsWith('.json'));
  if (!files.length) return t.skip('no local exports');
  for (const f of files) {
    const stats = load(join(dir, f)).stats;
    const worlds = Math.round(stats.worlds_unlocked || 1);
    for (const mode of ['power', 'completion']) {
      for (const x of hints(game, stats, mode)) {
        for (const st of x.steps) {
          assert.ok(!st.world || st.world <= worlds, `${f} ${st.name}`);
          if (st.cap !== null && st.level !== null && x.kind !== 'world') assert.ok(st.level < st.cap, `${f} ${st.name}`);
        }
      }
    }
  }
});

test('card ranks count only for categories with known cards and vanish when maxed', () => {
  const stats = fixture('world2').stats;
  const g = { ...game, progress: { sections: [] } };
  for (let i = 0; i < 9; i++) for (const k of ['set1', 'set2', 'set3']) stats[`statue_${i}_${k}`] = 3;
  assert.ok(!completionHints(g, stats).some(x => x.kind === 'cards'));
  const cards = { 'Ores/Tin Ore': { rank: 2, src: 'manual' } };
  const list = hints(g, stats, 'completion', { manual: { cards } });
  const ores = list.find(x => x.id === 'c:cards:Ores');
  assert.ok(ores && ores.steps.some(s => s.name === 'Tin Ore' && s.level === 2));
  assert.ok(ores.steps.every(s => !s.world || s.world <= 2));
  assert.ok(!list.some(x => x.id === 'c:cards:Bars'));
  const maxed = completionHints(g, stats, { 'Ores/Tin Ore': { rank: 4, src: 'manual' } }).find(x => x.id === 'c:cards:Ores');
  assert.ok(!maxed.steps.some(s => s.name === 'Tin Ore'));
  const fish = completionHints(g, { ...stats, fishing_regular_card_array: [1] }, { 'Fish/Guppy': { rank: 1, src: 'manual' } });
  assert.ok(!fish.some(x => x.id === 'c:cards:Fish'));
});
