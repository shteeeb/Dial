"""Writes a copy of a TrueType font whose lowercase letters show their capitals.

Only the character map changes: every outline, width and name stays. Text keeps
the letters it was typed with, so search and screen readers see no difference.

usage: capsfont.py source.ttf out.ttf [--turkish]
"""
import struct
import sys

# Capitals the round trip below does not find.
SPECIAL = {
    0x00DF: 0x1E9E,  # sharp s: the capital sharp s
    0x03C2: 0x03A3,  # final sigma
    0x0131: 0x0049,  # dotless i
    0x0390: 0x03AA,  # iota with dialytika and tonos: all capitals drop the tonos
    0x03B0: 0x03AB,  # upsilon, likewise
}


def capital_of(code, turkish):
    if turkish and code == 0x69:
        return 0x130
    if code in SPECIAL:
        return SPECIAL[code]
    up = chr(code).upper()
    # The round trip leaves out signs such as the micro sign, whose capital is another letter.
    if len(up) == 1 and ord(up) != code and up.lower() == chr(code):
        return ord(up)
    return None


def read_tables(data):
    count = struct.unpack(">H", data[4:6])[0]
    tables = {}
    for i in range(count):
        tag, _, off, length = struct.unpack(">4sIII", data[12 + 16 * i:28 + 16 * i])
        tables[tag] = data[off:off + length]
    return tables


def read_cmap(cmap):
    best = {}
    for i in range(struct.unpack(">H", cmap[2:4])[0]):
        _, _, off = struct.unpack(">HHI", cmap[4 + 8 * i:12 + 8 * i])
        if struct.unpack(">H", cmap[off:off + 2])[0] != 12:
            continue
        for k in range(struct.unpack(">I", cmap[off + 12:off + 16])[0]):
            first, last, glyph = struct.unpack(">III", cmap[off + 16 + 12 * k:off + 28 + 12 * k])
            for code in range(first, last + 1):
                best[code] = glyph + code - first
    if not best:
        raise SystemExit("no format 12 character map")
    return best


def runs(mapping):
    """(first, last, first glyph) for each stretch where code and glyph rise together."""
    out = []
    for code in sorted(mapping):
        glyph = mapping[code]
        if out and code == out[-1][1] + 1 and glyph == out[-1][2] + code - out[-1][0]:
            out[-1][1] = code
        else:
            out.append([code, code, glyph])
    return out


def format4(mapping):
    segments = runs({c: g for c, g in mapping.items() if c < 0xFFFF})
    segments.append([0xFFFF, 0xFFFF, 0])
    n = len(segments)
    power = 1
    while power * 2 <= n:
        power *= 2
    ends = [s[1] for s in segments]
    starts = [s[0] for s in segments]
    deltas = [(s[2] - s[0]) & 0xFFFF for s in segments[:-1]] + [1]
    body = struct.pack(">%dH" % n, *ends) + b"\0\0"
    body += struct.pack(">%dH" % n, *starts)
    body += struct.pack(">%dH" % n, *deltas)
    body += struct.pack(">%dH" % n, *([0] * n))
    length = 14 + len(body)
    if length > 0xFFFF:
        raise SystemExit("format 4 too long")
    head = struct.pack(">7H", 4, length, 0, 2 * n, 2 * power, power.bit_length() - 1, 2 * n - 2 * power)
    return head + body


def format12(mapping):
    groups = runs(mapping)
    body = b"".join(struct.pack(">III", *g) for g in groups)
    return struct.pack(">HHIII", 12, 0, 16 + len(body), 0, len(groups)) + body


def build_cmap(mapping):
    four, twelve = format4(mapping), format12(mapping)
    at4 = 4 + 8 * 4
    at12 = at4 + len(four)
    records = [(0, 3, at4), (0, 4, at12), (3, 1, at4), (3, 10, at12)]
    head = struct.pack(">HH", 0, len(records)) + b"".join(struct.pack(">HHI", *r) for r in records)
    return head + four + twelve


def checksum(block):
    block += b"\0" * (-len(block) % 4)
    return sum(struct.unpack(">%dI" % (len(block) // 4), block)) & 0xFFFFFFFF


def write_font(version, tables):
    tags = sorted(tables)
    n = len(tags)
    power = 1
    while power * 2 <= n:
        power *= 2
    header = version + struct.pack(">4H", n, 16 * power, power.bit_length() - 1, 16 * n - 16 * power)
    head = bytearray(tables[b"head"])
    head[8:12] = b"\0\0\0\0"
    tables[b"head"] = bytes(head)
    offset = 12 + 16 * n
    directory, body = b"", b""
    for tag in tags:
        block = tables[tag]
        directory += struct.pack(">4sIII", tag, checksum(block), offset, len(block))
        padded = block + b"\0" * (-len(block) % 4)
        body += padded
        offset += len(padded)
    font = bytearray(header + directory + body)
    at = 12 + 16 * n + sum(len(tables[t]) + (-len(tables[t]) % 4) for t in tags[:tags.index(b"head")])
    font[at + 8:at + 12] = struct.pack(">I", (0xB1B0AFBA - checksum(bytes(font))) & 0xFFFFFFFF)
    return bytes(font)


def main():
    source, out = sys.argv[1], sys.argv[2]
    turkish = "--turkish" in sys.argv[3:]
    with open(source, "rb") as f:
        data = f.read()
    tables = read_tables(data)
    original = read_cmap(tables[b"cmap"])
    mapping = dict(original)
    changed = 0
    for code in original:
        capital = capital_of(code, turkish)
        if capital is not None and capital in original:
            mapping[code] = original[capital]
            changed += 1
    tables[b"cmap"] = build_cmap(mapping)
    font = write_font(data[:4], tables)
    with open(out, "wb") as f:
        f.write(font)
    print(out, "characters", len(mapping), "shown as capitals", changed, "bytes", len(font))


main()
