import { test } from 'node:test';
import assert from 'node:assert/strict';
import { upgrades, sectionIds, unpack, ORDER } from '../js/upgrades.js';
import { stats as real, early, allWorlds, game, clone } from './real.js';

test('unpack reads compact cost rows', () => {
  assert.deepEqual(unpack('50:0 2.5e+27:1', ['Copper Bar', 'Tin Bar']), [{ value: 50, currency: 'Copper Bar' }, { value: 2.5e27, currency: 'Tin Bar' }]);
  assert.deepEqual(unpack('', []), []);
  assert.deepEqual(unpack(undefined, []), []);
  assert.equal(unpack('5:9', ['A'])[0].currency, '?');
});

test('every planned section has costs in game.json', () => {
  assert.deepEqual(sectionIds(game), ORDER);
  assert.equal(upgrades(game, real(), 'nope'), null);
});

test('real export: next costs follow the current level, maxed and locked are left out', () => {
  const s = real();
  for (const id of sectionIds(game)) {
    const u = upgrades(game, s, id);
    const sec = game.progress.sections.find(x => x.id === id);
    for (const it of u.items) {
      assert.ok(it.level < it.cap, `${id} ${it.name}`);
      const arr = s[sec.array];
      assert.equal(it.level, Math.round(Number(arr[it.index]) || 0));
      const row = game.costs.sections[id][String(it.index)][it.level];
      assert.deepEqual(it.next, unpack(row, game.costs.currencies));
      for (const c of it.toMax) assert.ok(c.value >= (it.next.find(n => n.currency === c.currency)?.value || 0));
      assert.ok(!it.next.some(c => c.currency === 'Gold'));
    }
    const total = new Map();
    for (const it of u.items) for (const c of it.toMax) total.set(c.currency, (total.get(c.currency) || 0) + c.value);
    for (const t of u.totals) assert.ok(Math.abs(t.value - total.get(t.currency)) <= t.value * 1e-12, `${id} ${t.currency}`);
  }
});

test('wiki advice goes first, then the cheapest next level', () => {
  const s = clone(early());
  s.obelisk_level = 100;
  s.worlds_unlocked = 4;
  const u = upgrades(game, s, 'skills');
  const firstPlain = u.items.findIndex(i => !i.advice);
  assert.ok(firstPlain > 0);
  assert.ok(u.items.slice(firstPlain).every(i => !i.advice));
  for (let i = firstPlain + 1; i < u.items.length; i++) assert.ok(u.items[i - 1].next[0].value <= u.items[i].next[0].value);
  assert.ok(u.items.every(i => i.effects));
});

test('a maxed item disappears and a fresh one costs level 1', () => {
  const s = clone(allWorlds());
  const sec = game.progress.sections.find(x => x.id === 'fishing');
  s[sec.array] = s[sec.array].map(() => 0);
  s[sec.array][0] = sec.items[0].cap;
  const u = upgrades(game, s, 'fishing');
  assert.ok(!u.items.some(i => i.index === 0));
  assert.ok(u.done >= 1);
  const rod = u.items.find(i => i.index === 1);
  assert.deepEqual(rod.next, unpack(game.costs.sections.fishing['1'][0], game.costs.currencies));
});

test('a star that is not caught yet has no price for level 1', () => {
  const s = clone(allWorlds());
  const sec = game.progress.sections.find(x => x.id === 'stars');
  s.obelisk_level = 200;
  s[sec.array] = s[sec.array].map(() => 0);
  const u = upgrades(game, s, 'stars');
  const draco = u.items.find(i => i.name === 'Draco');
  assert.deepEqual(draco.next, []);
  assert.ok(draco.toMax.length && draco.toMax[0].currency === 'Draco');
});
