package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import foundry.core.ChargeMeter;
import net.minecraft.server.level.ServerPlayer;

/**
 * Hold-to-charge state: which charged mechanic a player armed when they started holding right click, and when. A hold
 * is decided at release, like a bow. The mechanic is remembered from the start, so letting go of sneak halfway does not
 * change what fires. Server thread only.
 *
 * <p>Bedrock players cannot hold: their client never tells the server it let go of an item Bedrock does not see as
 * usable, so a hold would never end. For them a tap starts a cast instead, which fires by itself after the same charge
 * time while the item is still in the same hand, so the wait (and the balance) is the same for both editions.
 */
public final class Charging {
    record Hold(String contentId, int index, long startTick, int needTicks) {}

    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    private Charging() {}

    static void begin(ServerPlayer player, Hold hold) {
        HOLDS.put(player.getUUID(), hold);
    }

    /** Takes the player's hold, or null when they have none. */
    static Hold end(ServerPlayer player) {
        return HOLDS.remove(player.getUUID());
    }

    static void forget(UUID player) {
        HOLDS.remove(player);
        CASTS.remove(player);
        SHOWN.remove(player);
        LAST_PRESS.remove(player);
        METER.remove(player);
        READY_UNTIL.remove(player);
    }

    static void clear() {
        HOLDS.clear();
        CASTS.clear();
        SHOWN.clear();
        LAST_PRESS.clear();
        METER.clear();
        READY_UNTIL.clear();
    }

    /**
     * A Java client holding right click on an item that has no draw repeats the use every 4 ticks. A press counts as
     * fresh only after a gap longer than that, so a held click is one press, and a power that needs a fresh press (a
     * parry) does not go off by itself the moment its recharge is over.
     */
    static final int REPEAT_TICKS = 5;
    private static final Map<UUID, Long> LAST_PRESS = new HashMap<>();

    /** Records a right click and answers whether it is a new press rather than a held one repeating. */
    static boolean press(ServerPlayer player) {
        long now = player.level().getServer().getTickCount();
        Long last = LAST_PRESS.put(player.getUUID(), now);
        return last == null || now - last > REPEAT_TICKS;
    }

    /**
     * What a Java client was last sent for the charged item in its main hand: whether that copy can be drawn like a bow,
     * and from which tick. The draw is offered only when a right click would start a hold (the right sneak state, off
     * recharge), because a client that can draw starts the bow pose and slows the player on every right click, the
     * ones that parry too. {@link #poses} resends the inventory whenever that changes.
     */
    private record Shown(String contentId, int slot, boolean draw, long since) {}

    private static final Map<UUID, Shown> SHOWN = new HashMap<>();
    /** How long a newly offered draw is given to reach the client before a hold is trusted to it. */
    static final int SETTLE_TICKS = 5;
    /** A hold the client never lets go of (it never started drawing) is dropped after this long. */
    static final int STUCK_TICKS = 200;

