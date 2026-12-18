import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { GROUPS, progress, sectionProgress, diff, series, linePath, reference, context } from '../js/progress.js';
import { STRINGS, formatShort, formatPercent } from '../js/i18n.js';
import { stats as real, early, allWorlds, exportsList, latest } from './real.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const game = load(join(web, 'data', 'game.json'));
const STAGES = () => [early(), real(), allWorlds(), ...exportsList().map(e => e.stats)];

test('every section belongs to a group and has names in both languages', () => {
  const grouped = new Set(GROUPS.flatMap(g => g.sections));
  for (const s of game.progress.sections) {
    assert.ok(grouped.has(s.id), s.id);
    for (const lang of ['ru', 'en']) assert.ok(STRINGS[lang]['sec.' + s.id], `${lang} sec.${s.id}`);
  }
  for (const g of GROUPS) for (const lang of ['ru', 'en']) assert.ok(STRINGS[lang]['grp.' + g.id], `${lang} grp.${g.id}`);
  for (const lang of ['ru', 'en']) for (const c of Object.keys(game.cards)) assert.ok(STRINGS[lang]['cat.' + c], `${lang} cat.${c}`);
});

test('locked items are hidden and not counted', () => {
  for (const [name, stats] of STAGES().entries()) {
    const ctx = context(stats);
    const p = progress(game, stats);
    assert.ok(p.ratio >= 0 && p.ratio <= 1, name);
    for (const g of p.groups) {
      assert.ok(g.ratio >= 0 && g.ratio <= 1, `${name} ${g.id}`);
      for (const sec of g.sections) {
        assert.equal(sec.open, sec.items.filter(i => !i.locked).length);
        for (const i of sec.items) {
          if (i.locked) assert.equal(i.level, 0);
          if (!i.locked && i.level === 0) {
            assert.ok(!(i.obelisk > ctx.obelisk) && !(i.world > ctx.worlds), `${name} ${sec.id} ${i.name}`);
          }
        }
      }
    }
  }
});

test('sections that open later are hidden at the start', () => {
  const ids = progress(game, early()).groups.map(g => g.id);
  for (const late of ['stargazing', 'fishing', 'pets', 'archaeology', 'challenges', 'cards']) assert.ok(!ids.includes(late), late);
  const late = progress(game, real()).groups.map(g => g.id);
  assert.ok(late.includes('fishing') && late.includes('pets'));
});

test('done items are marked and leave the to-do list', () => {
  const section = { id: 'x', array: 'a', grows: false, items: [{ index: 0, name: 'A', cap: 3 }, { index: 1, name: 'B', cap: 2 }, { index: 2, name: 'C', obelisk: 50 }] };
  const p = sectionProgress(section, { a: [3, 1, 0], obelisk_level: 10, worlds_unlocked: 1 });
  assert.deepEqual(p.items.map(i => [i.done, i.locked]), [[true, false], [false, false], [false, true]]);
  assert.equal(p.open, 2);
  assert.equal(p.done, 1);
  assert.equal(p.ratio, (1 + 0.5) / 2);
  const grows = sectionProgress({ ...section, grows: true }, { a: [7, 0, 0], obelisk_level: 60, worlds_unlocked: 1 });
  assert.equal(grows.items[0].share, 1);
  assert.equal(grows.open, 3);
});

test('untouched sections without unlock data count as locked', () => {
  const section = { id: 'x', array: 'a', grows: false, items: [{ index: 0, name: 'A', cap: 1 }] };
  assert.equal(sectionProgress(section, { a: [0], obelisk_level: 99, worlds_unlocked: 4 }).open, 0);
  assert.equal(sectionProgress(section, { a: [1], obelisk_level: 99, worlds_unlocked: 4 }).open, 1);
});

test('diff shows what grew between exports', () => {
  const a = latest();
  const b = latest();
  b.stats.current_floor = a.stats.current_floor + 10;
  const sec = game.progress.sections.find(s => !s.grows && s.items.some(i => i.cap && a.stats[s.array][i.index] < i.cap));
  const item = sec.items.find(i => i.cap && a.stats[sec.array][i.index] < i.cap);
  b.stats[sec.array][item.index] = item.cap;
  const d = diff(game, a, b);
  assert.ok(d.fields.some(f => f.key === 'current_floor' && f.before === a.stats.current_floor && f.after === a.stats.current_floor + 10));
  assert.ok(d.items.some(i => i.name === item.name));
  const same = diff(game, a, a);
  assert.deepEqual(same.fields, []);
  assert.deepEqual(same.items, []);
});

test('series and chart path', () => {
  const list = exportsList();
  const s = series(game, list.map(e => ({ export: e })));
  assert.deepEqual(s.map(x => x.floor), list.map(e => e.stats.current_floor));
  const d = linePath([6, 50, 70, 88, 115], 300, 80);
  assert.match(d, /^M4\.0 76\.0 L/);
  assert.match(d, /L296\.0 4\.0$/);
  assert.equal(linePath([5], 300, 80), 'M150.0 40.0');
  assert.equal(linePath([], 300, 80), '');
});

test('reference hides locked worlds and filters', () => {
  const one = reference(game, 1);
  assert.ok(one.hidden > 0);
  assert.ok(one.cards.every(c => !c.world || c.world <= 1));
  assert.ok(one.ores.every(o => o.world === 1));
  assert.ok(one.zones.every(z => z.world === 1));
  const all = reference(game, 4);
  assert.equal(all.hidden, 0);
  assert.ok(all.ores.length === game.ores.length);
  const tin = reference(game, 4, 'tin ore');
  assert.ok(tin.cards.some(c => c.name === 'Tin Ore'));
  assert.ok(tin.cards.every(c => /tin ore/i.test(c.name + JSON.stringify(c.effects))));
  const w2 = reference(game, 4, '', 2);
  assert.ok(w2.ores.length && w2.ores.every(o => o.world === 2));
  const guppy = reference(game, 1, 'guppy').cards.find(c => c.name === 'Guppy');
  assert.equal(guppy.odds.standard, 1500);
  assert.equal(guppy.how, 'Catch the fish');
  assert.ok(reference(game, 1, 'lucky strikes').skills.length === 1);
});

test('short numbers like in the game', () => {
  assert.equal(formatShort('en', 950), '950');
  assert.equal(formatShort('en', 37373), '37.37K');
  assert.equal(formatShort('en', 25e6), '25M');
  assert.equal(formatShort('en', 1e11), '100B');
  assert.equal(formatShort('en', 5e40), '5.00e40');
  assert.equal(formatShort('en', NaN), '—');
  assert.equal(formatPercent('en', 0.4781), '47.8%');
});

test('reference lists ores first and filters by category', () => {
  const r = reference(game, 4);
  assert.equal(r.categories[0], 'Ores');
  assert.equal(r.cards[0].category, 'Ores');
  const fish = reference(game, 4, '', 0, 'Fish');
  assert.ok(fish.cards.length === game.cards.Fish.length);
  assert.ok(fish.cards.every(c => c.category === 'Fish'));
});
