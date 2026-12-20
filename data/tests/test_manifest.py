import datetime
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import manifest


class ManifestTest(unittest.TestCase):
    def test_repo_manifest_matches_files(self):
        self.assertEqual(manifest.problems(), [])

    def test_manifest_shape(self):
        m = manifest.read()
        self.assertEqual(m['format'], manifest.FORMAT)
        self.assertEqual(sorted(m['files']), sorted(manifest.FILES))
        datetime.datetime.strptime(m['updated'], '%Y-%m-%dT%H:%M:%SZ')

    def test_build_keeps_stamp_when_nothing_changed_and_moves_it_otherwise(self):
        tmp = tempfile.mkdtemp()
        try:
            for rel in list(manifest.FILES.values()) + [manifest.MANIFEST]:
                os.makedirs(os.path.join(tmp, os.path.dirname(rel)), exist_ok=True)
                shutil.copy(os.path.join(manifest.ROOT, rel), os.path.join(tmp, rel))
            old = manifest.read(tmp)
            later = datetime.datetime(2030, 1, 2, 3, 4, 5, tzinfo=datetime.timezone.utc)
            self.assertIs(manifest.build(tmp, now=later, old=old), old)
            with open(os.path.join(tmp, manifest.FILES['cards.bin']), 'ab') as f:
                f.write(b'x')
            self.assertEqual(manifest.problems(tmp), ['stale cards.bin'])
            m = manifest.build(tmp, now=later, old=old)
            self.assertEqual(m['updated'], '2030-01-02T03:04:05Z')
            self.assertNotEqual(m['files']['cards.bin'], old['files']['cards.bin'])
            schema_path = os.path.join(tmp, manifest.FILES['exportstats.schema.json'])
            with open(schema_path, encoding='utf-8') as f:
                schema = json.load(f)
            schema['version'] = 'v9.9.9'
            with open(schema_path, 'w', encoding='utf-8') as f:
                json.dump(schema, f)
            self.assertIn('game %s != v9.9.9' % old['game'], manifest.problems(tmp))
        finally:
            shutil.rmtree(tmp)

    def test_missing_manifest(self):
        tmp = tempfile.mkdtemp()
        try:
            self.assertEqual(manifest.problems(tmp), ['no manifest'])
        finally:
            shutil.rmtree(tmp)


if __name__ == '__main__':
    unittest.main()
