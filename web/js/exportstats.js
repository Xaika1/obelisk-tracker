const EPOCH_DAYS = 25569;
const DAY_MS = 86400000;

export function gameTimeToDate(days) {
  if (typeof days !== 'number' || !isFinite(days) || days <= 0) return null;
  return new Date(Math.round((days - EPOCH_DAYS) * DAY_MS));
}

function versionParts(v) {
  return String(v || '').replace(/^v/, '').split('.').map(n => parseInt(n, 10) || 0);
}

export function olderVersion(a, b) {
  const x = versionParts(a);
  const y = versionParts(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) < (y[i] || 0);
  }
  return false;
}

export function dataLag(schema, exp) {
  const game = exp && exp.version;
  const data = schema && schema.version;
  if (!game || !data || !olderVersion(data, game)) return null;
  return { game: String(game), data: String(data) };
}

export function check(schema, exp) {
  const problems = [];
  const older = !!(exp && exp.version && schema.version && olderVersion(exp.version, schema.version));
  const stats = exp && typeof exp === 'object' ? exp.stats : null;
  if (!stats || typeof stats !== 'object' || Array.isArray(stats)) return ['no-stats'];
  const fields = schema.fields;
  for (const key of Object.keys(fields)) {
    if (!(key in stats)) problems.push('missing ' + key);
  }
  for (const [key, value] of Object.entries(stats)) {
    const spec = fields[key];
    if (!spec) {
      problems.push('unknown ' + key);
      continue;
    }
    if (spec.kind === 'flag') {
      if (typeof value !== 'boolean') problems.push('type ' + key);
    } else if (spec.kind === 'levels') {
      if (!Array.isArray(value)) problems.push('type ' + key);
      else if (value.length > spec.length) problems.push(`grown ${key} ${value.length}>${spec.length}`);
      else if (value.length < spec.length) problems.push(`${older ? 'older' : 'length'} ${key} ${value.length}<${spec.length}`);
    } else if (typeof value !== 'number' || !isFinite(value)) {
      problems.push('type ' + key);
    }
  }
  return problems;
}

function extractJson(text) {
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end <= start) return null;
  return text.slice(start, end + 1);
}

export function parse(text, schema) {
  if (typeof text !== 'string' || !text.trim()) return { ok: false, error: 'empty' };
  const body = extractJson(text);
  if (!body) return { ok: false, error: 'not-json' };
  let exp;
  try {
    exp = JSON.parse(body);
  } catch {
    return { ok: false, error: 'not-json' };
  }
  if (!exp || typeof exp !== 'object' || !exp.stats) return { ok: false, error: 'no-stats' };
  const problems = check(schema, exp);
  const missing = problems.filter(p => p.startsWith('missing ')).length;
  const broken = problems.filter(p => p.startsWith('type ') || p.startsWith('length ')).length;
  if (broken > 0 || missing > Object.keys(schema.fields).length / 2) {
    return { ok: false, error: 'schema', problems };
  }
  return { ok: true, export: exp, problems };
}

export function worldOfFloor(game, floor) {
  for (const w of game.worlds) {
    if (floor >= w.floors[0] && floor <= w.floors[1]) return w.world;
  }
  return null;
}

export function zoneOfFloor(game, floor) {
  for (const z of game.zones) {
    if (floor >= z.floors[0] && floor <= z.floors[1]) return z;
  }
  return null;
}

export function summary(exp, game) {
  const s = exp.stats;
  const floor = Math.round(s.current_floor || 0);
  const zone = zoneOfFloor(game, floor);
  return {
    worldsUnlocked: Math.round(s.worlds_unlocked || 1),
    floor,
    floorWorld: worldOfFloor(game, floor),
    zone: zone ? zone.name : null,
    obelisk: Math.round(s.obelisk_level || 0),
    version: exp.version || null,
    date: gameTimeToDate(exp.time),
  };
}
