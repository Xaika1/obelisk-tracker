import json
import os
import re
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import png

MAGIC = b'OTCA'
VERSION = 1
SIZE = 16
GAME_ORDER = [
    'Ores', 'Bars', 'Bombs', 'Misc', 'Drones', 'Pets', 'Veins', 'Stars',
    'Archaeology', 'Fish', 'Legendary Fish', 'Essences', 'Orbs', 'Runes', 'Spells',
]
OWNED_ONLY = {'Misc'}
SHOWCASE = re.compile(r'CardShowcase\|card=([^}|]+)\}\}\s*\|\|\s*([^|\n]+?)\s*\|\|')


def showcase(wikitext):
    out = {}
    for row in wikitext.split('|-'):
        m = SHOWCASE.search(row)
        if m:
            out[m.group(2).strip()] = m.group(1).strip()
    return out


def image_index(folder):
    out = {}
    for f in os.listdir(folder):
        if 'px-' in f or not f.endswith('.png'):
            continue
        out.setdefault(re.sub(r'^[0-9a-f]{6}_', '', f), f)
    return out


def flatten(width, height, pixels):
    return [(r * a // 255, g * a // 255, b * a // 255) for r, g, b, a in pixels]


def resample(width, height, rgb, size=SIZE):
    out = bytearray()
    for ty in range(size):
        y0, y1 = ty * height / size, (ty + 1) * height / size
        for tx in range(size):
            x0, x1 = tx * width / size, (tx + 1) * width / size
            acc = [0.0, 0.0, 0.0]
            area = 0.0
            for y in range(int(y0), min(height, int(-(-y1 // 1)))):
                wy = min(y + 1, y1) - max(y, y0)
                for x in range(int(x0), min(width, int(-(-x1 // 1)))):
                    wgt = wy * (min(x + 1, x1) - max(x, x0))
                    if wgt <= 0:
                        continue
                    p = rgb[y * width + x]
                    for c in range(3):
                        acc[c] += p[c] * wgt
                    area += wgt
            out += bytes(int(round(v / area)) if area else 0 for v in acc)
    return bytes(out)


def art(path):
    with open(path, 'rb') as f:
        width, height, pixels = png.decode(f.read())
    return resample(width, height, flatten(width, height, pixels))


def sections(cards, order=GAME_ORDER):
    names = [c for c in order if c in cards] + sorted(c for c in cards if c not in order)
    return [(c, [item['name'] for item in cards[c]]) for c in names]


def build(cards, parsed_dir, img_dir):
    files = image_index(img_dir)
    out = []
    for category, names in sections(cards):
        page = os.path.join(parsed_dir, 'Cards_Card Effects_' + category + '.json')
        found = {}
        if os.path.exists(page):
            with open(page, encoding='utf-8') as f:
                found = showcase(json.load(f)['wikitext'])
        items = []
        for name in names:
            key = found.get(name)
            f = files.get(key.replace(' ', '_') + '.png') if key else None
            items.append((name, art(os.path.join(img_dir, f)) if f else None))
        out.append((category, category in OWNED_ONLY, items))
    return out


def _utf(text):
    b = text.encode('utf-8')
    return struct.pack('>H', len(b)) + b


def pack(atlas):
    out = bytearray(MAGIC) + struct.pack('>BBB', VERSION, SIZE, len(atlas))
    for category, owned_only, items in atlas:
        out += _utf(category) + struct.pack('>BH', 1 if owned_only else 0, len(items))
        for name, pixels in items:
            out += _utf(name) + struct.pack('>B', 1 if pixels else 0)
            if pixels:
                out += pixels
    return bytes(out)


def unpack(data):
    if data[:4] != MAGIC:
        raise ValueError('not a card atlas')
    version, size, count = struct.unpack('>BBB', data[4:7])
    pos = 7

    def utf():
        nonlocal pos
        n = struct.unpack('>H', data[pos:pos + 2])[0]
        pos += 2 + n
        return data[pos - n:pos].decode('utf-8')

    out = []
    for _ in range(count):
        category = utf()
        owned_only, n = struct.unpack('>BH', data[pos:pos + 3])
        pos += 3
        items = []
        for _ in range(n):
            name = utf()
            has = data[pos]
            pos += 1
            pixels = None
            if has:
                pixels = data[pos:pos + size * size * 3]
                pos += size * size * 3
            items.append((name, pixels))
        out.append((category, bool(owned_only), items))
    return out


def main(argv):
    if len(argv) != 4:
        print('usage: cardart.py <game.json> <wiki dir> <out.bin>', file=sys.stderr)
        return 2
    with open(argv[1], encoding='utf-8') as f:
        cards = json.load(f)['cards']
    wiki = argv[2]
    atlas = build(cards, os.path.join(wiki, '_data', 'parsed'), os.path.join(wiki, 'Страницы', 'img'))
    data = pack(atlas)
    with open(argv[3], 'wb') as f:
        f.write(data)
    total = sum(len(i) for _, _, i in atlas)
    drawn = sum(1 for _, _, i in atlas for _, p in i if p)
    print('sections', len(atlas), 'cards', total, 'art', drawn, 'bytes', len(data))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