    static void poses(net.minecraft.server.MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            if (!(player.getMainHandItem().getItem() instanceof FoundryItem item) || !item.hasCharge()
                    || foundry.core.Floodgate.isBedrock(id)) {
                SHOWN.remove(id);
                continue;
            }
            boolean draw = item.drawShown(player);
            int slot = player.getInventory().getSelectedSlot();
            Shown last = SHOWN.get(id);
            if (last != null && last.contentId().equals(item.contentId()) && last.slot() == slot && last.draw() == draw) continue;
            player.containerMenu.sendAllDataToRemote();
            SHOWN.put(id, new Shown(item.contentId(), slot, draw, now));
        }
    }

    /**
     * True when the client has had a drawable copy of {@code contentId} long enough to be drawing it now, so a hold
     * started on the server will get its release. Otherwise a sneaking right click becomes a cast that fires by itself.
     */
    public static boolean drawSettled(ServerPlayer player, String contentId) {
        Shown s = SHOWN.get(player.getUUID());
        return s != null && s.draw() && s.contentId().equals(contentId)
                && player.level().getServer().getTickCount() - s.since() >= SETTLE_TICKS;
    }

    /** A Bedrock cast: the armed mechanic fires at {@code fireTick} if the item is still in {@code hand}. */
    record Cast(String contentId, int index, long fireTick, net.minecraft.world.InteractionHand hand) {}

    private static final Map<UUID, Cast> CASTS = new HashMap<>();

    static void cast(ServerPlayer player, Cast cast) {
        CASTS.put(player.getUUID(), cast);
    }

    /** True while this player has a cast waiting to fire. */
    public static boolean casting(UUID player) {
        return CASTS.containsKey(player);
    }

    /**
     * Fires every cast that is due. A cast whose item left the hand (switched, dropped) or whose player died fizzles,
     * as a drawn bow does when the player swaps away.
     */
    static void tick(net.minecraft.server.MinecraftServer server) {
        if (CASTS.isEmpty()) return;
        long now = server.getTickCount();
        var it = CASTS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Cast cast = e.getValue();
            if (now < cast.fireTick()) continue;
            it.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || !player.isAlive()) continue;
            if (player.getItemInHand(cast.hand()).getItem() instanceof FoundryItem item && item.contentId().equals(cast.contentId())) {
                // "Ready" goes first: a line the mechanic sends takes the bar, the ability line waits a moment (READY_UNTIL)
                var m = mechanic(player, cast.contentId(), cast.index());
                if (m != null && m.minChargeTicks() <= 0) {
                    send(player, ChargeMeter.line(m.name(), m.chargeTicks(), m.chargeTicks()), true);
                    READY_UNTIL.put(player.getUUID(), now + READY_TICKS);
                }
                METER.remove(player.getUUID());
                item.fireCast(player, cast.index());
            } else {
                METER.remove(player.getUUID());
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("The spell fizzled"), true);
            }
        }
    }

    /**
     * The charge meter for abilities that may be let go early (min_charge_ticks): "Quickdraw ▮▮▮▯▯" on the action bar
     * and a note that rises with the charge, so a player on either edition can see and hear how far it has come. A
     * Bedrock cast shows the same meter while it counts down to the full charge.
     */
    static void meters(net.minecraft.server.MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 2 != 0) return;
        var holds = HOLDS.entrySet().iterator();
        while (holds.hasNext()) {
            var e = holds.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            Hold h = e.getValue();
            // A hold ends without a release when the player switches slot, drops the item or dies: forget it, or its
            // meter would stay on their action bar.
            if (player == null || !player.isAlive() || !player.isUsingItem() || now - h.startTick() > STUCK_TICKS
                    || !(player.getUseItem().getItem() instanceof FoundryItem item) || !item.contentId().equals(h.contentId())) {
                if (player != null && player.isUsingItem() && now - h.startTick() > STUCK_TICKS) player.stopUsingItem();
                holds.remove();
                if (player != null) clearMeter(player);
                else METER.remove(e.getKey());
                continue;
            }
            meter(player, h.contentId(), h.index(), now - h.startTick());
        }
        for (var e : CASTS.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            Cast c = e.getValue();
            var m = mechanic(player, c.contentId(), c.index());
            if (player == null || m == null) continue;
            // the item left the hand: the meter goes now, the cast fizzles when it is due unless the item is back
            if (!(player.getItemInHand(c.hand()).getItem() instanceof FoundryItem item) || !item.contentId().equals(c.contentId())) {
                clearMeter(player);
                continue;
            }
            meter(player, c.contentId(), c.index(), m.chargeTicks() - (c.fireTick() - now));
        }
        METER.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        READY_UNTIL.values().removeIf(until -> now >= until);
    }

    /** How long a fired Bedrock cast's "Ready" keeps the bar before the ability line may take it back. */
    static final int READY_TICKS = 20;
    private static final Map<UUID, Long> READY_UNTIL = new HashMap<>();

    /** True while a fired cast's "Ready" is on this player's bar, so the ability line waits (AbilityBar.render). */
    public static boolean readyShowing(UUID player, long now) {
        Long until = READY_UNTIL.get(player);
        return until != null && now < until;
    }

    /**
     * The line each player's charge meter last sent, and when, for any charged mechanic without an early release: the
     * line is sent when it changes and again every {@link #METER_REFRESH} ticks, so it does not fade mid charge.
     */
    private record Sent(String text, long at) {}

    private static final Map<UUID, Sent> METER = new HashMap<>();
    static final int METER_REFRESH = 20;

    /** Shows the meter at once for a charge that has just started (a hold or a Bedrock cast). */
    static void startMeter(ServerPlayer player, String contentId, int index) {
        meter(player, contentId, index, 0);
    }

    /** Takes the meter off the action bar, if this player's last line there was one. */
    static void clearMeter(ServerPlayer player) {
        if (METER.remove(player.getUUID()) != null) send(player, " ", false);
    }

    private static void send(ServerPlayer player, String text, boolean ready) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text)
                .withStyle(ready ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.YELLOW), true);
    }

    /** The meter line this player was last sent, or null when none is showing (for tests). */
    public static String meterShown(UUID player) {
        Sent s = METER.get(player);
        return s == null ? null : s.text();
    }

    /** The charged mechanic as this player's item runs it (Quick Charge shortens a gun's load, GunPowers). */
    private static foundry.core.mechanics.MechanicDef mechanic(ServerPlayer player, String contentId, int index) {
        var def = FoundryMod.loaded().items().get(foundry.core.Ident.parse(contentId));
        if (def == null || index < 0 || index >= def.mechanics().size()) return null;
        return player == null ? def.mechanics().get(index) : GunPowers.quickened(player, contentId, def.mechanics().get(index));
    }

    private static void meter(ServerPlayer player, String contentId, int index, long held) {
        var m = mechanic(player, contentId, index);
        if (m == null) return;
        if (m.minChargeTicks() <= 0) {
            long now = player.level().getServer().getTickCount();
            String text = ChargeMeter.line(m.name(), held, m.chargeTicks());
            Sent last = METER.get(player.getUUID());
            if (last != null && last.text().equals(text) && now - last.at() < METER_REFRESH) return;
            METER.put(player.getUUID(), new Sent(text, now));
            send(player, text, ChargeMeter.ready(held, m.chargeTicks()));
            return;
        }
        boolean ready = held >= m.releaseTicks();
        double charge = ready ? m.chargeOf(held) : 0;
        var colour = !ready ? net.minecraft.ChatFormatting.GRAY
                : charge >= 1 ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.YELLOW;
        String name = m.name().isBlank() ? "Charge" : m.name();
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(name + " " + foundry.core.Iai.meter(charge, 10))
                .withStyle(colour), true);
        // a note every quarter of the charge, rising, and a bright one when it is full
        long span = Math.max(1, m.chargeTicks() - m.releaseTicks());
        long since = held - m.releaseTicks();
        long quarter = since >= 0 ? Math.min(4, since * 4 / span) * span / 4 : -10;
        if (since >= 0 && since <= span + 1 && since - quarter < 2) {
            float pitch = 0.8f + (float) (1.0 * Math.min(1, since / (double) span));
            var sound = since >= span - 1 ? net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL : net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING;
            if (player.connection != null) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(sound,
                        net.minecraft.sounds.SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(), 0.5f, pitch,
                        player.getRandom().nextLong()));
            }
        }
    }

    /** True while this player has a hold under way (for tests). */
    public static boolean holding(UUID player) {
        return HOLDS.containsKey(player);
    }

    static int live() {
        return HOLDS.size() + CASTS.size();
    }
}
