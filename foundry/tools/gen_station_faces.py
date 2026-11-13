"""The station blocks as plain cubes (the Bounty Board, Guild Board, Order Board and Forge; the Bank strongbox, Mint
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
    # the Order Board (2026-11-12, Currency's Kingdom Orders): a spruce framed cork pin board, a header notice sealed in
    # green wax, and a row of order slips under it with ink tallies, pinned at the top
    "order_board": ({
        "F": "#5a3d22", "f": "#6f4c2b", "C": "#a8794a", "c": "#93673c", "P": "#ecdfb8", "p": "#cdbd92", "i": "#4a3a2a",
        "G": "#3f7a3a", "n": "#2a2a2a"}, [
        "FFFFFFFFFFFFFFFF",
        "FffffffffffffffF",
        "FfCCCnPPPPnCCCfF",
        "FfCcCPiiiiPCcCfF",
        "FfCCCPpPPpPCCCfF",
        "FfCcCPPGGPPCcCfF",
        "FfCCCCPGGPCCCCfF",
        "FfcCCCCCCCCCCcfF",
        "FfnPPCnPPCnPPCfF",
        "FfPiPCPiPCPiPCfF",
        "FfPpPCPpPCPpPCfF",
        "FfPiPCPiPCPiPCfF",
        "FfPPPCPPPCPPPCfF",
        "FfCcCCCcCCCcCCfF",
        "FffffffffffffffF",
        "FFFFFFFFFFFFFFFF"]),
    # the Forge (2026-11-12): a stone hearth, an anvil on its ledge and the coals glowing in the firebox under it
    "the_forge": ({
        "S": "#4b4b4f", "s": "#5f5f64", "d": "#262629", "A": "#7a808a", "a": "#9aa0aa", "h": "#c9ced6", "K": "#141416",
        "O": "#e8761c", "Y": "#ffc23a", "R": "#a8321a"}, [
        "SSSSSSSSSSSSSSSS",
        "SsssssssssssssdS",
        "SsdddddddddddddS",
        "SsdhhhhhhhhhhddS",
        "SsdaAAAAAAAAadsS",
        "SsddddAAAAddddsS",
        "SsddddAAAAddddsS",
        "SsdddaAAAAaddssS",
        "SsddaAAAAAAadssS",
        "SssddddddddddsdS",
        "SdKKKKKKKKKKKKdS",
        "SdKRORYOROYRORdS",
        "SdKOYOROYOROYOdS",
        "SdKRORYORYORORdS",
        "SddddddddddddddS",
        "SSSSSSSSSSSSSSSS"]),
}


# The top and bottom (owner, 2026-11-11: "make the top and bottom faces different"): the frame's own wood, no notices.
TOPS = {
    # the Bounty Board's dark wood, as planks: four boards with dark seams and a nail or two
    "bounty_board": ({"W": "#4a3020", "w": "#5e3d27", "l": "#6e4a30", "k": "#2e1d12", "n": "#2a2a2a"}, [
        "wwwwwwwwwwwwwwww",
        "wlwwwwwwwwwlwwww",
        "wwwwwlwwwwwwwwnw",
        "kkkkkkkkkkkkkkkk",
        "WWWWWWWWWWWWWWWW",
        "WwWWWWWWWlWWWWWW",
        "WWWWWWnWWWWWWwWW",
        "kkkkkkkkkkkkkkkk",
        "wwwwwwwwwwwwwwww",
        "wwwlwwwwwwwwwlww",
        "wnwwwwwwwwlwwwww",
        "kkkkkkkkkkkkkkkk",
        "WWWWWWWWWWWWWWWW",
        "WWWWWlWWWWWWWWWW",
        "WwWWWWWWWWWnWWWW",
        "kkkkkkkkkkkkkkkk"]),
    # the Guild Board's gold trimmed wood: the gold rim all round, light oak planks inside
    "guild_board": ({"G": "#c9a234", "g": "#a8862a", "O": "#a8834e", "o": "#8d6c3e", "s": "#6e5230"}, [
        "GGGGGGGGGGGGGGGG",
        "GOOOOOOOOOOOOOOG",
        "GOOOOoOOOOOOoOOG",
        "GOOOOOOOOOOOOOOG",
        "GssssssssssssssG",
        "GOOOOOOOOoOOOOOG",
        "GOoOOOOOOOOOOOOG",
        "GOOOOOOOOOOOOOOG",
        "GssssssssssssssG",
        "GOOOOOOOOOOOoOOG",
        "GOOOOoOOOOOOOOOG",
        "GOOOOOOOOOOOOOOG",
        "GssssssssssssssG",
        "GOOOOOOOoOOOOOOG",
        "GOOOOOOOOOOOOOOG",
        "GGGGGGGGGGGGGGGG"]),
    # the Order Board's spruce frame: the dark rim all round, spruce planks inside with seams and a nail or two
    "order_board": ({"F": "#5a3d22", "f": "#6f4c2b", "s": "#4a3119", "n": "#2a2a2a"}, [
        "FFFFFFFFFFFFFFFF",
        "FffffffffffffffF",
        "FffffnfffffffffF",
        "FssssssssssssssF",
        "FffffffffffffffF",
        "FfffffffffffnffF",
        "FffffffffffffffF",
        "FssssssssssssssF",
        "FffnfffffffffffF",
        "FffffffffffffffF",
        "FfffffffffnffffF",
        "FssssssssssssssF",
        "FffffffffffffffF",
        "FfffffnffffffffF",
        "FffffffffffffffF",
        "FFFFFFFFFFFFFFFF"]),
    # the Forge's hearth stone: stone bricks, staggered, with dark mortar
    "the_forge": ({"S": "#5f5f64", "s": "#4b4b4f", "m": "#36363a"}, [
        "SSSSSSSmSSSSSSSm",
        "SsSSSSSmSSSsSSSm",
        "SSSSSSSmSSSSSSSm",
        "mmmmmmmmmmmmmmmm",
        "SSSmSSSSSSSmSSSS",
        "SSSmSSsSSSSmSSsS",
        "SSSmSSSSSSSmSSSS",
        "mmmmmmmmmmmmmmmm",
        "SSSSSSSmSSSSSSSm",
        "SSsSSSSmSSSSSsSm",
        "SSSSSSSmSSSSSSSm",
        "mmmmmmmmmmmmmmmm",
        "SSSmSSSSSSSmSSSS",
        "SsSmSSSSSsSmSSSS",
        "SSSmSSSSSSSmSSSS",
        "mmmmmmmmmmmmmmmm"]),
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
        model = {"parent": "minecraft:block/cube_all", "textures": {"all": f"kingdoms:block/{name}"}}
        if name in TOPS:
            top_palette, top_rows = TOPS[name]
            assert len(top_rows) == 16 and all(len(r) == 16 for r in top_rows), name + " top"
            paint(top_palette, top_rows).save(os.path.join(tex, name + "_top.png"))
            # the same face on the four sides, the plain wood on the top and bottom
            model = {"parent": "minecraft:block/cube_column",
                     "textures": {"side": f"kingdoms:block/{name}", "end": f"kingdoms:block/{name}_top"}}
        with open(os.path.join(models, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(model, f, indent=2)
            f.write("\n")
    print(len(FACES), "station faces, block models and Bedrock icons")


if __name__ == "__main__":
    main()
