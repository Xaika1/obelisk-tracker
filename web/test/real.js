import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const web = dirname(dirname(fileURLToPath(import.meta.url)));
const load = p => JSON.parse(readFileSync(p, 'utf8'));

export const dir = process.env.OBELISK_EXPORTS || join(web, '..', '..', 'exports');

if (!existsSync(dir)) throw new Error(`no exports in ${dir}: set OBELISK_EXPORTS`);

export const files = readdirSync(dir).filter(f => f.endsWith('.json')).sort();

if (!files.length) throw new Error(`no exports in ${dir}`);

const all = files.map(f => ({ file: f, text: readFileSync(join(dir, f), 'utf8') }))
  .map(x => ({ ...x, data: JSON.parse(x.text) }))
  .sort((a, b) => (a.data.time || 0) - (b.data.time || 0));

export const clone = o => JSON.parse(JSON.stringify(o));

export const exportsList = () => all.map(x => clone(x.data));

export const texts = () => all.map(x => ({ file: x.file, text: x.text }));

export const first = () => clone(all[0].data);

export const latest = () => clone(all[all.length - 1].data);

export const stats = () => latest().stats;

export function early() {
  const s = stats();
  for (const [k, v] of Object.entries(s)) {
    if (Array.isArray(v)) s[k] = v.map(() => 0);
    else if (/^statue_\d+_set\d$/.test(k)) s[k] = 0;
  }
  s.worlds_unlocked = 1;
  s.obelisk_level = 3;
  s.current_floor = 6;
  return s;
}

export function allWorlds() {
  return { ...stats(), worlds_unlocked: 4 };
}

export const game = load(join(web, 'data', 'game.json'));
