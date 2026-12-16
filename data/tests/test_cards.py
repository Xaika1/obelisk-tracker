import json
import os
import struct
import sys
import tempfile
import unittest
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.dirname(HERE)
ROOT = os.path.dirname(DATA)
sys.path.insert(0, DATA)

import cardart
import png


def raw(width, height, depth, color, rows, palette=b'', alpha=b''):
    def chunk(kind, body):
        return struct.pack('>I', len(body)) + kind + body + struct.pack('>I', zlib.crc32(kind + body) & 0xffffffff)

    out = png.SIGNATURE + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, depth, color, 0, 0, 0))
    if palette:
        out += chunk(b'PLTE', palette)
    if alpha:
        out += chunk(b'tRNS', alpha)
    return out + chunk(b'IDAT', zlib.compress(b''.join(rows))) + chunk(b'IEND', b'')


class PngTest(unittest.TestCase):
    def test_roundtrip_rgba(self):
        px = [(x * 40, y * 50, 7, 255 if x else 0) for y in range(3) for x in range(4)]
        self.assertEqual(png.decode(png.encode(4, 3, px)), (4, 3, px))

    def test_filters(self):
        rows = [b'\x01' + bytes([10, 20, 30, 5, 5, 5]), b'\x02' + bytes([1, 1, 1, 1, 1, 1]),
                b'\x03' + bytes([2, 2, 2, 2, 2, 2]), b'\x04' + bytes([3, 3, 3, 3, 3, 3])]
        _, _, px = png.decode(raw(2, 4, 8, 2, rows))
        self.assertEqual(px[0][:3], (10, 20, 30))
        self.assertEqual(px[1][:3], (15, 25, 35))
        self.assertEqual(px[2][:3], (11, 21, 31))
        self.assertEqual(px[3][:3], (16, 26, 36))
        self.assertEqual(px[4][:3], (7, 12, 17))
        self.assertEqual(px[5][:3], (13, 21, 28))
        self.assertEqual(px[6][:3], (10, 15, 20))
        with self.assertRaises(ValueError):
            png.decode(raw(1, 1, 8, 2, [b'\x09\x00\x00\x00']))

    def test_palette_gray_and_bit_depths(self):
        data = raw(4, 1, 2, 3, [b'\x00' + bytes([0b00011011])], palette=bytes(range(12)), alpha=b'\x00\x80')
        self.assertEqual(png.decode(data)[2], [(0, 1, 2, 0), (3, 4, 5, 128), (6, 7, 8, 255), (9, 10, 11, 255)])
        self.assertEqual(png.decode(raw(2, 1, 4, 0, [b'\x00\xf0']))[2], [(255, 255, 255, 255), (0, 0, 0, 255)])
        self.assertEqual(png.decode(raw(1, 1, 8, 4, [b'\x00\x10\x20']))[2], [(16, 16, 16, 32)])
        self.assertEqual(png.decode(raw(1, 1, 16, 2, [b'\x00' + bytes([1, 0, 2, 0, 3, 0])]))[2], [(1, 2, 3, 255)])
        with self.assertRaises(ValueError):
            png.decode(b'nope')
        interlaced = bytearray(raw(1, 1, 8, 2, [b'\x00\x00\x00\x00']))
        interlaced[28] = 1
        with self.assertRaises(ValueError):
            png.decode(bytes(interlaced))


class CardArtTest(unittest.TestCase):
    def test_resample_and_flatten(self):
        self.assertEqual(cardart.flatten(2, 1, [(200, 100, 50, 255), (200, 100, 50, 0)]), [(200, 100, 50), (0, 0, 0)])
        out = cardart.resample(2, 2, [(0, 0, 0), (100, 0, 0), (0, 100, 0), (0, 0, 100)], size=1)
        self.assertEqual(out, bytes([25, 25, 25]))
        self.assertEqual(len(cardart.resample(32, 32, [(1, 2, 3)] * 1024)), 16 * 16 * 3)
        self.assertEqual(cardart.resample(3, 3, [(9, 9, 9)] * 9, size=2), bytes([9] * 12))

    def test_showcase_and_order(self):
        text = '|-\n|<div></div>{{CardShowcase|card=Misc Pet Pet}} || Pet Pet || x || y\n|-\n| no card || z ||'
        self.assertEqual(cardart.showcase(text), {'Pet Pet': 'Misc Pet Pet'})
        cards = {'Misc': [{'name': 'A'}], 'Ores': [{'name': 'B'}], 'Zeta': [{'name': 'C'}]}
        self.assertEqual([c for c, _ in cardart.sections(cards)], ['Ores', 'Misc', 'Zeta'])

    def test_build_pack_unpack_and_main(self):
        with tempfile.TemporaryDirectory() as tmp:
            wiki = os.path.join(tmp, 'wiki')
            parsed = os.path.join(wiki, '_data', 'parsed')
            img = os.path.join(wiki, 'Страницы', 'img')
            os.makedirs(parsed)
            os.makedirs(img)
            with open(os.path.join(parsed, 'Cards_Card Effects_Misc.json'), 'w', encoding='utf-8') as f:
                json.dump({'wikitext': '|-\n|{{CardShowcase|card=Misc Pet Pet}} || Pet Pet || a ||'}, f)
            with open(os.path.join(img, 'abc123_Misc_Pet_Pet.png'), 'wb') as f:
                f.write(png.encode(2, 2, [(255, 0, 0, 255)] * 4))
            with open(os.path.join(img, 'abc124_16px-Misc_Pet_Pet.png'), 'wb') as f:
                f.write(b'x')
            cards = {'Misc': [{'name': 'Pet Pet'}, {'name': 'Tap Tap'}], 'Ores': [{'name': 'Tin Ore'}]}
            atlas = cardart.build(cards, parsed, img)
            self.assertEqual([a[0] for a in atlas], ['Ores', 'Misc'])
            self.assertFalse(atlas[0][1])
            self.assertTrue(atlas[1][1])
            self.assertEqual(atlas[1][2][0][1][:3], bytes([255, 0, 0]))
            self.assertIsNone(atlas[1][2][1][1])
            self.assertEqual(cardart.unpack(cardart.pack(atlas)), atlas)
            with self.assertRaises(ValueError):
                cardart.unpack(b'XXXX')
            game = os.path.join(tmp, 'game.json')
            with open(game, 'w', encoding='utf-8') as f:
                json.dump({'cards': cards}, f)
            out = os.path.join(tmp, 'cards.bin')
            self.assertEqual(cardart.main(['x', game, wiki, out]), 0)
            with open(out, 'rb') as f:
                self.assertEqual(cardart.unpack(f.read()), atlas)
            self.assertEqual(cardart.main(['x']), 2)

    def test_bundled_atlas_matches_game_data(self):
        with open(os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'cards.bin'), 'rb') as f:
            atlas = cardart.unpack(f.read())
        with open(os.path.join(ROOT, 'web', 'data', 'game.json'), encoding='utf-8') as f:
            game = json.load(f)
        self.assertEqual({a[0]: [n for n, _ in a[2]] for a in atlas}, {k: [c['name'] for c in v] for k, v in game['cards'].items()})
        self.assertEqual([a[0] for a in atlas][:4], ['Ores', 'Bars', 'Bombs', 'Misc'])


if __name__ == '__main__':
    unittest.main()
