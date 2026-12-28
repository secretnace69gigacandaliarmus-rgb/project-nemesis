"""Paints the textures of Nemesis.

Usage: python3 tools/make_textures.py      (needs Pillow)

The position of every body part is read from NemesisModel.java, so the texture always fits the model.
Each face of a part is drawn as text, one character per pixel:

    0-5  steel, dark to light        a-d  cloth        u-z  bone
    h-l  horn                        m-q  cloak        E-I  embers, G to I also shine in the dark
    .    transparent
"""
import pathlib
import random
import re

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
MODEL = ROOT / "src/main/java/com/projectnemesis/client/NemesisModel.java"
ASSETS = ROOT / "src/main/resources/assets/projectnemesis"
SIZE = (128, 64)

PALETTE = {
    "0": "#100f16", "1": "#1d1b26", "2": "#2c2a38", "3": "#403d50", "4": "#59556c", "5": "#7b768f",
    "a": "#0b0a0f", "b": "#121016", "c": "#1a171f", "d": "#241f29",
    "u": "#4b4338", "v": "#8a7f6a", "w": "#b3a88e", "x": "#cfc5ab", "y": "#e4dcc5", "z": "#f4efde",
    "h": "#1b1512", "i": "#2e241d", "j": "#47392d", "k": "#665341", "l": "#8a735a",
    "m": "#1d0a10", "n": "#2b0f18", "o": "#3d1520", "p": "#531c2a", "q": "#6b2636",
    "E": "#2b0810", "F": "#661022", "G": "#b81c36", "H": "#ff3b46", "I": "#ffb59a",
}
GLOW = {"F": "#1c0308", "G": "#8c1026", "H": "#ff2f3f", "I": "#ffc0a6"}

NUMBER = r"(-?[\d.]+)F"
PART = re.compile(r'addOrReplaceChild\("(\w+)", CubeListBuilder\.create\(\)\.texOffs\((\d+), (\d+)\)\.addBox\('
                  + ", ".join([NUMBER] * 6))


def read_parts():
    """Name of each part -> where its six faces lie in the texture (x, y, width, height)."""
    parts = {}
    for match in PART.finditer(MODEL.read_text(encoding="utf-8")):
        u, v = int(match[2]), int(match[3])
        w, h, d = (int(float(match[i])) for i in (7, 8, 9))
        parts[match[1]] = {
            "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d),
            "right": (u, v + d, d, h), "front": (u + d, v + d, w, h),
            "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h),
        }
    return parts


class Painter:
    def __init__(self):
        self.parts = read_parts()
        self.color = Image.new("RGBA", SIZE)
        self.glow = Image.new("RGBA", SIZE)

    def draw(self, part, face, rows):
        """Draws one face. Seen from outside, the first character is the top left pixel."""
        x0, y0, w, h = self.parts[part][face]
        rows = rows.split()
        if len(rows) != h or any(len(row) != w for row in rows):
            raise ValueError(f"{part}.{face} must be {w} x {h}, got {[len(r) for r in rows]} x {len(rows)}")
        for y, row in enumerate(rows):
            for x, char in enumerate(row):
                if char == ".":
                    continue
                self.color.putpixel((x0 + x, y0 + y), rgba(PALETTE[char]))
                if char in GLOW:
                    self.glow.putpixel((x0 + x, y0 + y), rgba(GLOW[char]))

    def fill(self, part, face, char, wear=0.0, seed=0):
        """Plain surface: lighter towards the top edge, darker at the bottom, with a few worn pixels."""
        x0, y0, w, h = self.parts[part][face]
        ramp = next(r for r in ("012345", "abcd", "uvwxyz", "hijkl", "mnopq") if char in r)
        base = ramp.index(char)
        rng = random.Random(f"{part}{face}{seed}")
        rows = []
        for y in range(h):
            row = ""
            for _ in range(w):
                step = base + (y == 0) - (y == h - 1)
                if rng.random() < wear:
                    step += rng.choice((-1, 1))
                row += ramp[max(0, min(len(ramp) - 1, step))]
            rows.append(row)
        self.draw(part, face, " ".join(rows))


