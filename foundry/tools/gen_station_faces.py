"""The station blocks as plain cubes (owner, 2026-11-11: "it should just be a block representing the board face since
players can just construct the board around that block", "full block all sides the same").

For each station this writes the 16 by 16 face (textures/block/<name>.png), a cube_all block model
(models/block/<name>.json) that the placed block and the item both use, and the Bedrock icon (the face). Pixel art
painted from a character grid, our own art, in vanilla's 16 by 16 style so it reads at block scale.
"""

import json
import os

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
BEDROCK_ICONS = os.path.join(HERE, "..", "examples", "bedrock", "icons", "kingdoms")


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


FACES = {
    # a vault door: a dark iron frame, a steel door, rivets, a gold dial with spokes, and the bolt bar
    "bank_strongbox": ({
        "F": "#2b2d33", "f": "#3d4048", "S": "#7c818c", "s": "#5f646e", "r": "#c3c8d2", "G": "#e0ad38", "g": "#9c7424",
        "b": "#4a4e57"}, [
        "FFFFFFFFFFFFFFFF",
        "FfffffffffffffFF",
        "FfSSSSSSSSSSSsfF",
        "FfSrSSSSSSSSrsfF",
        "FfSSSSgGGgSSSsfF",
        "FfSSSgGssGgSSsfF",
        "FfSSSGsgGsGSSsfF",
        "FfbbbGsGGsGbbbfF",
        "FfbbbGsGGsGbbbfF",
        "FfSSSGsgGsGSSsfF",
        "FfSSSgGssGgSSsfF",
        "FfSSSSgGGgSSSsfF",
        "FfSrSSSSSSSSrsfF",
        "FfsssssssssssssF",
        "FfffffffffffffFF",
        "FFFFFFFFFFFFFFFF"]),
    # a coin press: a stone frame, the iron press plate with its screw above, a gold coin under it, a slot below
    "mint_press": ({
        "F": "#5b5b60", "f": "#77777d", "I": "#3a3c42", "i": "#55585f", "w": "#9a9ea8", "G": "#f2c84b", "g": "#b8862b",
        "d": "#1e1f24", "c": "#d8d8dc"}, [
        "FFFFFFFFFFFFFFFF",
        "FffffffwwfffffffF"[:16],
        "FfIIIIIwwIIIIIfF",
        "FfIiiiiwwiiiiIfF",
        "FfIIIIIIIIIIIIfF",
        "FfffffiIIiffffffF"[:16],
        "FffffgGGGGgfffff"[:15] + "F",
        "FfffgGGcGGGgffff"[:15] + "F",
        "FfffGGcGGGGGffff"[:15] + "F",
        "FfffGGGGGGcGffff"[:15] + "F",
        "FfffgGGGGcGgffff"[:15] + "F",
        "FffffgGGGGgfffff"[:15] + "F",
        "FfffffffffffffffF"[:16],
        "FfddddddddddddfF",
        "FffffffffffffffF",
        "FFFFFFFFFFFFFFFF"]),
    # a bounty board: dark wood planks, two pinned notices, the middle one a red marked wanted poster
    "bounty_board": ({
        "W": "#4a3020", "w": "#5e3d27", "l": "#6e4a30", "P": "#e8dcb8", "p": "#c9b98e", "R": "#a5312a", "n": "#2a2a2a",
        "k": "#3b2a1c"}, [
        "WWWWWWWWWWWWWWWW",
        "WwwwwwwwwwwwwwwW",
        "WlnPPPPWwnPPPPlW",
        "WlPpPpPPwPRRRPlW",
        "WwPPPPPPwPRkRPwW",
        "WwPpPPpPwPRRRPwW",
        "WkPPPPPPwPPPPPkW",
        "WkPpPpPPwPpPpPkW",
        "WlPPPPPPwPPPPPlW",
        "WlwwwwwwwPpPpPlW",
        "WwwnPPPPPPPPPPwW",
        "WwwPpPpPpPpPpPwW",
        "WkwPPPPPPPPPPPkW",
        "WkwPpPpPpPpPpPkW",
        "WwwwwwwwwwwwwwwW",
        "WWWWWWWWWWWWWWWW"]),
    # a guild board: light oak with a gold rim, a blue guild banner with a gold mark, two notices either side
    "guild_board": ({
        "G": "#c9a234", "O": "#a8834e", "o": "#8d6c3e", "B": "#2f4f8f", "b": "#203a6c", "Y": "#f0c84a", "P": "#ece2c4",
        "p": "#c9bd98", "n": "#2a2a2a"}, [
        "GGGGGGGGGGGGGGGG",
        "GOOOOOoOOoOOOOOG",
        "GOnPPOBBBBOnPPOG",
        "GOPpPOBYYBOPpPOG",
        "GOPPPOBYYBOPPPOG",
        "GOPpPOBBBBOPpPOG",
        "GOPPPObYYbOPPPOG",
        "GOoooOBBBBOoooOG",
        "GOOOOObBBbOOOOOG",
        "GOnPPOOBbOOnPPOG",
        "GOPpPOOObOOPpPOG",
        "GOPPPOOOOOOPPPOG",
        "GOPpPOoOOoOPpPOG",
        "GOoooOOOOOOoooOG",
        "GOOOOOOoOOOOOOOG",
        "GGGGGGGGGGGGGGGG"]),
    # the Charter desk's face: a dark wood panel holding the kingdom's charter, a scroll with a red wax seal
    "charter_desk": ({
        "W": "#3b2516", "w": "#523320", "S": "#efe3c0", "s": "#cbbb8e", "t": "#8a6a3c", "R": "#b02a2a", "r": "#7a1c1c",
        "Y": "#e0ad38"}, [
        "WWWWWWWWWWWWWWWW",
        "WwwwwwwwwwwwwwwW",
        "WwtSSSSSSSSSStwW",
        "WwttsssssssssttW"[:15] + "W",
        "WwwSssSsSSssSwwW",
        "WwwSSSSSSSSSSwwW",
        "WwwSssSSsSsSSwwW",
        "WwwSSSSSSSSSSwwW",
        "WwwSsSsSSsSSSwwW",
        "WwwSSSSSSrRRSwwW",
        "WwwSssSSrRYRrwwW"[:15] + "W",
        "WwwSSSSSSrRRSwwW",
        "WwtsssssssssstwW",
        "WwtSSSSSSSSSStwW",
        "WwwwwwwwwwwwwwwW",
        "WWWWWWWWWWWWWWWW"]),
    # the Fortune machine's face: a gold cabinet, a dark window with three reels (a cherry, a seven, a bar) and a coin slot
    "fortune_machine": ({
        "G": "#e0ad38", "g": "#b8862b", "D": "#1c1d22", "W": "#f4f1e8", "R": "#d8283c", "r": "#8a1828", "L": "#3f9a3a",
        "s": "#4a3a1a", "B": "#2f4f8f"}, [
        "GGGGGGGGGGGGGGGG",
        "GgggggggggggggGG"[:15] + "G",
        "GgRRRRRRRRRRRRgG",
        "GgRrrrrrrrrrrRgG",
        "GgDDDDDDDDDDDDgG",
        "GgDWWWDWWWDWWWDgG"[:15] + "G",
        "GgDWLWDWRRDWBWDgG"[:15] + "G",
        "GgDRRWDWWRDWBWDgG"[:15] + "G",
        "GgDRRWDWRWDWBWDgG"[:15] + "G",
        "GgDWWWDWRWDWWWDgG"[:15] + "G",
        "GgDDDDDDDDDDDDgG",
        "GgggggggggggggGG"[:15] + "G",
        "GgggggssssgggggG",
        "GgggggggggggggGG"[:15] + "G",
        "GgggggggggggggGG"[:15] + "G",
        "GGGGGGGGGGGGGGGG"]),
}


def paint(palette, rows):
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y, row in enumerate(rows):
        row = (row + row[-1] * 16)[:16]
        for x, ch in enumerate(row):
            px[x, y] = rgb(palette[ch])
    return img


def main():
    tex = os.path.join(ASSETS, "textures", "block")
    models = os.path.join(ASSETS, "models", "block")
    os.makedirs(tex, exist_ok=True)
    os.makedirs(models, exist_ok=True)
    os.makedirs(BEDROCK_ICONS, exist_ok=True)
    for name, (palette, rows) in FACES.items():
        assert len(rows) == 16, name
        img = paint(palette, rows)
        img.save(os.path.join(tex, name + ".png"))
        img.save(os.path.join(BEDROCK_ICONS, name + ".png"))
        with open(os.path.join(models, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump({"parent": "minecraft:block/cube_all", "textures": {"all": f"kingdoms:block/{name}"}}, f, indent=2)
            f.write("\n")
    print(len(FACES), "station faces, block models and Bedrock icons")


if __name__ == "__main__":
    main()
