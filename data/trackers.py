import json
import os
import re

import wikitable

PCT, X, NUM, INT, SEC = 'pct', 'x', 'num', 'int', 'sec'

DIRECTIONS = [
    {
        'id': 'damage',
        'icon': 'up-pickaxe-damage',
        'match': r'damage|crit|attack speed|pickaxe radius|bomb capacity|increase bomb|bomb recharge|chain bomb|demolition|block bonker|infinity scaling|megabomb|charges',
        'exclude': r'archaeology|plenty|transmuter',
        'sections': [],
        'fields': [
            ('pickaxe_damage', NUM, 'Урон кирки', 'Pickaxe damage'),
            ('pickaxe_attack_speed_per_second', NUM, 'Ударов в секунду', 'Hits per second'),
            ('pickaxe_crit_chance', PCT, 'Шанс крита', 'Crit chance'),
            ('pickaxe_crit_damage', X, 'Урон крита', 'Crit damage'),
            ('pickaxe_super_crit_chance', PCT, 'Шанс Super-крита', 'Super crit chance'),
            ('pickaxe_super_crit_damage', X, 'Урон Super-крита', 'Super crit damage'),
            ('pickaxe_ultra_crit_chance', PCT, 'Шанс Ultra-крита', 'Ultra crit chance'),
            ('pickaxe_ultra_crit_damage', X, 'Урон Ultra-крита', 'Ultra crit damage'),
            ('pickaxe_omega_crit_chance', PCT, 'Шанс Omega-крита', 'Omega crit chance'),
            ('pickaxe_omega_crit_damage', X, 'Урон Omega-крита', 'Omega crit damage'),
            ('pickaxe_radius_percent', PCT, 'Радиус кирки', 'Pickaxe radius'),
            ('bomb_damage', NUM, 'Урон бомб', 'Bomb damage'),
            ('bomb_crit_chance', PCT, 'Шанс крита бомб', 'Bomb crit chance'),
            ('bomb_crit_damage', X, 'Урон крита бомб', 'Bomb crit damage'),
            ('bomb_capacity', NUM, 'Запас бомб', 'Bomb capacity'),
            ('drone_damage_percent', PCT, 'Урон дронов', 'Drone damage'),
        ],
    },
    {
        'id': 'gems',
        'icon': 'res-gem',
        'match': r'freebie|gem|lootbug|stonks|chest|offline',
        'exclude': r'gemini',
        'sections': [],
        'fields': [
            ('freebie_cooldown_seconds', SEC, 'Freebie раз в', 'Freebie every'),
            ('freebie_gems_bonus', INT, 'Бонус гемов Freebie', 'Freebie gem bonus'),
            ('freebie_5x_chance', PCT, 'Шанс Freebie ×5', 'Freebie ×5 chance'),
            ('freebie_refresh_chance', PCT, 'Шанс повторного Freebie', 'Freebie refresh chance'),
            ('freebie_bank_cap', INT, 'Запас Freebie', 'Freebie bank'),
            ('lootbug_spawn_rate', X, 'Появление Lootbug', 'Lootbug spawn rate'),
            ('lootbug_loot_multi', X, 'Добыча с Lootbug', 'Lootbug loot'),
            ('lootbug_gem_cost_reduction', INT, 'Скидка гемов на Lootbug', 'Lootbug gem discount'),
            ('stonks_chance', PCT, 'Шанс Stonks', 'Stonks chance'),
            ('chest_double_chance', PCT, 'Шанс двойного сундука', 'Double chest chance'),
            ('chest_items_bonus', INT, 'Бонус предметов в сундуках', 'Chest item bonus'),
        ],
    },
    {
        'id': 'ore',
        'icon': 'ore-tin',
        'match': r'\bores?\b|sell|income|vein|floor (chance|multi)|floor multiplier|portal|morph|turns ores gold|craft|\bbar\b|plenty|transmuter|ores per',
        'exclude': r'fish|notice|dock',
        'sections': [],
        'fields': [
            ('ores_per_screen', INT, 'Руды на экране', 'Ores per screen'),
            ('multi_rock_chance', PCT, 'Шанс мультикамня', 'Multi rock chance'),
            ('ore_sell_price_multi', X, 'Цена продажи руды', 'Ore sell price'),
            ('ore_income_multi', X, 'Доход с руды', 'Ore income'),
            ('vein_income_multi', X, 'Доход с жил', 'Vein income'),
            ('vein_spawn_rate_multi', X, 'Появление жил', 'Vein spawn rate'),
            ('vein_researched_array', INT, 'Изучено жил', 'Veins researched'),
            ('golden_ore_chance', PCT, 'Шанс золотой руды', 'Golden ore chance'),
            ('golden_floor_chance', PCT, 'Шанс золотого этажа', 'Golden floor chance'),
            ('golden_floor_multi', X, 'Множитель золотого этажа', 'Golden floor multi'),
            ('rainbow_floor_chance', PCT, 'Шанс радужного этажа', 'Rainbow floor chance'),
            ('rainbow_floor_multi', X, 'Множитель радужного этажа', 'Rainbow floor multi'),
            ('galactic_floor_chance', PCT, 'Шанс галактического этажа', 'Galactic floor chance'),
            ('void_portal_multi', X, 'Множитель портала', 'Void portal multi'),
            ('double_craft_chance', PCT, 'Шанс двойной плавки', 'Double craft chance'),
            ('bar_output_multi', X, 'Выход слитков', 'Bar output'),
        ],
    },
    {
        'id': 'modes',
        'icon': 'menu-fishing',
        'match': None,
        'exclude': None,
        'sections': ['fishing', 'enhance', 'notices', 'tributes', 'legendarycards', 'fishcards', 'stars', 'stargazing', 'superstars', 'pets', 'petquests', 'idols', 'drones', 'dronelevels', 'challenges'],
        'fields': [
            ('fishing_rod_power', NUM, 'Сила удочки', 'Rod power'),
            ('fishing_income_multi', X, 'Доход рыбалки', 'Fishing income'),
            ('star_spawn_rate', X, 'Появление звёзд', 'Star spawn rate'),
            ('all_star_multi', X, 'Множитель звёзд', 'All star multi'),
            ('pet_levelup_chance_multi', X, 'Шанс уровня питомцев', 'Pet level-up chance'),
            ('drone_count', INT, 'Дронов', 'Drones'),
            ('lootfrogs_caught', INT, 'Поймано лягушек', 'Lootfrogs caught'),
            ('game_speed_multi', X, 'Скорость игры', 'Game speed'),
        ],
    },
    {
        'id': 'obelisk',
        'icon': 'obelisk',
        'match': r'prestige|\bexp\b|experience|obelisk|completionist|floor clear|speed mod',
        'exclude': None,
        'sections': [],
        'fields': [
            ('obelisk_level', INT, 'Уровень обелиска', 'Obelisk level'),
            ('worlds_unlocked', INT, 'Открыто миров', 'Worlds unlocked'),
            ('black_hole_level', INT, 'Уровень чёрной дыры', 'Black hole level'),
            ('prestige_point_multi', X, 'Очки престижа', 'Prestige points'),
            ('experience_multi', X, 'Опыт', 'Experience'),
            ('xp_level_cap', INT, 'Предел уровня', 'Level cap'),
            ('floor_clear_requirement_multi', X, 'Требование для этажа', 'Floor clear requirement'),
            ('obelisk_cooldown_multi', X, 'Перезарядка обелиска', 'Obelisk cooldown'),
        ],
    },
]


