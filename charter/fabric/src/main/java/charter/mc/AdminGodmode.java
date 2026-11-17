package charter.mc;

import charter.id.PlayerId;
import charter.mc.cmd.Chat;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Godmode for the staff: with {@code adminKingdomGodmode} on, a member of an admin kingdom (any rank, by real
 * membership, never by standing on its land) takes no damage at all, from players, mobs, falls, fire, lava, drowning or
 * anything else. Only damage that ignores invulnerability in vanilla gets through ({@code /kill} and falling out of the
 * world), so a stuck staffer can still respawn. Leaving or being taken out ends it at once.
 *
 * <p>Each member switches their own godmode with {@code /god} (owner, 2026-11-17: "can we make it toggle-able with
 * ./god?"). It is on by default; the members who turned it off are kept in {@code godmode.json}. The knob stays the
 * master switch: with it off nobody has godmode.
 */
public final class AdminGodmode {

    private static final String FILE = "godmode.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** Members of an admin kingdom who turned their godmode off. */
    private static final Set<UUID> OFF = new HashSet<>();

    private AdminGodmode() {
    }

    private static final class Saved {
        List<String> off = new ArrayList<>();
    }

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !shields(entity, source));
        ServerLifecycleEvents.SERVER_STARTED.register(AdminGodmode::load);
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("god")
                        .requires(AdminGodmode::mayUse)
                        .executes(c -> {
                            ServerPlayer player = c.getSource().getPlayerOrException();
                            String line = toggle(player);
                            c.getSource().sendSuccess(() -> Chat.good(line), false);
                            return 1;
                        })));
    }

    /** Whether damage is refused because the victim is an admin kingdom member with godmode on. */
    public static boolean shields(LivingEntity victim, DamageSource source) {
        if (!(victim instanceof ServerPlayer player) || !CharterServer.running()) return false;
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        // Staff duel like anyone: the opponent's hit lands (audit 2026-11-15, part two, 2).
        if (charter.mc.duel.Duels.duelDamage(victim, source)) return false;
        return protectedPlayer(player);
    }

    /** Whether godmode is on for this player now: the knob is on, they belong to an admin kingdom, and they left it on. */
    public static boolean protectedPlayer(ServerPlayer player) {
        CharterRuntime rt = CharterServer.runtime();
        if (!rt.knobs.adminKingdomGodmode) return false;
        return staff(player) && !OFF.contains(player.getUUID());
    }

    /** A member of an admin kingdom (any rank). */
    public static boolean staff(ServerPlayer player) {
        CharterRuntime rt = CharterServer.runtime();
        return rt.state.membership(new PlayerId(player.getUUID()))
                .flatMap(m -> rt.state.org(rt.state.root(m.org())))
                .map(org -> org.adminKingdom && org.exists())
                .orElse(false);
    }

    /** Who sees and may run {@code /god}: a player in an admin kingdom. */
    public static boolean mayUse(CommandSourceStack source) {
        return CharterServer.running() && source.getPlayer() != null && staff(source.getPlayer());
    }

    /** Switches this player's own godmode and returns the line to show; saves the choice. */
    public static String toggle(ServerPlayer player) {
        if (!CharterServer.runtime().knobs.adminKingdomGodmode) return Text.get("god.knob_off");
        boolean nowOff = OFF.add(player.getUUID());
        if (!nowOff) OFF.remove(player.getUUID());
        save(player.level().getServer());
        return Text.get(nowOff ? "god.off" : "god.on");
    }

    // ---- the file ----

    public static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve(FILE);
    }

    /** Reads who turned godmode off; no file, or one that can't be read, means everyone has it on. */
    public static void load(MinecraftServer server) {
        OFF.clear();
        Path path = file(server);
        if (!Files.exists(path)) return;
        try {
            Saved saved = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Saved.class);
            if (saved == null || saved.off == null) return;
            for (String id : saved.off) {
                try {
                    OFF.add(UUID.fromString(id));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.error("Godmode choices could not be read from {}: {}. Everyone has godmode on.", path, e.toString());
        }
    }

    public static boolean save(MinecraftServer server) {
        Saved saved = new Saved();
        for (UUID id : OFF) saved.off.add(id.toString());
        saved.off.sort(null);
        Path path = file(server);
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.error("Godmode choices could not be saved to {}: {}", path, e.toString());
            return false;
        }
    }
}
