import datetime
import hashlib
import json
import os
import sys

FORMAT = 1
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FILES = {
    'game.json': os.path.join('web', 'data', 'game.json'),
    'exportstats.schema.json': os.path.join('web', 'data', 'exportstats.schema.json'),
    'cards.bin': os.path.join('app', 'src', 'main', 'assets', 'cards.bin'),
}
MANIFEST = os.path.join('web', 'data', 'manifest.json')


def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 16), b''):
            h.update(chunk)
    return h.hexdigest()


def hashes(root=ROOT):
    return {name: sha256(os.path.join(root, rel)) for name, rel in FILES.items()}


def game_version(root=ROOT):
    with open(os.path.join(root, FILES['exportstats.schema.json']), encoding='utf-8') as f:
        return json.load(f).get('version')


def read(root=ROOT):
    path = os.path.join(root, MANIFEST)
    if not os.path.exists(path):
        return None
    with open(path, encoding='utf-8') as f:
        return json.load(f)


def build(root=ROOT, now=None, old=None):
    files = hashes(root)
    game = game_version(root)
    if old and old.get('format') == FORMAT and old.get('files') == files and old.get('game') == game:
        return old
    stamp = (now or datetime.datetime.now(datetime.timezone.utc)).strftime('%Y-%m-%dT%H:%M:%SZ')
    return {'format': FORMAT, 'game': game, 'updated': stamp, 'files': files}


def problems(root=ROOT):
    m = read(root)
    if m is None:
        return ['no manifest']
    out = []
    if m.get('format') != FORMAT:
        out.append('format %s != %s' % (m.get('format'), FORMAT))
    if m.get('game') != game_version(root):
        out.append('game %s != %s' % (m.get('game'), game_version(root)))
    for name, h in hashes(root).items():
        if m.get('files', {}).get(name) != h:
            out.append('stale ' + name)
    return out


def write(root=ROOT):
    m = build(root, old=read(root))
    with open(os.path.join(root, MANIFEST), 'w', encoding='utf-8') as f:
        json.dump(m, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.write('\n')
    return m


if __name__ == '__main__':
    if sys.argv[1:] == ['--check']:
        p = problems()
        print('\n'.join(p) or 'ok')
        sys.exit(1 if p else 0)
    print(json.dumps(write(), indent=1))
