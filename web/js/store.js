export const FORMAT = 1;
const KEY = 'obelisk-tracker';

export const DEFAULT_SETTINGS = {
  lang: 'ru',
  font: 'pixel',
  size: 100,
  theme: 'game',
  tab: 'summary',
  tracker: 'damage',
  hint: 'power',
  hideMaxed: true,
};

export const SIZES = [85, 100, 115, 130];

function empty() {
  return { format: FORMAT, settings: { ...DEFAULT_SETTINGS }, snapshots: [], manual: {} };
}

function normalize(data) {
  const out = empty();
  if (!data || typeof data !== 'object') return out;
  if (data.settings && typeof data.settings === 'object') {
    for (const k of Object.keys(DEFAULT_SETTINGS)) {
      if (k in data.settings) out.settings[k] = data.settings[k];
    }
  }
  if (Array.isArray(data.snapshots)) {
    out.snapshots = data.snapshots.filter(s => s && s.export && s.export.stats);
  }
  if (data.manual && typeof data.manual === 'object') out.manual = data.manual;
  return out;
}

export function createStore(storage) {
  let data;
  try {
    data = normalize(JSON.parse(storage.getItem(KEY) || 'null'));
  } catch {
    data = empty();
  }
  const save = () => storage.setItem(KEY, JSON.stringify(data));
  return {
    get settings() {
      return { ...data.settings };
    },
    setSetting(key, value) {
      if (!(key in DEFAULT_SETTINGS)) throw new Error('unknown setting ' + key);
      data.settings[key] = value;
      save();
    },
    snapshots() {
      return data.snapshots.slice();
    },
    latest() {
      return data.snapshots.length ? data.snapshots[data.snapshots.length - 1] : null;
    },
    addSnapshot(exp, source, now = Date.now()) {
      const same = data.snapshots.find(s => s.export.time === exp.time && JSON.stringify(s.export.stats) === JSON.stringify(exp.stats));
      if (same) return { added: false, snapshot: same };
      const snapshot = { id: String(now), saved: now, source, export: exp };
      data.snapshots.push(snapshot);
      data.snapshots.sort((a, b) => (a.export.time || 0) - (b.export.time || 0) || a.saved - b.saved);
      save();
      return { added: true, snapshot };
    },
    removeSnapshot(id) {
      data.snapshots = data.snapshots.filter(s => s.id !== id);
      save();
    },
    manual() {
      return JSON.parse(JSON.stringify(data.manual));
    },
    setManual(key, value) {
      if (value === null || value === undefined) delete data.manual[key];
      else data.manual[key] = value;
      save();
    },
    backup() {
      return JSON.stringify({ app: 'obelisk-tracker', ...data });
    },
    restore(text) {
      const parsed = JSON.parse(text);
      if (!parsed || parsed.app !== 'obelisk-tracker') throw new Error('not-backup');
      if (parsed.format > FORMAT) throw new Error('newer-format');
      data = normalize(parsed);
      save();
    },
  };
}

export function memoryStorage() {
  const map = new Map();
  return {
    getItem: k => (map.has(k) ? map.get(k) : null),
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: k => map.delete(k),
  };
}
