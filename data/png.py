import struct
import zlib

SIGNATURE = b'\x89PNG\r\n\x1a\n'
CHANNELS = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}


def _chunks(data):
    if data[:8] != SIGNATURE:
        raise ValueError('not a png')
    pos = 8
    while pos < len(data):
        size, kind = struct.unpack('>I4s', data[pos:pos + 8])
        yield kind, data[pos + 8:pos + 8 + size]
        pos += 12 + size


def _paeth(a, b, c):
    p = a + b - c
    pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
    if pa <= pb and pa <= pc:
        return a
    return b if pb <= pc else c


def _unfilter(raw, rows, stride, bpp):
    out = bytearray(rows * stride)
    prev = bytearray(stride)
    pos = 0
    for y in range(rows):
        kind = raw[pos]
        line = bytearray(raw[pos + 1:pos + 1 + stride])
        pos += 1 + stride
        for i in range(stride):
            a = line[i - bpp] if i >= bpp else 0
            b = prev[i]
            c = prev[i - bpp] if i >= bpp else 0
            if kind == 1:
                line[i] = (line[i] + a) & 255
            elif kind == 2:
                line[i] = (line[i] + b) & 255
            elif kind == 3:
                line[i] = (line[i] + ((a + b) >> 1)) & 255
            elif kind == 4:
                line[i] = (line[i] + _paeth(a, b, c)) & 255
            elif kind != 0:
                raise ValueError('bad filter')
        out[y * stride:(y + 1) * stride] = line
        prev = line
    return out


def _samples(row, width, depth, channels):
    if depth == 8:
        return list(row[:width * channels])
    if depth == 16:
        return [row[i] for i in range(0, width * channels * 2, 2)]
    per = 8 // depth
    mask = (1 << depth) - 1
    out = []
    for i in range(width * channels):
        byte = row[i // per]
        shift = 8 - depth * (i % per + 1)
        out.append((byte >> shift) & mask)
    return out


def decode(data):
    ihdr = None
    palette = b''
    alpha = b''
    idat = bytearray()
    for kind, body in _chunks(data):
        if kind == b'IHDR':
            ihdr = struct.unpack('>IIBBBBB', body)
        elif kind == b'PLTE':
            palette = body
        elif kind == b'tRNS':
            alpha = body
        elif kind == b'IDAT':
            idat += body
    width, height, depth, color, _, _, interlace = ihdr
    if interlace:
        raise ValueError('interlaced png')
    channels = CHANNELS[color]
    bits = depth * channels
    stride = (width * bits + 7) // 8
    rows = _unfilter(zlib.decompress(bytes(idat)), height, stride, max(1, bits // 8))
    scale = 255 // ((1 << depth) - 1) if depth < 8 else 1
    pixels = []
    for y in range(height):
        s = _samples(rows[y * stride:(y + 1) * stride], width, depth, channels)
        for x in range(width):
            v = s[x * channels:(x + 1) * channels]
            if color == 3:
                i = v[0]
                r, g, b = palette[i * 3:i * 3 + 3]
                a = alpha[i] if i < len(alpha) else 255
            elif color == 0:
                r = g = b = v[0] * scale
                a = 255
            elif color == 4:
                r = g = b = v[0] * scale
                a = v[1] * scale
            elif color == 2:
                r, g, b = (c * scale for c in v)
                a = 255
            else:
                r, g, b, a = (c * scale for c in v)
            pixels.append((r, g, b, a))
    return width, height, pixels


def encode(width, height, pixels):
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for r, g, b, a in pixels[y * width:(y + 1) * width]:
            raw += bytes((r, g, b, a))

    def chunk(kind, body):
        return struct.pack('>I', len(body)) + kind + body + struct.pack('>I', zlib.crc32(kind + body) & 0xffffffff)

    return SIGNATURE + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(bytes(raw))) + chunk(b'IEND', b'')
