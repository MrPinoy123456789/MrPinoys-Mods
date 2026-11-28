package charter.mc.frame;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The hover glow on an image sign's button. A sign draws its button face in one reserved map colour, orange at the
 * normal shade (186, 109, 44). When a player's crosshair is on a pixel of that colour (or right beside one), the
 * connected run of button pixels around it is the button: that player alone is sent map patches turning those pixels
 * orange at the high shade (216, 127, 51), and the plain pixels go back when they look away. The shared map data is
 * only read, never changed or marked dirty, so nobody else sees it.
 *
 * <p>Only the connected run lights, so the stray orange pixels in a dithered photo light nothing much: a run bigger
 * than {@link #MAX_BUTTON_PIXELS}, or a patch bigger than {@link #MAX_PATCH} bytes on one map, does not glow at all. A
 * player's glow changes at most every {@link #MIN_TOGGLE_TICKS} ticks, a lit button is sent again every
 * {@link #RESEND_TICKS} ticks (the full map vanilla sends when a frame comes into view would hide it), and a player who
 * just joined waits {@link #JOIN_QUIET_TICKS} ticks for their maps to arrive first.
 *
 * <p>Each map's pixel (0, 0) is its top left as seen from in front of the frame, and a frame's rotation turns the map a
 * quarter clockwise per step. Floor and ceiling frames never glow (their links still work).
 */
public final class ButtonGlow {

    /** The reserved button colour, orange at the 220 shade. */
    public static final byte BUTTON = MapColor.COLOR_ORANGE.getPackedId(MapColor.Brightness.NORMAL);
    /** The lit button, orange at the 255 shade. */
    public static final byte LIT = MapColor.COLOR_ORANGE.getPackedId(MapColor.Brightness.HIGH);
    /** How far the crosshair reaches for a button, in blocks. */
    public static final double REACH = 8.0;
    /** Ticks between two looks per player. */
    public static final int EVERY_TICKS = 2;
    /** The fewest ticks between two changes of one player's glow. */
    public static final int MIN_TOGGLE_TICKS = 6;
    /** Ticks between two sends of a button that stays lit. */
    public static final int RESEND_TICKS = 40;
    /** Ticks after joining before a player's button may light. */
    public static final int JOIN_QUIET_TICKS = 40;
    /** Ticks a picture's read maps and buttons are kept before they are read again. */
    public static final int CACHE_TICKS = 100;
    /** The most pixels one button may have; a bigger run of the colour is not a button. */
    public static final int MAX_BUTTON_PIXELS = 8192;
    /** The most bytes one patch may carry for one map (a quarter of a map). */
    public static final int MAX_PATCH = 4096;

    /** One map a button is drawn on: the box around the button's pixels in map pixels, plain and lit. */
    record Piece(MapId map, byte scale, boolean locked, int x, int y, int w, int h, byte[] plain, byte[] lit) {
        MapItemSavedData.MapPatch patch(boolean on) {
            return new MapItemSavedData.MapPatch(x, y, w, h, (on ? lit : plain).clone());
        }
    }

    /** A run of button pixels: which pixels of which maps, and the patches, empty when it is too big to glow. */
    record Button(Map<MapId, BitSet> pixels, List<Piece> pieces) {
        boolean glows() {
            return !pieces.isEmpty();
        }

        boolean has(MapId map, int mx, int my) {
            BitSet bits = pixels.get(map);
            return bits != null && bits.get(mx + my * 128);
        }
    }

    /** One frame of a picture, at its cell (columns to the viewer's right, rows down from the top left frame). */
    record Tile(ItemFrame frame, MapId map, MapItemSavedData data, int rot) {
    }

    /** The linked frames joined into one picture, read from the maps at one time, and the buttons found on it. */
    static final class Picture {
        final Map<UUID, int[]> cells = new HashMap<>();
        final Map<Long, Tile> tiles = new HashMap<>();
        final List<Button> buttons = new ArrayList<>();
        final long built;

        Picture(long built) {
            this.built = built;
        }

        static long key(int cx, int cy) {
            return ((long) cx << 32) | (cy & 0xffffffffL);
        }

        Tile tile(int gx, int gy) {
            if (gx < 0 || gy < 0) return null;
            return tiles.get(key(gx >> 7, gy >> 7));
        }

        /** The colour at picture pixel (gx, gy), or 0 where there is no map. */
        byte colour(int gx, int gy) {
            Tile t = tile(gx, gy);
            if (t == null) return 0;
            int[] m = mapPixel(gx & 127, gy & 127, t.rot);
            return t.data.colors[m[0] + m[1] * 128];
        }
    }

    /** Linked frames loaded in a world, so a player with none near is skipped at once. */
    private static final Set<ItemFrame> LOADED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<UUID, Picture> BY_FRAME = new HashMap<>();

    /** What one player sees lit, since when, and when it was last sent. */
    private static final class Seen {
        Button button;
        long changed = Long.MIN_VALUE / 2;
        long sent;
    }

    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    private static final Map<UUID, Long> JOINED = new HashMap<>();
    /** The last patches sent to each player, kept only while the gametests record. */
    private static final Map<UUID, List<MapItemSavedData.MapPatch>> LAST_SENT = new HashMap<>();

    private ButtonGlow() {
    }

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ButtonGlow::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemFrame frame && ImageLinks.linked(frame)) LOADED.add(frame);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof ItemFrame frame) LOADED.remove(frame);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                JOINED.put(handler.player.getUUID(), (long) server.getTickCount()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            SEEN.remove(handler.player.getUUID());
            JOINED.remove(handler.player.getUUID());
            LAST_SENT.remove(handler.player.getUUID());
        });
    }

    /** Called when a frame's link is set or taken off. */
    static void linkChanged(ItemFrame frame, boolean linked) {
        if (linked && !frame.isRemoved()) LOADED.add(frame);
        else LOADED.remove(frame);
        BY_FRAME.clear();
    }

    private static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % EVERY_TICKS != 0) return;
        if (t % 1200 == 0) {
            LOADED.removeIf(ItemFrame::isRemoved);
            BY_FRAME.values().removeIf(p -> server.overworld().getGameTime() - p.built > CACHE_TICKS);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Seen seen = SEEN.get(player.getUUID());
            if ((seen == null || seen.button == null) && !near(player)) continue;
            Long joined = JOINED.get(player.getUUID());
            boolean quiet = joined != null && t - joined < JOIN_QUIET_TICKS;
            apply(player, quiet ? null : hovered(player), t, true);
        }
    }

    /** Whether a linked frame is within reach of the player, without looking along their view. */
    public static boolean near(ServerPlayer player) {
        double reach = (REACH + 1) * (REACH + 1);
        for (ItemFrame frame : LOADED) {
            if (frame.level() == player.level() && !frame.isRemoved() && frame.distanceToSqr(player) <= reach) return true;
        }
        return false;
    }

    /** Whether this player sees a lit button now. */
    public static boolean lit(ServerPlayer player) {
        Seen seen = SEEN.get(player.getUUID());
        return seen != null && seen.button != null;
    }

    /** The patches last sent to this player, while the gametests record; null otherwise. */
    public static List<MapItemSavedData.MapPatch> lastSent(UUID player) {
        return LAST_SENT.get(player);
    }

    /** Looks where the player looks now and lights or unlights their button at once, for the gametests. */
    public static void look(ServerPlayer player) {
        apply(player, hovered(player), player.level().getServer().getTickCount(), false);
    }

    private static void apply(ServerPlayer player, Button now, long tick, boolean limited) {
        Seen seen = SEEN.computeIfAbsent(player.getUUID(), id -> new Seen());
        Button was = seen.button;
        if (same(was, now)) {
            if (now != null) {
                seen.button = now;
                if (tick - seen.sent >= RESEND_TICKS) {
                    send(player, now, true);
                    seen.sent = tick;
                }
            }
            return;
        }
        if (limited && tick - seen.changed < MIN_TOGGLE_TICKS) return;
        if (was != null) send(player, was, false);
        if (now != null) send(player, now, true);
        seen.button = now;
        seen.changed = tick;
        seen.sent = tick;
    }

    /** The same button: drawn on the same maps over the same pixels (a re-read of the picture finds it again). */
    private static boolean same(Button a, Button b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.pixels.equals(b.pixels);
    }

    private static void send(ServerPlayer player, Button button, boolean on) {
        List<MapItemSavedData.MapPatch> sent = ImageLinks.recording() ? new ArrayList<>() : null;
        for (Piece piece : button.pieces) {
            MapItemSavedData.MapPatch patch = piece.patch(on);
            if (sent != null) sent.add(patch);
            player.connection.send(new ClientboundMapItemDataPacket(piece.map, piece.scale, piece.locked,
                    Optional.empty(), Optional.of(patch)));
        }
        if (sent != null) LAST_SENT.put(player.getUUID(), sent);
    }

    /** The glowing button under the player's crosshair, or null. */
    static Button hovered(ServerPlayer player) {
        EntityHitResult hit = ImageLinks.lookHit(player, REACH, ImageLinks::linked);
        if (hit == null || !(hit.getEntity() instanceof ItemFrame frame)) return null;
        if (frame.getDirection().getAxis().isVertical()) return null;
        Picture picture = picture(frame);
        int[] cell = picture.cells.get(frame.getUUID());
        if (cell == null) return null;
        int[] px = facePixel(frame, hit.getLocation());
        int gx = cell[0] * 128 + px[0], gy = cell[1] * 128 + px[1];
        int[][] near = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : near) {
            int x = gx + d[0], y = gy + d[1];
            if (picture.colour(x, y) != BUTTON) continue;
            Button button = buttonAt(picture, x, y);
            return button.glows() ? button : null;
        }
        return null;
    }

    /** The button holding picture pixel (gx, gy), found before or filled out now from it. */
    private static Button buttonAt(Picture picture, int gx, int gy) {
        Tile tile = picture.tile(gx, gy);
        int[] m = mapPixel(gx & 127, gy & 127, tile.rot);
        for (Button b : picture.buttons) if (b.has(tile.map, m[0], m[1])) return b;
        Button fresh = fill(picture, gx, gy);
        picture.buttons.add(fresh);
        return fresh;
    }

    /** The connected run of button pixels from (gx, gy), across the maps of the picture, at most the cap. */
    private static Button fill(Picture picture, int gx, int gy) {
        Map<MapId, BitSet> pixels = new LinkedHashMap<>();
        Map<MapId, Tile> tiles = new LinkedHashMap<>();
        ArrayDeque<long[]> queue = new ArrayDeque<>();
        queue.add(new long[]{gx, gy});
        int count = 0;
        boolean tooBig = false;
        while (!queue.isEmpty()) {
            long[] p = queue.poll();
            int x = (int) p[0], y = (int) p[1];
            if (picture.colour(x, y) != BUTTON) continue;
            Tile t = picture.tile(x, y);
            int[] m = mapPixel(x & 127, y & 127, t.rot);
            BitSet bits = pixels.computeIfAbsent(t.map, id -> new BitSet(128 * 128));
            int i = m[0] + m[1] * 128;
            if (bits.get(i)) continue;
            bits.set(i);
            tiles.putIfAbsent(t.map, t);
            if (++count > MAX_BUTTON_PIXELS) {
                tooBig = true;
                break;
            }
            queue.add(new long[]{x + 1, y});
            queue.add(new long[]{x - 1, y});
            queue.add(new long[]{x, y + 1});
            queue.add(new long[]{x, y - 1});
        }
        if (tooBig) return new Button(pixels, List.of());
        List<Piece> pieces = new ArrayList<>();
        for (Map.Entry<MapId, BitSet> e : pixels.entrySet()) {
            BitSet bits = e.getValue();
            int x0 = 128, y0 = 128, x1 = -1, y1 = -1;
            for (int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1)) {
                int x = i % 128, y = i / 128;
                x0 = Math.min(x0, x);
                y0 = Math.min(y0, y);
                x1 = Math.max(x1, x);
                y1 = Math.max(y1, y);
            }
            int w = x1 - x0 + 1, h = y1 - y0 + 1;
            if (w * h > MAX_PATCH) return new Button(pixels, List.of());
            MapItemSavedData data = tiles.get(e.getKey()).data;
            byte[] plain = new byte[w * h];
            byte[] lit = new byte[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = (x0 + x) + (y0 + y) * 128;
                    plain[x + y * w] = data.colors[i];
                    lit[x + y * w] = bits.get(i) ? LIT : data.colors[i];
                }
            }
            pieces.add(new Piece(e.getKey(), data.scale, data.locked, x0, y0, w, h, plain, lit));
        }
        return new Button(pixels, List.copyOf(pieces));
    }

    /** The pixel of the frame's face under a point, from the top left as seen from in front. */
    static int[] facePixel(ItemFrame frame, Vec3 at) {
        BlockPos pos = frame.getPos();
        Direction right = frame.getDirection().getCounterClockWise();
        double along = right.getAxis().choose(at.x - pos.getX(), at.y - pos.getY(), at.z - pos.getZ());
        if (right.getAxisDirection() == Direction.AxisDirection.NEGATIVE) along = 1 - along;
        double down = 1 - (at.y - pos.getY());
        return new int[]{clamp((int) Math.floor(along * 128)), clamp((int) Math.floor(down * 128))};
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(127, v));
    }

    /** The picture this frame is part of, read from the maps or kept from a recent read. */
    static Picture picture(ItemFrame frame) {
        long now = frame.level().getGameTime();
        Picture kept = BY_FRAME.get(frame.getUUID());
        if (kept != null && now - kept.built >= 0 && now - kept.built <= CACHE_TICKS) return kept;
        Picture fresh = read(frame, now);
        for (UUID id : fresh.cells.keySet()) BY_FRAME.put(id, fresh);
        BY_FRAME.put(frame.getUUID(), fresh);
        return fresh;
    }

    private static Picture read(ItemFrame start, long now) {
        Direction right = start.getDirection().getCounterClockWise();
        List<ItemFrame> frames = new ArrayList<>();
        for (ItemFrame f : ImageLinks.group(start, false)) if (ImageLinks.linked(f)) frames.add(f);
        int minU = Integer.MAX_VALUE, minV = Integer.MAX_VALUE;
        Map<UUID, int[]> raw = new HashMap<>();
        for (ItemFrame f : frames) {
            BlockPos d = f.getPos().subtract(start.getPos());
            int u = d.getX() * right.getStepX() + d.getZ() * right.getStepZ();
            int v = -d.getY();
            raw.put(f.getUUID(), new int[]{u, v});
            minU = Math.min(minU, u);
            minV = Math.min(minV, v);
        }
        Picture picture = new Picture(now);
        for (ItemFrame f : frames) {
            int[] r = raw.get(f.getUUID());
            int[] cell = {r[0] - minU, r[1] - minV};
            picture.cells.put(f.getUUID(), cell);
            MapId id = f.getFramedMapId(f.getItem());
            if (id == null) continue;
            MapItemSavedData data = MapItem.getSavedData(id, f.level());
            if (data == null || data.colors == null || data.colors.length < 128 * 128) continue;
            picture.tiles.put(Picture.key(cell[0], cell[1]), new Tile(f, id, data, f.getRotation() % 4));
        }
        return picture;
    }

    /** Where map pixel (mx, my) shows on the frame's face, turned a quarter clockwise per rotation step. */
    static int[] viewed(int mx, int my, int rot) {
        return switch (rot) {
            case 1 -> new int[]{127 - my, mx};
            case 2 -> new int[]{127 - mx, 127 - my};
            case 3 -> new int[]{my, 127 - mx};
            default -> new int[]{mx, my};
        };
    }

    /** The map pixel shown at face pixel (vx, vy): the inverse of {@link #viewed}. */
    static int[] mapPixel(int vx, int vy, int rot) {
        return switch (rot) {
            case 1 -> new int[]{vy, 127 - vx};
            case 2 -> new int[]{127 - vx, 127 - vy};
            case 3 -> new int[]{127 - vy, vx};
            default -> new int[]{vx, vy};
        };
    }
}
