package foundry.mc;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import eu.pb4.polymer.resourcepack.api.ResourcePackBuilder;
import foundry.core.PackFiles;
import foundry.core.ContentLoader;
import foundry.core.ContentSet;
import foundry.core.Ident;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entrypoint. Loads definitions from {@code config/foundry/content}, registers a Polymer item for each valid one,
 * and logs every problem with the content id and a suggested fix. Invalid definitions are skipped, never half-loaded.
 */
public final class FoundryMod implements ModInitializer {
    public static final String ID = "foundry";
    public static final Logger LOG = LoggerFactory.getLogger(ID);

    private static volatile ContentSet loaded = new ContentSet(java.util.Map.of(), java.util.Map.of(),
            java.util.List.of(), java.util.Map.of());

    public static ContentSet loaded() {
        return loaded;
    }

    /** The content folder; the {@code foundry.content} system property overrides it (used by gametests). */
    static Path contentRoot() {
        String override = System.getProperty("foundry.content");
        if (override != null && !override.isBlank()) return Path.of(override);
        return FabricLoader.getInstance().getConfigDir().resolve(ID).resolve("content");
    }

    /** Authored assets (textures, models): {@code config/foundry/assets/<namespace>/...}, overridable for gametests. */
    static Path assetsRoot() {
        String override = System.getProperty("foundry.assets");
        if (override != null && !override.isBlank()) return Path.of(override);
        return contentRoot().resolveSibling("assets");
    }

