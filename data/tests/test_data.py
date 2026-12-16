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


class ProgressTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
        cls.game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))
        cls.fixture = collect.collect(os.path.join(HERE, 'wiki'), cls.schema)

    def test_every_array_covered_or_skipped(self):
        arrays = {k for k, v in self.schema['fields'].items() if v['kind'] == 'levels'}
        for data in (self.game, self.fixture):
            covered = [s['array'] for s in data['progress']['sections']]
            skipped = set(data['progress']['skipped'])
            self.assertEqual(len(covered), len(set(covered)))
            self.assertFalse(set(covered) & skipped)
            self.assertEqual(set(covered) | skipped, arrays)

    def test_items_inside_arrays(self):
        for section in self.game['progress']['sections']:
            length = self.schema['fields'][section['array']]['length']
            indices = [i['index'] for i in section['items']]
            self.assertEqual(len(indices), len(set(indices)), section['id'])
            self.assertTrue(all(0 <= i < length for i in indices), section['id'])
            self.assertTrue(all(i['name'] for i in section['items']), section['id'])

    def test_known_mappings(self):
        by = {s['id']: s for s in self.fixture['progress']['sections']}
        challenges = by['challenges']['items']
        self.assertEqual(len(challenges), 52)
        self.assertEqual(challenges[0]['name'], 'Bar Upgrade Costs')
        self.assertEqual([c['tier'] for c in challenges].count('divine'), 25)
        workshop = {i['index']: i for i in by['workshop']['items']}
        self.assertEqual(workshop[18]['name'], 'Morph Chance')
        self.assertEqual(workshop[18]['world'], 3)
        self.assertTrue(by['workshop']['grows'])
        self.assertEqual(by['fishcards']['items'][0]['name'], 'Guppy')
        self.assertEqual(by['pets']['items'][8]['name'], 'Happy-Bot')
        self.assertEqual(by['petquestskins']['items'][0]['name'], 'Steel Scuttler')

    def test_missing_pages_give_empty_sections(self):
        import tempfile
        with tempfile.TemporaryDirectory() as root:
            self.assertEqual(collect.progress.build(root, self.schema)['sections'], [])


class TrackersTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
        cls.game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))
        cls.fixture = collect.collect(os.path.join(HERE, 'wiki'), cls.schema)

    def test_directions(self):
        for data in (self.game, self.fixture):
            dirs = data['trackers']['directions']
            self.assertEqual([d['id'] for d in dirs], ['damage', 'gems', 'ore', 'modes', 'obelisk'])
            for d in dirs:
                for f in d['fields']:
                    self.assertIn(f['key'], self.schema['fields'])
                for sid in d['sections']:
                    self.assertIn(sid, [s['id'] for s in data['progress']['sections']])

    def test_gem_path(self):
        path = self.fixture['trackers']['gemPath']
        self.assertEqual([p['what'] for p in path], ['Lucky Strikes', 'Permanent Drone', 'Bigger', 'Unknown Skill'])
        self.assertEqual(path[0]['obelisk'], [0, 17])
        self.assertEqual(path[0]['gems'], 250)
        self.assertEqual(path[0]['skill'], 0)
        self.assertEqual(path[1]['where'], 'Gem Unlock')
        self.assertEqual(path[1]['gems'], 1000)
        self.assertEqual(path[1]['note'], 'See the sheet first')
        self.assertNotIn('skill', path[1])
        self.assertEqual(path[2]['skill'], 1)
        self.assertIsNone(path[3]['gems'])
        self.assertNotIn('skill', path[3])
        self.assertGreater(len(self.game['trackers']['gemPath']), 30)

    def test_stats_from_wiki(self):
        by = {s['id']: s for s in self.fixture['progress']['sections']}
        skills = {i['index']: i for i in by['skills']['items']}
        self.assertEqual([s['stat'] for s in skills[0]['stats']], ['Pickaxe Crit Chance', 'Pickaxe Crit Damage'])
        self.assertEqual(skills[1]['stats'][0]['effect'], '+25%')
        self.assertNotIn('stats', skills[2])
        workshop = {i['index']: i for i in by['workshop']['items']}
        self.assertIn('stats', workshop[18])

    def test_missing_pages(self):
        import tempfile
        import trackers
        with tempfile.TemporaryDirectory() as root:
            self.assertEqual(trackers.build(root, [])['gemPath'], [])
            self.assertEqual(trackers.stat_sources(root), {})
            trackers.link_skills([{'where': 'Skill', 'what': 'X'}], [])


class WorldsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = load(os.path.join(ROOT, 'web', 'data', 'exportstats.schema.json'))
        cls.fixture = collect.collect(os.path.join(HERE, 'wiki'), cls.schema)

    def test_monuments(self):
        import worlds
        m = worlds.monuments(os.path.join(HERE, 'wiki'))
        self.assertEqual(sorted(m), [2, 3, 4])
        self.assertEqual(m[2]['gems'], 2000)
        self.assertEqual([v['name'] for v in m[3]['veins']], ['Valley Vein', 'Jungle Vein', 'Volcano Vein'])
        self.assertEqual(m[4]['veins'][0]['count'], '1q')

    def test_plan_references_resolve(self):
        plan = self.fixture['worldPlan']
        self.assertEqual([w['world'] for w in plan], [1, 2, 3, 4])
        for w in plan:
            for c in w['before']:
                self.assertIn(c['kind'], ('statues', 'obelisk', 'field', 'level', 'manual'))
                if c['kind'] == 'level':
                    self.assertIn('index', c)
                    self.assertIsInstance(c['min'], int)
                if c['kind'] == 'statues':
                    self.assertIn(c['min'], (1, 2, 3))
        by = {c['id']: c for c in plan[1]['before']}
        self.assertEqual(by['w2-pisces']['index'], 11)
        self.assertEqual(by['w2-dionysus']['min'], 5)

    def test_unknown_names_become_manual(self):
        import worlds
        c = worlds._resolve({'kind': 'level', 'section': 'pets', 'name': 'Nobody', 'min': 1}, [])
        self.assertEqual(c['kind'], 'manual')
        import tempfile
        with tempfile.TemporaryDirectory() as root:
            self.assertEqual(worlds.monuments(root), {})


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
            for section in self.game['progress']['sections']:
                for item in section['items']:
                    level = stats[section['array']][item['index']]
                    if level and item.get('obelisk'):
                        self.assertLessEqual(item['obelisk'], stats['obelisk_level'], (name, item['name']))
                    if level and item.get('world'):
                        self.assertLessEqual(item['world'], top, (name, item['name']))
                    if level and 'cap' in item and not section['grows']:
                        self.assertLessEqual(level, item['cap'], (name, item['name']))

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
            self.assertEqual([p for p in schema.check(spec, load(os.path.join(REAL_EXPORTS, f))) if not p.startswith('grown ')], [], f)

    def test_real_levels_within_fixed_caps(self):
        game = load(os.path.join(ROOT, 'web', 'data', 'game.json'))
        for f in [f for f in os.listdir(REAL_EXPORTS) if f.endswith('.json')]:
            stats = load(os.path.join(REAL_EXPORTS, f))['stats']
            for section in game['progress']['sections']:
                if section['grows']:
                    continue
                for item in section['items']:
                    if 'cap' in item:
                        self.assertLessEqual(stats[section['array']][item['index']], item['cap'], (f, section['id'], item['name']))


if __name__ == '__main__':
    unittest.main()
