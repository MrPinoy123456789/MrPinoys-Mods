"""Redraws each cut picture at Minecraft painting density (16 px per block). Writes out/<id>.png, sizes.json and a
contact sheet. Sizes are mixed: 4x4 showpieces, 3x3 for most, 2x2 for simple icons."""
import json, os
import numpy as np
from PIL import Image, ImageDraw

SRC = r'A:/winTemp/claude/eee4068fc8898d13/dff6e475-d8ef-4336-857e-481c63310923/images/1.webp'
im = Image.open('sheet_fixed.png' if os.path.exists('sheet_fixed.png') else SRC).convert('RGB')  # fins.py repaints the Merfolk ears first
raw = json.load(open('boxes.json'))

# id, title, blocks. Order follows the sheet: panel, row, column.
NAMES = {
 'kingdom': [['king_cat:The Cat King:3', 'skeleton_toast:Bone Dry:3', 'dragon_hoard:Mine, All Mine:4', 'wizard_fishing:Gone Fishing:3', 'cow_and_chicken:Cow, Airborne:3'],
             ['watchtower:The Watchtower:3', 'creeper_king:Long May He Hiss:3', 'knight_on_holiday:Knight Off:4', 'sheep_stack:Sheep Stack:3', 'sleeping_fox:Fox Nap:2'],
             ['night_dragon:Night Flight:3', 'old_wizard:The Old Wizard:3', 'wanted_chicken:Wanted:3', 'unicorn_knight:Sir Sparkle:3', 'tavern_mug:The Usual:2']],
 'races':   [['merfolk_king:King of the Tide:4', 'human_bannerman:For the Realm:3', 'forest_fae:The Fae:3', 'fairy_toadstool:Fairy Light:3', 'dwarf_ale:Dwarven Cheer:3'],
             ['goblin_gold:Goblin Gold:3', 'sheldorian_harvest:The Harvester:3', 'tavern_friends:Three Races Walk Into a Bar:4', 'sheldorian_forever:Sheldorian Forever:3', 'royal_nap:Royal Nap:2'],
             ['no_creepers:No Creepers:3', 'wizard_cat:The Familiar:3', 'sunset_company:The Company:3', 'fish_good:Fish Good:3', 'sky_tower:Sky Tower:3']],
 'life':    [['ale:Ale:2', 'feast:The Feast:3', 'lute:The Lute:2', 'treasure_chest:Treasure:3', 'potion:Potion:2'],
             ['dragon_egg:The Egg:2', 'night_witch:Night Witch:3', 'black_cat:Black Cat:2', 'old_map:The Map:2', 'amethyst:Amethyst:2'],
             ['golem:The Golem:3', 'forest_gate:Forest Gate:3', 'sword_in_stone:Sword in the Stone:3', 'crown:The Crown:2', 'white_tree:The White Tree:2']],
 'good':    [['old_friends:Old Friends:3', 'the_bard:The Bard:3', 'skeleton_dance:Dance Macabre:3', 'two_cats:Two Cats:2', 'hay_nap:Hay Nap:2'],
             ['snowman:Snowman:2', 'penguin_king:Penguin King:2', 'slime_king:Slime King:2', 'mushroom_house:Mushroom House:3', 'lantern_cat:Rainy Night:2'],
             ['airship:The Airship:3', 'dusk_castle:Castle at Dusk:3', 'rainbow:Rainbow:2', 'stone_portal:The Portal:3', 'crescent_moon:Crescent Moon:2']],
}

# Rebuild each box from its row: full row height, and columns widened to an even gutter, so dark-edged pictures are whole.
PANEL_X = {'kingdom': (0, 768), 'races': (768, 1536), 'life': (0, 768), 'good': (768, 1536)}
boxes = {}
for panel in NAMES:
    for r in range(3):
        row = [raw[f'{panel}_{r}_{c}'] for c in range(5)]
        top, bottom = min(b[1] for b in row), max(b[3] for b in row)
        for c in range(5):
            x0, _, x1, _ = row[c]
            left_edge = row[c - 1][2] if c else PANEL_X[panel][0] + 2
            right_edge = row[c + 1][0] if c < 4 else PANEL_X[panel][1] - 2
            # Leave about 8 px of gutter between neighbours; never shrink a found box.
            x0 = min(x0, left_edge + (8 if c else 6))
            x1 = max(x1, right_edge - (8 if c < 4 else 6))
            boxes[(panel, r, c)] = (x0, top, x1, bottom)

# Owner, 2026-11-16: left out of the pack.
SKIP = {'old_friends', 'human_bannerman', 'golem', 'airship', 'ale', 'old_wizard', 'skeleton_dance', 'sheldorian_forever'}
os.makedirs('out', exist_ok=True)
sizes = {}
tiles = []
for panel, rows in NAMES.items():
    for r, row in enumerate(rows):
        for c, spec in enumerate(row):
            pid, title, blocks = spec.split(':'); blocks = int(blocks)
            if pid in SKIP:
                continue
            px = blocks * 16
            crop = im.crop(boxes[(panel, r, c)])
            # Trim a thin dark frame the sheet drew round each picture.
            crop = crop.crop((3, 3, crop.width - 3, crop.height - 3))
            # Pictures are a little off square: crop half the difference, squash the rest.
            w, h = crop.size
            if h > w:
                cut = (h - w) // 4; crop = crop.crop((0, cut, w, h - cut))
            elif w > h:
                cut = (w - h) // 4; crop = crop.crop((cut, 0, w - cut, h))
            small = crop.resize((px, px), Image.BOX)
            # A limited palette, no dither, so it reads as pixel art at painting size.
            small = small.quantize(colors=40 if blocks >= 3 else 28, method=Image.MEDIANCUT, dither=Image.NONE).convert('RGB')
            small.save(f'out/{pid}.png')
            sizes[pid] = {'title': title, 'blocks': blocks, 'collection': panel}
            tiles.append((pid, title, blocks, small))
json.dump(sizes, open('sizes.json', 'w'), indent=1)

# Contact sheet: every painting at 4x, at its true relative size.
S = 4
cell = 64 * S + 16
sheet = Image.new('RGB', (10 * cell + 16, -(-len(tiles) // 10) * (cell + 18) + 16), (24, 22, 30))
d = ImageDraw.Draw(sheet)
for i, (pid, title, blocks, small) in enumerate(tiles):
    x = 16 + (i % 10) * cell; y = 16 + (i // 10) * (cell + 18)
    big = small.resize((small.width * S, small.height * S), Image.NEAREST)
    sheet.paste(big, (x, y + (64 * S - big.height)))
    d.text((x, y + 64 * S + 3), f'{title} {blocks}x{blocks}', fill=(230, 230, 230))
sheet.save('contact_sheet.png')
print(len(tiles), 'paintings;', {b: sum(1 for t in tiles if t[2] == b) for b in (2, 3, 4)})
