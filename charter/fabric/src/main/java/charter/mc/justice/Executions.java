package charter.mc.justice;

import charter.contract.Justice;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Execution is a wait and a banishment, not a death ban (DESIGN.md §15.5, D18).
 * The mod kills the player once and they keep their experience across the respawn.
 * A prisoner of another kingdom drops everything they carry where they die, in the
 * captors' cell, for the captors (owner, 2026-11-14); anyone else keeps it all. Then for the rest of the respawn delay they stand frozen and blind
 * in adventure mode with a boss bar counting down. Spectator mode is not used,
 * because it scouts. Banishment, the other half, is {@link Banishments}.
 *
 * <p>The wait is asked of core every tick ({@link Justice#respawnDelayLeft}), so it
 * also holds across a relog and ends by itself, a pardon included.
 */
public final class Executions {

    private static final class Wait {
        GameType prior;
        long total;
        final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(),
                BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
    }

    private static final Map<UUID, Wait> WAITS = new HashMap<>();
    /**
     * Saved on the player (vanilla keeps entity tags in the player file) while a wait holds them in adventure. A wait
     * that ends while the server is down leaves no Wait in memory, so this is how the next join knows to give the mode
     * back (review 2026-11-08, H2).
     */
    public static final String HELD_TAG = "charter.execution_wait";
    /** Players the mod killed whose inventory (all of it, or what was left after the drop) must come back with them. */
    private static final Set<UUID> KEEP = new HashSet<>();

    private Executions() {
    }

    private static void owe(PlayerId prisoner, boolean takesItems) {
        var record = CharterServer.runtime().state.player(prisoner);
        record.executionOwed = true;
        record.executionTakesItems = takesItems;
    }

    /** Owed because they were in a Juggernaut arena: runs the moment they are out of it, items taken or not. */
    private static void oweAfterArena(PlayerId prisoner, boolean takesItems) {
        owe(prisoner, takesItems);
        CharterServer.runtime().state.player(prisoner).executionArena = true;
    }

    /** An execution owed while they were frozen or away runs now, with the rule it was given. */
    public static void carryOutOwed(charter.org.PlayerRecord record) {
        boolean takes = record.executionTakesItems;
        record.executionOwed = false;
        record.executionTakesItems = false;
        record.executionArena = false;
        carryOut(record.id, takes);
    }

    /**
     * Kills an online player in the mod's name. With {@code takesItems} everything they carry drops where they die, for
     * the captors; otherwise they come back with everything. XP always comes back.
     */
    public static void carryOut(PlayerId prisoner, boolean takesItems) {
        MinecraftServer server = CharterServer.server();
        ServerPlayer player = server == null ? null : server.getPlayerList().getPlayer(prisoner.value());
        if (player == null) {
            // Offline: the wait starts when they join. One that takes items is owed, so logging out first does not keep
            // them: it runs once they are back and can be killed (enforce below).
            if (takesItems && CharterServer.running()) owe(prisoner, true);
            return;
        }
        if (!player.isAlive()) return;
        if (charter.mc.land.FriendlyAreas.noDeath(player)) {
            // Nobody dies in a Juggernaut arena or a Friendly PvP area saving every death: owed, it runs when they leave
            // it or the round ends.
            boolean already = CharterServer.runtime().state.knownPlayer(prisoner).map(r -> r.executionOwed).orElse(false);
            oweAfterArena(prisoner, takesItems);
            if (!already) charter.mc.CharterMod.LOG.info("Charter: an execution of {} waits: they are where nobody dies", player.getPlainTextName());
            return;
        }
        if (charter.mc.moderation.Freeze.frozen(player)) {
            // Owed, not dropped: it runs when staff unfreeze them, or a short hold ends.
            owe(prisoner, takesItems);
            charter.mc.CharterMod.LOG.info("Charter: an execution of {} waits: they are frozen by staff", player.getPlainTextName());
            return;
        }
        ServerLevel level = player.level();
        if (takesItems && player.isInvulnerableTo(level, level.damageSources().genericKill())) {
            // Still loading in (just joined): the kill below would fall back to a bare die(), which skips the death
            // event other mods set their keep_on_death items aside on. Owed until they can be killed properly.
            owe(prisoner, true);
            return;
        }
        GameRules rules = level.getGameRules();
        boolean before = rules.get(GameRules.KEEP_INVENTORY);
        KEEP.add(player.getUUID());
        rules.set(GameRules.KEEP_INVENTORY, true, server);
        try {
            player.kill(level);
            // A player whose client has not finished loading is immune to damage; the execution does not wait for it.
            if (player.isAlive()) {
                player.setHealth(0.0F);
                player.die(level.damageSources().genericKill());
            }
        } finally {
            rules.set(GameRules.KEEP_INVENTORY, before, server);
        }
        // The game kept the inventory, so no XP dropped. What the captors take drops now, after the death: by then other
        // mods have set aside what must never leave the player (Foundry's keep_on_death race weapons), and that comes back.
        if (takesItems && !player.isAlive()) {
            dropForCaptors(player, level);
            player.sendSystemMessage(Component.literal(Text.get("execution.taken")).withStyle(ChatFormatting.RED));
        }
    }

    /**
     * Everything they carry (main, armour, offhand) drops where they stand. Bound items (a lifted Nexus or lectern, a live
     * Crown Mace) stay with them, and Curse of Vanishing destroys its item, as on any death.
     */
    private static void dropForCaptors(ServerPlayer player, ServerLevel level) {
        var inv = player.getInventory();
        var at = player.position();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || charter.mc.book.BoundItems.isBound(stack)) continue;
            inv.setItem(i, ItemStack.EMPTY);
            if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) continue;
            ItemEntity drop = new ItemEntity(level, at.x, at.y + 0.5, at.z, stack);
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        }
    }

    /** The respawn copy: an executed player gets the inventory and experience of the one who died. */
    public static void copyFrom(ServerPlayer old, ServerPlayer fresh) {
        if (!KEEP.remove(old.getUUID())) return;
        // Slot by slot into what the new player already has, so stacks another mod handed back first are not overwritten.
        var from = old.getInventory();
        var to = fresh.getInventory();
        for (int i = 0; i < from.getContainerSize(); i++) {
            ItemStack stack = from.getItem(i);
            if (stack.isEmpty()) continue;
            if (to.getItem(i).isEmpty()) to.setItem(i, stack.copy());
            else if (!to.add(stack.copy())) fresh.spawnAtLocation(fresh.level(), stack.copy());
        }
        to.setSelectedSlot(from.getSelectedSlot());
        fresh.experienceLevel = old.experienceLevel;
        fresh.experienceProgress = old.experienceProgress;
        fresh.totalExperience = old.totalExperience;
    }

    /** True if the player is standing out a respawn wait now. */
    public static boolean waiting(UUID player) {
        return WAITS.containsKey(player);
    }

    /** The boss bar of a waiting player, for tests. */
    public static ServerBossEvent bar(UUID player) {
        Wait wait = WAITS.get(player);
        return wait == null ? null : wait.bar;
    }

    /** Starts, keeps or ends the wait for one player. The server tick calls this for everyone. */
    public static void enforce(ServerPlayer player) {
        if (!CharterServer.running() || !player.isAlive() || player.isSpectator()) return;
        CharterRuntime rt = CharterServer.runtime();
        // An owed execution that takes items (they logged out before it landed) runs as soon as they can be killed.
        var owed = rt.state.knownPlayer(new PlayerId(player.getUUID())).orElse(null);
        boolean inArena = charter.mc.land.FriendlyAreas.noDeath(player);
        // Owed while they play in a Juggernaut arena: nothing yet, not even the wait, which follows the execution.
        if (owed != null && owed.executionOwed && inArena) return;
        // Owed and now outside the arena (they left it, or the round ended): it runs, whatever it takes.
        boolean afterArena = owed != null && owed.executionOwed && owed.executionArena;
        if (owed != null && owed.executionOwed && (owed.executionTakesItems || afterArena) && !charter.mc.moderation.Freeze.frozen(player)
                && !player.isInvulnerableTo(player.level(), player.level().damageSources().genericKill())) {
            owed.executionArena = false;
            carryOutOwed(owed);
            if (!player.isAlive()) return;
        }
        long left = Justice.respawnDelayLeft(rt.state, rt.knobs, new PlayerId(player.getUUID()), rt.clock.now());
        Wait wait = WAITS.get(player.getUUID());
        if (left <= 0) {
            if (wait != null) {
                end(player, wait);
            } else if (player.entityTags().contains(HELD_TAG)) {
                // The wait ran out while the server was down: the mode they had is forgotten, so the server's default.
                player.removeTag(HELD_TAG);
                if (player.gameMode() == GameType.ADVENTURE) player.setGameMode(CharterServer.server().getDefaultGameType());
                player.sendSystemMessage(Component.literal(Text.get("execution.over")).withStyle(ChatFormatting.GREEN));
            }
            return;
        }
        if (wait == null) {
            wait = new Wait();
            wait.total = left;
            GameType mode = player.gameMode();
            // A restart forgets the mode they had; adventure then means the server's own default.
            wait.prior = mode == GameType.ADVENTURE ? CharterServer.server().getDefaultGameType() : mode;
            WAITS.put(player.getUUID(), wait);
            player.addTag(HELD_TAG);
            player.setGameMode(GameType.ADVENTURE);
            player.sendSystemMessage(Component.literal(Text.get("execution.wait", "time", charter.mc.cmd.Chat.duration(left)))
                    .withStyle(ChatFormatting.RED));
        }
        // A respawn makes a new player object, which may not carry the tag over.
        if (!player.entityTags().contains(HELD_TAG)) player.addTag(HELD_TAG);
        wait.total = Math.max(wait.total, left);
        wait.bar.setName(Component.literal(Text.get("execution.bar", "time", charter.mc.cmd.Chat.duration(left))));
        wait.bar.setProgress((float) Math.max(0, Math.min(1, (double) left / wait.total)));
        wait.bar.addPlayer(player);
        int ticks = (int) Math.min(Integer.MAX_VALUE / 2, left / 50) + 40;
        if (!player.hasEffect(MobEffects.SLOWNESS) || player.getEffect(MobEffects.SLOWNESS).getDuration() < 40) {
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, Math.min(ticks, 200), 6, true, false, false));
            player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, Math.min(ticks, 200), 0, true, false, false));
        }
    }

    private static void end(ServerPlayer player, Wait wait) {
        WAITS.remove(player.getUUID());
        wait.bar.removeAllPlayers();
        player.removeTag(HELD_TAG);
        player.removeEffect(MobEffects.SLOWNESS);
        player.removeEffect(MobEffects.BLINDNESS);
        if (player.gameMode() == GameType.ADVENTURE) player.setGameMode(wait.prior);
        player.sendSystemMessage(Component.literal(Text.get("execution.over")).withStyle(ChatFormatting.GREEN));
    }

    /** The dead player's object leaves the boss bar so the one who respawned can take its place. */
    public static void respawned(ServerPlayer old) {
        Wait wait = WAITS.get(old.getUUID());
        if (wait != null) wait.bar.removePlayer(old);
    }

    /** A player who left: their bar goes, their wait stays so it resumes (and keeps the mode to give back). */
    public static void left(ServerPlayer player) {
        Wait wait = WAITS.get(player.getUUID());
        if (wait != null) wait.bar.removePlayer(player);
    }

    /** Test cleanup. */
    public static void forget(UUID player) {
        Wait wait = WAITS.remove(player);
        if (wait != null) wait.bar.removeAllPlayers();
        KEEP.remove(player);
    }
}
