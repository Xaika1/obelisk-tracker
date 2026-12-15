import re

TABLE_START = re.compile(r'^\{\|(.*)$')
ID_ATTR = re.compile(r'\bid\s*=\s*"([^"]+)"')
COLSPAN = re.compile(r'colspan\s*=\s*"?(\d+)')


def strip_markup(text):
    text = re.sub(r'<ref[^>]*/>', '', text)
    text = re.sub(r'<ref[^>]*>.*?</ref>', '', text, flags=re.S)
    text = re.sub(r'\[\[File:[^\]]*\]\]', '', text)
    text = re.sub(r'\[\[(?:[^|\]]*\|)?([^\]]*)\]\]', r'\1', text)
    text = re.sub(r"'''?", '', text)
    text = re.sub(r'<br\s*/?>', '\n', text)
    text = re.sub(r'<[^>]+>', '', text)
    return text.strip()


def _cells(line, sep):
    parts = line.split(sep)
    out = []
    for part in parts:
        if '|' in part and not part.strip().startswith('[[') and '[[' not in part.split('|', 1)[0]:
            attr, _, value = part.partition('|')
            if '=' in attr and '{{' not in attr:
                part = value
        out.append(part.strip())
    return out


def parse_tables(wikitext):
    tables = {}
    order = []
    current = None
    row = None
    for raw in wikitext.splitlines():
        line = raw.rstrip()
        start = TABLE_START.match(line)
        if start:
            found = ID_ATTR.search(start.group(1))
            current = {'id': found.group(1) if found else None, 'header': [], 'rows': []}
            row = None
            continue
        if current is None:
            continue
        if line.startswith('|}'):
            if row is not None:
                current['rows'].append(row)
            key = current['id'] or 'table%d' % len(order)
            tables[key] = current
            order.append(key)
            current = None
            row = None
            continue
        if line.startswith('|-'):
            if row is not None:
                current['rows'].append(row)
            row = []
            continue
        if line.startswith('|+'):
            continue
        if line.startswith('!'):
            head = re.sub(r'<ref[^>]*/>|<ref[^>]*>.*?</ref>', '', line[1:])
            for cell in head.replace('||', '!!').split('!!'):
                span = COLSPAN.search(cell)
                attr, bar, value = cell.partition('|')
                text = value if bar and '=' in attr and '[[' not in attr else cell
                current['header'].extend([strip_markup(text)] * (int(span.group(1)) if span else 1))
            continue
        if line.startswith('|'):
            if row is None:
                row = []
            row.extend(_cells(line[1:], '||'))
            continue
        if row:
            row[-1] = row[-1] + '\n' + line
    return tables


def records(table):
    header = table['header']
    out = []
    for row in table['rows']:
        if not row:
            continue
        rec = {}
        for i, name in enumerate(header):
            rec[name] = row[i] if i < len(row) else ''
        out.append(rec)
    return out


def table_records(wikitext, table_id):
    tables = parse_tables(wikitext)
    if table_id not in tables:
        raise KeyError(table_id)
    return records(tables[table_id])