def rgba(hex_color):
    return tuple(int(hex_color[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


def paint(p):
    paint_head(p)
    paint_body(p)
    paint_arms(p)
    paint_legs(p)


def paint_head(p):
    for face in ("top", "bottom", "left", "right", "back"):
        p.fill("head", face, "b", 0.15)
    # Only the three columns on the left stay visible, the rest lies behind the mask.
    p.draw("head", "front", """
        00000000
        aab00000
        abb00000
        aaa00000
        aGH00000
        aEF00000
        aab00000
        abb00000""")
    p.draw("mask", "front", """
        .wyxw
        wyzxw
        wyyuv
        vuIuw
        wuIuv
        wvHvv
        xyxwu
        .wvv.""")
    p.draw("mask", "left", "v w v u v u v .")
    p.draw("mask", "right", ". w x w w v w .")
    p.draw("mask", "top", ".yyxw")
    p.draw("mask", "bottom", ".vuu.")
    p.draw("mask", "back", "uuuuu " * 8)

    # The helm is open at the front and has a ridge from the forehead to the neck.
    p.draw("hat", "front", """
        23455432
        3.23323.
        2......1
        2......1
        1......1
        1......1
        1.......
        2.......""")
    p.draw("hat", "top", """
        12345321
        12344321
        22344322
        12044321
        22104322
        12340321
        22344322
        23455432""")
    p.draw("hat", "back", """
        12344321
        12344321
        12233221
        11233211
        12344321
        01122110
        12333321
        .122221.""")
    p.draw("hat", "right", """
        22223334
        12222233
        11210223
        11201022
        11210222
        01122122
        01112211
        .0111...""")
    p.draw("hat", "left", """
        43332222
        33222221
        32201211
        22010211
        22201211
        22122110
        11221110
        ...1110.""")

    p.draw("horn", "top", "jk jk ij hi")
    p.draw("horn", "bottom", "hi hi hh hh")
    p.draw("horn", "left", "jkjk hiji")
    p.draw("horn", "right", "kjkj ijih")
    p.fill("horn", "front", "h")
    p.fill("horn", "back", "i")
    p.draw("horn_middle", "top", "lk kj kk jk")
    p.draw("horn_middle", "bottom", "ij hi ij hi")
    p.draw("horn_middle", "left", "kjkl jijk")
    p.draw("horn_middle", "right", "lkjk kjij")
    p.fill("horn_middle", "front", "i")
    p.fill("horn_middle", "back", "j")
    p.draw("horn_tip", "top", "w l l k")
    p.draw("horn_tip", "bottom", "l k k j")
    p.draw("horn_tip", "left", "kllw")
    p.draw("horn_tip", "right", "wllk")
    p.draw("horn_tip", "front", "j")
    p.draw("horn_tip", "back", "x")
    # Broken off, so the lighter inside shows at the end.
    p.draw("horn_stump", "top", "wk jk ij")
    p.draw("horn_stump", "bottom", "iw hi hh")
    p.draw("horn_stump", "left", "jkw hi.")
    p.draw("horn_stump", "right", "wkj xih")
    p.fill("horn_stump", "front", "h")
    p.draw("horn_stump", "back", "xw .v")


def paint_body(p):
    for face in ("top", "bottom", "left", "right", "back"):
        p.fill("body", face, "b", 0.1)
    p.draw("body", "front", """
        abbaabba
        bccbbccb
        abbaabba
        bccbbccb
        abbaabba
        bccbbccb
        abbaabba
        cccbbccc
        abbaabba
        cccbbccc
        abbaabba
        bbbbbbbb""")
    # The crack over his heart is an old wound that never closed.
    p.draw("plates", "front", """
        34511543
        34421244
        23322F32
        23222G32
        2232HH32
        1221H121
        111FG111
        .12G112.
        .21F112.
        .122221.
        3543w453
        12321231""")
    p.draw("plates", "back", """
        23455432
        12344321
        12233221
        12344321
        11233211
        12344321
        11233211
        01233210
        .123321.
        .012210.
        34544543
        12322321""")
    p.draw("plates", "right", """
        3444
        2333
        1222
        12.2
        1..2
        1..1
        12.2
        .11.
        .11.
        .22.
        4543
        2321""")
    p.draw("plates", "left", """
        4443
        3332
        2221
        2.21
        2..1
        1..1
        2.21
        .11.
        .11.
        .22.
        3454
        1232""")
    p.fill("plates", "top", "3", 0.2)
    p.fill("plates", "bottom", "1")

    p.draw("tabard", "front", """
        nopo
        nxwn
        oxvo
        nxwn
        oxvp
        nopn
        .on.""")
    p.draw("tabard", "back", "mnnm " * 6 + ".nm.")
    for face in ("left", "right"):
        p.draw("tabard", face, "o n n n n m .")
    p.fill("tabard", "top", "o")
    p.fill("tabard", "bottom", "m")

    p.draw("cloak", "back", """
        qpqqppqqpq
        oqpopqopqp
        noponpnopo
        noponpnopo
        mopomonooo
        noponpnopo
        mopomonopn
        moonnonopn
        noonnonoon""")
    p.draw("cloak", "front", "nmmnmmnmmn " * 9)
    p.draw("cloak", "top", "qqqqqqqqqq")
    p.draw("cloak", "bottom", "mmmmmmmmmm")
    p.draw("cloak", "left", "p o o o n o n n n")
    p.draw("cloak", "right", "p o o o n o n n n")
    # Torn unevenly: the longest strip hangs on the side of the whole horn.
    p.draw("cloak_tail", "back", """
        noonnonoon
        noomnmnoon
        nonmnmnoon
        nonm.mnonn
        monm.mnonm
        .onm..mnnm
        .nn...m.nm
        .n....m.n.
        ........n.
        ..........""")
    p.draw("cloak_tail", "front", """
        nmmnmmnmmn
        nmmnmmnmmn
        nmmnmmnmmn
        nmmnm.mnmn
        mmmnm.mnmm
        mnnm..mnm.
        mn.m...nn.
        .n.m....n.
        .n........
        ..........""")
    p.draw("cloak_tail", "top", "mmmmmmmmmm")
    p.draw("cloak_tail", "bottom", "..........")
    p.draw("cloak_tail", "left", "n n n m m . . . . .")
    p.draw("cloak_tail", "right", "n n n n m m m . . .")


def paint_arms(p):
    wraps = "bccb abba cbbc abba bccb abba cddc bccb cddc bccb 1221 0110"
    for arm in ("right_arm", "left_arm"):
        for face in ("front", "back", "left", "right"):
            p.draw(arm, face, wraps)
        p.fill(arm, "top", "c")
        p.fill(arm, "bottom", "1")

    plate = "3443 2332 2222 1221 .11. .... .... .... .... .... .... ...."
    for face in ("front", "back", "left", "right"):
        p.draw("right_sleeve", face, plate)
    p.fill("right_sleeve", "top", "4", 0.2)
    # Bone rings on the left forearm.
    rings = ".... .... .... .... .... 1221 xwwv 1221 wxwv 1221 vwwx 1121"
    for face in ("front", "back", "left", "right"):
        p.draw("left_sleeve", face, rings)

    p.draw("gauntlet", "front", "45554 23432 12321 22222 34443")
    p.draw("gauntlet", "back", "45554 23432 12321 22222 34443")
    p.draw("gauntlet", "right", "45554 23H32 12G21 23F32 34443")
    p.draw("gauntlet", "left", "45554 12221 11211 12221 34443")
    p.fill("gauntlet", "top", "2", 0.2)
    p.fill("gauntlet", "bottom", "1", 0.2)

    p.draw("pauldron", "top", "34445 23344 22334 21344 23034 34455")
    p.draw("pauldron", "front", "44555 23344 12233 34455")
    p.draw("pauldron", "back", "55444 44332 33221 55443")
    p.draw("pauldron", "left", "555555 344443 233332 455554")
    p.draw("pauldron", "right", "333333 222222 111111 222222")
    p.fill("pauldron", "bottom", "0")
    p.draw("pauldron_lower", "front", "1223 1233 2344")
    p.draw("pauldron_lower", "back", "3221 3321 4432")
    p.draw("pauldron_lower", "left", "22222 33333 45554")
    p.draw("pauldron_lower", "right", "11111 11111 22222")
    p.fill("pauldron_lower", "top", "1")
    p.fill("pauldron_lower", "bottom", "0")
    for face in ("front", "back", "left", "right"):
        p.draw("spike_front", face, "34 12")
        p.draw("spike_front_tip", face, "z x")
    p.fill("spike_front", "top", "4")
    p.draw("spike_front_tip", "top", "z")


def paint_legs(p):
    trousers = "cddc bccb abba bccb abba bccb abba bccb abba bccb 0110 0000"
    for leg in ("right_leg", "left_leg"):
        for face in ("front", "back", "left", "right"):
            p.draw(leg, face, trousers)
        p.fill(leg, "top", "c")
        p.fill(leg, "bottom", "0")
    for greave in ("right_greave", "left_greave"):
        p.draw(greave, "front", "2332 1221 .11. .... 3443 4554 2332 1221 1331 1221 2332 3443")
        p.draw(greave, "back", "1221 .11. .... .... .... 1221 .11. .11. 1221 1111 1221 2332")
        for face in ("left", "right"):
            p.draw(greave, face, "2332 1221 .11. .... .22. 3443 1221 .11. 1221 1111 1221 2332")
        p.fill(greave, "bottom", "1")


def picture(rows, scale=1, background=(0, 0, 0, 0)):
    """An image from the same characters as above, optionally enlarged."""
    rows = rows.split()
    image = Image.new("RGBA", (len(rows[0]) * scale, len(rows) * scale), background)
    pen = ImageDraw.Draw(image)
    for y, row in enumerate(rows):
        for x, char in enumerate(row):
            if char != ".":
                pen.rectangle((x * scale, y * scale, (x + 1) * scale - 1, (y + 1) * scale - 1), fill=rgba(PALETTE[char]))
    return image


def paint_logo():
    """The mask, large. Shown in the mod list."""
    return picture("""
        ................
        ....2345555432..
        ...234455554432.
        ..2.a00wyyyxw.2.
        ..2.ab0wyzzyxw1.
        ..1.abbwyyyuww1.
        ..1.aaauuIIuvw1.
        ..1.GHHvuIIuwv1.
        ..1.EFFwuIIuvv1.
        ..1.aaawvHHvvv1.
        ..1.abbxyyxxwu1.
        ..0..aawyxwvvu..
        ......0.wxwvv...
        .........vvv....
        ................
        ................""", scale=16, background=rgba("#0a090d"))


def paint_tool():
    """A splinter of the mask on a handle."""
    return picture("""
        .........vww....
        ........wyzyw...
        .......wyzzyxv..
        .......xyyuxxv..
        .......xyuIuxv..
        .......wxuIuwu..
        .......vxuHuwu..
        ......kkvxuwv...
        .....kllkvvu....
        ....kljk.u......
        ...klji.........
        ..klji..........
        .Gkji...........
        .FGi............
        ..E.............
        ................""")


if __name__ == "__main__":
    painter = Painter()
    paint(painter)
    target = ASSETS / "textures/entity"
    target.mkdir(parents=True, exist_ok=True)
    painter.color.save(target / "nemesis.png")
    painter.glow.save(target / "nemesis_glow.png")
    items = ASSETS / "textures/item"
    items.mkdir(parents=True, exist_ok=True)
    paint_tool().save(items / "nemesis_tool.png")
    paint_logo().save(ROOT / "src/main/resources/logo.png")
    print("Textures written for", len(painter.parts), "parts")
