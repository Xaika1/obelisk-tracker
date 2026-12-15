import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wikitable

SOURCE = {
    'site': 'https://shminer.miraheze.org',
    'license': 'CC BY-NC-SA 4.0',
}

SUFFIX = {
    'k': 3, 'm': 6, 'b': 9, 't': 12, 'q': 15, 'qi': 18, 'sx': 21, 'sp': 24,
    'oc': 27, 'no': 30, 'dc': 33, 'udc': 36, 'ddc': 39, 'tdc': 42, 'qadc': 45,
    'qidc': 48, 'sxdc': 51,
}

CARD_CATEGORIES = [
    'Ores', 'Bars', 'Bombs', 'Misc', 'Stars', 'Pets', 'Drones', 'Veins',
    'Archaeology', 'Essences', 'Orbs', 'Runes', 'Spells', 'Fish', 'Legendary Fish',
]

RANKS = ['standard', 'gilded', 'polychrome', 'infernal']

ALIASES = {
    'Bomb Bear Drone': 'Bear Drone',
    'Happybot': 'Happy-Bot',
}


def canon(name):
    name = re.sub(r'\s+', ' ', name).strip()
    return ALIASES.get(name, name)


def short_num(text):
    text = text.strip()
    m = re.fullmatch(r'\{\{ShortNum\|([\d.]+)(?:\|(\w*))?\}\}', text, flags=re.I)
    if m:
        unit = (m.group(2) or '0').lower()
        exp = SUFFIX[unit] if unit in SUFFIX else int(unit)
        return float(m.group(1)) * 10 ** exp
    m = re.fullmatch(r'[\d.,]+(?:e[+-]?\d+)?', text, flags=re.I)
    if m:
        return float(text.replace(',', ''))
    return None


def parse_floors(text):
    m = re.fullmatch(r'\s*(\d+)\s*(?:-\s*(\d+))?\s*', text)
    if not m:
        return None
    lo = int(m.group(1))
    return [lo, int(m.group(2) or lo)]


def read(root, *parts):
    with open(os.path.join(root, *parts), encoding='utf-8') as f:
        return f.read()


def page_text(root, name):
    return json.loads(read(root, 'parsed', name + '.json'))['wikitext']


def user_page(root, name):
    return read(root, 'userdata', name + '.txt')


def zones(root):
    out = []
    for r in wikitable.table_records(user_page(root, 'User_Painezor_Veins_data'), 'zones'):
        out.append({
            'name': r['name'],
            'world': int(r['world']),
            'floors': [int(r['min_floor']), int(r['max_floor'])],
        })
    return out


def worlds(zone_list):
    by = {}
    for z in zone_list:
        w = by.setdefault(z['world'], [z['floors'][0], z['floors'][1]])
        w[0] = min(w[0], z['floors'][0])
        w[1] = max(w[1], z['floors'][1])
    return [{'world': n, 'floors': by[n]} for n in sorted(by)]


def world_of_floor(world_list, floor):
    for w in world_list:
        if w['floors'][0] <= floor <= w['floors'][1]:
            return w['world']
    return None


def ores(root, world_list):
    out = []
    for r in wikitable.table_records(user_page(root, 'User_Painezor_Ores_Data'), 'ore'):
        floors = parse_floors(r['Floors'])
        out.append({
            'name': r['Ore'].strip(),
            'floors': floors,
            'world': world_of_floor(world_list, floors[0]) if floors else None,
            'effect': wikitable.strip_markup(r.get('Effect', '')) or None,
        })
    return out


def _first_table(text):
    tables = wikitable.parse_tables(text)
    return wikitable.records(next(iter(tables.values())))


def card_costs(root, category):
    out = {}
    for r in _first_table(page_text(root, 'Cards_Card Costs_' + category)):
        name = wikitable.strip_markup(r.get('Card', ''))
        if not name:
            continue
        cost = {}
        for key, col in (('gold', 'Gold'), ('pp', 'PP'), ('gems', 'Gems')):
            value = short_num(re.sub(r'\s*\|\}\s*$', '', r.get(col, '')))
            if value is not None:
                cost[key] = value
        out[canon(name)] = cost
    return out


def card_effects(root, category):
    out = {}
    for r in _first_table(page_text(root, 'Cards_Card Effects_' + category)):
        name = wikitable.strip_markup(r.get('Card', ''))
        if not name:
            continue
        effects = {}
        for rank, col in zip(RANKS, ('Standard', 'Gilded', 'Polychrome', 'Infernal')):
            value = wikitable.strip_markup(r.get(col, ''))
            if value:
                effects[rank] = value
        out[canon(name)] = effects
    return out


def card_world(category, name, ore_world, zone_world):
    if category in ('Ores', 'Bars'):
        base = re.sub(r'\s+(Ore|Bar)$', '', name)
        return ore_world.get(base)
    if category == 'Veins':
        return zone_world.get(re.sub(r'\s+Vein$', '', name))
    m = re.fullmatch(r'World (\d+)', name)
    if category == 'Misc' and m:
        return int(m.group(1))
    return None


def cards(root, ore_list, zone_list):
    ore_world = {o['name']: o['world'] for o in ore_list}
    zone_world = {z['name']: z['world'] for z in zone_list}
    out = {}
    for category in CARD_CATEGORIES:
        try:
            costs = card_costs(root, category)
        except FileNotFoundError:
            costs = {}
        try:
            effects = card_effects(root, category)
        except FileNotFoundError:
            effects = {}
        names = list(dict.fromkeys(list(costs) + list(effects)))
        out[category] = [{
            'name': n,
            'world': card_world(category, n, ore_world, zone_world),
            'gild': costs.get(n, {}),
            'effects': effects.get(n, {}),
        } for n in names]
    return out


def gaps(card_map):
    out = []
    for category, items in card_map.items():
        for item in items:
            if not item['gild']:
                out.append({'what': 'card-gild', 'category': category, 'name': item['name']})
            if 'standard' not in item['effects']:
                out.append({'what': 'card-effects', 'category': category, 'name': item['name']})
    return out


def skills(root):
    out = []
    for r in wikitable.table_records(user_page(root, 'User_Painezor_Data_Skills'), 'skills'):
        item = {k: wikitable.strip_markup(v) for k, v in r.items()}
        out.append(item)
    return out


def collect(root):
    zone_list = zones(root)
    world_list = worlds(zone_list)
    ore_list = ores(root, world_list)
    card_map = cards(root, ore_list, zone_list)
    return {
        'source': SOURCE,
        'worlds': world_list,
        'zones': zone_list,
        'ores': ore_list,
        'cards': card_map,
        'skills': skills(root),
        'gaps': gaps(card_map),
    }


def main(argv):
    if len(argv) != 3:
        print('usage: collect.py <wiki/_data> <out.json>', file=sys.stderr)
        return 2
    data = collect(argv[1])
    with open(argv[2], 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=1, sort_keys=True)
    counts = {k: len(v) for k, v in data['cards'].items()}
    print('worlds', len(data['worlds']), 'ores', len(data['ores']), 'cards', counts, 'skills', len(data['skills']), 'gaps', len(data['gaps']))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
