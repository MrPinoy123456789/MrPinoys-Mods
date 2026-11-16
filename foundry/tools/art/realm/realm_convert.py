"""Run from tools/art/realm after realm_cut.py. Redraws the Races of the Realm pictures (owner, 2026-11-16) at vanilla
painting density, 16 pixels a block with a small palette, each sized for the vanilla painting it replaces. Writes
out/<vanilla id>.png, map.json and contact_sheet.png. Columns of the sheet are its sizes: 1x1, 1x2, 2x1, 2x2, 4x2,
4x4 (width by height).

Owner's swaps, 2026-11-16: Sun Hat, The Trident, House Rules, Last Orders and Hold the Line came out; their places
show Burning Skull (shrunk to 1x1), Graham, Pigscene (vanilla art, kept in vanilla/), the Arquebus (arquebus.png) and
Sea's own art again. Siren Shore's merfolk is recoloured to FroggieLiz2005's Dusk fins: #615880 main, #8F1D2B tips.
"""
import colorsys, json, os
from PIL import Image, ImageDraw

boxes = json.load(open('boxes.json'))
im = Image.open('sheet.png').convert('RGB')

# vanilla painting it repaints: (source, title). A source is a sheet tile (row_col), vanilla:<painting> for Mojang's own
# art moved to another place (it keeps that painting's title and author), or a file here. The potion (3_1) is unused.
MAP = {
    'kebab': ('vanilla:burning_skull', None), 'aztec': ('1_0', 'The Dryad'), 'alban': ('2_0', 'Tail End'),
    'meditative': ('3_0', 'Royal Goo'),
    'wanderer': ('0_1', 'Harvest Watch'), 'graham': ('1_1', 'Wisp'), 'prairie_ride': ('vanilla:graham', None),
    'pool': ('0_2', 'Siren Shore'), 'courbet': ('1_2', 'Fat Cat'), 'sunset': ('3_2', 'The Old Mill'),
    'baroque': ('0_3', 'Tide Queen'), 'humble': ('1_3', 'One More Round'), 'match': ('2_3', 'The Tide Crest'),
    'bust': ('3_3', 'The Archmage'),
    'changing': ('arquebus.png', 'The Arquebus'), 'finding': ('1_4', 'Finders Keepers'), 'lowmist': ('2_4', 'The Plan'),
    'passage': ('3_4', 'The Long Walk'),
    'orb': ('0_5', 'Toadstool Throne'), 'unpacked': ('vanilla:pigscene', None), 'pointer': ('2_5', 'Dusk Dragon'),
    'pigscene': ('3_5', 'Harvest Day'),
}
SIZE = {'kebab': (1, 1), 'aztec': (1, 1), 'alban': (1, 1), 'meditative': (1, 1), 'wanderer': (1, 2), 'graham': (1, 2),
        'prairie_ride': (1, 2), 'pool': (2, 1), 'courbet': (2, 1), 'sunset': (2, 1), 'baroque': (2, 2), 'humble': (2, 2),
        'match': (2, 2), 'bust': (2, 2), 'changing': (4, 2), 'finding': (4, 2), 'lowmist': (4, 2), 'passage': (4, 2),
        'orb': (4, 4), 'unpacked': (4, 4), 'pointer': (4, 4), 'pigscene': (4, 4)}


def hexrgb(h):
    h = h.lstrip('#')
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


# Siren Shore's merfolk, owner 2026-11-16: "more vibrant and closer to #8F1D2B". Shadows in the Dusk purple (#615880),
# the body in crimson round #8F1D2B; tips a brighter crimson.
DUSK = [hexrgb(c) for c in ('#2e1a3a', '#615880', '#8f1d2b', '#b8323f')]
TIPS = [hexrgb(c) for c in ('#8f1d2b', '#c42a3c', '#e85a66')]


