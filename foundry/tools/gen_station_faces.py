"""The station blocks as plain cubes (the Bounty Board and Guild Board; the Bank strongbox, Mint
press, Charter desk and Fortune machine keep their look, owner's picks) (owner, 2026-11-11: "it should just be a block representing the board face since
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
