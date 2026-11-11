package foundry.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds z-fighting in a model (owner report, 2026-11-11): two faces that face the same way, lie in one plane and overlap,
 * so the game draws both at the same depth and they flicker into each other. Faces that face each other (two boxes
 * touching) never show together and are not counted. The same rule as tools/zfight.py, which also fixes them; CoreSuite
 * runs this over every model we ship so a new one fails the build.
 *
 * <p>Reads Java block and item models ({@code elements} with from, to, faces and a one axis rotation) and Bedrock
 * geometry ({@code cubes} with origin, size, inflate, a three axis rotation about a pivot, and per face uv).
 */
public final class ModelOverlap {
    private ModelOverlap() {}

    /** One overlapping pair: element or cube indexes, face names, and the shared area in square pixels. */
    public record Pair(int a, String faceA, int b, String faceB, double area) {
        @Override
        public String toString() {
            return "element " + a + " " + faceA + " and element " + b + " " + faceB + ", " + Math.round(area * 1000) / 1000.0 + " square pixels";
        }
    }

    private record Face(int element, String name, double[] normal, double[][] quad) {}

    static final String[] FACES = {"north", "south", "east", "west", "up", "down"};
    private static final double PLANE = 1e-4;
    private static final double MIN_AREA = 1e-3;

    /** The overlapping pairs in a Java model's elements; empty when it has none or no elements. */
    public static List<Pair> javaModel(JsonObject model) {
        List<Face> faces = new ArrayList<>();
        JsonArray els = model.has("elements") ? model.getAsJsonArray("elements") : new JsonArray();
        for (int i = 0; i < els.size(); i++) {
            JsonObject el = els.get(i).getAsJsonObject();
            double[] f = vec(el.getAsJsonArray("from")), t = vec(el.getAsJsonArray("to"));
            double[][] m = identity();
            double[] origin = {8, 8, 8};
            if (el.has("rotation")) {
                JsonObject r = el.getAsJsonObject("rotation");
                double angle = r.has("angle") ? r.get("angle").getAsDouble() : 0;
                String axis = r.has("axis") ? r.get("axis").getAsString() : "y";
                if (r.has("origin")) origin = vec(r.getAsJsonArray("origin"));
                m = axis.equals("x") ? rotX(angle) : axis.equals("y") ? rotY(angle) : rotZ(angle);
                if (r.has("rescale") && r.get("rescale").getAsBoolean() && Math.abs(Math.cos(Math.toRadians(angle))) > 1e-9) {
                    double k = 1 / Math.cos(Math.toRadians(angle));
                    double[] s = {axis.equals("x") ? 1 : k, axis.equals("y") ? 1 : k, axis.equals("z") ? 1 : k};
                    m = mul(m, new double[][] {{s[0], 0, 0}, {0, s[1], 0}, {0, 0, s[2]}});
                }
            }
            JsonObject fs = el.has("faces") ? el.getAsJsonObject("faces") : new JsonObject();
            for (String name : fs.keySet()) add(faces, i, name, f, t, m, origin);
        }
        return pairs(faces);
    }

    /** The overlapping pairs among a Bedrock geometry's cubes (all bones together). */
    public static List<Pair> bedrockCubes(List<JsonObject> cubes) {
        List<Face> faces = new ArrayList<>();
        for (int i = 0; i < cubes.size(); i++) {
            JsonObject c = cubes.get(i);
            double[] o = vec(c.getAsJsonArray("origin")), s = vec(c.getAsJsonArray("size"));
            double inflate = c.has("inflate") ? c.get("inflate").getAsDouble() : 0;
            double[] f = {o[0] - inflate, o[1] - inflate, o[2] - inflate};
            double[] t = {o[0] + s[0] + inflate, o[1] + s[1] + inflate, o[2] + s[2] + inflate};
            double[] r = c.has("rotation") ? vec(c.getAsJsonArray("rotation")) : new double[3];
            double[] pivot = c.has("pivot") ? vec(c.getAsJsonArray("pivot")) : new double[3];
            double[][] m = mul(rotZ(r[2]), mul(rotY(r[1]), rotX(r[0])));
            List<String> names = new ArrayList<>();
            if (c.has("uv") && c.get("uv").isJsonObject()) names.addAll(c.getAsJsonObject("uv").keySet());
            else names.addAll(List.of(FACES));  // box uv: every face is drawn
            for (String name : names) add(faces, i, name, f, t, m, pivot);
        }
        return pairs(faces);
    }

    private static void add(List<Face> out, int element, String name, double[] f, double[] t, double[][] m, double[] origin) {
        double[][] quad = quad(name, f, t);
        if (quad == null) return;
        for (int k = 0; k < 4; k++) quad[k] = apply(m, quad[k], origin);
        double[] n = norm(apply(m, normal(name), new double[3]));
        if (len(cross(sub(quad[1], quad[0]), sub(quad[3], quad[0]))) < 1e-9) return;  // a face of no size
        out.add(new Face(element, name, n, quad));
    }

    private static List<Pair> pairs(List<Face> faces) {
        List<Pair> out = new ArrayList<>();
        for (int i = 0; i < faces.size(); i++) {
            for (int j = i + 1; j < faces.size(); j++) {
                Face a = faces.get(i), b = faces.get(j);
                if (a.element() == b.element() || dot(a.normal(), b.normal()) < 0.99999) continue;
                if (Math.abs(dot(a.normal(), a.quad()[0]) - dot(b.normal(), b.quad()[0])) > PLANE) continue;
                double[] u = norm(sub(a.quad()[1], a.quad()[0]));
                double[] w = cross(a.normal(), u);
                double area = overlap(flat(a.quad(), u, w), flat(b.quad(), u, w));
                if (area > MIN_AREA) {
                    Face lo = a.element() < b.element() ? a : b, hi = lo == a ? b : a;
                    out.add(new Pair(lo.element(), lo.name(), hi.element(), hi.name(), area));
                }
            }
        }
        return out;
    }

