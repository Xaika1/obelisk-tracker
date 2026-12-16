import json
import os
import re

import wikitable

SKIPPED = {
    'regular_upgrades_array': 'reset',
    'contracts_array': 'reset',
    'gem_upgrades_array': 'order',
    'stickers_array': 'order',
    'relics_array': 'counts',
    'item_uptime_array': 'uptime',
    'lootbug_and_elixir_uptime_array': 'uptime',
}

OPENS_AT = {
    'skills': 4, 'challenges': 10, 'pets': 17, 'petquests': 17, 'petskins': 17, 'petquestskins': 17,
    'stars': 23, 'stargazing': 23, 'superstars': 23, 'idols': 30,
    'fishing': 37, 'enhance': 37, 'notices': 37, 'tributes': 37, 'legendarycards': 37, 'fishcards': 37,
}

CHALLENGE_TIERS = (('regular', 'Regular='), ('extreme', 'Extreme='), ('divine', 'Divine='))


def _user(root, name):
    with open(os.path.join(root, 'userdata', name + '.txt'), encoding='utf-8') as f:
        return f.read()


def _parsed(root, name):
    with open(os.path.join(root, 'parsed', name + '.json'), encoding='utf-8') as f:
        return json.load(f)['wikitext']


def _bucket(root, name):
    with open(os.path.join(root, 'buckets', name + '.json'), encoding='utf-8') as f:
        return json.load(f)


def _int(text):
    m = re.match(r'\s*(\d+)', str(text or ''))
    return int(m.group(1)) if m else None


def _item(index, name, cap=None, obelisk=None, world=None):
    out = {'index': index, 'name': wikitable.strip_markup(name).strip()}
    if cap is not None:
        out['cap'] = cap
    if obelisk:
        out['obelisk'] = obelisk
    if world:
        out['world'] = world
    return out


def _rows(text, table, name='source_id', cap='base_cap', obelisk=None, fixed_cap=None):
    out = []
    for i, r in enumerate(wikitable.table_records(text, table)):
        index = _int(r.get('json_index'))
        out.append(_item(i if index is None else index, r.get(name) or r.get('source_id', ''),
                         fixed_cap if fixed_cap is not None else _int(r.get(cap)),
                         _int(r.get(obelisk)) if obelisk else None))
    return out


def skills(root):
    return _rows(_user(root, 'User_Painezor_Data_Skills'), 'skills', obelisk='obeliskreq')


def workshop(root):
    out = []
    for m in re.finditer(r'\{\{Workshop\|([^{}]*(?:\{\{[^{}]*\}\}[^{}]*)*)\}\}', _user(root, 'User_Painezor_Workshop')):
        fields = dict(p.split('=', 1) for p in re.split(r'\|(?![^{]*\}\})', m.group(1)) if '=' in p)
        out.append(_item(_int(fields.get('json')), fields.get('name', ''), _int(fields.get('cap')),
                         _int(fields.get('obelisk')), _int(fields.get('world'))))
    return out


def challenges(root):
    text = _parsed(root, 'Challenges')
    text = text[text.index('==Challenge Rewards=='):]
    out = []
    for tier, marker in CHALLENGE_TIERS:
        part = text[text.index(marker):]
        body = part[part.index('{|'):part.index('|}') + 2]
        for line in re.split(r'\n\|-[ \t]*\n', body)[1:]:
            cells = [c.strip() for c in re.split(r'\s*\|\|\s*', line.strip().lstrip('|').split('\n|}')[0])]
            if len(cells) < 4:
                continue
            out.append(_item(len(out), cells[1].replace('<br />', ' / ').replace('<br>', ' / '), _int(cells[3])))
            out[-1]['tier'] = tier
    return out


def fish(root):
    return [_item(int(r['json_index']), r['name'], 4) for r in sorted(_bucket(root, 'fish'), key=lambda r: int(r['json_index']))]


