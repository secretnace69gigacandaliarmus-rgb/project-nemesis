"""Paints the default skin of Nemesis, the two items and the logo.

Usage: python3 tools/make_textures.py      (needs Pillow)

The skin is an ordinary player skin of 64 x 64 pixels. Each face of a body part is drawn as text, one character per
pixel, seen from outside:

    0-5  hoodie, dark to light       a-e  skin         m-q  hair
    A-E  jeans                       R-T  red          u-z  shoes and strings
    W    white of the eye            K    iris         .    transparent
"""
import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/projectnemesis"

PALETTE = {
    "0": "#121318", "1": "#1a1c22", "2": "#23262e", "3": "#2d313b", "4": "#383d49", "5": "#474d5b",
    "a": "#96634a", "b": "#b57d5f", "c": "#c99072", "d": "#d9a486", "e": "#e7b89c",
    "m": "#20150f", "n": "#2d1e16", "o": "#3b291e", "p": "#4a3527", "q": "#5b4332",
    "A": "#161d2b", "B": "#1f293c", "C": "#29364e", "D": "#344361", "E": "#415376",
    "R": "#6d1822", "S": "#a3202f", "T": "#d43a47",
    "u": "#55575e", "v": "#85878f", "w": "#b4b6bd", "x": "#d9dadf", "y": "#f4f4f6", "z": "#ffffff",
    "W": "#eef0f2", "K": "#2f6f8f", "k": "#1c4358", "g": "#e8c66a", "h": "#b98f3a",
}

# Where the six faces of every part lie in a skin: name -> x, y, width, height, depth
PARTS = {
    "head": (0, 0, 8, 8, 8), "hat": (32, 0, 8, 8, 8),
    "body": (16, 16, 8, 12, 4), "jacket": (16, 32, 8, 12, 4),
    "right_arm": (40, 16, 4, 12, 4), "right_sleeve": (40, 32, 4, 12, 4),
    "left_arm": (32, 48, 4, 12, 4), "left_sleeve": (48, 48, 4, 12, 4),
    "right_leg": (0, 16, 4, 12, 4), "right_pants": (0, 32, 4, 12, 4),
    "left_leg": (16, 48, 4, 12, 4), "left_pants": (0, 48, 4, 12, 4),
}