    private static double[][] flat(double[][] quad, double[] u, double[] w) {
        double[][] p = new double[4][];
        for (int k = 0; k < 4; k++) p[k] = new double[] {dot(quad[k], u), dot(quad[k], w)};
        if (signedArea(p) < 0) for (int k = 0; k < 2; k++) { double[] x = p[k]; p[k] = p[3 - k]; p[3 - k] = x; }
        return p;
    }

    /** The area two convex polygons share (Sutherland and Hodgman clipping). */
    private static double overlap(double[][] subject, double[][] clipper) {
        List<double[]> out = new ArrayList<>(List.of(subject));
        for (int i = 0; i < clipper.length && !out.isEmpty(); i++) {
            double[] a = clipper[i], b = clipper[(i + 1) % clipper.length];
            List<double[]> in = out;
            out = new ArrayList<>();
            for (int j = 0; j < in.size(); j++) {
                double[] p = in.get(j), q = in.get((j + 1) % in.size());
                boolean pin = inside(p, a, b), qin = inside(q, a, b);
                if (qin) {
                    if (!pin) out.add(cut(p, q, a, b));
                    out.add(q);
                } else if (pin) {
                    out.add(cut(p, q, a, b));
                }
            }
        }
        return out.size() < 3 ? 0 : Math.abs(signedArea(out.toArray(new double[0][])));
    }

    private static boolean inside(double[] p, double[] a, double[] b) {
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9;
    }

    private static double[] cut(double[] p, double[] q, double[] a, double[] b) {
        double den = (p[0] - q[0]) * (a[1] - b[1]) - (p[1] - q[1]) * (a[0] - b[0]);
        if (Math.abs(den) < 1e-12) return q;
        double t = ((p[0] - a[0]) * (a[1] - b[1]) - (p[1] - a[1]) * (a[0] - b[0])) / den;
        return new double[] {p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])};
    }

    private static double signedArea(double[][] p) {
        double s = 0;
        for (int i = 0; i < p.length; i++) s += p[i][0] * p[(i + 1) % p.length][1] - p[(i + 1) % p.length][0] * p[i][1];
        return s / 2;
    }

    private static double[][] quad(String name, double[] f, double[] t) {
        double x0 = f[0], y0 = f[1], z0 = f[2], x1 = t[0], y1 = t[1], z1 = t[2];
        return switch (name) {
            case "north" -> new double[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}};
            case "south" -> new double[][] {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
            case "west" -> new double[][] {{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
            case "east" -> new double[][] {{x1, y0, z0}, {x1, y0, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case "down" -> new double[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}};
            case "up" -> new double[][] {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
            default -> null;
        };
    }

    private static double[] normal(String name) {
        return switch (name) {
            case "north" -> new double[] {0, 0, -1};
            case "south" -> new double[] {0, 0, 1};
            case "east" -> new double[] {1, 0, 0};
            case "west" -> new double[] {-1, 0, 0};
            case "up" -> new double[] {0, 1, 0};
            default -> new double[] {0, -1, 0};
        };
    }

    private static double[] vec(JsonArray a) {
        return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    private static double[][] identity() {
        return new double[][] {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
    }

    private static double[][] rotX(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[][] {{1, 0, 0}, {0, c, -s}, {0, s, c}};
    }

    private static double[][] rotY(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[][] {{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
    }

    private static double[][] rotZ(double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return new double[][] {{c, -s, 0}, {s, c, 0}, {0, 0, 1}};
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) r[i][j] += a[i][k] * b[k][j];
        return r;
    }

    private static double[] apply(double[][] m, double[] p, double[] origin) {
        double[] v = sub(p, origin), r = new double[3];
        for (int i = 0; i < 3; i++) r[i] = m[i][0] * v[0] + m[i][1] * v[1] + m[i][2] * v[2] + origin[i];
        return r;
    }

    private static double[] sub(double[] a, double[] b) {
        return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double len(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    private static double[] norm(double[] a) {
        double l = len(a);
        return new double[] {a[0] / l, a[1] / l, a[2] / l};
    }

    /** Every cube in a Bedrock geometry or look file: {@code bones} at the top, or under {@code minecraft:geometry}. */
    public static List<JsonObject> cubesOf(JsonElement root) {
        List<JsonObject> out = new ArrayList<>();
        if (!root.isJsonObject()) return out;
        JsonObject o = root.getAsJsonObject();
        List<JsonArray> boneLists = new ArrayList<>();
        if (o.has("bones")) boneLists.add(o.getAsJsonArray("bones"));
        if (o.has("minecraft:geometry")) {
            for (JsonElement g : o.getAsJsonArray("minecraft:geometry")) {
                if (g.getAsJsonObject().has("bones")) boneLists.add(g.getAsJsonObject().getAsJsonArray("bones"));
            }
        }
        for (JsonArray bones : boneLists) {
            for (JsonElement b : bones) {
                JsonObject bone = b.getAsJsonObject();
                if (bone.has("cubes")) for (JsonElement c : bone.getAsJsonArray("cubes")) out.add(c.getAsJsonObject());
            }
        }
        return out;
    }
}
