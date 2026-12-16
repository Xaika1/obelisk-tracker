import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { STRINGS, LANGS, t } from '../js/i18n.js';
import { parse, check, summary, gameTimeToDate, worldOfFloor } from '../js/exportstats.js';
import { createStore, memoryStorage, DEFAULT_SETTINGS } from '../js/store.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const fixtures = join(web, '..', 'data', 'fixtures', 'exports');
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const schema = load(join(web, 'data', 'exportstats.schema.json'));
const game = load(join(web, 'data', 'game.json'));
const profiles = readdirSync(fixtures).filter(f => f.endsWith('.json'));

test('every string has both translations', () => {
  for (const lang of LANGS) {
    for (const other of LANGS) {
      for (const key of Object.keys(STRINGS[other])) {
        assert.ok(key in STRINGS[lang], `${lang} lacks ${key}`);
        assert.ok(STRINGS[lang][key].trim(), `${lang} empty ${key}`);
      }
    }
  }
});

test('placeholders are the same in both languages', () => {
  const vars = s => [...s.matchAll(/\{(\w+)\}/g)].map(m => m[1]).sort().join();
  for (const key of Object.keys(STRINGS.ru)) assert.equal(vars(STRINGS.ru[key]), vars(STRINGS.en[key]), key);
});

test('t substitutes and falls back', () => {
  assert.equal(t('en', 'summary.where', { world: 2, zone: 'Beach', floor: 52 }), 'Now: world 2, zone Beach, floor 52.');
  assert.equal(t('xx', 'tab.more'), 'Ещё');
  assert.equal(t('ru', 'no.such.key'), 'no.such.key');
});

test('synthetic exports parse and match schema', () => {
  assert.ok(profiles.length >= 5);
  for (const f of profiles) {
    const text = readFileSync(join(fixtures, f), 'utf8');
    const res = parse(text, schema);
    assert.equal(res.ok, true, f);
    assert.deepEqual(res.problems, [], f);
  }
});

test('parse tolerates text around the JSON', () => {
  const text = readFileSync(join(fixtures, 'world2.json'), 'utf8');
  assert.equal(parse('Скопировано:\n' + text + '\n', schema).ok, true);
});

test('parse rejects junk', () => {
  assert.equal(parse('', schema).error, 'empty');
  assert.equal(parse('hello', schema).error, 'not-json');
  assert.equal(parse('{"a":1}', schema).error, 'no-stats');
  const broken = load(join(fixtures, 'world2.json'));
  broken.stats.skill_tree_nodes_array = [1, 2];
  assert.equal(parse(JSON.stringify(broken), schema).error, 'schema');
});

test('arrays grown by a game update are accepted with a note', () => {
  const exp = load(join(fixtures, 'world3.json'));
  exp.stats.item_uptime_array = [...exp.stats.item_uptime_array, 0];
  const res = parse(JSON.stringify(exp), schema);
  assert.equal(res.ok, true);
  assert.deepEqual(res.problems, [`grown item_uptime_array ${exp.stats.item_uptime_array.length}>${exp.stats.item_uptime_array.length - 1}`]);
});

test('new game fields are reported but accepted', () => {
  const exp = load(join(fixtures, 'world3.json'));
  exp.stats.brand_new_field = 1;
  const res = parse(JSON.stringify(exp), schema);
  assert.equal(res.ok, true);
  assert.deepEqual(res.problems, ['unknown brand_new_field']);
  assert.deepEqual(check(schema, exp), ['unknown brand_new_field']);
});

test('summary uses floors from wiki data', () => {
  const s = summary(load(join(fixtures, 'world2.json')), game);
  assert.equal(s.worldsUnlocked, 2);
  assert.equal(s.floor, 50);
  assert.equal(s.floorWorld, 2);
  assert.equal(s.zone, 'Beach');
  assert.equal(worldOfFloor(game, 1), 1);
  assert.equal(worldOfFloor(game, 999), null);
});

test('game time is days since 1899-12-30', () => {
  assert.equal(gameTimeToDate(46371.5).toISOString(), '2026-12-15T12:00:00.000Z');
  assert.equal(gameTimeToDate(0), null);
});

test('store keeps settings and snapshots, dedupes and backs up', () => {
  const storage = memoryStorage();
  const store = createStore(storage);
  assert.deepEqual(store.settings, DEFAULT_SETTINGS);
  store.setSetting('lang', 'en');
  const a = load(join(fixtures, 'world2.json'));
  const b = load(join(fixtures, 'world3.json'));
  b.time = a.time + 1;
  assert.equal(store.addSnapshot(b, 'manual', 2).added, true);
  assert.equal(store.addSnapshot(a, 'manual', 1).added, true);
  assert.equal(store.addSnapshot(a, 'manual', 3).added, false);
  assert.equal(store.latest().export.stats.worlds_unlocked, 3);
  const again = createStore(storage);
  assert.equal(again.settings.lang, 'en');
  assert.equal(again.snapshots().length, 2);
  const copy = createStore(memoryStorage());
  copy.restore(again.backup());
  assert.equal(copy.snapshots().length, 2);
  assert.throws(() => copy.restore('{"app":"other"}'));
  assert.throws(() => store.setSetting('nope', 1));
});

test('broken storage starts clean', () => {
  const storage = memoryStorage();
  storage.setItem('obelisk-tracker', '{oops');
  assert.equal(createStore(storage).snapshots().length, 0);
});

test('every icon used by the app exists', () => {
  const icons = new Set(readdirSync(join(web, 'icons')));
  const src = readFileSync(join(web, 'js', 'app.js'), 'utf8');
  const names = [...src.matchAll(/(?:icon\(|icon: )'([\w-]+)'/g)].map(m => m[1]);
  names.push(...[...src.matchAll(/\['trackers\.\w+', '([\w-]+)'\]/g)].map(m => m[1]));
  for (let w = 1; w <= 4; w++) names.push(`world-${w}`);
  assert.ok(names.length > 8);
  for (const n of names) assert.ok(icons.has(n + '.png'), n);
});
