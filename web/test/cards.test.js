import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { cardList, counts, filterCards, setCard, parseText, toText, merge, maxRank, shardsFor, cardId, SHARDS, categories, fromScan, review, accept } from '../js/cards.js';

const web = dirname(dirname(fileURLToPath(import.meta.url)));
const game = JSON.parse(readFileSync(join(web, 'data', 'game.json'), 'utf8'));
const byId = (list, id) => list.find(c => c.id === id);

test('categories keep game order', () => {
  const c = categories(game);
  assert.equal(c[0], 'Ores');
  assert.equal(c.length, Object.keys(game.cards).length);
  assert.deepEqual(categories({ cards: { Zeta: [], Ores: [] } }), ['Ores', 'Zeta']);
  assert.deepEqual(categories({}), []);
});

test('max rank follows infernal availability', () => {
  assert.equal(maxRank(game.cards.Ores[0]), 4);
  assert.equal(maxRank(game.cards.Bombs[0]), 3);
  assert.equal(maxRank({ effects: {} }), 3);
  assert.equal(shardsFor(2, 4), 'polychrome');
  assert.equal(shardsFor(3, 4), 'infernal');
  assert.equal(shardsFor(3, 3), null);
  assert.equal(shardsFor(1, 4), null);
});

test('locked world cards are hidden, fish cards come from the export', () => {
  const stats = { fishing_regular_card_array: [3, 2, 9], fishing_legendary_card_levels_array: [0] };
  const list = cardList(game, stats, {}, 1);
  assert.ok(list.every(c => !c.world || c.world <= 1));
  assert.ok(cardList(game, stats, {}, 4).length > list.length);
  const guppy = byId(list, cardId('Fish', game.cards.Fish[0].name));
  assert.equal(guppy.rank, 3);
  assert.equal(guppy.src, 'export');
  assert.equal(byId(list, cardId('Fish', game.cards.Fish[2].name)).rank, 4);
  assert.equal(byId(list, cardId('Fish', game.cards.Fish[3].name)).src, null);
  assert.equal(byId(list, cardId('Ores', 'Tin Ore')).src, null);
});

test('manual value wins over export, auto does not', () => {
  const id = cardId('Fish', game.cards.Fish[0].name);
  const stats = { fishing_regular_card_array: [2] };
  let c = byId(cardList(game, stats, { [id]: { rank: 4, src: 'manual' } }), id);
  assert.equal(c.rank, 4);
  assert.equal(c.src, 'manual');
  c = byId(cardList(game, stats, { [id]: { rank: 4, src: 'auto' } }), id);
  assert.equal(c.rank, 2);
});

test('set, clamp and shards', () => {
  const id = cardId('Ores', 'Tin Ore');
  let saved = setCard({}, id, 2, 6, 'manual', 5);
  assert.deepEqual(saved[id], { rank: 2, shards: 6, src: 'manual', at: 5 });
  let c = byId(cardList(game, {}, saved), id);
  assert.equal(c.shards, 6);
  saved = setCard(saved, id, 1, 6);
  assert.equal(byId(cardList(game, {}, saved), id).shards, 0);
  saved = setCard(saved, id, 9, 99);
  c = byId(cardList(game, {}, saved), id);
  assert.equal(c.rank, 4);
  assert.ok(c.done);
  const bomb = cardId('Bombs', game.cards.Bombs[0].name);
  assert.equal(byId(cardList(game, {}, { [bomb]: { rank: 4 } }), bomb).rank, 3);
  saved = setCard(saved, id, null);
  assert.equal(saved[id], undefined);
  assert.equal(byId(cardList(game, {}, { [id]: { rank: 'x', shards: 'y' } }), id).rank, 0);
  assert.equal(byId(cardList(game, {}, { [id]: { rank: 3, shards: 50 } }), id).shards, 0);
  const tributes = Array(12).fill(0);
  tributes[game.progress.sections.find(x => x.id === 'tributes').items.find(i => i.name === 'Laviathan').index] = 1;
  assert.equal(byId(cardList(game, { fishing_legendary_tribute_levels_array: tributes }, { [id]: { rank: 3, shards: 50 } }), id).shards, SHARDS);
});

