package charter.mc.bounty;

import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.land.LandItems;
import charter.mc.land.PortalSafeZone;
import charter.mc.land.SpawnRules;
import charter.time.Durations;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.LodestoneTracker;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The bounty board in the world (docs/2026-11-08-bounty-system.md): the hook that tells the rules about a kill, the
 * survival clock, and the Hunter's Compass. The rules are {@link Bounties}; the commands are {@link BountyCommands}.
 *
 * <p>The clock runs every {@link #EVERY_TICKS}: a target counts as active while online, in survival or adventure, not idle
 * for {@code presenceAfkMinutes}, and outside the spawn and Nether portal safe zones. The compass is a stamped compass
 * that names its target; every {@link #COMPASS_EVERY_TICKS} it is pointed at the middle of the square the target stands
 * in, or set spinning.
 */
public final class BountyBoard {

    /** The value of the {@code charter} custom data key on the compass. */
    public static final String COMPASS_KIND = "bounty_compass";
    /** The custom data key holding the target's UUID. */
    public static final String TARGET_KEY = "bounty_target";
    public static final int EVERY_TICKS = 100;
    public static final int COMPASS_EVERY_TICKS = 600;
    /** The most one pass may count, so a stalled server does not hand a target an hour at once. */
    private static final long MAX_STEP = Durations.MINUTE;

    private static long lastPass;
    private static int ticks;

    private BountyBoard() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            lastPass = 0;
            ticks = 0;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer victim && CharterServer.running()) killed(victim, FriendlyFire.playerBehind(source.getEntity()));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!CharterServer.running()) return;
            ticks++;
            if (ticks % EVERY_TICKS == 0) pass(server);
            if (ticks % COMPASS_EVERY_TICKS == 0) compasses(server);
        });
        BountyCommands.register();
        BountyBoards.register();
    }

    // ---- the kill ----

    /** Tells the rules about a player's death at a player's hand. An idle victim counts for nothing, as for the Guild. */
    public static void killed(ServerPlayer victim, Player killer) {
        CharterRuntime rt = CharterServer.runtime();
        if (killer == null || killer == victim || !rt.knobs.bountyEnabled) return;
        if (net.minecraft.util.Util.getMillis() - victim.getLastActionTime() > Durations.minutes(rt.knobs.presenceAfkMinutes)) return;
        PlayerId k = new PlayerId(killer.getUUID());
        PlayerId v = new PlayerId(victim.getUUID());
        // A mate's head pays nothing (owner, 2026-11-13); one line on the killer's action bar says why, nothing in chat.
        if (rt.state.bounties.on(v).isPresent() && Bounties.sameKingdom(rt.state, k, v)) {
            if (killer instanceof ServerPlayer sp) charter.mc.book.Cues.actionBar(sp, charter.mc.Text.get("bounty.mate"), net.minecraft.ChatFormatting.GRAY);
            return;
        }
        rt.engine.recordSystem(Bounties.kill(rt.state, rt.knobs, rt.clock.now(), k, v));
    }

    // ---- the clock ----

    /** One pass of the clock: active time for the targets who earned it, survival, running out, and owed coin. */
    public static void pass(MinecraftServer server) {
        CharterRuntime rt = CharterServer.runtime();
        long now = rt.clock.now();
        long dt = lastPass == 0 ? 0 : Math.max(0, Math.min(MAX_STEP, now - lastPass));
        lastPass = now;
        if (rt.state.bounties.open.isEmpty() && rt.state.bounties.owed.isEmpty() && rt.state.bounties.claimedAt.isEmpty()) return;
        rt.engine.recordSystem(Bounties.tick(rt.state, rt.knobs, now, active(server, rt), dt));
    }

    /** The targets whose time counts now. */
    public static Set<PlayerId> active(MinecraftServer server, CharterRuntime rt) {
        Set<PlayerId> out = new LinkedHashSet<>();
        for (Bounty b : rt.state.bounties.open) {
            if (inactive(server.getPlayerList().getPlayer(b.target.value()), rt) == null) out.add(b.target);
        }
        return out;
    }

    /** Why this target's time does not count now, in a word for tests and logs, or null when it does. */
    public static String inactive(ServerPlayer p, CharterRuntime rt) {
        if (p == null) return "offline";
        if (!p.isAlive()) return "dead";
        // The game mode itself, not isCreative: survival and adventure count, creative and spectator do not.
        if (!p.gameMode.isSurvival()) return "not in survival";
        if (net.minecraft.util.Util.getMillis() - p.getLastActionTime() > Durations.minutes(rt.knobs.presenceAfkMinutes)) return "idle";
        if (safe(p)) return "in spawn";
        // The Nether portal safe zone: nobody may hurt them there either, so it pauses the clock like spawn does.
        if (PortalSafeZone.inZone(p.level(), p.blockPosition())) return "at a portal";
        return null;
    }

    /** In the spawn safe zone, where nobody may hurt them. */
    static boolean safe(ServerPlayer player) {
        var rules = SpawnRules.live();
        return rules != null && rules.spawnNoPvp && SpawnRules.inSpawn(player);
    }

    // ---- the compass ----

    /** A Hunter's Compass for the bounty on this player. */
    public static ItemStack compass(PlayerId target, String name) {
        ItemStack stack = new ItemStack(Items.COMPASS);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, COMPASS_KIND);
        tag.putString(TARGET_KEY, target.value().toString());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("bounty.compass.name")).withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("bounty.compass.lore", "player", name)).withStyle(ChatFormatting.GRAY))));
        stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.empty(), false));
        return stack;
    }

    public static boolean isCompass(ItemStack stack) {
        return COMPASS_KIND.equals(LandItems.kindOf(stack));
    }

    /** The target a compass names, or null. */
    public static PlayerId targetOf(ItemStack stack) {
        if (!isCompass(stack)) return null;
        String raw = stack.get(DataComponents.CUSTOM_DATA).copyTag().getStringOr(TARGET_KEY, "");
        try {
            return raw.isBlank() ? null : new PlayerId(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Points every carried compass. */
    public static void compasses(MinecraftServer server) {
        CharterRuntime rt = CharterServer.runtime();
        for (ServerPlayer holder : server.getPlayerList().getPlayers()) {
            var inv = holder.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                PlayerId target = targetOf(stack);
                if (target != null) point(server, rt, holder, stack, target);
            }
        }
    }

    /** Points one compass at the middle of the target's square, or sets it spinning. */
    public static void point(MinecraftServer server, CharterRuntime rt, ServerPlayer holder, ItemStack stack, PlayerId target) {
        Optional<GlobalPos> where = Optional.empty();
        ServerPlayer t = server.getPlayerList().getPlayer(target.value());
        if (rt.knobs.bountyEnabled && rt.state.bounties.on(target).isPresent() && t != null && t != holder
                && t.level() == holder.level() && !safe(t)) {
            int grid = rt.knobs.bountyCompassGridBlocks;
            BlockPos at = new BlockPos(Bounties.rough(t.getBlockX(), grid), t.getBlockY(), Bounties.rough(t.getBlockZ(), grid));
            where = Optional.of(GlobalPos.of(t.level().dimension(), at));
        }
        LodestoneTracker old = stack.get(DataComponents.LODESTONE_TRACKER);
        if (old == null || !Objects.equals(old.target(), where)) stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(where, false));
    }

    /** For tests: start the clock again. */
    public static void reset() {
        lastPass = 0;
        CharterMod.LOG.debug("bounty clock reset");
    }
}
