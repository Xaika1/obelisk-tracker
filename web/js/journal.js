export const BAD = /ошибк|падени|не сработал|не отправлен|отменён|не найден|не показал|не восстановлен|не сошлась|не записан|не сохранён|не подтверд|не виден|прервано|остановлена системой|просит память|error|exception/i;

const STAMP = /^(\d\d-\d\d \d\d:\d\d:\d\d)\s+(.*)$/;

export function parseLog(text) {
  const out = [];
  for (const raw of String(text || '').split('\n')) {
    const m = raw.match(STAMP);
    if (m) out.push({ time: m[1], text: m[2] });
    else if (raw.trim() && out.length) out[out.length - 1].text += '\n' + raw;
    else if (raw.trim()) out.push({ time: '', text: raw });
  }
  for (const line of out) line.bad = BAD.test(line.text);
  return out.reverse();
}

export function visible(lines, onlyBad, limit) {
  const list = onlyBad ? lines.filter(l => l.bad) : lines;
  return { shown: list.slice(0, limit), left: Math.max(0, list.length - limit), total: list.length };
}
