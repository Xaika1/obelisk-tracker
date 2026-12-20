import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { STRINGS, LANGS, t } from '../js/i18n.js';
import { parse, check, summary, gameTimeToDate, worldOfFloor, dataLag } from '../js/exportstats.js';
import { createStore, memoryStorage, DEFAULT_SETTINGS } from '../js/store.js';
import { texts, latest, first } from './real.js';

const here = dirname(fileURLToPath(import.meta.url));
const web = dirname(here);
const load = p => JSON.parse(readFileSync(p, 'utf8'));
const schema = load(join(web, 'data', 'exportstats.schema.json'));
const game = load(join(web, 'data', 'game.json'));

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

test('real exports parse and match schema', () => {
  for (const { file, text } of texts()) {
    const res = parse(text, schema);
    assert.equal(res.ok, true, file);
    assert.deepEqual(res.problems.filter(p => !p.startsWith('grown ') && !p.startsWith('older ')), [], file);
  }
});

test('parse tolerates text around the JSON', () => {
  const text = texts().at(-1).text;
  assert.equal(parse('Скопировано:\n' + text + '\n', schema).ok, true);
});

test('parse rejects junk', () => {
  assert.equal(parse('', schema).error, 'empty');
  assert.equal(parse('hello', schema).error, 'not-json');
  assert.equal(parse('{"a":1}', schema).error, 'no-stats');
  const broken = latest();
  broken.stats.skill_tree_nodes_array = [1, 2];
  assert.equal(parse(JSON.stringify(broken), schema).error, 'schema');
});

test('the latest export matches the schema without notes', () => {
  const res = parse(texts().at(-1).text, schema);
  assert.equal(res.ok, true);
  assert.deepEqual(res.problems, []);
});

test('shorter arrays from an older game version are accepted', () => {
  const exp = latest();
  exp.version = 'v2.2.1';
  exp.stats.item_uptime_array = exp.stats.item_uptime_array.slice(0, -1);
  const res = parse(JSON.stringify(exp), schema);
  assert.equal(res.ok, true);
  assert.ok(res.problems.every(p => p.startsWith('older ')), res.problems.join());
  exp.version = schema.version;
  assert.equal(parse(JSON.stringify(exp), schema).ok, false);
});

test('arrays grown by a game update are accepted with a note', () => {
  const exp = latest();
  const spec = schema.fields.skill_tree_nodes_array.length;
  exp.stats.skill_tree_nodes_array = [...exp.stats.skill_tree_nodes_array.slice(0, spec), 0];
  const res = parse(JSON.stringify(exp), schema);
  assert.equal(res.ok, true);
  assert.ok(res.problems.includes(`grown skill_tree_nodes_array ${spec + 1}>${spec}`));
});

test('new game fields are reported but accepted', () => {
  const exp = latest();
  exp.stats.brand_new_field = 1;
  const res = parse(JSON.stringify(exp), schema);
  assert.equal(res.ok, true);
  assert.ok(res.problems.includes('unknown brand_new_field'));
  assert.ok(check(schema, exp).includes('unknown brand_new_field'));
});

test('summary uses floors from wiki data', () => {
  const exp = latest();
  const s = summary(exp, game);
  assert.equal(s.worldsUnlocked, Math.round(exp.stats.worlds_unlocked));
  assert.equal(s.floor, exp.stats.current_floor);
  assert.equal(s.floorWorld, worldOfFloor(game, exp.stats.current_floor));
  assert.ok(s.zone);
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
  const a = first();
  const b = latest();
  b.stats.worlds_unlocked = 3;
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

test('dataLag reports a game newer than the app data', () => {
  const exp = latest();
  assert.equal(dataLag(schema, exp), null);
  assert.deepEqual(dataLag(schema, { ...exp, version: 'v9.0.0' }), { game: 'v9.0.0', data: schema.version });
  assert.equal(dataLag(schema, { ...exp, version: 'v1.0.0' }), null);
  assert.equal(dataLag(schema, { stats: {} }), null);
  assert.equal(dataLag({ fields: {} }, exp), null);
});

test('manifest describes the bundled data', () => {
  const m = load(join(web, 'data', 'manifest.json'));
  assert.equal(m.format, 1);
  assert.equal(m.game, schema.version);
  assert.ok(!isNaN(new Date(m.updated)));
  assert.deepEqual(Object.keys(m.files).sort(), ['cards.bin', 'exportstats.schema.json', 'game.json']);
});
