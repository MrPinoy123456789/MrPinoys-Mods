package charter.mc.frame;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The hover glow on an image sign's button. A sign draws its button face in one reserved map colour, orange at the
 * normal shade (186, 109, 44), used nowhere else on the picture. While a player's crosshair is inside the box around
 * every button pixel of a linked picture, that player alone is sent map patches that turn those pixels orange at the
 * high shade (216, 127, 51); looking away sends the original pixels back. The shared map data is only read, never
 * changed or marked dirty, so nobody else sees it.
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
    /** Ticks a picture's button box is kept before it is read again from the maps. */
    public static final int CACHE_TICKS = 100;

    /** One map of a picture that has button pixels: the box around them in map pixels, plain and lit. */
    record Piece(MapId map, byte scale, boolean locked, int x, int y, int w, int h, byte[] plain, byte[] lit) {
        MapItemSavedData.MapPatch patch(boolean on) {
            return new MapItemSavedData.MapPatch(x, y, w, h, (on ? lit : plain).clone());
        }
    }

    /** A picture's button: its pieces and the box around every button pixel, in picture pixels from the top left. */
    record Button(List<Piece> pieces, Map<UUID, int[]> cells, Direction facing, int minX, int minY, int maxX, int maxY, long built) {
        boolean has(int gx, int gy) {
            return !pieces.isEmpty() && gx >= minX && gx <= maxX && gy >= minY && gy <= maxY;
        }
    }

    private static final Map<UUID, Button> BY_FRAME = new HashMap<>();
    /** The button lit for each player right now. */
    private static final Map<UUID, Button> LIT_FOR = new HashMap<>();
    /** The last patches sent to each player and whether they were lit, for the gametests. */
    public static final Map<UUID, List<MapItemSavedData.MapPatch>> LAST_SENT = new HashMap<>();

    private ButtonGlow() {
    }

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ButtonGlow::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            LIT_FOR.remove(handler.player.getUUID());
            LAST_SENT.remove(handler.player.getUUID());
        });
    }

    /** Drops every read button box, after a link was set or cleared. */
    static void forget() {
        BY_FRAME.clear();
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % EVERY_TICKS != 0) return;
        if (server.getTickCount() % 1200 == 0) BY_FRAME.values().removeIf(b -> server.overworld().getGameTime() - b.built > CACHE_TICKS);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) look(player);
    }

    /** Whether this player sees a lit button now. */
    public static boolean lit(ServerPlayer player) {
        return LIT_FOR.containsKey(player.getUUID());
    }

    /** Looks where the player looks and lights or unlights their button. Public for the gametests. */
    public static void look(ServerPlayer player) {
        Button now = hovered(player);
        Button was = LIT_FOR.get(player.getUUID());
        if (now == was) return;
        if (was != null && now != null && maps(was).equals(maps(now))) {
            LIT_FOR.put(player.getUUID(), now);
            return;
        }
        if (was != null) send(player, was, false);
        if (now != null) send(player, now, true);
        if (now == null) LIT_FOR.remove(player.getUUID());
        else LIT_FOR.put(player.getUUID(), now);
    }

    /** The maps a button is drawn on: a re-read of the same picture is the same button, so it does not flicker. */
    private static List<MapId> maps(Button button) {
        List<MapId> out = new ArrayList<>();
        for (Piece piece : button.pieces) out.add(piece.map);
        return out;
    }

    private static void send(ServerPlayer player, Button button, boolean on) {
        List<MapItemSavedData.MapPatch> sent = new ArrayList<>();
        for (Piece piece : button.pieces) {
            MapItemSavedData.MapPatch patch = piece.patch(on);
            sent.add(patch);
            player.connection.send(new ClientboundMapItemDataPacket(piece.map, piece.scale, piece.locked,
                    Optional.empty(), Optional.of(patch)));
        }
        LAST_SENT.put(player.getUUID(), sent);
    }

    /** The button under the player's crosshair, or null. */
    static Button hovered(ServerPlayer player) {
        EntityHitResult hit = ImageLinks.lookHit(player, REACH, ImageLinks::linked);
        if (hit == null || !(hit.getEntity() instanceof ItemFrame frame)) return null;
        Direction facing = frame.getDirection();
        if (facing.getAxis().isVertical()) return null;
        Button button = button(frame);
        int[] cell = button.cells.get(frame.getUUID());
        if (cell == null) return null;
        int[] px = facePixel(frame, hit.getLocation());
        return button.has(cell[0] * 128 + px[0], cell[1] * 128 + px[1]) ? button : null;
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

    /** The button of the picture this frame is part of, read from the maps or kept from a recent read. */
    static Button button(ItemFrame frame) {
        long now = frame.level().getGameTime();
        Button kept = BY_FRAME.get(frame.getUUID());
        if (kept != null && now - kept.built >= 0 && now - kept.built <= CACHE_TICKS) return kept;
        Button fresh = read(frame, now);
        for (UUID id : fresh.cells.keySet()) BY_FRAME.put(id, fresh);
        BY_FRAME.put(frame.getUUID(), fresh);
        return fresh;
    }

    private static Button read(ItemFrame start, long now) {
        Direction facing = start.getDirection();
        Direction right = facing.getCounterClockWise();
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
        Map<UUID, int[]> cells = new HashMap<>();
        for (var e : raw.entrySet()) cells.put(e.getKey(), new int[]{e.getValue()[0] - minU, e.getValue()[1] - minV});

        List<Piece> pieces = new ArrayList<>();
        int bx0 = Integer.MAX_VALUE, by0 = Integer.MAX_VALUE, bx1 = -1, by1 = -1;
        for (ItemFrame f : frames) {
            MapId id = f.getFramedMapId(f.getItem());
            if (id == null) continue;
            MapItemSavedData data = MapItem.getSavedData(id, f.level());
            if (data == null || data.colors == null || data.colors.length < 128 * 128) continue;
            int[] cell = cells.get(f.getUUID());
            int rot = f.getRotation() % 4;
            int mx0 = 128, my0 = 128, mx1 = -1, my1 = -1;
            for (int my = 0; my < 128; my++) {
                for (int mx = 0; mx < 128; mx++) {
                    if (data.colors[mx + my * 128] != BUTTON) continue;
                    mx0 = Math.min(mx0, mx);
                    my0 = Math.min(my0, my);
                    mx1 = Math.max(mx1, mx);
                    my1 = Math.max(my1, my);
                    int[] seen = viewed(mx, my, rot);
                    int gx = cell[0] * 128 + seen[0], gy = cell[1] * 128 + seen[1];
                    bx0 = Math.min(bx0, gx);
                    by0 = Math.min(by0, gy);
                    bx1 = Math.max(bx1, gx);
                    by1 = Math.max(by1, gy);
                }
            }
            if (mx1 < 0) continue;
            int w = mx1 - mx0 + 1, h = my1 - my0 + 1;
            byte[] plain = new byte[w * h];
            byte[] lit = new byte[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    byte c = data.colors[(mx0 + x) + (my0 + y) * 128];
                    plain[x + y * w] = c;
                    lit[x + y * w] = c == BUTTON ? LIT : c;
                }
            }
            pieces.add(new Piece(id, data.scale, data.locked, mx0, my0, w, h, plain, lit));
        }
        return new Button(List.copyOf(pieces), cells, facing, bx0, by0, bx1, by1, now);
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
}
