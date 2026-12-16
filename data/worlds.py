import json
import os
import re


STATUE = {'built': 1, 'gilded': 2, 'plat': 3}

PLAN = [
    {
        'world': 1,
        'focus': [
            ('Бомбы в мастерской и Battery Bomb из магазина', 'Bombs in the Workshop and the Battery Bomb from the Store'),
            ('Испытания: всегда берите нижнюю награду в списке', 'Challenges: always buy the bottom reward in the list'),
            ('Питомцы — покупать сразу, как откроются', 'Pets: buy them as soon as they unlock'),
            ('Жилы и статуи в Construct (с обелиска 19)', 'Veins and statues in Construct (from obelisk 19)'),
            ('Сначала золотить карты руд, потом слитков', 'Gild ore cards first, then bar cards'),
        ],
        'before': [
            {'id': 'w1-statues', 'kind': 'statues', 'set': 'set1', 'min': 'built', 'ru': 'Все 9 статуй мира 1 построены', 'en': 'All 9 World 1 statues built', 'src': 'guide'},
            {'id': 'w1-challenges', 'kind': 'manual', 'ru': '39 испытаний пройдено', 'en': '39 challenges done', 'src': 'guide'},
            {'id': 'w1-obelisk', 'kind': 'obelisk', 'min': 19, 'ru': 'Обелиск 19', 'en': 'Obelisk 19', 'src': 'guide'},
            {'id': 'w1-penguin', 'kind': 'level', 'section': 'pets', 'name': 'Penguin', 'min': 1, 'ru': 'Питомец Penguin (больше слитков)', 'en': 'Penguin pet (more bars)', 'src': 'guide'},
            {'id': 'w1-guzzler', 'kind': 'level', 'section': 'skills', 'name': 'Gasoline Guzzler', 'min': 'cap', 'ru': 'Навык Gasoline Guzzler', 'en': 'Gasoline Guzzler skill', 'src': 'guide'},
            {'id': 'w1-coal', 'kind': 'manual', 'ru': 'Генератор 16 и все улучшения угля', 'en': 'Generator 16 and all coal upgrades', 'src': 'guide'},
        ],
        'later': [
            ('Позолотить статуи проще уже в мире 2: там контракты и прокачки дают больше жил', 'Gilding statues is easier in World 2: its contracts and upgrades give more veins'),
        ],
    },
    {
        'world': 2,
        'focus': [
            ('Позолотить все 9 статуй мира 1', 'Gild all 9 World 1 statues'),
            ('Питомцы до 8-го (Totem)', 'Pets up to the 8th (Totem)'),
            ('Звездочёт: Taurus, Gemini, Virgo, Scorpio, затем 12-я звезда', 'Stargazing: Taurus, Gemini, Virgo, Scorpio, then the 12th star'),
            ('Археология: сначала все улучшения, потом Dionysus', 'Archaeology: all upgrades first, then Dionysus'),
            ('Платина статуй мира 1, затем рыбалка', 'Platinize World 1 statues, then fishing'),
        ],
        'before': [
            {'id': 'w2-plat', 'kind': 'statues', 'set': 'set1', 'min': 'plat', 'ru': 'Все 9 статуй мира 1 — платина', 'en': 'All 9 World 1 statues platinized', 'src': 'game'},
            {'id': 'w2-challenges', 'kind': 'manual', 'ru': '68 испытаний (Extreme 19)', 'en': '68 challenges (Extreme 19)', 'src': 'game'},
            {'id': 'w2-pisces', 'kind': 'level', 'section': 'stars', 'name': 'Pisces', 'min': 4, 'ru': 'Звезда Pisces 4', 'en': 'Pisces star 4', 'src': 'game'},
            {'id': 'w2-elixir', 'kind': 'field', 'key': 'elixir_fuel_grade', 'min': 25, 'ru': 'Дрон Elixir, грейд 25', 'en': 'Elixir drone grade 25', 'src': 'game'},
            {'id': 'w2-generator', 'kind': 'manual', 'ru': 'Генератор топлива 20', 'en': 'Fuel generator 20', 'src': 'game'},
            {'id': 'w2-totem', 'kind': 'level', 'section': 'pets', 'name': 'Totem', 'min': 1, 'ru': 'Питомец Totem (8-й)', 'en': 'Totem pet (8th)', 'src': 'guide'},
            {'id': 'w2-dionysus', 'kind': 'level', 'section': 'idols', 'name': 'Dionysus', 'min': 'cap', 'ru': 'Идол Dionysus на максимуме', 'en': 'Dionysus idol maxed', 'src': 'guide'},
        ],
        'later': [
            ('Рыбалку можно продолжить и в мире 3', 'Fishing can go on in World 3'),
            ('В мире 3 игра идёт на 30% медленнее, пока не снят штраф (объявления рыбалки)', 'World 3 runs 30% slower until the debuff is removed (fishing notices)'),
        ],
    },
    {
        'world': 3,
        'focus': [
            ('Рыбалка, археология и звездочёт — параллельно', 'Fishing, archaeology and stargazing in parallel'),
            ('Снять штраф скорости мира 3 в объявлениях рыбалки', 'Remove the World 3 speed debuff in fishing notices'),
            ('Статуи мира 3: построить, позолотить, платина', 'World 3 statues: build, gild, platinize'),
            ('Подношение Cthulhu 2 — четвёртый дрон', 'Cthulhu tribute 2 — the 4th drone'),
            ('Чёрная дыра и звёзды', 'Black hole and stars'),
        ],
        'before': [
            {'id': 'w3-blackhole', 'kind': 'field', 'key': 'black_hole_level', 'min': 14, 'ru': 'Чёрная дыра 14', 'en': 'Black hole 14', 'src': 'game'},
            {'id': 'w3-butterfly', 'kind': 'level', 'section': 'pets', 'name': 'Butterfly', 'min': 5, 'ru': 'Питомец Butterfly 5', 'en': 'Butterfly pet 5', 'src': 'game'},
            {'id': 'w3-generator', 'kind': 'manual', 'ru': 'Генератор топлива 30', 'en': 'Fuel generator 30', 'src': 'game'},
            {'id': 'w3-inflegend', 'kind': 'manual', 'ru': 'Первые 4 Infernal-карты легендарных рыб', 'en': 'First 4 infernal legendary fish cards', 'src': 'game'},
            {'id': 'w3-tributes', 'kind': 'manual', 'ru': '9 подношений второго уровня рыбалки', 'en': '9 tier 2 fishing tributes', 'src': 'game'},
            {'id': 'w3-drones', 'kind': 'field', 'key': 'drone_count', 'min': 4, 'ru': 'Четвёртый дрон', 'en': 'Fourth drone', 'src': 'guide'},
            {'id': 'w3-plat', 'kind': 'statues', 'set': 'set2', 'min': 'plat', 'ru': 'Все 9 статуй мира 3 — платина', 'en': 'All 9 World 3 statues platinized', 'src': 'guide'},
        ],
        'later': [
            ('В мире 4 скорость игры −80%: открывать рано не стоит', 'World 4 has −80% game speed: do not open it early'),
            ('Не хватает гемов — возвращайтесь в мир 3', 'Short on gems — go back to World 3'),
        ],
    },
    {
        'world': 4,
        'focus': [
            ('Задания мира снимают штраф скорости', 'World quests reduce the speed debuff'),
            ('Сначала этажи 115 и 121', 'Floors 115 and 121 first'),
            ('Дроны Chain, Veinseeker, Void и Prism для руды и жил', 'Chain, Veinseeker, Void and Prism drones for ore and veins'),
            ('Гемы фармить в мире 3, не в мире 4', 'Farm gems in World 3, not in World 4'),
        ],
        'before': [],
        'later': [
            ('Этажи после 120 — примерно с обелиска 70', 'Floors past 120 — around obelisk 70'),
        ],
    },
]


