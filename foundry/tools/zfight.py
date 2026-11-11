"""Finds and fixes z-fighting in Java block and item models: two faces that face the same way, lie in one plane and
overlap, so the game draws both at the same depth and they flicker into each other (owner report, 2026-11-11).

    python tools/zfight.py            list every model with such faces, pair by pair; exit 1 if any
    python tools/zfight.py --fix      move each overlay out so it sits in front, then list what is left

A fix moves the smaller of the two faces (the overlay, a stripe or a stud on a bigger part) out along its own facing by
STEP pixels, and repeats until no pair is left, so overlays stacked three deep end up STEP apart. Faces that face each
other (two boxes touching) never show together and are not counted. Generators call separate() on each model before
writing it, and CoreSuite runs the same check in Java (foundry.core.ModelOverlap), so the build fails if one comes back.
"""
import json, math, os, sys, glob
EPS_PLANE = 1e-4
MIN_AREA = 1e-3
NORMALS = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}

def rot_point(p, rot):
    if not rot: return p
    o = rot.get("origin", [8, 8, 8]); a = math.radians(rot.get("angle", 0)); ax = rot.get("axis", "y")
    x, y, z = p[0]-o[0], p[1]-o[1], p[2]-o[2]
    c, s = math.cos(a), math.sin(a)
    if rot.get("rescale"):
        k = 1/math.cos(a) if abs(math.cos(a)) > 1e-9 else 1
        if ax == "x": y, z = y*k, z*k
        elif ax == "y": x, z = x*k, z*k
        else: x, y = x*k, y*k
    if ax == "x": y, z = y*c - z*s, y*s + z*c
    elif ax == "y": x, z = x*c + z*s, -x*s + z*c
    else: x, y = x*c - y*s, x*s + y*c
    return (x+o[0], y+o[1], z+o[2])

def face_quad(f, t, name):
    x0, y0, z0 = f; x1, y1, z1 = t
    return {"north": [(x0,y0,z0),(x1,y0,z0),(x1,y1,z0),(x0,y1,z0)], "south": [(x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)],
            "west": [(x0,y0,z0),(x0,y0,z1),(x0,y1,z1),(x0,y1,z0)], "east": [(x1,y0,z0),(x1,y0,z1),(x1,y1,z1),(x1,y1,z0)],
            "down": [(x0,y0,z0),(x1,y0,z0),(x1,y0,z1),(x0,y0,z1)], "up": [(x0,y1,z0),(x1,y1,z0),(x1,y1,z1),(x0,y1,z1)]}[name]

def sub(a,b): return tuple(a[i]-b[i] for i in range(3))
def dot(a,b): return sum(a[i]*b[i] for i in range(3))
def cross(a,b): return (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])

def area2(poly):
    s = 0
    for i in range(len(poly)):
        a, b = poly[i], poly[(i+1) % len(poly)]
        s += a[0]*b[1] - b[0]*a[1]
    return s/2

def clip(subject, clipper):
    def inside(p, a, b): return (b[0]-a[0])*(p[1]-a[1]) - (b[1]-a[1])*(p[0]-a[0]) >= -1e-9
    def inter(p, q, a, b):
        x1,y1=p; x2,y2=q; x3,y3=a; x4,y4=b
        den=(x1-x2)*(y3-y4)-(y1-y2)*(x3-x4)
        if abs(den)<1e-12: return q
        t=((x1-x3)*(y3-y4)-(y1-y3)*(x3-x4))/den
        return (x1+t*(x2-x1), y1+t*(y2-y1))
    out = subject
    for i in range(len(clipper)):
        a, b = clipper[i], clipper[(i+1) % len(clipper)]
        inp, out = out, []
        if not inp: break
        for j in range(len(inp)):
            p, q = inp[j], inp[(j+1) % len(inp)]
            if inside(q, a, b):
                if not inside(p, a, b): out.append(inter(p, q, a, b))
                out.append(q)
            elif inside(p, a, b): out.append(inter(p, q, a, b))
    return out