def sources(root):
    stars = _user(root, 'User_Painezor_Stargazing_data')
    pets = _user(root, 'User_Painezor_Pets_Data')
    fishing = _user(root, 'User_Painezor_Fishing_data')
    drones = _user(root, 'User_Painezor_Drones_data')
    arch = _user(root, 'User_Painezor_Archaeology_data')
    pet_rows = _rows(pets, 'pets', obelisk='unlock_obelisk')
    skins = wikitable.table_records(pets, 'pet_skins')
    plain = [s for s in skins if not s['source_id'].endswith('QuestSkin')]
    quest = [s for s in skins if s['source_id'].endswith('QuestSkin')]
    legendary = _rows(fishing, 'legendary_fish')
    drone_rows = _rows(drones, 'drones', obelisk='unlock_level')
    return {
        'skill_tree_nodes_array': ('skills', 'menu-skill-tree', False, skills(root)),
        'workshop_array': ('workshop', 'menu-workshop', True, workshop(root)),
        'challenge_upgrades_array': ('challenges', 'menu-challenges', False, challenges(root)),
        'stars_star_level_array': ('stars', 'menu-stargazing', True, _rows(stars, 'stars')),
        'stars_regular_upgrades_array': ('stargazing', 'menu-stargazing', False, _rows(stars, 'stargazing_upgrades', name='name')),
        'stars_super_star_upgrades_array': ('superstars', 'menu-stargazing', False, _rows(stars, 'super_star_upgrades', name='name')),
        'pet_array': ('pets', 'menu-pets', True, pet_rows),
        'pet_quest_array': ('petquests', 'menu-pets', False, [dict(p, cap=11) for p in pet_rows]),
        'pet_skin_set_a_array': ('petskins', 'menu-pets', False, [_item(i, s['name'], 1) for i, s in enumerate(plain)]),
        'pet_skin_set_b_array': ('petquestskins', 'menu-pets', False, [_item(i, s['name'], 1) for i, s in enumerate(quest)]),
        'fishing_upgrades_array': ('fishing', 'menu-fishing', False, _rows(fishing, 'fishing_upgrades', name='name')),
        'fishing_enhance_array': ('enhance', 'menu-fishing', False, _rows(fishing, 'enhance', name='name')),
        'fishing_notices_array': ('notices', 'menu-fishing', False, _rows(fishing, 'notices', name='name')),
        'fishing_legendary_tribute_levels_array': ('tributes', 'menu-fishing', False, [dict(x, cap=3) for x in legendary]),
        'fishing_legendary_card_levels_array': ('legendarycards', 'menu-cards', False, [dict(x, cap=4) for x in legendary]),
        'fishing_regular_card_array': ('fishcards', 'menu-cards', False, fish(root)),
        'drones_suit_owned_array': ('drones', 'menu-drones', False, [dict(d, cap=1) for d in drone_rows]),
        'drones_suit_level_array': ('dronelevels', 'menu-drones', True, [{k: v for k, v in d.items() if k != 'cap'} for d in drone_rows]),
        'idols_array': ('idols', 'menu-archaeology', False, _rows(arch, 'arch_idols')),
    }


def sections(root, schema):
    lengths = {k: v['length'] for k, v in schema['fields'].items() if v['kind'] == 'levels'}
    out = []
    for array, (sid, icon, grows, items) in sources(root).items():
        length = lengths.get(array)
        if length is None:
            continue
        items = sorted((dict(i) for i in items if i['index'] is not None and i['index'] < length), key=lambda i: i['index'])
        opens = OPENS_AT.get(sid)
        for i in items:
            if opens and i.get('obelisk', 0) < opens:
                i['obelisk'] = opens
        out.append({'id': sid, 'array': array, 'icon': icon, 'grows': grows, 'obelisk': opens or 0, 'items': items})
    return out


def build(root, schema):
    try:
        found = sections(root, schema)
    except (FileNotFoundError, ValueError):
        found = []
    return {'sections': found, 'skipped': {k: v for k, v in SKIPPED.items()}}