def rgba(hex_color):
    return tuple(int(hex_color[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


def area(part, face):
    x, y, w, h, d = PARTS[part]
    return {
        "top": (x + d, y, w, d), "bottom": (x + d + w, y, w, d),
        "right": (x, y + d, d, h), "front": (x + d, y + d, w, h),
        "left": (x + d + w, y + d, d, h), "back": (x + 2 * d + w, y + d, w, h),
    }[face]


def draw(image, part, face, rows):
    x0, y0, w, h = area(part, face)
    rows = rows.split()
    if len(rows) != h or any(len(row) != w for row in rows):
        raise ValueError(f"{part}.{face} must be {w} x {h}, got {[len(r) for r in rows]} x {len(rows)}")
    for y, row in enumerate(rows):
        for x, char in enumerate(row):
            if char != ".":
                image.putpixel((x0 + x, y0 + y), rgba(PALETTE[char]))


def paint_head(skin):
    draw(skin, "head", "front", """
        nopqqpon
        opqpopqo
        opddcdpo
        ncdeedcn
        bWKddKWb
        cdddcddc
        bcdbbdcb
        abccccba""")
    draw(skin, "head", "right", """
        mnoopqpo
        mnoppqqp
        mnoopopo
        mnnopodc
        mnnobcdc
        mnnbaccc
        .mnbbccb
        .aabbbba""".replace(".", "a"))
    draw(skin, "head", "left", """
        opqpoonm
        pqqpponm
        opopoonm
        cdoponnm
        cdcbonnm
        cccabnnm
        bccbbnma
        abbbbaaa""")
    draw(skin, "head", "back", """
        noppqpon
        nopqqpon
        moppppom
        mnopponm
        mnnoonnm
        mmnnnnmm
        ammnnmma
        abbbbbba""")
    draw(skin, "head", "top", """
        noooooon
        nopppppo
        opqppqpo
        oppqqppo
        opqpqqpo
        oppqpppo
        opqqpqpo
        nopqqpon""")
    draw(skin, "head", "bottom", "abbbbbba " + "bccccccb " * 6 + "abbbbbba")

    # The hood of his hoodie, open at the front
    draw(skin, "hat", "front", """
        23455432
        3......3
        2......2
        2......2
        1......1
        1......1
        1......1
        12....21""")
    draw(skin, "hat", "right", """
        23344455
        22333445
        12233344
        12223334
        11222333
        11222333
        11122233
        01112222""")
    draw(skin, "hat", "left", """
        55444332
        54433322
        44333221
        43332221
        33322211
        33322211
        33222111
        22221110""")
    draw(skin, "hat", "back", """
        23344332
        23344332
        12333321
        12333321
        12233221
        11222211
        11222211
        01111110""")
    draw(skin, "hat", "top", """
        22333322
        23344332
        23444432
        34455443
        34455443
        34455443
        44555544
        45555554""")


def paint_body(skin):
    draw(skin, "body", "front", """
        23d..d32
        2234d432
        22333322
        12333321
        12233221
        12333321
        12222221
        11333311
        12222221
        12222221
        01111110
        BCDDDDCB""".replace(".", "c"))
    draw(skin, "body", "back", """
        12344321
        23344332
        22333322
        22333322
        12333321
        12233221
        12333321
        12233221
        11222211
        11222211
        01111110
        BCDDDDCB""")
    draw(skin, "body", "right", "1233 1233 1223 1223 1122 1122 1122 1122 1122 0112 0011 ABCC")
    draw(skin, "body", "left", "3321 3321 3221 3221 2211 2211 2211 2211 2211 2110 1100 CCBA")
    draw(skin, "body", "top", "23344332 34455443 34455443 23344332")
    draw(skin, "body", "bottom", "ABBBBBBA BCCCCCCB BCCCCCCB ABBBBBBA")

    # Strings, pocket and a red stripe on the outer layer
    draw(skin, "jacket", "front", """
        4......4
        .x....x.
        .w....w.
        .v....x.
        ......v.
        SSSSSSSS
        ........
        .444444.
        .3.22.3.
        33222233
        22222222
        ........""")
    draw(skin, "jacket", "back", """
        34555543
        .345543.
        ..3443..
        ........
        ........
        SSSSSSSS
        ........
        ........
        ........
        ........
        22222222
        ........""")
    draw(skin, "jacket", "right", ".... .... .... .... .... RSSS .... .... .... .... 1222 ....")
    draw(skin, "jacket", "left", ".... .... .... .... .... SSSR .... .... .... .... 2221 ....")


def paint_arms(skin):
    sleeve = "3443 3443 2333 2332 1232 1232 2332 1232 1221 0110 cddc bccb"
    for arm in ("right_arm", "left_arm"):
        for face in ("front", "back", "right", "left"):
            draw(skin, arm, face, sleeve)
        draw(skin, arm, "top", "2333 3444 3444 2333")
        draw(skin, arm, "bottom", "bccb cddc cddc bccb")
    band = ".... .... .... .... .... SSSS .... .... 2332 1221 .... ...."
    for arm in ("right_sleeve", "left_sleeve"):
        for face in ("front", "back", "right", "left"):
            draw(skin, arm, face, band)


def paint_legs(skin):
    jeans = "CDDC CDEC BDDC BCDC BCDB BCDB BCCB BCDB BCCB ABBA xyyx uvvu"
    for leg in ("right_leg", "left_leg"):
        for face in ("front", "back", "right", "left"):
            draw(skin, leg, face, jeans)
        draw(skin, leg, "top", "BCCB CDDC CDDC BCCB")
        draw(skin, leg, "bottom", "uvvu vvvv vvvv uvvu")
    # The front of the shoes is red
    for leg in ("right_pants", "left_pants"):
        draw(skin, leg, "front", ".... .... .... .... .... .... .... .... .... .... STTS ....")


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


def paint_logo(skin):
    """His face, large. Shown in the mod list."""
    x, y, w, h = area("head", "front")
    hx, hy, _, _ = area("hat", "front")
    face = skin.crop((x, y, x + w, y + h))
    face.alpha_composite(skin.crop((hx, hy, hx + w, hy + h)))
    logo = Image.new("RGBA", (256, 256), rgba("#0c0d11"))
    logo.alpha_composite(face.resize((192, 192), Image.NEAREST), (32, 32))
    return logo


def paint_letter():
    """A challenge: a black envelope with a red seal. Whoever opens it gets a rival."""
    return picture("""
        ................
        ................
        ................
        .55555555555555.
        .54444444444445.
        .43444444444434.
        .43344444444334.
        .33334444443333.
        .33333STTS33333.
        .3322STTTTS2233.
        .3222STSTTS2223.
        .2222STTTTS2222.
        .22222STTS22222.
        .11111111111111.
        ................
        ................""")


def paint_tool():
    """A small screen that shows what goes on in his head."""
    return picture("""
        ................
        ..555555555555..
        .54444444444443.
        .54000000000043.
        .5400TT00TT0043.
        .540TSSTTSST043.
        .540TSRSSRST043.
        .5400TSRRST0043.
        .540TSRSSRST043.
        .5400TS00ST0043.
        .54000000000043.
        .54444444444443.
        .54433vv4334443.
        .43333333333333.
        ..222222222222..
        ................""")


if __name__ == "__main__":
    skin = Image.new("RGBA", (64, 64))
    paint_head(skin)
    paint_body(skin)
    paint_arms(skin)
    paint_legs(skin)
    target = ASSETS / "textures/entity"
    target.mkdir(parents=True, exist_ok=True)
    skin.save(target / "nemesis.png")
    items = ASSETS / "textures/item"
    items.mkdir(parents=True, exist_ok=True)
    paint_tool().save(items / "nemesis_tool.png")
    paint_letter().save(items / "nemesis_letter.png")
    paint_logo(skin).save(ROOT / "src/main/resources/logo.png")
    print("Textures written")
