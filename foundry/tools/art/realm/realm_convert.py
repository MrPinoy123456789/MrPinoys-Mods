"""Run from tools/art/realm after realm_cut.py. Redraws the Races of the Realm pictures (owner, 2026-11-16) at vanilla painting density, 16 pixels a block with a
small palette, each sized for the vanilla painting it replaces. Writes realm/out/<vanilla id>.png, realm/map.json and
realm/contact_sheet.png. Columns of the sheet are its sizes: 1x1, 1x2, 2x1, 2x2, 4x2, 4x4 (width by height)."""
import json, os
from PIL import Image, ImageDraw

boxes = json.load(open('boxes.json'))
im = Image.open('sheet.png').convert('RGB')

# tile: (vanilla painting it repaints, title). 3_1 (the potion) has no free 1 by 2 slot and is left out.
MAP = {
    '0_0': ('kebab', 'Sun Hat'), '1_0': ('aztec', 'The Dryad'), '2_0': ('alban', 'Tail End'), '3_0': ('meditative', 'Royal Goo'),
    '0_1': ('wanderer', 'Harvest Watch'), '1_1': ('graham', 'Wisp'), '2_1': ('prairie_ride', 'The Trident'),
    '0_2': ('pool', 'Siren Shore'), '1_2': ('courbet', 'Fat Cat'), '2_2': ('sea', 'Hold the Line'), '3_2': ('sunset', 'The Old Mill'),
    '0_3': ('baroque', 'Tide Queen'), '1_3': ('humble', 'One More Round'), '2_3': ('match', 'The Tide Crest'), '3_3': ('bust', 'The Archmage'),
    '0_4': ('changing', 'Last Orders'), '1_4': ('finding', 'Finders Keepers'), '2_4': ('lowmist', 'The Plan'), '3_4': ('passage', 'The Long Walk'),
    '0_5': ('orb', 'Toadstool Throne'), '1_5': ('unpacked', 'House Rules'), '2_5': ('pointer', 'Dusk Dragon'), '3_5': ('pigscene', 'Harvest Day'),
}
SIZE = {0: (1, 1), 1: (1, 2), 2: (2, 1), 3: (2, 2), 4: (4, 2), 5: (4, 4)}

os.makedirs('out', exist_ok=True)
out = {}
tiles = []
for tile, (slot, title) in MAP.items():
    w, h = SIZE[int(tile.split('_')[1])]
    crop = im.crop(tuple(boxes[tile]))
    crop = crop.crop((4, 4, crop.width - 4, crop.height - 4))  # the thin frame the sheet drew round each picture
    # Off the painting's shape: crop half the difference, squash the rest (as convert.py did for the 52).
    want = w / h
    cw, ch = crop.size
    if cw / ch > want:
        cut = int((cw - ch * want) / 4)
        crop = crop.crop((cut, 0, cw - cut, ch))
    elif cw / ch < want:
        cut = int((ch - cw / want) / 4)
        crop = crop.crop((0, cut, cw, ch - cut))
    small = crop.resize((16 * w, 16 * h), Image.BOX)
    colours = 16 if w * h == 1 else 24 if w * h <= 2 else 32 if w * h <= 4 else 40
    small = small.quantize(colors=colours, method=Image.MEDIANCUT, dither=Image.NONE).convert('RGB')
    small.save(f'out/{slot}.png')
    out[slot] = {'tile': tile, 'title': title, 'width': w, 'height': h}
    tiles.append((slot, title, small))
json.dump(out, open('map.json', 'w'), indent=1)

# Contact sheet at 6x, real relative sizes, with the vanilla painting each one replaces.
S = 6
cols = 6
cell_w, cell_h = 64 * S + 20, 64 * S + 40
sheet = Image.new('RGB', (cols * cell_w + 20, -(-len(tiles) // cols) * cell_h + 20), (24, 22, 30))
d = ImageDraw.Draw(sheet)
for i, (slot, title, small) in enumerate(tiles):
    x = 20 + (i % cols) * cell_w
    y = 20 + (i // cols) * cell_h
    big = small.resize((small.width * S, small.height * S), Image.NEAREST)
    sheet.paste(big, (x, y + 64 * S - big.height))
    d.text((x, y + 64 * S + 4), f'{title}  (was {slot}, {small.width // 16}x{small.height // 16})', fill=(230, 230, 230))
sheet.save('contact_sheet.png')
print(len(tiles), 'paintings')
