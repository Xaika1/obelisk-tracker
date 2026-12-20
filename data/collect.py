import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wikitable
import progress
import trackers
import worlds as world_plan
import costs as upgrade_costs

SCHEMA = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'web', 'data', 'exportstats.schema.json')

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


ODDS_COLUMNS = (('standard', 'drop_odds', 'drop'), ('polychrome', 'poly_drop_odds', 'poly_drop'), ('infernal', 'infernal_drop_odds', 'infernal_drop'))


def _odds_value(text):
    text = (text or '').strip()
    if not text or ':' in text:
        return None
    try:
        return float(text)
    except ValueError:
        return None


def card_odds(root):
    out = {}
    try:
        text = user_page(root, 'User_Painezor_Cards_data')
    except FileNotFoundError:
        text = ''
    for r in wikitable.table_records(text, 'cards-odds') if text else []:
        odds = {}
        for rank, col, how in ODDS_COLUMNS:
            value = _odds_value(r.get(col))
            if value is not None:
                odds[rank] = value
            if wikitable.strip_markup(r.get(how, '')):
                odds.setdefault('how', wikitable.strip_markup(r[how]))
        if odds:
            out[canon(wikitable.strip_markup(r['name']))] = odds
    try:
        fish = json.loads(read(root, 'buckets', 'card_odds.json'))
    except FileNotFoundError:
        fish = []
    for r in fish:
        odds = {}
        for tier, value in zip(r.get('tier', []), r.get('odds', [])):
            odds[{'Base': 'standard'}.get(tier, tier.lower())] = float(value)
        req = r.get('requirement') or []
        if req:
            odds['how'] = req[0]
        out[canon(r['name'])] = odds
    return out


def card_categories(root):
    try:
        text = user_page(root, 'User_Painezor_Cards_data')
    except FileNotFoundError:
        return {}
    out = {}
    for r in wikitable.table_records(text, 'cards-categories'):
        name = r['name'].strip()
        key = next((c for c in CARD_CATEGORIES if c in (name, name + 's', name + 'es')), None)
        how = wikitable.strip_markup(r.get('drop', ''))
        if key and how:
            out[key] = {'how': how}
    return out


IN_GAME_BEFORE = {'Bombs': [('Veinmorpher Bomb', 'Founders Bomb')]}


def game_order(category, names):
    names = list(names)
    for card, before in IN_GAME_BEFORE.get(category, []):
        if card in names and before in names:
            names.remove(card)
            names.insert(names.index(before), card)
    return names


def cards(root, ore_list, zone_list):
    ore_world = {o['name']: o['world'] for o in ore_list}
    zone_world = {z['name']: z['world'] for z in zone_list}
    odds = card_odds(root)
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
        names = game_order(category, dict.fromkeys(list(costs) + list(effects)))
        out[category] = [{
            'name': n,
            'world': card_world(category, n, ore_world, zone_world),
            'gild': costs.get(n, {}),
            'effects': effects.get(n, {}),
            'odds': odds.get(n, odds.get(re.sub(r'\s+(Ore|Bar|Vein|Card)$', '', n), {})),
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


def collect(root, schema=None):
    if schema is None:
        with open(SCHEMA, encoding='utf-8') as f:
            schema = json.load(f)
    zone_list = zones(root)
    world_list = worlds(zone_list)
    ore_list = ores(root, world_list)
    card_map = cards(root, ore_list, zone_list)
    prog = progress.build(root, schema)
    skill_rows = skills(root)
    return {
        'source': SOURCE,
        'worlds': world_list,
        'zones': zone_list,
        'ores': ore_list,
        'cards': card_map,
        'cardCategories': card_categories(root),
        'skills': skill_rows,
        'gaps': gaps(card_map),
        'progress': prog,
        'trackers': trackers.build(root, prog['sections']),
        'worldPlan': world_plan.build(root, prog['sections']),
        'costs': upgrade_costs.build(root, prog['sections'], skill_rows),
    }


def main(argv):
    if len(argv) != 3:
        print('usage: collect.py <wiki/_data> <out.json>', file=sys.stderr)
        return 2
    data = collect(argv[1])
    with open(argv[2], 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=1, sort_keys=True)
    counts = {k: len(v) for k, v in data['cards'].items()}
    print('worlds', len(data['worlds']), 'ores', len(data['ores']), 'cards', counts, 'skills', len(data['skills']), 'sections', len(data['progress']['sections']), 'gaps', len(data['gaps']))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
