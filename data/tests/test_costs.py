import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.dirname(HERE)
ROOT = os.path.dirname(DATA)
sys.path.insert(0, DATA)

import costs

CELL = '<td><data value="{v}">{v}</data> <span><span><img src="x.png"/></span> {c}</span></td>'


def table(caption, header, rows):
    head = ''.join('<th>%s</th>' % h for h in header)
    body = ''.join('<tr>%s</tr>' % ''.join(r) for r in rows)
    return '<table class="wikitable lighttable">\n<caption>%s\n</caption>\n<tbody><tr>%s</tr>%s</tbody></table>' % (caption, head, body)


PAGE = '\n'.join([
    table('Pickaxe Damage', ['Level', 'Copper Bar Cost', 'Gold Cost'], [
        ['<td>1</td>', CELL.format(v=50, c='Copper Bar'), CELL.format(v=9, c='Gold')],
        ['<td>2</td>', CELL.format(v=65, c='Copper Bar'), CELL.format(v=9, c='Gold')],
    ]),
    table('Fishing Rod', ['Level', 'Guppy Cost', 'Level', 'Guppy Cost'], [
        ['<td>1</td>', CELL.format(v=10, c='Guppy'), '<td>3</td>', CELL.format(v=30, c='Bass')],
        ['<td>2</td>', CELL.format(v=20, c='Guppy')],
    ]),
    table('Bomb of Plenty&#160;!', ['Level', 'Cost'], [['<td>1</td>', CELL.format(v='2.5e+27', c='Tin Bar')]]),
    '<table class="wikitable"><caption>Calculator</caption><tbody><tr><th>Points</th></tr></tbody></table>',
])


class CostsTest(unittest.TestCase):
    def test_parse_tables_reads_levels_and_column_blocks(self):
        t = costs.parse_tables(PAGE)
        self.assertEqual([x['caption'] for x in t], ['Pickaxe Damage', 'Fishing Rod', 'Bomb of Plenty !'])
        self.assertEqual(t[0]['levels'][2], [(65.0, 'Copper Bar'), (9.0, 'Gold')])
        self.assertEqual(t[1]['levels'], {1: [(10.0, 'Guppy')], 2: [(20.0, 'Guppy')], 3: [(30.0, 'Bass')]})
        self.assertEqual(t[2]['levels'][1], [(2.5e27, 'Tin Bar')])

    def test_align_matches_similar_names_once(self):
        tables = costs.parse_tables(PAGE)
        items = [
            {'index': 0, 'name': 'Bomb of Plenty Unlocked!', 'cap': 1},
            {'index': 1, 'name': 'Pickaxe Damage', 'cap': 2},
            {'index': 2, 'name': 'Pickaxe Damage', 'cap': 2},
            {'index': 3, 'name': 'Something Else Entirely', 'cap': 2},
        ]
        got = costs.align(items, tables)
        self.assertEqual(got[0]['caption'], 'Bomb of Plenty !')
        self.assertEqual(got[1]['caption'], 'Pickaxe Damage')
        self.assertNotIn(2, got)
        self.assertNotIn(3, got)

    def test_pack_drops_gold_and_respects_cap(self):
        cur = []
        t = costs.parse_tables(PAGE)
        self.assertEqual(costs.pack(t[0], 1, cur), ['50:0'])
        self.assertEqual(costs.pack(t[1], 5, cur), ['10:1', '20:1', '30:2'])
        self.assertEqual(cur, ['Copper Bar', 'Guppy', 'Bass'])
        self.assertEqual(costs.pack(t[2], 1, cur), ['2.5e+27:3'])
        self.assertEqual(costs.unpack('2.5e+27:3 50:0'), [(2.5e27, 3), (50.0, 0)])

    def test_skills_get_point_costs_and_advice(self):
        rows = [
            {'json_index': '0', 'cost': '1', 'recommended': 'false', 'wikirecommended': 'false'},
            {'json_index': '1', 'cost': '3', 'recommended': 'true', 'wikirecommended': 'false'},
            {'json_index': 'x', 'cost': '3'},
        ]
        r = costs.build(os.path.join(HERE, 'wiki'), [], rows)
        sp = r['currencies'].index('Skill Points')
        self.assertEqual(r['sections']['skills'], {'0': ['1:%d' % sp], '1': ['3:%d' % sp]})
        self.assertEqual(r['advice'], {'skills': [1]})

    def test_game_json_costs_cover_sections(self):
        with open(os.path.join(ROOT, 'web', 'data', 'game.json'), encoding='utf-8') as f:
            game = json.load(f)
        c = game['costs']
        self.assertEqual(c['unmatched'], {})
        self.assertNotIn('Gold', c['currencies'])
        secs = {s['id']: s for s in game['progress']['sections']}
        for sid in ('workshop', 'stars', 'stargazing', 'superstars', 'fishing', 'enhance', 'notices', 'skills'):
            self.assertIn(sid, c['sections'], sid)
            for idx, levels in c['sections'][sid].items():
                item = next(i for i in secs[sid]['items'] if i['index'] == int(idx))
                self.assertLessEqual(len(levels), item['cap'] or 1, (sid, item['name']))
                for row in levels:
                    for v, cur in costs.unpack(row):
                        self.assertGreater(v, 0)
                        self.assertLess(cur, len(c['currencies']))
        ss = c['sections']['superstars']
        self.assertEqual(c['currencies'][costs.unpack(ss['14'][0])[0][1]], 'Super Star')


if __name__ == '__main__':
    unittest.main()
