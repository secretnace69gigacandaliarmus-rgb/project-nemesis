"""Writes the arena for the server tests: a stone floor of 24 x 24 blocks inside an invisible wall.

Usage: python3 tools/make_test_arena.py
"""
import gzip
import pathlib
import struct

RESOURCES = pathlib.Path(__file__).resolve().parent.parent / "src/gametest/resources/data"
# The normal tests, and the special suites that only run on request
SUITES = ("", "_proof", "_wild", "_measure", "_floors", "_war", "_stuck", "_wildwar", "_profile")
TARGETS = [RESOURCES / f"projectnemesis{suite}" / "structures/arena.nbt" for suite in SUITES]
DATA_VERSION = 3465  # Minecraft 1.20.1
SIZE = (24, 8, 24)
WALL_HEIGHT = 5

INT, STRING, LIST, COMPOUND = 3, 8, 9, 10


def text(value):
    data = value.encode("utf-8")
    return struct.pack(">H", len(data)) + data


def payload(kind, value):
    if kind == INT:
        return struct.pack(">i", value)
    if kind == STRING:
        return text(value)
    if kind == LIST:
        element, items = value
        return struct.pack(">bi", element, len(items)) + b"".join(payload(element, item) for item in items)
    return b"".join(struct.pack(">b", k) + text(name) + payload(k, v) for name, (k, v) in value.items()) + b"\0"


def main():
    palette = ["minecraft:stone", "minecraft:barrier", "minecraft:air"]
    blocks = []
    for y in range(SIZE[1]):
        for z in range(SIZE[2]):
            for x in range(SIZE[0]):
                edge = x in (0, SIZE[0] - 1) or z in (0, SIZE[2] - 1)
                state = 0 if y == 0 else 1 if edge and y <= WALL_HEIGHT else 2
                blocks.append({"pos": (LIST, (INT, [x, y, z])), "state": (INT, state)})
    root = {
        "DataVersion": (INT, DATA_VERSION),
        "size": (LIST, (INT, list(SIZE))),
        "palette": (LIST, (COMPOUND, [{"Name": (STRING, name)} for name in palette])),
        "blocks": (LIST, (COMPOUND, blocks)),
        "entities": (LIST, (COMPOUND, [])),
    }
    # No timestamp, so the file only changes when the arena does
    data = gzip.compress(struct.pack(">b", COMPOUND) + text("") + payload(COMPOUND, root), mtime=0)
    for target in TARGETS:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
        print(target, len(data), "bytes")


if __name__ == "__main__":
    main()
