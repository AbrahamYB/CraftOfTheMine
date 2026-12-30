"""The ability wheel's icons, drawn here pixel by pixel after the reference's: the pillar of an Ascend, and the hand.
    python tools/wheel_icons.py        (writes textures/gui/ability_*.png)
"""
import os
import struct
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "../src/main/resources/assets/botwclimb/textures/gui")

# r ring, p pillar, l its light edge, s a stain on it, # the figure
ASCEND = """
.....rrrrrr.....
...rr......rrr..
..r..psppppp..r.
.r..lppppppp...r
.r..lsppppsp...r
.r..lpppppsp..r.
..r.lsppppps.r..
....lppppppp....
....lppppppp....
...lpppppppp....
...lpppp#pppl...
...lp#p#p#p#l...
...ls#p#p#p#l...
...lpp#p#p#pl...
...lpppp##ppl...
...lpppp#sppl...
...lsppp#pppl...
...lsps#p#pppl..
..lpsp#pp#pspl..
.lpppp#ppp#pspl.
lppppppppppppppl
"""

# o orange, b its lit side, d its shaded side, # a dark joint
HAND = """
.......b.......
.......o.......
....b..od.b....
....od.od.o....
....od.#d.od...
....#d.od.od...
....od.od.od.b.
....od.od.#d..o
....od.od.od..#
bo..od.od.od..o
.o..o#.od.od..o
.#..od.#d.o#..o
.od.od.od.od..o
.od.oooooood.d#
.#d.o#oo#ood.do
.od.oooooo#ood.
.oodoooooooood.
..#ddooooooo#d.
..oddooo#oooo..
..oodooooodoo..
...oooooooooo..
...ooooodooo...
....ooodoooo...
.....oo.ooo....
"""

COLOURS = {
    "r": (225, 232, 220), "p": (195, 222, 187), "l": (217, 232, 211), "s": (170, 200, 163),
    "o": (240, 118, 58), "b": (250, 146, 72), "d": (206, 96, 66),
}
DARK = {"ascend": (16, 26, 14), "hand": (92, 22, 14)}


def png(path, rows, dark):
    w, raw = len(rows[0]), b""
    for r in rows:
        assert len(r) == w, (path, r, len(r), w)
        raw += b"\0" + b"".join(bytes((*(dark if c == "#" else COLOURS.get(c, (190, 88, 50))), 255)) if c != "." else b"\0\0\0\0" for c in r)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, len(rows), 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))
    print(path, w, len(rows))


for name, art in (("ascend", ASCEND), ("hand", HAND)):
    png(os.path.join(OUT, f"ability_{name}.png"), art.split(), DARK[name])