def _read(root, *parts):
    with open(os.path.join(root, *parts), encoding='utf-8') as f:
        return f.read()


def _short(text):
    m = re.search(r'\{\{ShortNum\|([\d.]+)\|(\w*)\}\}', text)
    if m:
        return m.group(1) + m.group(2)
    m = re.search(r'\{\{Gems\|(\d+)\}\}', text)
    return m.group(1) if m else None


def monuments(root):
    try:
        text = json.loads(_read(root, 'parsed', 'Construct.json'))['wikitext']
    except FileNotFoundError:
        return {}
    text = text[text.find('==Monuments=='):]
    out = {}
    for block in re.split(r'\n\|-', text.split('=== Recommendations')[0]):
        m = re.search(r'\|\s*World (\d)\s*\|\|', block)
        if not m:
            continue
        gems = re.search(r'\{\{Gems\|(\d+)\}\}', block)
        veins = [{'count': n + u, 'name': name} for n, u, name in re.findall(r'\{\{ShortNum\|([\d.]+)\|(\w*)\}\}\s*\{\{Sprite\|([^|}]+)', block)]
        out[int(m.group(1))] = {'gems': int(gems.group(1)) if gems else None, 'veins': veins}
    return out


def _resolve(cond, sections):
    if cond['kind'] != 'level':
        return cond
    sec = next((s for s in sections if s['id'] == cond['section']), None)
    item = next((i for i in sec['items'] if i['name'] == cond['name']), None) if sec else None
    if item is None:
        return dict(cond, kind='manual')
    out = dict(cond, array=sec['array'], index=item['index'])
    if out['min'] == 'cap':
        out['min'] = item.get('cap') or 1
    return out


def build(root, sections):
    opens = monuments(root)
    plan = []
    for w in PLAN:
        before = []
        for c in w['before']:
            c = _resolve(dict(c), sections)
            if c['kind'] == 'statues':
                c['min'] = STATUE[c['min']]
            before.append(c)
        plan.append({
            'world': w['world'],
            'focus': [{'ru': ru, 'en': en} for ru, en in w['focus']],
            'before': before,
            'later': [{'ru': ru, 'en': en} for ru, en in w['later']],
            'opens': opens.get(w['world']),
        })
    return plan
