import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.dirname(HERE)
ROOT = os.path.dirname(DATA)
sys.path.insert(0, DATA)

import collect
import schema
import synth
import wikitable

REAL_EXPORTS = os.environ.get('OBELISK_EXPORTS', os.path.join(os.path.dirname(ROOT), 'exports'))


def load(path):
    with open(path, encoding='utf-8') as f:
        return json.load(f)


class WikitableTest(unittest.TestCase):
    def test_header_colspan_and_cells(self):
        text = '{| class="x" id="t"\n! colspan="2" | Card !! Gold<ref>a</ref>\n|-\n| [[File:A.png|32px]] || Tin || {{ShortNum|25|m}}\n|}'
        rows = wikitable.table_records(text, 't')
        self.assertEqual(rows, [{'Card': 'Tin', 'Gold': '{{ShortNum|25|m}}'}])

    def test_short_num(self):
        self.assertEqual(collect.short_num('{{ShortNum|2.5|t}}'), 2.5e12)
        self.assertEqual(collect.short_num('{{ShortNum|50|0}}'), 50)
        self.assertEqual(collect.short_num('{{ShortNum|1|qi}}'), 1e18)
        self.assertIsNone(collect.short_num('?'))


class CollectTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = collect.collect(os.path.join(HERE, 'wiki'))

    def test_worlds(self):
        self.assertEqual([w['world'] for w in self.data['worlds']], [1, 2, 3, 4])
        self.assertEqual(self.data['worlds'][1]['floors'], [43, 72])

    def test_ore_world(self):
        ores = {o['name']: o for o in self.data['ores']}
        self.assertEqual(ores['Tin']['world'], 1)
        self.assertEqual(ores['Lapis']['world'], 2)
        self.assertEqual(ores['Omeletite']['world'], 3)
        self.assertTrue(all(o['world'] for o in self.data['ores']))

    def test_cards(self):
        tin = self.data['cards']['Ores'][0]
        self.assertEqual(tin['name'], 'Tin Ore')
        self.assertEqual(tin['world'], 1)
        self.assertEqual(tin['gild'], {'gold': 25e6, 'pp': 250e3, 'gems': 50})
        self.assertIn('standard', tin['effects'])

    def test_committed_game_json(self):
        game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))
        self.assertEqual(len(game['worlds']), 4)
        self.assertGreater(len(game['ores']), 80)
        for category, items in game['cards'].items():
            self.assertTrue(items, category)
        self.assertEqual(game['source']['license'], 'CC BY-NC-SA 4.0')


class SynthTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
        cls.game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))

    def test_all_profiles_match_schema(self):
        for name in synth.PROFILES:
            export = synth.generate(name, self.schema, self.game)
            self.assertEqual(schema.check(self.schema, export), [], name)

    def test_deterministic(self):
        a = synth.generate('world2', self.schema, self.game)
        b = synth.generate('world2', self.schema, self.game)
        self.assertEqual(a, b)

    def test_consistent_with_wiki(self):
        worlds = {w['world']: w['floors'] for w in self.game['worlds']}
        for name, prof in synth.PROFILES.items():
            stats = synth.generate(name, self.schema, self.game)['stats']
            top = int(stats['worlds_unlocked'])
            self.assertLessEqual(stats['current_floor'], worlds[top][1], name)
            for s in self.game['skills']:
                level = stats['skill_tree_nodes_array'][int(s['json_index'])]
                if level:
                    self.assertLessEqual(int(s['obeliskreq'] or 0), stats['obelisk_level'], name)
                    self.assertLessEqual(level, int(s['base_cap']), name)

    def test_committed_fixtures_up_to_date(self):
        folder = os.path.join(DATA, 'fixtures', 'exports')
        for name in synth.PROFILES:
            self.assertEqual(load(os.path.join(folder, name + '.json')), synth.generate(name, self.schema, self.game), name)


@unittest.skipUnless(os.path.isdir(REAL_EXPORTS), 'нет локальных выгрузок')
class RealExportTest(unittest.TestCase):
    def test_real_exports_match_schema(self):
        spec = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
        files = [f for f in os.listdir(REAL_EXPORTS) if f.endswith('.json')]
        self.assertTrue(files)
        for f in files:
            self.assertEqual(schema.check(spec, load(os.path.join(REAL_EXPORTS, f))), [], f)


if __name__ == '__main__':
    unittest.main()