test('counts and filters', () => {
  const id = cardId('Ores', 'Tin Ore');
  const list = cardList(game, {}, { [id]: { rank: 4, src: 'manual' }, [cardId('Ores', 'Copper Ore')]: { rank: 2, src: 'manual' } });
  const n = counts(list);
  assert.equal(n.owned, 2);
  assert.equal(n.done, 1);
  assert.equal(n.known, 2);
  assert.equal(n.byRank[4], 1);
  assert.deepEqual(filterCards(list, { query: 'tin o' }).map(c => c.name).sort(), ['Tin Ore', 'VR-Tin Ore']);
  assert.ok(filterCards(list, { category: 'Ores' }).every(c => c.category === 'Ores'));
  assert.ok(!filterCards(list, { hideDone: true }).some(c => c.id === id));
  assert.equal(filterCards(list).length, list.length);
});

test('parse a pasted list', () => {
  const text = 'Tin Ore: gilded 6\nOres / Copper Ore - polychrome 3\nBasic Bomb: infernal\nАries: золотая\nTin Bar; 2\nnonsense line\nNope Ore: gilded\nTin Ore: wat\n\n';
  const { found, bad } = parseText(game, text);
  const get = id => found.find(f => f.id === id);
  assert.deepEqual(get(cardId('Ores', 'Tin Ore')), { id: cardId('Ores', 'Tin Ore'), rank: 2, shards: 6 });
  assert.equal(get(cardId('Ores', 'Copper Ore')).shards, 3);
  assert.equal(get(cardId('Bombs', 'Basic Bomb')).rank, 3);
  assert.equal(get(cardId('Bars', 'Tin Bar')).rank, 2);
  assert.equal(bad.length, 4);
  assert.equal(parseText(game, 'Tin Ore: standard 7').found[0].shards, 0);
  assert.equal(parseText(game, 'Tin Ore: gilded 40').found[0].shards, SHARDS);
});

test('text round trip skips export values', () => {
  const list = cardList(game, { fishing_regular_card_array: [3] }, { [cardId('Ores', 'Tin Ore')]: { rank: 2, shards: 6, src: 'manual' }, [cardId('Bombs', 'Basic Bomb')]: { rank: 1, src: 'auto' } });
  const text = toText(list);
  assert.equal(text.split('\n').length, 2);
  const back = parseText(game, text).found;
  assert.deepEqual(back.find(f => f.id === cardId('Ores', 'Tin Ore')), { id: cardId('Ores', 'Tin Ore'), rank: 2, shards: 6 });
});

test('auto results never overwrite manual values silently', () => {
  const tin = cardId('Ores', 'Tin Ore');
  const cu = cardId('Ores', 'Copper Ore');
  const bomb = cardId('Bombs', 'Basic Bomb');
  const saved = { [tin]: { rank: 2, shards: 1, src: 'manual' }, [cu]: { rank: 1, src: 'auto' }, [bomb]: { rank: 3, shards: 0, src: 'auto' } };
  const r = merge(saved, [{ id: tin, rank: 3 }, { id: cu, rank: 2, shards: 4 }, { id: bomb, rank: 3 }], 'auto', 9);
  assert.equal(r.saved[tin].rank, 2);
  assert.equal(r.conflicts.length, 1);
  assert.deepEqual(r.conflicts[0].to, { rank: 3, shards: 0 });
  assert.deepEqual(r.saved[cu], { rank: 2, shards: 4, src: 'auto', at: 9 });
  assert.equal(r.changes.length, 1);
  assert.equal(r.changes[0].from.rank, 1);
  const m = merge(saved, [{ id: tin, rank: 4 }, { id: 'Ores/New', rank: 1 }], 'manual', 9);
  assert.equal(m.saved[tin].rank, 4);
  assert.equal(m.changes[1].from, null);
});

test('bot scan: unknown and fish skipped, ranks clamped, shards only where they exist', () => {
  const r = fromScan(game, [
    { category: 'Ores', name: 'Tin Ore', rank: 2, shards: 6, sure: true },
    { category: 'Bombs', name: 'Basic Bomb', rank: 4, shards: 5, sure: true },
    { category: 'Misc', name: null, rank: 3, shards: 0, sure: false },
    { category: 'Ores', name: 'No Such Ore', rank: 1, shards: 0, sure: true },
    { category: 'Fish', name: 'Guppy', rank: 2, shards: 0, sure: true },
    { category: 'Misc', name: 'Super Star', rank: 1, shards: 0, sure: false },
    null,
  ]);
  assert.equal(r.unknown, 2);
  assert.deepEqual(r.incoming, [
    { id: 'Ores/Tin Ore', rank: 2, shards: 6, sure: true },
    { id: 'Bombs/Basic Bomb', rank: 3, shards: 0, sure: true },
    { id: 'Misc/Super Star', rank: 1, shards: 0, sure: false },
  ]);
  assert.deepEqual(fromScan(game, null), { incoming: [], unknown: 0 });
});