    /** Adds authored and generated files to the Polymer pack, in sorted order so the output is deterministic. */
    private static void contributeToPack(ResourcePackBuilder builder) {
        Path root = assetsRoot();
        if (Files.isDirectory(root)) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path p : files.filter(Files::isRegularFile).sorted().toList()) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    builder.addData("assets/" + rel, Files.readAllBytes(p));
                }
            } catch (IOException e) {
                LOG.error("Foundry: could not read assets from {}: {}. Check the folder permissions.", root, e.toString());
            }
        }
        PackFiles.generate(loaded).forEach((path, text) -> builder.addStringData("assets/" + path, text));
    }

    /** Parses and validates the content folder without registering anything. */
    static ContentSet loadContent() {
        ContentSet set = ContentLoader.load(contentRoot(),
                id -> BuiltInRegistries.ITEM.containsKey(Identifier.parse(id.toString())),
                id -> BuiltInRegistries.BLOCK.containsKey(Identifier.parse(id.toString())),
                path -> Files.isRegularFile(assetsRoot().resolve(path)),
                path -> {
                    try {
                        return Files.readString(assetsRoot().resolve(path));
                    } catch (IOException e) {
                        return null;
                    }
                });
        set = MechanicHost.checkReferences(set);
        set = Furniture.checkPlacers(set);
        set.problems().forEach(p -> LOG.warn("{}", p));
        return set;
    }

    /**
     * Result of {@link #reload()}: what was swapped in and what still needs a restart. {@code refused} is one line per
     * file that stopped it (nothing was applied then); {@code changed} names the settings that changed (race traits,
     * worn displays, recipes, bonuses).
     */
    record ReloadReport(boolean swapped, int errors, List<String> restartNeeded, List<String> updated, List<String> refused,
                        List<String> changed) {
        ReloadReport(boolean swapped, int errors, List<String> restartNeeded, List<String> updated) {
            this(swapped, errors, restartNeeded, updated, List.of(), List.of());
        }
    }

    /**
     * /foundry reload (owner, 2026-11-15: "knobs that allow us to tweak the server live"): checks race_traits.json,
     * worn_displays.json and the content folder first, and applies them only when none is refused; otherwise every old
     * setting stays live. Race traits reach players online at once. Content swaps in as before: a changed ability
     * (mechanics), recipe or bonus is live, and registry-bound changes (new items, changed base item, damage, speed,
     * stack size, durability, rarity, glint, lore, name, model) cannot apply to registered items, so they are listed as
     * restart needed.
     */
    static synchronized ReloadReport reload(net.minecraft.server.MinecraftServer server) {
        var traits = RaceTraitsRuntime.check();
        var worn = WornDisplays.check();
        ContentSet candidate = loadContent();
        List<String> refused = new ArrayList<>();
        if (!traits.problems().isEmpty()) refused.add("race_traits.json: " + traits.problems().getFirst());
        if (!worn.problems().isEmpty()) refused.add("worn_displays.json: " + worn.problems().getFirst());
        var blocking = candidate.problems().stream().filter(foundry.core.Problem::blocking).toList();
        if (!blocking.isEmpty()) {
            var p = blocking.getFirst();
            refused.add(p.content() + " (" + p.where() + "): " + p.message()
                    + (blocking.size() > 1 ? " (and " + (blocking.size() - 1) + " more)" : ""));
        }
        if (!refused.isEmpty()) return new ReloadReport(false, blocking.size(), List.of(), List.of(), List.copyOf(refused), List.of());
        List<String> changed = new ArrayList<>();
        if (RaceTraitsRuntime.apply(traits.traits())) changed.add("race traits");
        if (WornDisplays.apply(worn.table())) changed.add("worn displays");
        ContentSet old = loaded;
        if (!old.recipes().equals(candidate.recipes())) changed.add("recipes");
        var bonusesBefore = Bonuses.defs();
        Bonuses.reload();
        if (!bonusesBefore.equals(Bonuses.defs())) changed.add("bonuses");
        List<String> restart = new ArrayList<>();
        List<String> updated = new ArrayList<>();
        for (var e : candidate.items().entrySet()) {
            var prev = old.items().get(e.getKey());
            if (FoundryItems.get(e.getKey()) == null) restart.add(e.getKey() + " (new)");
            else if (prev != null && !prev.equals(e.getValue())) {
                if (sameRegistration(prev, e.getValue())) updated.add(e.getKey() + " (mechanics)");
                else restart.add(e.getKey() + " (changed)");
            }
        }
        for (var id : old.items().keySet()) if (!candidate.items().containsKey(id)) restart.add(id + " (removed)");
        loaded = candidate;
        updateOrphans(candidate);
        FoundryDatapack.apply(candidate, server);
        return new ReloadReport(true, 0, List.copyOf(restart), List.copyOf(updated), List.of(), List.copyOf(changed));
    }

    /** The orphan ledger, {@code config/foundry/orphans.json}: ids that vanished, with the file they came from. */
    static Path orphansPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(ID).resolve("orphans.json");
    }

    /** DECISIONS.md D5: record ids that disappeared since the last run; heal ones that came back. Never throws. */
    static void updateOrphans(ContentSet set) {
        try {
            Path ledger = orphansPath();
            String previous = Files.isRegularFile(ledger) ? Files.readString(ledger) : null;
            var update = foundry.core.Orphans.update(previous, set.sources(),
                    java.time.Instant.now().toString());
            Files.createDirectories(ledger.getParent());
            Files.writeString(ledger, update.json());
            update.added().forEach(e -> LOG.warn("Foundry: {} is no longer defined (was {}). Recorded in {}.",
                    e.id(), e.file(), ledger.getFileName()));
            update.healed().forEach(e -> LOG.info("Foundry: {} is defined again; removed from the orphan ledger.",
                    e.id()));
        } catch (Exception e) {
            LOG.warn("Foundry: could not update the orphan ledger: {}", e.toString());
        }
    }

    private static boolean sameRegistration(foundry.core.ItemDef a, foundry.core.ItemDef b) {
        return a.withMechanics(List.of()).equals(b.withMechanics(List.of()));
    }

    @Override
    public void onInitialize() {
        PolymerResourcePackUtils.addModAssets(ID);
        PolymerResourcePackUtils.markAsRequired();
        PolymerResourcePackUtils.RESOURCE_PACK_CREATION_EVENT.register(FoundryMod::contributeToPack);
        ContentSet set = loadContent();
        Bonuses.reload();
        set.items().values().forEach(FoundryItems::register);
        // sorted by id: textured pieces take spare block states from a shared pool in the order they register, and the
        // Bedrock mapping (bedrock/block_states.json) depends on that order being the same every start
        set.furniture().values().stream().sorted(Furniture.REGISTRATION_ORDER).forEach(Furniture::register);
        // after the furniture, so the station cubes keep their spare states
        MazeSigil.register();
        FoundryItems.applyNames();
        loaded = set;
        updateOrphans(set);
        FoundryDatapack.init(set);
        FoundryCommands.register();
        ElytraPurge.register();
        Farming.register();
        Hunting.register();
        Vesperi.register();
        ClientSafeStacks.register();
        Scythe.register();
        Goggles.register();
        WingArmour.register();
        LongshipLook.register();
        WornDisplays.registerCommand();
        SkinMenu.registerCommand();
        Swings.register();
        ArmourCloak.register();
        AnvilCostView.register();
        Bleed.register();
        FairyFire.register();
        Gate.register();
        MadeBy.register();
        Bonuses.register();
        FoodBuffs.register();
        Trinkets.register();
        Bottles.register();
        Parry.register();
        ShieldBreak.register();
        Pve.register();
        Crack.register();
        StoneAlly.register();
        ShoalConch.register();
        Steeds.register();
        GliderView.register();
        HurtClock.register();
        Tidewater.register();
        ArmsRuntime.register();
        IncendiumSwap.register();
        IncendiumRevival.register();
        KillPowers.register();
        NetherMobs.register();
        CinderWarden.register();
        NetherWarden.register();
        RaceMobs.register();
        Hints.register();
        Stations.register();
        MerfolkBlocks.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> BedrockBlocks.check(
                net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("Geyser-Fabric").resolve("custom_mappings")));
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof net.minecraft.server.level.ServerPlayer player && blocked) ShieldBlocks.blocked(player, source);
            if (entity instanceof net.minecraft.server.level.ServerPlayer player && (taken > 0 || blocked)) CombatFlight.hurt(player, source);
            if (entity instanceof net.minecraft.server.level.ServerPlayer player && taken > 0 && !blocked) {
                DoubleJump.hurt(player, source);
                Hints.hurt(player);
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            Swings.tick(server);
            // after Swings: a swing at the air reads the swing meter the combo kept from the tick before
            Combo.tick(server);
            Charging.tick(server);
            Charging.meters(server);
            Charging.poses(server);
            Parry.tick(server);
            ShieldBlocks.tick(server);
            KillPowers.tick(server);
            IncendiumSwap.tick(server);
            NetherMobs.tick(server);
            CinderWarden.tick(server);
            NetherWarden.tick(server);
            Quickdraw.tick(server);
            AbilityBar.tick(server);
            Bolts.tick(server);
            Tether.tick(server);
            Hunting.tick(server);
            Vesperi.tick(server);
            WornItems.tick(server);
            GoblinEyes.tick(server);
            WornDisplays.tick(server);
            Wings.tick(server);
            DoubleJump.tick(server);
            SwimDash.tick(server);
            WallScrabble.tick(server);
            RecipeUnlocks.tick(server);
            RaceTraitsRuntime.tick(server);
            FairyFlight.tick(server);
            FoodBuffs.tick(server);
            Trinkets.tick(server);
            SingingShell.tick(server);
            WallSafe.tick(server);
            Guards.tick(server);
            Bottles.tick(server);
            GliderView.tick(server);
            ElytraSmash.tick(server);
            ElytraRaces.tick(server);
            Tidewater.tick(server);
            ArmsRuntime.tick(server);
            Hints.tick(server);
            BedrockLooks.tick(server);
            if (WornItems.trinkets() && server.getTickCount() % WornDisplays.SCAN_EVERY == 0) {
                // Trinkets are locked away for now: anything still in a trinket slot is cleared (the race looks and
                // traits are automatic, and the old items cannot be equipped any more).
                for (var player : server.getPlayerList().getPlayers()) {
                    int cleared = TrinketsHook.clearAll(player);
                    if (cleared > 0) LOG.info("Foundry: cleared {} item(s) from {}'s trinket slots (trinkets are locked away)",
                            cleared, player.getGameProfile().name());
                }
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(CooldownShift::started);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            Swings.clear();
            CooldownShift.stopped();
            Bolts.clear();
            Tether.clear();
            Hunting.clear();
            Vesperi.clear();
            Charging.clear();
            UseGuard.clear();
            Parry.clear();
            HurtClock.clear();
            ShieldBlocks.clear();
            KillPowers.clear();
            IncendiumSwap.clear();
            IncendiumRevival.clear();
            NetherMobs.clear();
            CinderWarden.clear();
            NetherWarden.clear();
            RaceMobs.clear();
            Quickdraw.clear();
            AbilityBar.clear();
            Gate.clear();
            WornDisplays.clear();
            Wings.clear();
            DoubleJump.clear();
            SwimDash.clear();
            WallScrabble.clear();
            RaceTraitsRuntime.clear();
            FairyFlight.clear();
            Bola.clear();
            FairyEnchants.clear();
            FoodBuffs.clear();
            Charms.clear();
            Trinkets.clear();
            SingingShell.clear();
            MerfolkBlocks.clear();
            Guards.clear();
            Bottles.clear();
            ElytraSmash.clear();
            ElytraRaces.clear();
            RocketBan.clear();
            CombatFlight.clear();
            ArmourCloak.clear();
            Bleed.clear();
            FairyFire.clear();
            Crack.clear();
            StoneAlly.clear();
            ShoalConch.clear();
            Steeds.clear();
            MeleeEnchants.clear();
            RootGuard.clear();
            Tidewater.clear();
            ArmsRuntime.clear();
            Combo.clear();
            TidePull.clear();
            Hints.clear();
            BedrockLooks.clear();
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                { SingingShell.left(handler.getPlayer()); Charging.forget(handler.getPlayer().getUUID()); UseGuard.forget(handler.getPlayer().getUUID()); Parry.forget(handler.getPlayer().getUUID()); HurtClock.forget(handler.getPlayer().getUUID()); Quickdraw.forget(handler.getPlayer().getUUID()); AbilityBar.forget(handler.getPlayer().getUUID()); Wings.forget(handler.getPlayer().getUUID());
                  DoubleJump.forget(handler.getPlayer().getUUID()); SwimDash.forget(handler.getPlayer().getUUID()); WallScrabble.forget(handler.getPlayer().getUUID());
                  BedrockLooks.forget(handler.getPlayer().getUUID());
                  RaceTraitsRuntime.forget(handler.getPlayer().getUUID()); Pve.forget(handler.getPlayer().getUUID()); StoneAlly.forget(handler.getPlayer().getUUID()); ShoalConch.forget(handler.getPlayer().getUUID()); Steeds.forget(handler.getPlayer().getUUID()); FairyFlight.forget(handler.getPlayer().getUUID()); GliderView.forget(handler.getPlayer().getUUID());
                  Tidewater.forget(handler.getPlayer().getUUID()); ArmsRuntime.forget(handler.getPlayer().getUUID());
                  Combo.forget(handler.getPlayer().getUUID()); TidePull.forget(handler.getPlayer().getUUID()); Tether.forget(handler.getPlayer().getUUID()); Hunting.forget(handler.getPlayer().getUUID()); Vesperi.forget(handler.getPlayer().getUUID());
                  Hints.forget(handler.getPlayer().getUUID()); });
        PackBuilds.markBaseline();
        LOG.info("Foundry: {} items registered, {} problems", FoundryItems.all().size(), set.problems().size());
    }
}
