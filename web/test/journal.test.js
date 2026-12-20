import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseLog, visible, BAD } from '../js/journal.js';

const LOG = `12-18 10:00:01  служба подключена, версия 2.7
12-18 10:00:05  старт
12-18 10:05:00  карты: ошибка java.lang.IllegalStateException
\tat com.xaika.freebie.CardBot.run(CardBot.java:10)
12-18 10:06:00  жест отменён
12-18 11:00:00  работаю: собрано 4, нативная 10 МБ
`;

test('parseLog puts newest first and joins continuation lines', () => {
  const lines = parseLog(LOG);
  assert.equal(lines.length, 5);
  assert.equal(lines[0].time, '12-18 11:00:00');
  assert.equal(lines[0].bad, false);
  assert.equal(lines[1].text, 'жест отменён');
  assert.equal(lines[1].bad, true);
  assert.ok(lines[2].text.includes('\n\tat com.xaika.freebie.CardBot.run'));
  assert.equal(lines[2].bad, true);
  assert.equal(lines[4].text, 'служба подключена, версия 2.7');
});

test('parseLog copes with empty and unstamped text', () => {
  assert.deepEqual(parseLog(''), []);
  assert.deepEqual(parseLog(null), []);
  const lines = parseLog('обрывок строки\n12-18 10:00:00  старт');
  assert.equal(lines.length, 2);
  assert.equal(lines[1].time, '');
});

test('BAD marks failures, not routine lines', () => {
  for (const s of ['падение в потоке x', 'выгрузка: ошибка IO', 'кнопка закрытия магазина не найдена', 'служба остановлена системой', 'EXPORTSTATS: Submit не сработал — нажимаю ещё раз', 'карты: склейка не сошлась после кадра 3']) assert.ok(BAD.test(s), s);
  for (const s of ['старт', 'стоп', 'нажал Claim 3', 'открыл магазин', 'работаю: собрано 4', 'окно Offline Gains — подтверждаю']) assert.ok(!BAD.test(s), s);
});

test('visible filters and pages', () => {
  const lines = parseLog(LOG);
  assert.deepEqual(visible(lines, false, 2).left, 3);
  const bad = visible(lines, true, 10);
  assert.equal(bad.total, 2);
  assert.equal(bad.left, 0);
  assert.equal(bad.shown.length, 2);
});
