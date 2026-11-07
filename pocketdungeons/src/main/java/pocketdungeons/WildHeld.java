package pocketdungeons;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Held Ground (decision 2026-11-06, "Land links"): a lodestone inside an outpost stops ageing while it is held, so an
 * outpost planted on a dungeon has something that lasts. Charter's land map says who holds what; this mod only reads it.
 * It adds no loot: a held lodestone pays what it paid, and anyone may still walk in.
 *
 * <p>A map that cannot be read changes nothing, so a bad file never releases a lodestone. A server with no Charter has
 * no map, and nothing is ever held. Off until {@code wildHeldGround} is set, which also lets go of anything held.
 */
final class WildHeld {

    /** Where Charter writes its land map, under the world folder, when {@code wildClaimsSource} is blank. */
    static final String DEFAULT_SOURCE = "charter/areas.json";

    /** Seconds between looks at the land map. */
    static final long CHECK_SECONDS = 60L;

    private static long checkedAt = Long.MIN_VALUE;
    private static long modified = Long.MIN_VALUE;
    private static ClaimSource.Snapshot claims;

    private WildHeld() {}

    /** Called from the collapse tick: applies the land map at most once a minute, and saves only on a change. */
    static void tick(MinecraftServer server, WildState state, long now) {
        if (now >= checkedAt && now - checkedAt < CHECK_SECONDS) {
            return;
        }
        checkedAt = now;
        if (!PocketDungeonsConfig.wildHeldGround()) {
            if (apply(state, new ClaimSource.Snapshot(java.util.Set.of()), now)) {
                WildStore.save();
            }
            return;
        }
        String source = PocketDungeonsConfig.wildClaimsSource();
        Path file = server.getWorldPath(LevelResource.ROOT)
                .resolve(source == null || source.isBlank() ? DEFAULT_SOURCE : source.trim());
        try {
            if (!Files.exists(file)) {
                return;
            }
            long changed = Files.getLastModifiedTime(file).toMillis();
            if (changed != modified || claims == null) {
                claims = ClaimSource.read(file);
                modified = changed;
            }
        } catch (IOException | RuntimeException e) {
            PocketDungeonsMod.LOG.warn("Could not read the land map {}: {}", file, e.getMessage());
            return;
        }
        if (apply(state, claims, now)) {
            WildStore.save();
        }
    }

    /** Sets every lodestone's holder from the map. Pure; returns whether any lodestone changed. */
    static boolean apply(WildState state, ClaimSource.Snapshot map, long now) {
        boolean changed = false;
        for (WildState.Lodestone lodestone : state.inTheWorld()) {
            String kingdom = ClaimSource.OVERWORLD.equals(lodestone.dimension)
                    ? map.outpostAt(lodestone.x, lodestone.z) : null;
            changed |= lodestone.hold(kingdom, now);
        }
        return changed;
    }
}