test('bot review: sure changes applied, manual and unsure asked, new empty cards quiet', () => {
  const tin = cardId('Ores', 'Tin Ore');
  const cu = cardId('Ores', 'Copper Ore');
  const star = cardId('Misc', 'Super Star');
  const bar = cardId('Bars', 'Tin Bar');
  const saved = { [tin]: { rank: 1, shards: 0, src: 'manual' } };
  const r = review(saved, [
    { id: tin, rank: 2, shards: 0, sure: true },
    { id: cu, rank: 1, shards: 0, sure: true },
    { id: bar, rank: 0, shards: 0, sure: true },
    { id: star, rank: 3, shards: 2, sure: false },
  ], 5);
  assert.equal(r.saved[tin].rank, 1);
  assert.deepEqual(r.saved[cu], { rank: 1, shards: 0, src: 'auto', at: 5 });
  assert.equal(r.saved[bar].rank, 0);
  assert.equal(r.saved[star], undefined);
  assert.deepEqual(r.changes.map(c => c.id), [cu]);
  assert.equal(r.quiet, 1);
  assert.deepEqual(r.ask.map(c => [c.id, c.why]), [[tin, 'manual'], [star, 'unsure']]);
  const next = accept(r.saved, r.ask, 'auto', 6);
  assert.deepEqual(next[star], { rank: 3, shards: 2, src: 'auto', at: 6 });
  assert.equal(next[tin].src, 'auto');
  const again = review({ [star]: { rank: 1, src: 'manual' } }, [{ id: star, rank: 2, shards: 0, sure: false }], 7);
  assert.deepEqual(again.ask.map(c => c.why), ['manual']);
});

test('almost every card has a picture from the wiki', async () => {
  const { existsSync } = await import('node:fs');
  const { cardSlug, cardList } = await import('../js/cards.js');
  const { game } = await import('./real.js');
  const dir = new URL('../img/cards/', import.meta.url);
  const all = cardList(game, {}, {}, 99);
  const missing = all.filter(c => !existsSync(new URL(cardSlug(c.id) + '.png', dir))).map(c => c.id);
  assert.ok(missing.length <= 2, missing.join(', '));
  assert.equal(cardSlug('Legendary Fish/Dune\'s Eelworm'), 'legendary-fish-dune-s-eelworm');
});

test('polychrome is the top rank until the set unlocks infernal', async () => {
  const { cardList, unlockItem, infernalOpen, INFERNAL_UNLOCK } = await import('../js/cards.js');
  const { game, latest } = await import('./real.js');
  for (const cat of Object.keys(INFERNAL_UNLOCK)) {
    if (INFERNAL_UNLOCK[cat]) assert.ok(unlockItem(game, cat), cat);
  }
  const stats = latest().stats;
  const id = 'Ores/Tin Ore';
  const saved = { [id]: { rank: 3, shards: 0, src: 'manual' } };
  const closed = cardList(game, stats, saved, 99).find(c => c.id === id);
  assert.equal(closed.top, infernalOpen(game, stats, 'Ores') ? 4 : 3);
  assert.equal(closed.done, !infernalOpen(game, stats, 'Ores'));
  const u = unlockItem(game, 'Ores');
  const opened = { ...stats, [u.array]: stats[u.array].map((v, i) => (i === u.index ? 1 : v)) };
  const c2 = cardList(game, opened, saved, 99).find(c => c.id === id);
  assert.equal(c2.top, 4);
  assert.equal(c2.done, false);
  const drone = cardList(game, stats, {}, 99).find(c => c.category === 'Drones' && c.top >= 3);
  const withInfernal = cardList(game, stats, { [drone.id]: { rank: 4, src: 'manual' } }, 99).find(c => c.id === drone.id);
  assert.equal(withInfernal.rank, 4);
  assert.equal(withInfernal.done, true);
  const bomb = cardList(game, stats, {}, 99).find(c => c.category === 'Bombs');
  assert.equal(bomb.top, 3);
});

test('scanned infernal cards keep their rank while the set is closed', async () => {
  const { fromScan } = await import('../js/cards.js');
  const { game } = await import('./real.js');
  const { incoming } = fromScan(game, [{ category: 'Ores', name: 'Tin Ore', rank: 4, shards: 0 }]);
  assert.equal(incoming[0].rank, 4);
});
