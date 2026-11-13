package charter.mc.moderation;

import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.moderation.LordRules;
import charter.org.PlayerRecord;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Keeps each kingdom's Lord in one LuckPerms group (owner, 2026-11-13: "Lords tend to have special permissions in
 * general"), so staff grant Lord perks to the group. One way: Charter is the source of truth and never reads LuckPerms.
 * A Lord is whoever holds a kingdom's ruling seat ({@link LordRules#isLord}), both Lords of a kingdom with two, admin
 * kingdoms included; never an NPC kingdom.
 *
 * <p>It runs, as the server console, {@code lp user <uuid> parent add <group>} and {@code ... parent remove <group>}.
 * LuckPerms loads an offline player from its storage for that, so a Lord who lost the seat while away is taken out too.
 * Charter marks whom it put in ({@code PlayerRecord.lordGroup}, saved), so the sweep every five seconds only acts on a
 * change. At boot every Lord is put in again; at login the player is put in or taken out, whatever the mark says, which
 * heals a lost mark or a hand edit. Off ({@code lordGroupMirror}), everyone marked is taken out. Without LuckPerms
 * nothing runs and nothing is marked.
 */
public final class LordGroup {

    private static final Pattern GROUP = Pattern.compile("[A-Za-z0-9_-]{1,36}");

    /** How the console line runs; tests swap it to record the lines. */
    public static BiConsumer<MinecraftServer, String> runner = (server, command) ->
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    /** Whether LuckPerms is there; tests swap it. */
    public static Predicate<MinecraftServer> present = LedgerGrants::luckPermsPresent;

    private static boolean booted;

    private LordGroup() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> login(server, new PlayerId(handler.player.getUUID())));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> booted = false);
    }

    /** The group, or null when the setting names nothing LuckPerms would take. */
    static String group(CharterRuntime rt) {
        String name = rt.knobs.lordGroupName == null ? "" : rt.knobs.lordGroupName.strip();
        return GROUP.matcher(name).matches() ? name : null;
    }

    /** True when this player is a Lord the group should hold: a ruler of a player kingdom, not an NPC one. */
    static boolean lord(CharterRuntime rt, PlayerId player) {
        return LordRules.kingdomOf(rt.state, player).flatMap(rt.state::org).map(org -> !org.npc).orElse(false);
    }

    private static void add(MinecraftServer server, String group, PlayerRecord record) {
        runner.accept(server, "lp user " + record.id.value() + " parent add " + group);
        record.lordGroup = true;
    }

    private static void remove(MinecraftServer server, String group, PlayerRecord record) {
        runner.accept(server, "lp user " + record.id.value() + " parent remove " + group);
        record.lordGroup = false;
    }

    /** Every few seconds: puts in new Lords and takes out former ones. The first pass after boot puts every Lord in again. */
    public static void sweep(MinecraftServer server) {
        if (!CharterServer.running() || !present.test(server)) return;
        CharterRuntime rt = CharterServer.runtime();
        String group = group(rt);
        if (group == null) return;
        boolean first = !booted;
        booted = true;
        int changed = 0;
        for (PlayerRecord record : new ArrayList<>(rt.state.allPlayers())) {
            boolean want = rt.knobs.lordGroupMirror && lord(rt, record.id);
            if (want && (first || !record.lordGroup)) {
                add(server, group, record);
                changed++;
            } else if (!want && record.lordGroup) {
                remove(server, group, record);
                changed++;
            }
        }
        if (changed > 0) {
            CharterMod.LOG.info("Charter: Lord group '{}' synced, {} change(s)", group, changed);
        }
    }

    /** A player logs in: put in or taken out by what Charter knows now, whatever the mark says. */
    public static void login(MinecraftServer server, PlayerId player) {
        if (!CharterServer.running() || !present.test(server)) return;
        CharterRuntime rt = CharterServer.runtime();
        String group = group(rt);
        PlayerRecord record = rt.state.knownPlayer(player).orElse(null);
        if (group == null || record == null) return;
        if (rt.knobs.lordGroupMirror && lord(rt, player)) add(server, group, record);
        else if (rt.knobs.lordGroupMirror || record.lordGroup) remove(server, group, record);
    }
}