def _read(root, *parts):
    with open(os.path.join(root, *parts), encoding='utf-8') as f:
        return f.read()


def stat_sources(root):
    try:
        rows = json.loads(_read(root, 'buckets', 'statsource.json'))
    except FileNotFoundError:
        return {}
    out = {}
    for r in rows:
        m = re.match(r'(\w+)\[(\d+)\]', r.get('json') or '')
        if not m:
            continue
        stats = [s for s in (r.get('stat') or []) if s]
        effects = r.get('effect') or []
        out[(m.group(1), int(m.group(2)))] = [
            {'stat': s, 'effect': effects[i] if i < len(effects) else ''} for i, s in enumerate(stats)
        ]
    return out


def _range(title):
    nums = [int(n) for n in re.findall(r'\d+', title)]
    if not nums:
        return None
    return [nums[0], nums[1] if len(nums) > 1 else nums[0]]


def _gems(text):
    m = re.match(r'\s*([\d,]+)', text or '')
    return int(m.group(1).replace(',', '')) if m else None


def _note(text):
    text = re.sub(r'\[https?://\S+ ([^\]]+)\]', r'\1', text or '')
    return re.sub(r'\s+', ' ', wikitable.strip_markup(text)).strip()


def _key(name):
    name = re.sub(r'\(.*?\)', '', name)
    return re.sub(r'[^a-z0-9]+', '', name.lower().replace('’', "'"))


def link_skills(path, sections):
    skills = next((s for s in sections if s['id'] == 'skills'), None)
    if not skills:
        return
    names = {_key(i['name']): i['index'] for i in skills['items']}
    for step in path:
        if 'skill' in step['where'].lower():
            key = _key(step['what'])
            index = names.get(key)
            if index is None:
                close = [v for k, v in names.items() if key and k.startswith(key)]
                index = close[0] if len(close) == 1 else None
            if index is not None:
                step['skill'] = index


def gem_path(root):
    try:
        text = json.loads(_read(root, 'parsed', 'Guides_Gem Spending Guide.json'))['wikitext']
    except FileNotFoundError:
        return []
    out = []
    parts = re.split(r'^===\s*([^=]+?)\s*===\s*$', text, flags=re.M)
    for title, body in zip(parts[1::2], parts[2::2]):
        span = _range(title) if 'obelisk' in title.lower() else None
        if not span:
            continue
        for table in wikitable.parse_tables(body).values():
            for r in wikitable.records(table):
                what = wikitable.strip_markup(r.get('What', '')).strip()
                where = wikitable.strip_markup(r.get('Where', '')).replace('\n', ' ').strip()
                if not what or not re.search(r'[A-Za-z]', where):
                    continue
                out.append({
                    'obelisk': span,
                    'where': re.sub(r'\s+', ' ', where),
                    'what': re.sub(r'\s+', ' ', what),
                    'gems': _gems(wikitable.strip_markup(r.get('Gems', ''))),
                    'note': _note(r.get('Notes', '')),
                })
    return out


def item_stats(sections, sources):
    for sec in sections:
        for item in sec['items']:
            found = sources.get((sec['array'], item['index']))
            if found:
                item['stats'] = found


def build(root, sections):
    item_stats(sections, stat_sources(root))
    directions = []
    for d in DIRECTIONS:
        directions.append({
            'id': d['id'],
            'icon': d['icon'],
            'match': d['match'],
            'exclude': d['exclude'],
            'sections': d['sections'],
            'fields': [{'key': k, 'fmt': f, 'ru': ru, 'en': en} for k, f, ru, en in d['fields']],
        })
    path = gem_path(root)
    link_skills(path, sections)
    return {'directions': directions, 'gemPath': path}