def faces_of(el):
    f, t = el["from"], el["to"]; rot = el.get("rotation")
    out = []
    for name, face in el.get("faces", {}).items():
        quad = [rot_point(p, rot) for p in face_quad(f, t, name)]
        n = rot_point(tuple(8 + v for v in NORMALS[name]), rot) if rot else None
        n = sub(n, rot_point((8,8,8), rot)) if rot else NORMALS[name]
        L = math.sqrt(dot(n, n)); n = tuple(v/L for v in n)
        e1 = sub(quad[1], quad[0]); e2 = sub(quad[3], quad[0])
        if dot(cross(e1, e2), cross(e1, e2)) < 1e-12: continue  # degenerate face (zero size)
        out.append((name, n, quad))
    return out

def overlaps(model):
    els = model.get("elements", [])
    fs = [(i, faces_of(el)) for i, el in enumerate(els)]
    found = []
    for a in range(len(fs)):
        for b in range(a+1, len(fs)):
            for (na, nva, qa) in fs[a][1]:
                for (nb, nvb, qb) in fs[b][1]:
                    if dot(nva, nvb) < 0.99999: continue
                    if abs(dot(nva, qa[0]) - dot(nvb, qb[0])) > EPS_PLANE: continue
                    # project onto plane
                    u = sub(qa[1], qa[0]); u = tuple(v/math.sqrt(dot(u,u)) for v in u); w = cross(nva, u)
                    pa = [(dot(p,u), dot(p,w)) for p in qa]; pb = [(dot(p,u), dot(p,w)) for p in qb]
                    if area2(pa) < 0: pa = pa[::-1]
                    if area2(pb) < 0: pb = pb[::-1]
                    inter = clip(pa, pb)
                    ar = abs(area2(inter)) if len(inter) >= 3 else 0
                    if ar > MIN_AREA:
                        found.append((fs[a][0], na, fs[b][0], nb, round(ar, 3)))
    return found

STEP = 0.02
OUT = {"east": (0, "to"), "west": (0, "from"), "up": (1, "to"), "down": (1, "from"), "south": (2, "to"), "north": (2, "from")}


def face_area(el, name):
    f, t = el["from"], el["to"]
    axes = [a for a in range(3) if a != OUT[name][0]]
    return abs(t[axes[0]] - f[axes[0]]) * abs(t[axes[1]] - f[axes[1]])


def separate(model, step=STEP, rounds=12):
    """Moves overlays out until no same-facing coplanar faces overlap. Changes model in place; returns how many moves."""
    els = model.get("elements", [])
    moves = 0
    for _ in range(rounds):
        pairs = overlaps(model)
        if not pairs:
            break
        moved = set()
        for a, fa, b, fb, _area in pairs:
            # the smaller face is the overlay; a tie moves the later element, which a modeller adds on top
            pick = (a, fa) if face_area(els[a], fa) < face_area(els[b], fb) else (b, fb)
            if pick in moved:
                continue
            moved.add(pick)
            i, name = pick
            axis, end = OUT[name]
            el = els[i]
            el[end] = list(el[end])
            el[end][axis] = round(el[end][axis] + (step if end == "to" else -step), 4)
            moves += 1
    return moves


def model_files(root):
    return sorted(glob.glob(os.path.join(root, "examples", "assets", "*", "models", "**", "*.json"), recursive=True))


def main():
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
    fix = "--fix" in sys.argv
    left = 0
    for path in model_files(root):
        with open(path, encoding="utf-8-sig") as f:
            text = f.read()
        model = json.loads(text)
        if "elements" not in model:
            continue
        if fix and separate(model):
            # keep each file's own indent (generators write 1 or 2 spaces)
            indent = 1 if text.lstrip("{").lstrip("\r\n").startswith(" \"") else 2
            with open(path, "w", encoding="utf8", newline="\n") as f:
                json.dump(model, f, indent=indent, ensure_ascii=False)
                f.write("\n")
        pairs = overlaps(model)
        if pairs:
            left += len(pairs)
            print(f"{os.path.relpath(path, root)}: {len(pairs)} overlapping face pairs")
            for a, fa, b, fb, area in pairs:
                print(f"    element {a} {fa} and element {b} {fb}, {area} square pixels")
    print("no overlapping faces" if not left else f"{left} overlapping face pairs")
    sys.exit(1 if left else 0)


if __name__ == "__main__":
    main()
