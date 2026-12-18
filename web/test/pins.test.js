import test from 'node:test';
import assert from 'node:assert/strict';
import { t } from '../js/i18n.js';
import { pinList, togglePin, movePin, dropPins, resolvePins } from '../js/pins.js';
import { cardList } from '../js/cards.js';
import { directions } from '../js/trackers.js';
import { hints } from '../js/hints.js';
import { game, latest, early } from './real.js';

const ctx = (stats, manual = {}, lang = 'ru') => ({ game, stats, manual, lang, tr: (k, v) => t(lang, k, v), hintTitle: x => x.id });

test('pins toggle, move and drop', () => {
  let list = togglePin({}, 'world');
  list = togglePin({ pins: list }, 'tracker:damage');
  list = togglePin({ pins: list }, 'card:Misc/Super Star');
  assert.deepEqual(list, ['world', 'tracker:damage', 'card:Misc/Super Star']);
  assert.deepEqual(togglePin({ pins: list }, 'world'), ['tracker:damage', 'card:Misc/Super Star']);
  assert.deepEqual(movePin(list, 2, 0), ['card:Misc/Super Star', 'world', 'tracker:damage']);
  assert.deepEqual(movePin(list, 0, 9), ['tracker:damage', 'card:Misc/Super Star', 'world']);
  assert.deepEqual(dropPins(list, ['world', 'nope']), ['tracker:damage', 'card:Misc/Super Star']);
  assert.deepEqual(pinList({ pins: ['a', 3, null] }), ['a']);
});

test('every kind of pin resolves on real exports with a short note', () => {
  for (const stats of [latest().stats, early()]) {
    const cards = cardList(game, stats, {}, 99);
    const hint = hints(game, stats, 'power')[0];
    const refs = ['world', ...directions(game).map(d => 'tracker:' + d.id), ...cards.slice(0, 40).map(c => 'card:' + c.id), hint ? `hint:power:${hint.id}` : null].filter(Boolean);
    const items = resolvePins(ctx(stats), refs);
    assert.equal(items.length, refs.length);
    for (const x of items) {
      assert.ok(x.title && !x.title.includes('{'), x.ref + ' ' + x.title);
      assert.ok(!String(x.note).includes('{'), x.ref + ' ' + x.note);
      assert.ok(String(x.note).length < 140, x.ref + ' ' + x.note);
    }
  }
});

test('card pin explains how to get it or how to rank up', () => {
  const stats = early();
  const missing = cardList(game, stats, {}, 99).find(c => c.rank === 0 && game.cards[c.category].find(x => x.name === c.name).odds?.how);
  const [a] = resolvePins(ctx(stats), ['card:' + missing.id]);
  assert.match(a.note, /Как получить: .+шанс 1 из/);
  const saved = { cards: { [missing.id]: { rank: 2, shards: 3, src: 'manual' } } };
  const [b] = resolvePins(ctx(stats, saved), ['card:' + missing.id]);
  assert.match(b.value, /3\/10/);
  assert.match(b.note, /До ранга/);
});

test('finished hint and unknown refs do not break the panel', () => {
  const items = resolvePins(ctx(latest().stats), ['hint:power:p:none:none', 'bogus:1', 'card:Nope/Nope']);
  assert.equal(items.length, 1);
  assert.equal(items[0].value, '✓');
});

test('world pin counts the checklist in English too', () => {
  const [w] = resolvePins(ctx(latest().stats, {}, 'en'), ['world']);
  assert.match(w.title, /World \d/);
});
