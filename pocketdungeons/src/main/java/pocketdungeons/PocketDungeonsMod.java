package pocketdungeons;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entrypoint. Server-side only -- {@code /dungeon} builds a private instance in
 * a void dimension, {@code /dungeon exit} tears it down and sends you home.
 *
 * <p>The live build plans a seeded room graph from the configured path, branch,
 * loop, retry, and span limits, resolves it against the room manifest, and stamps
 * the result into an allocated slot. {@link StaticLayout} remains the fallback
 * when procedural planning cannot produce a valid build.
 */
public final class PocketDungeonsMod implements ModInitializer {

    public static final String MOD_ID = "pocketdungeons";
    public static final Logger LOG = LoggerFactory.getLogger("PocketDungeons");

    /**
     * Entity tag on every mob an omen wave sends (and on a Warden whelp): {@code OmenWaveNoDropsMixin} cancels the
     * death loot of anything that carries it. One constant so the tagging and the mixin cannot drift apart.
     */
    public static final String OMEN_WAVE_TAG = "pocketdungeons_omen_wave";

    /** Entity tag on a haunt body ({@code Haunts}): the same mixin keeps it from paying drops or experience. */
    public static final String HAUNT_TAG = MOD_ID + ".haunt";

    /** Entity tag on a Warden whelp: {@code SonicBoomWhelpMixin} keeps anything that carries it from firing. */
    public static final String WHELP_TAG = MOD_ID + ".whelp";

    /** The void dimension declared by {@code data/pocketdungeons/dimension/void.json}. */
    public static final ResourceKey<Level> DUNGEON_LEVEL = ResourceKey.create(
            Registries.DIMENSION, Identifier.fromNamespaceAndPath(MOD_ID, "void"));

    @Override
    public void onInitialize() {
        PocketDungeonsConfig.load(FabricLoader.getInstance().getConfigDir());
        // Wild mode (decision 2026-10-30): loads its saved lodestones only when mode is wild.
        WildStore.register();
        DungeonCommands.register();
        // Ahead of Instances, so its connection handlers read a player's
        // instance before Instances' own handlers detach them.
        PlaytestJournal.register();
        PlaytestBias.register();
        LemonBridge.register();
        FirstVisitTutorial.register();
        Instances.register();
        // Wild mode: the offerings load after Instances' content load, and the lodestone click answers before the ritual chain.
        WildDungeons.register();
        HollowRun.register();
        WildLodestones.register();
        WildRules.register();
        WildReset.register();
        WildCollapse.register();
        WildTopUp.register();
        RitualListener.register();
        SilenceListener.register();
        TrappedCache.register();
        ShellTokenListener.register();
        RoomEditorListener.register();
        RoomEditorHistory.register();
        RoomProtection.register();
        CreepingBricks.register();
        // Owner ask 2026-10-19: telegraphed area attacks mark their tiles and land on a delay.
        AoETelegraph.register();
        RoomTemplateGenerator.register();
        Locks.register();
        AltarOffering.register();
        PressureSources.register();
        EffectCaps.register();
        SidebarDisplay.register();
        HallRoom.register();
        Terminal.register();
        GlyphHandlers.registerDefaults();
        Glyph.register();
        Restless.register();
        Haunts.register();
        FloorObjectives.register();
        PetCap.register();
        CapstoneFights.register();
        FinaleScripts.registerAll();
        DungeonDrops.register();
        ContentModuleLoader.register();
        SpiderUnstick.register();
        PartyRewards.register();
        StaggeredTitle.register();
        RoomScan.register();
        RoomContent.register();
        // M68: a single reload listener owns the atomic build then commit of
        // all five content surfaces, replacing the per loader listeners
        // ThemeManifest and RoomManifest each registered for themselves.
        ContentReload.register();
        TrimListener.register();
        PowerListener.register();
        DiaryReading.register();
        LibrarianNPC.register();
        StoreNPC.register();
        IronDoorLatch.register();

        LOG.info("Pocket Dungeons initialised (server-side only)");
    }
}
