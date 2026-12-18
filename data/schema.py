import json
import re
import sys

LOW_MULTI = re.compile(r'cost|reduction|cooldown|requirement')


def kind(key, value):
    if isinstance(value, bool):
        return 'flag'
    if isinstance(value, list):
        return 'levels'
    if key.endswith('_chance'):
        return 'chance'
    if re.search(r'multi|multiplier', key):
        return 'fraction' if LOW_MULTI.search(key) else 'multiplier'
    if re.search(r'_level$|_eaten$|_caught$|_count$|_used$|^statue_|_cap|_increase|_grade$|_array$|worlds_unlocked|_floor$|_progress$', key):
        return 'count'
    return 'amount'


def build(export):
    stats = export['stats']
    fields = {}
    for key in sorted(stats):
        value = stats[key]
        entry = {'kind': kind(key, value)}
        if isinstance(value, list):
            entry['length'] = len(value)
        fields[key] = entry
    return {'version': export.get('version'), 'fields': fields}


def _version(v):
    return [int(x) if x.isdigit() else 0 for x in str(v or '').lstrip('v').split('.')]


def check(schema, export):
    problems = []
    older = bool(export.get('version') and schema.get('version') and _version(export['version']) < _version(schema['version']))
    stats = export.get('stats', {})
    fields = schema['fields']
    for key in fields:
        if key not in stats:
            problems.append('missing ' + key)
    for key, value in stats.items():
        spec = fields.get(key)
        if spec is None:
            problems.append('unknown ' + key)
            continue
        if spec['kind'] == 'flag' and not isinstance(value, bool):
            problems.append('type ' + key)
        elif spec['kind'] == 'levels':
            if not isinstance(value, list):
                problems.append('type ' + key)
            elif len(value) > spec['length']:
                problems.append('grown %s %d>%d' % (key, len(value), spec['length']))
            elif len(value) < spec['length']:
                problems.append('%s %s %d<%d' % ('older' if older else 'length', key, len(value), spec['length']))
        elif spec['kind'] not in ('flag', 'levels') and (isinstance(value, bool) or not isinstance(value, (int, float))):
            problems.append('type ' + key)
    return problems


def main(argv):
    if len(argv) != 3:
        print('usage: schema.py <exportstats.json> <out.schema.json>', file=sys.stderr)
        return 2
    with open(argv[1], encoding='utf-8') as f:
        schema = build(json.load(f))
    with open(argv[2], 'w', encoding='utf-8') as f:
        json.dump(schema, f, indent=1, sort_keys=True)
    print('fields', len(schema['fields']), 'version', schema['version'])
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