def siren_dusk(tile):
    """Siren Shore's merfolk in the Dusk colours: her teal hair, tail and ear fins go to the purple ramp by brightness, and
    the tips (the ear fins' outer points and the tail fluke's end) to crimson; the purple rock under the tail keeps its
    colour because only blue and teal change. Skin, crown, the scales' gold and the sea stay.
    Hair and ear fins are flood filled from points inside them, stopping at the outline; the tail is drawn round by hand,
    because its top edge touches the sea of the same blue. Points are in the sheet tile's own pixels (277 by 243)."""
    from collections import deque
    px = tile.load()
    w, h = tile.size

    def hls(x, y):
        r, g, b = px[x, y]
        hue, light, sat = colorsys.rgb_to_hls(r / 255, g / 255, b / 255)
        return hue * 360, light, sat

    def flood(seeds, ok, box):
        seen = {s for s in seeds if ok(*s)}
        q = deque(seen)
        while q:
            x, y = q.popleft()
            for n in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                if n not in seen and box[0] <= n[0] < box[2] and box[1] <= n[1] < box[3] and ok(*n):
                    seen.add(n)
                    q.append(n)
        return seen

    def hair_ok(x, y):
        hue, light, sat = hls(x, y)
        return 170 <= hue <= 218 and sat > 0.55 and 0.07 < light < 0.5

    def fin_ok(x, y):
        hue, light, sat = hls(x, y)
        return light > 0.22 and sat < 0.7 and not (light > 0.68 and sat > 0.85)

    hair = flood([(25, 105), (35, 110), (15, 120), (60, 100), (45, 130), (70, 60), (80, 45), (80, 33), (95, 30), (65, 40)],
                 hair_ok, (10, 10, 150, 170))
    ear = flood([(40, 57), (35, 52), (48, 62), (30, 48)], fin_ok, (15, 30, 80, 90))
    outline = Image.new('L', tile.size, 0)
    ImageDraw.Draw(outline).polygon([(133, 130), (150, 137), (173, 138), (200, 142), (227, 150), (243, 163), (253, 180),
                                     (258, 200), (262, 243), (150, 243), (150, 200), (132, 157)], fill=1)
    inside = outline.load()
    tail = set()
    for y in range(h):
        for x in range(w):
            if inside[x, y]:
                hue, light, sat = hls(x, y)
                if 160 <= hue <= 225 and sat > 0.35 and 0.07 < light < 0.6:
                    tail.add((x, y))

    def paint(points, tips):
        # spread each part's own brightness over the whole ramp, so it reads vivid rather than one dull shade
        lights = sorted(hls(x, y)[1] for x, y in points)
        if not lights:
            return
        lo, hi = lights[len(lights) // 20], lights[-len(lights) // 20 - 1]
        for x, y in list(points):
            t = (hls(x, y)[1] - lo) / max(1e-6, hi - lo)
            ramp = TIPS if tips(x, y) else DUSK
            px[x, y] = ramp[max(0, min(len(ramp) - 1, int(t * len(ramp))))]

    paint(hair, lambda x, y: False)
    paint(ear, lambda x, y: x < 50)
    paint(tail, lambda x, y: y + (x - 150) * 0.25 > 236)
    return tile


def from_sheet(tile):
    crop = im.crop(tuple(boxes[tile]))
    if tile == '0_2':
        crop = siren_dusk(crop)
    return crop.crop((4, 4, crop.width - 4, crop.height - 4))  # the thin frame the sheet drew round each picture


def fit(crop, w, h):
    """Off the painting's shape: crop half the difference, squash the rest (as convert.py did for the 52)."""
    want = w / h
    cw, ch = crop.size
    if cw / ch > want:
        cut = int((cw - ch * want) / 4)
        crop = crop.crop((cut, 0, cw - cut, ch))
    elif cw / ch < want:
        cut = int((ch - cw / want) / 4)
        crop = crop.crop((0, cut, cw, ch - cut))
    return crop


os.makedirs('out', exist_ok=True)
for old in os.listdir('out'):
    os.remove(os.path.join('out', old))
out = {}
tiles = []
for slot, (source, title) in MAP.items():
    w, h = SIZE[slot]
    colours = 16 if w * h == 1 else 24 if w * h <= 2 else 32 if w * h <= 4 else 40
    entry = {'source': source, 'width': w, 'height': h}
    if source.startswith('vanilla:'):
        art = Image.open(os.path.join('vanilla', source[8:] + '.png')).convert('RGB')
        if art.size != (16 * w, 16 * h):
            art = art.resize((16 * w, 16 * h), Image.BOX).quantize(colors=colours, method=Image.MEDIANCUT, dither=Image.NONE).convert('RGB')
        entry['vanilla'] = source[8:]
        label = source[8:].replace('_', ' ').title()
    else:
        crop = from_sheet(source) if '_' in source and not source.endswith('.png') else Image.open(source).convert('RGB')
        art = fit(crop, w, h).resize((16 * w, 16 * h), Image.BOX)
        art = art.quantize(colors=colours, method=Image.MEDIANCUT, dither=Image.NONE).convert('RGB')
        entry['title'] = title
        label = title
    art.save(f'out/{slot}.png')
    out[slot] = entry
    tiles.append((slot, label, art))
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
    d.text((x, y + 64 * S + 4), f'{title}  (on {slot}, {small.width // 16}x{small.height // 16})', fill=(230, 230, 230))
sheet.save('contact_sheet.png')
print(len(tiles), 'paintings')
