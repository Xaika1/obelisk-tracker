import json
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

PROFILES = {
    'start': {'worlds': 1, 'floor': 6, 'obelisk': 3, 'progress': 0.05},
    'world2': {'worlds': 2, 'floor': 50, 'obelisk': 30, 'progress': 0.35},
    'world2-late': {'worlds': 2, 'floor': 70, 'obelisk': 42, 'progress': 0.5},
    'world3': {'worlds': 3, 'floor': 88, 'obelisk': 55, 'progress': 0.7},
    'world4': {'worlds': 4, 'floor': 115, 'obelisk': 72, 'progress': 0.9},
}

ANCHORS = ('worlds_unlocked', 'current_floor', 'obelisk_level', 'world_4_quest_progress', 'skill_tree_nodes_array')


def load(path):
    with open(path, encoding='utf-8') as f:
        return json.load(f)


def value(kind, p, rng):
    if kind == 'flag':
        return rng.random() < p
    if kind == 'chance':
        return round(rng.uniform(0, 100) * p, 2) if rng.random() < 0.3 + p else 0.0
    if kind == 'multiplier':
        return round(1 + rng.uniform(0, 10) * p * p * 10, 4)
    if kind == 'fraction':
        return round(1 - rng.uniform(0.1, 0.6) * p, 4)
    if kind == 'count':
        return float(int(rng.uniform(0, 30) * p))
    return round(10 ** (1 + 18 * p * rng.uniform(0.5, 1)), 2)


def levels(length, p, rng, top):
    opened = int(round(length * p))
    out = []
    for i in range(length):
        out.append(float(rng.randint(1, max(1, int(top * p)))) if i < opened else 0.0)
    return out


def skill_levels(skills, length, obelisk, p, rng):
    out = [0.0] * length
    for s in skills:
        i = int(s['json_index'])
        need = int(s['obeliskreq'] or 0)
        if i < length and need <= obelisk and rng.random() < 0.4 + p * 0.6:
            out[i] = float(s['base_cap'] or 1)
    return out


def section_levels(section, length, prof, p, rng):
    out = [0.0] * length
    for item in section['items']:
        if item.get('obelisk', 0) > prof['obelisk'] or item.get('world', 1) > prof['worlds']:
            continue
        if rng.random() >= 0.3 + p * 0.7:
            continue
        cap = item.get('cap')
        top = cap if cap is not None else 10
        if section['grows'] and cap is not None:
            top = cap + int(10 * p)
        out[item['index']] = float(rng.randint(1, max(1, top)))
    return out


def generate(name, schema, game, seed=None):
    prof = PROFILES[name]
    rng = random.Random(seed if seed is not None else name)
    p = prof['progress']
    stats = {}
    for key, spec in sorted(schema['fields'].items()):
        if spec['kind'] == 'levels':
            stats[key] = levels(spec['length'], p, rng, 40)
        else:
            stats[key] = value(spec['kind'], p, rng)
    stats['worlds_unlocked'] = float(prof['worlds'])
    stats['current_floor'] = float(prof['floor'])
    stats['obelisk_level'] = float(prof['obelisk'])
    stats['world_4_quest_progress'] = 0.0 if prof['worlds'] < 3 else float(int(10 * p))
    length = schema['fields']['skill_tree_nodes_array']['length']
    stats['skill_tree_nodes_array'] = skill_levels(game['skills'], length, prof['obelisk'], p, rng)
    for section in game.get('progress', {}).get('sections', []):
        stats[section['array']] = section_levels(section, schema['fields'][section['array']]['length'], prof, p, rng)
    return {'stats': stats, 'time': 46000.0, 'version': schema['version'], 'synthetic': name}


def main(argv):
    out = argv[1] if len(argv) > 1 else os.path.join(HERE, 'fixtures', 'exports')
    schema = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
    game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))
    os.makedirs(out, exist_ok=True)
    for name in PROFILES:
        with open(os.path.join(out, name + '.json'), 'w', encoding='utf-8') as f:
            json.dump(generate(name, schema, game), f, indent=1, sort_keys=True)
    print('profiles', len(PROFILES), '->', out)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
