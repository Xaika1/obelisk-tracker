import difflib
import html
import json
import os
import re

PAGES = {
    'workshop': ['Workshop_Costs'],
    'fishing': ['Fishing_Fishing Upgrade Costs'],
    'enhance': ['Fishing_Enhance Upgrade Costs'],
    'notices': ['Fishing_Notice Upgrade Costs'],
    'stars': ['Stargazing'],
    'stargazing': ['Stargazing'],
    'superstars': ['Stargazing'],
}
SKIP_CURRENCIES = {'Gold'}
MIN_SCORE = 0.6

TABLE = re.compile(r'<table class="wikitable[^"]*">\s*<caption>(.*?)</caption>(.*?)</table>', re.S)
ROW = re.compile(r'<tr>(.*?)</tr>', re.S)
CELL = re.compile(r'<t([hd])[^>]*>(.*?)</t[hd]>', re.S)
DATA = re.compile(r'<data value="([^"]+)">.*?</data>(.*)', re.S)
TAG = re.compile(r'<[^>]+>')


def text(s):
    return re.sub(r'\s+', ' ', html.unescape(TAG.sub(' ', s))).strip()


def norm(name):
    s = html.unescape(name).lower().replace('&', ' and ')
    s = re.sub(r'unlocked|unlock|upgrade|\bmulti\b|multiplier|chance|amount|max|\+\d+', ' ', s)
    return ' '.join(re.findall(r'[a-z0-9]+', s))


def parse_tables(page_html):
    out = []
    for m in TABLE.finditer(page_html):
        caption = text(m.group(1))
        rows = ROW.findall(m.group(2))
        if not rows:
            continue
        header = [text(c) for kind, c in CELL.findall(rows[0]) if kind == 'h']
        if 'Level' not in header or not any(h.endswith('Cost') or h == 'Cost' for h in header):
            continue
        starts = [i for i, h in enumerate(header) if h == 'Level']
        width = (starts[1] - starts[0]) if len(starts) > 1 else len(header)
        levels = {}
        for row in rows[1:]:
            cells = [c for kind, c in CELL.findall(row) if kind == 'd']
            for s in range(0, len(cells), width):
                block = cells[s:s + width]
                if not block:
                    continue
                lv = text(block[0])
                if not lv.isdigit():
                    continue
                costs = []
                for cell in block[1:]:
                    d = DATA.match(cell.strip())
                    if not d:
                        continue
                    try:
                        value = float(d.group(1))
                    except ValueError:
                        continue
                    currency = text(d.group(2)) or (header[1][:-5].strip() if header[1].endswith(' Cost') else '')
                    costs.append((value, currency))
                if costs:
                    levels[int(lv)] = costs
        if levels:
            out.append({'caption': caption, 'levels': levels})
    return out


def score(a, b):
    x, y = norm(a), norm(b)
    if not x or not y:
        return 0.0
    if x == y:
        return 1.0
    return difflib.SequenceMatcher(None, x, y).ratio()


def align(items, tables, used=None):
    used = set() if used is None else used
    out = {}
    for item in items:
        best = None
        for i, t in enumerate(tables):
            if i in used:
                continue
            s = score(item['name'], t['caption'])
            if s >= MIN_SCORE and (best is None or s > best[0] + 1e-9):
                best = (s, i)
        if best:
            used.add(best[1])
            out[item['index']] = tables[best[1]]
    return out


def pack(table, cap, currencies):
    levels = []
    top = max(table['levels'])
    for lv in range(1, min(cap, top) + 1 if cap else top + 1):
        row = []
        for value, cur in table['levels'].get(lv, []):
            if cur in SKIP_CURRENCIES:
                continue
            if cur not in currencies:
                currencies.append(cur)
            row.append('%s:%d' % (fmt(value), currencies.index(cur)))
        levels.append(' '.join(row))
    return levels


def fmt(value):
    return ('%d' % value) if value == int(value) and abs(value) < 1e15 else ('%.10g' % value)


def unpack(row):
    out = []
    for part in row.split():
        v, c = part.split(':')
        out.append((float(v), int(c)))
    return out


def page_html(root, name):
    path = os.path.join(root, 'parsed', name + '.json')
    if not os.path.exists(path):
        return ''
    with open(path, encoding='utf-8') as f:
        return json.load(f).get('text', '')


def skill_flags(skill_rows):
    out = {}
    for s in skill_rows:
        try:
            idx = int(s.get('json_index'))
            cost = float(s.get('cost') or 0)
        except ValueError:
            continue
        out[idx] = {
            'cost': cost,
            'advice': s.get('recommended') == 'true' or s.get('wikirecommended') == 'true',
        }
    return out


def build(root, sections, skill_rows):
    currencies = []
    by_section = {}
    unmatched = {}
    cache = {}
    used = {}
    for sec in sections:
        pages = PAGES.get(sec['id'])
        if not pages:
            continue
        key = tuple(pages)
        if key not in cache:
            cache[key] = [t for p in pages for t in parse_tables(page_html(root, p))]
        tables = cache[key]
        items = [i for i in sec['items'] if i.get('cap')]
        got = align(items, tables, used.setdefault(key, set()))
        if not got:
            continue
        by_section[sec['id']] = {str(idx): pack(t, next(i['cap'] for i in items if i['index'] == idx), currencies) for idx, t in got.items()}
        missed = [i['name'] for i in items if i['index'] not in got]
        if missed:
            unmatched[sec['id']] = missed
    flags = skill_flags(skill_rows)
    if flags:
        sp = 'Skill Points'
        if sp not in currencies:
            currencies.append(sp)
        by_section['skills'] = {str(i): ['%s:%d' % (fmt(f['cost']), currencies.index(sp))] for i, f in flags.items() if f['cost'] > 0}
    advice = {'skills': sorted(i for i, f in flags.items() if f['advice'])}
    return {'currencies': currencies, 'sections': by_section, 'advice': advice, 'unmatched': unmatched}
