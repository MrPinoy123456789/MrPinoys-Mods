package foundry;

import foundry.core.ContentLoader;
import foundry.core.ContentSet;
import foundry.core.Ident;
import foundry.core.ItemDef;
import foundry.core.ItemParser;
import foundry.core.PackFiles;
import foundry.core.Problem;
import foundry.core.Validator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** Pure-JDK tests for foundry.core. Run with {@code gradlew coreTest}; exits non-zero on the first failed check. */
public final class CoreSuite {
    private static int checks;

    private static final Set<String> VANILLA = Set.of("minecraft:diamond_sword", "minecraft:stick");

    public static void main(String[] args) throws Exception {
        identifiers();
        parsing();
        loading();
        wrongShapesAndExcludeLists();
        packFiles();
        furniture();
        mechanics();
        recipes();
        renames();
        orphans();
        packInputs();
        charging();
        weaponTiers();
        runesteelIsASideGrade();
        generatorMatchesCommittedContent();
        itemLocks();
        bonuses();
        bedrockSkins();
        bedrockMappings();
        xpBottle();
        dwarfBeardClearsTheFace();
        raceTraits();
        wingFlight();
        goblins();
        wingDash();
        cooldownShift();
        enchanting();
        iaijutsu();
        impact();
        twoAbility();
        netherMechanics();
        armsEngine();
        arms();
        raceArms();
        netherItems();
        secondBatch();
        netherMobs();
        wardenPlan();
        netherWardenPlan();
        raceMobs();
        hints();
        primer();
        noZFighting();
        System.out.println("CoreSuite OK, " + checks + " checks");
    }

    private static void bonuses() {
        check(foundry.core.WornPlacement.of("head/hat").isPresent() && foundry.core.WornPlacement.of("head/hat").get().onHead(),
                "a hat is drawn on the head");
        check(foundry.core.WornPlacement.of("chest/cape").isPresent() && !foundry.core.WornPlacement.of("chest/cape").get().onHead(),
                "a cape is drawn on the body");
        var modes = foundry.core.WornPlacement.parse("{\"slots\":{\"head/hat\":{\"head_slot\":false,\"ride\":false}}}");
        check(modes.problems().isEmpty() && !modes.table().find("", "head/hat").get().headSlot() && !modes.table().find("", "head/hat").get().ride(),
                "head_slot and ride can be turned off per slot");
        check(foundry.core.WornPlacement.of("head/hat").get().headSlot() && foundry.core.WornPlacement.of("chest/cape").get().ride()
                && !foundry.core.WornPlacement.of("head/face").get().headSlot(), "the hat is a helmet by default, the gills are not");
        var worn = com.google.gson.JsonParser.parseString(foundry.core.PackFiles.withWornModel(
                Ident.parse("kingdoms:item/x"), Ident.parse("kingdoms:item/worn/x"))).getAsJsonObject().getAsJsonObject("model");
        check(worn.get("type").getAsString().equals("minecraft:select") && worn.get("property").getAsString().equals("minecraft:display_context")
                && worn.getAsJsonObject("fallback").get("model").getAsString().equals("kingdoms:item/x")
                && worn.getAsJsonArray("cases").get(0).getAsJsonObject().getAsJsonArray("when").size() == 9,
                "a worn model is a display context select with the flat model as the fallback");
        // The body as clients draw it: walking east (+x) with the head looking south, the body turns toward the walk
        // but stops 50 degrees from the head; the server's own body yaw would have stayed with the head.
        var walker = new foundry.core.BodyYaw();
        for (int t = 0; t <= 30; t++) walker.update(t * 0.2, 64, 0, 0f, false, false);
        check(Math.abs(walker.yaw() - (-50f)) < 0.5f, "walking east while looking south turns the body to the 50 degree limit, got " + walker.yaw());
        var backwards = new foundry.core.BodyYaw();
        for (int t = 0; t <= 30; t++) backwards.update(0, 64, -t * 0.2, 0f, false, false);
        check(Math.abs(backwards.yaw()) < 0.5f, "walking backwards keeps the body facing forward, got " + backwards.yaw());
        var turner = new foundry.core.BodyYaw();
        turner.update(0, 64, 0, 0f, false, false);
        for (int t = 0; t < 30; t++) turner.update(0, 64, 0, 120f, false, false);
        check(Math.abs(turner.yaw() - 70f) < 0.5f, "standing still and turning the head 120 drags the body to within 50, got " + turner.yaw());
        var spinner = new foundry.core.BodyYaw();
        for (int t = 0; t <= 10; t++) spinner.update(0, 64, 0, t * 10f, false, false);
        check(Math.abs(spinner.headAhead(100f, 3f) - 130f) < 1f && spinner.yawAhead(3f) > spinner.yaw() + 20f,
                "turning 10 degrees a tick, the wearer's copy is drawn 3 ticks ahead (head 130, body well ahead)");
        check(Math.abs(spinner.headAhead(100f, 30f) - 145f) < 0.01f, "prediction never runs more than 45 degrees ahead");
        float glideMax = -99, glideMin = 99, airMax = -99, airMin = 99;
        for (int t = 0; t < 200; t++) {
            float g = foundry.core.WingBeat.fold(foundry.core.WingBeat.State.GLIDING, t, 0);
            float a = foundry.core.WingBeat.fold(foundry.core.WingBeat.State.AIRBORNE, t, 0);
            glideMax = Math.max(glideMax, g); glideMin = Math.min(glideMin, g);
            airMax = Math.max(airMax, a); airMin = Math.min(airMin, a);
        }
        check(glideMax < 0 && glideMax - glideMin < 8, "gliding wings are held open with only a quiver");
        check(airMax - airMin > 40, "wings flutter deeply in the air");
        var air = new foundry.core.AirJump();
        check(!air.tick(true, true, 0, 50), "jumping from the ground is a normal jump");
        check(!air.tick(true, false, 1, 50), "the jump that left the ground, still held, is not a second jump");
        check(!air.tick(false, false, 2, 50) && air.tick(true, false, 3, 50), "letting go and pressing again in the air jumps again");
        var quick = new foundry.core.AirJump();
        check(!quick.tick(false, true, 0, 50) && !quick.tick(true, false, 1, 50),
                "a press in the tick the player lifts off is the ground jump, not a second one");
        check(!air.tick(false, false, 4, 50) && !air.tick(true, false, 5, 50), "only once per time in the air");
        check(!air.tick(false, true, 6, 50) && !air.tick(false, false, 7, 50) && !air.tick(true, false, 8, 50),
                "landing gives it back, but not before the cooldown");
        check(air.waiting(8) == 45 && !air.tick(false, false, 52, 50) && air.tick(true, false, 53, 50),
                "after the cooldown it works again");
        var tipJump = new foundry.core.AirJump();
        tipJump.tick(true, true, 0, 50);
        for (int t = 1; t <= foundry.core.JumpTip.AIR_TICKS; t++) tipJump.tick(false, false, t, 50);
        check(tipJump.airTicks() == foundry.core.JumpTip.AIR_TICKS && !tipJump.used(), "the air jump counts its ticks off the ground");
        check(foundry.core.JumpTip.show(false, foundry.core.JumpTip.AIR_TICKS, false, 1000, Long.MIN_VALUE),
                "a Fae who never double jumped is told how, near the top of a plain jump");
        check(!foundry.core.JumpTip.show(true, foundry.core.JumpTip.AIR_TICKS, false, 1000, Long.MIN_VALUE),
                "a Fae who has double jumped is never told again");
        check(!foundry.core.JumpTip.show(false, foundry.core.JumpTip.AIR_TICKS, true, 1000, Long.MIN_VALUE)
                        && !foundry.core.JumpTip.show(false, foundry.core.JumpTip.AIR_TICKS - 1, false, 1000, Long.MIN_VALUE),
                "no hint after the second jump, nor before the jump is under way");
        check(!foundry.core.JumpTip.show(false, foundry.core.JumpTip.AIR_TICKS, false, 1000 + foundry.core.JumpTip.EVERY - 1, 1000)
                        && foundry.core.JumpTip.show(false, foundry.core.JumpTip.AIR_TICKS, false, 1000 + foundry.core.JumpTip.EVERY, 1000),
                "the hint shows at most every 30 seconds");
        check(foundry.core.JumpTip.seconds(18).equals("0.9s") && foundry.core.JumpTip.seconds(180).equals("9s")
                && foundry.core.JumpTip.seconds(181).equals("10s"), "a recharge reads as tenths under two seconds, whole seconds above");
        var early = new foundry.core.AirJump();
        early.tick(true, true, 0, 50);
        early.tick(false, false, 1, 50);
        early.tick(false, false, 2, 50);
        check(early.tick(true, false, 3, 50) && !early.refused(), "the first air jump goes");
        early.tick(false, true, 4, 50);
        early.tick(true, true, 5, 50);
        for (int t = 6; t <= 8; t++) early.tick(false, false, t, 50);
        check(!early.tick(true, false, 9, 50) && early.refused() && early.waiting(9) == 44,
                "an air jump pressed before the cooldown is refused, and says how long is left");
        early.tick(false, false, 10, 50);
        check(!early.refused(), "a tick with no press refuses nothing");
        var swim = new foundry.core.SwimDash();
        check(swim.tick(true, true, 0, 40) && !swim.refused(), "a press while swimming dashes");
        swim.tick(false, true, 1, 40);
        check(!swim.tick(true, true, 2, 40) && swim.refused() && swim.waiting(2) == 38,
                "a dash pressed too soon is refused, and says how long is left");
        double[] upright = foundry.core.AirJump.push(0f, false, false, false, false);
        double[] ahead = foundry.core.AirJump.push(0f, true, false, false, false);
        double[] west = foundry.core.AirJump.push(90f, true, false, false, false);
        check(upright[0] == 0 && upright[2] == 0 && upright[1] > 0.5, "with no key held the double jump goes straight up");
        check(ahead[2] > 0.3 && Math.abs(ahead[0]) < 1e-9, "facing south (yaw 0) forward is +z");
        check(west[0] < -0.3 && Math.abs(west[2]) < 1e-9, "facing west (yaw 90) forward is -x");
        double[] strafe = foundry.core.AirJump.push(0f, false, false, true, false);
        check(strafe[0] > 0.3, "facing south a strafe to the left is +x");
        var dash = new foundry.core.SwimDash();
        check(!dash.tick(true, false, 0, 40), "a jump out of the water is not a dash");
        check(!dash.tick(true, true, 1, 40), "a jump already held when they started swimming is not a dash");
        check(!dash.tick(false, true, 2, 40) && dash.tick(true, true, 3, 40), "a fresh press of jump while swimming dashes");
        check(!dash.tick(false, true, 4, 40) && !dash.tick(true, true, 5, 40), "not again before the cooldown");
        check(!dash.tick(false, true, 42, 40) && dash.tick(true, true, 43, 40), "again once the cooldown is over");
        var mer = foundry.core.WornPlacement.defaults().races().get("race:azurius");
        check(mer.size() == 2 && mer.get(0).item().equals("kingdoms:merfolk_fins") && mer.get(1).item().equals("kingdoms:dorsal_fin")
                && mer.get(1).swimDash() == foundry.core.WornPlacement.MERFOLK_SWIM_DASH && mer.get(0).slot().equals("head/hat"),
                "the Merfolk wear fin ears on the head and a dorsal fin, and dash through the water");
        check(foundry.core.WornPlacement.parse("{\"races\":{\"race:a\":{\"item\":\"k:x\",\"slot\":\"head/hat\",\"swim_dash\":25}}}")
                .table().races().get("race:a").get(0).swimDash() == 25, "swim_dash is read from the file");
        var muddle = foundry.core.WornPlacement.defaults().races().get("race:mossbeard_s_muddle");
        check(muddle != null && muddle.size() == 1 && muddle.get(0).item().equals("kingdoms:bombadil_cap")
                && muddle.get(0).slot().equals("head/hat") && !muddle.get(0).glide() && !muddle.get(0).flap()
                && muddle.get(0).doubleJump() == 0 && muddle.get(0).swimDash() == 0,
                "Mossbeard's Muddle wears the feathered hat on the head and nothing else");
        var fae = foundry.core.WornPlacement.defaults().races().get("race:faeloria");
        check(fae.size() == 2 && fae.get(1).item().equals("kingdoms:fae_wings") && fae.get(1).flap() && fae.get(1).glide()
                && fae.get(1).doubleJump() == 0,
                "the Fae wear the antlers and flapping leaf wings, and glide on them with no double jump");
        var shel = foundry.core.WornPlacement.defaults().races().get("race:shel_dorian");
        check(!shel.get(1).glide() && shel.get(1).doubleJump() == foundry.core.WornPlacement.FAE_DOUBLE_JUMP,
                "the Shel'dorian keep their wing dash and do not glide");
        var looks = foundry.core.WornPlacement.parse("{\"races\":{\"race:a\":[{\"item\":\"k:x\",\"slot\":\"head/hat\"},"
                + "{\"item\":\"k:y\",\"slot\":\"chest/cape\",\"double_jump\":30}],\"race:b\":{\"item\":\"k:z\",\"slot\":\"head/face\"}}}");
        check(looks.problems().isEmpty() && looks.table().races().get("race:a").size() == 2
                && looks.table().races().get("race:a").get(1).doubleJump() == 30
                && looks.table().races().get("race:b").size() == 1, "a race takes one look or an array of looks");
        var skinned = foundry.core.WornPlacement.defaults();
        for (var look : skinned.races().get("race:azurius")) {
            check(!skinned.lookFor(n -> n.equals("skin:merfolk_dusk"), look.item()).equals(look.item()), "the dusk skin replaces every Merfolk look: " + look.item());
            check(skinned.lookFor(n -> false, look.item()).equals(look.item()), "without the node the look is the race's");
        }
        check(skinned.lookFor(n -> n.equals("skin:merfolk_dusk"), "kingdoms:antler_circlet").equals("kingdoms:antler_circlet"), "a skin leaves other races' looks alone");
        // a /skin pick: the race look, an owned skin for the race, or (unowned, another race's, none) the old first held
        var merfolk = skinned.races().get("race:azurius");
        java.util.function.Predicate<String> both = n -> n.equals("skin:merfolk_dusk") || n.equals("skin:fae_autumn");
        check(skinned.lookFor(both, "kingdoms:merfolk_fins", "default", merfolk).equals("kingdoms:merfolk_fins"), "picking the race look keeps it");
        check(skinned.lookFor(both, "kingdoms:merfolk_fins", "skin:merfolk_dusk", merfolk).equals("kingdoms:merfolk_fins_dusk"), "an owned pick shows");
        check(skinned.lookFor(n -> false, "kingdoms:merfolk_fins", "skin:merfolk_dusk", merfolk).equals("kingdoms:merfolk_fins"), "an unowned pick does nothing");
        check(skinned.lookFor(both, "kingdoms:merfolk_fins", "skin:fae_autumn", merfolk).equals("kingdoms:merfolk_fins_dusk"), "another race's skin falls back");
        check(skinned.lookFor(both, "kingdoms:merfolk_fins", null, merfolk).equals("kingdoms:merfolk_fins_dusk"), "no pick is the first held");
        check(skinned.ownedSkins(both, merfolk).equals(java.util.List.of("skin:merfolk_dusk")), "only owned skins for the race are offered");
        check(new java.util.ArrayList<>(skinned.skins().keySet()).get(0).equals("skin:merfolk_dusk"), "the built in skins keep the shipped file's order");
        // every skin dresses a whole race, and each of its items has a model, a texture and a flapping pair's two halves
        var everyRace = skinned.races();
        for (var skin : skinned.skins().entrySet()) {
            var dressed = everyRace.values().stream().filter(l -> skin.getValue().containsKey(l.get(0).item())).findFirst().orElse(null);
            check(dressed != null && skin.getKey().startsWith("skin:"), skin.getKey() + " dresses a race");
            if (dressed == null) continue;
            for (var look : dressed) {
                String item = skin.getValue().get(look.item());
                check(item != null, skin.getKey() + " replaces " + look.item());
                if (item == null) continue;
                String name = item.substring("kingdoms:".length());
                var assets = java.nio.file.Path.of("examples/assets/kingdoms");
                check(java.nio.file.Files.isRegularFile(assets.resolve("models/item/worn/" + name + ".json"))
                        && java.nio.file.Files.isRegularFile(assets.resolve("textures/item/" + name + ".png"))
                        && java.nio.file.Files.isRegularFile(java.nio.file.Path.of("examples/content/kingdoms/items/" + name + ".json")),
                        item + " has its model, icon and item");
                if (look.flap()) check(java.nio.file.Files.isRegularFile(assets.resolve("items/" + name + "_left.json"))
                        && java.nio.file.Files.isRegularFile(assets.resolve("models/item/worn/" + name + "_right.json")), item + " has its halves");
                if (look.slot().equals("head/hat")) check(java.nio.file.Files.isRegularFile(assets.resolve("items/" + name + "_on_iron.json")),
                        item + " has its helmet versions");
            }
        }
        var filed = foundry.core.WornPlacement.parse("{\"skins\":{\"skin:a\":{\"k:x\":\"k:y\"}}}");
        check(filed.problems().isEmpty() && filed.table().lookFor(n -> n.equals("skin:a"), "k:x").equals("k:y"), "skins are read from the file");
        check(!foundry.core.WornPlacement.parse("{\"skins\":{\"skin:a\":{\"k:x\":3}}}").problems().isEmpty(), "a skin must name an item");
        check(foundry.core.WornPlacement.parse("{\"races\":{\"race:a\":[{\"item\":\"k:x\"}]}}").problems().size() == 1,
                "a look with no slot is reported");
        check(foundry.core.WingBeat.state(false, true, 0.0) == foundry.core.WingBeat.State.STILL
                && foundry.core.WingBeat.state(false, true, 0.2) == foundry.core.WingBeat.State.MOVING
                && foundry.core.WingBeat.state(false, false, 0.0) == foundry.core.WingBeat.State.AIRBORNE
                && foundry.core.WingBeat.state(true, false, 0.5) == foundry.core.WingBeat.State.GLIDING, "the wing beat follows what the player is doing");
        var caped = new foundry.core.BodyYaw();
        for (int t = 0; t <= 10; t++) caped.update(0, 64, t * 0.25, 0f, false, false);
        check(caped.capeTilt(false) > 30f, "a cape trails back while walking forward, tilt " + caped.capeTilt(false));
        var still = new foundry.core.BodyYaw();
        for (int t = 0; t <= 10; t++) still.update(0, 64, 0, 0f, false, false);
        check(Math.abs(still.capeTilt(false) - 6f) < 0.01f && Math.abs(still.capeTilt(true) - 31f) < 0.01f,
                "a still cape hangs at 6 degrees, 31 crouching");
        check(foundry.core.WornPlacement.parse("{\"slots\":{\"chest/cape\":{\"swing\":false}}}").table().find("", "chest/cape").get().swing() == false,
                "swing can be turned off per slot");
        check(foundry.core.Floodgate.isBedrock(new java.util.UUID(0L, 12345L)) && !foundry.core.Floodgate.isBedrock(java.util.UUID.randomUUID()),
                "a zero high half is a Floodgate Bedrock player, a random Java UUID is not");
        check(foundry.core.WornPlacement.of("hand/ring").isEmpty(), "an undrawn slot has no placement");
        var tuned = foundry.core.WornPlacement.parse(
                "{\"slots\":{\"chest/back\":{\"scale\":0.7}},\"items\":{\"kingdoms:x\":{\"slot\":\"chest/back\",\"up\":1.4,\"rotation\":[0,90,0]}}}");
        check(tuned.problems().isEmpty(), "a tuned worn display file has no problems");
        check(tuned.table().find("kingdoms:other", "chest/back").get().scale() == 0.7f
                && tuned.table().find("kingdoms:other", "chest/back").get().side() == 0.38f,
                "a slot entry changes one number and keeps the rest of its defaults");
        check(tuned.table().find("kingdoms:x", "chest/back").get().up() == 1.4f
                && tuned.table().find("kingdoms:x", "chest/back").get().ry() == 90f
                && tuned.table().find("kingdoms:x", "chest/back").get().side() == 0.38f,
                "an item entry overrides its slot and inherits the rest");
        check(foundry.core.WornPlacement.parse("not json").problems().size() == 1
                && foundry.core.WornPlacement.parse("not json").table().find("", "head/hat").isPresent(),
                "a broken worn display file reports a problem and falls back to the defaults");
        check(!foundry.core.WornPlacement.parse("{\"slots\":{\"head/hat\":{\"rotation\":[1]}}}").problems().isEmpty(),
                "a bad rotation is reported");
        check(!foundry.core.WornPlacement.of("head/face").get().hideFromWearer() && !foundry.core.WornPlacement.of("head/hat").get().hideFromWearer(),
                "the gills and the circlet are shown to their wearer (nothing sits in front of the eyes)");
        check(foundry.core.BonusMath.gain(0, 1, 3) == 1, "a plain tool gains the bonus");
        check(foundry.core.BonusMath.gain(3, 1, 3) == 0, "a tool at the cap gains nothing");
        check(foundry.core.BonusMath.gain(2, 3, 3) == 1, "the bonus tops up to the cap only");
        check(foundry.core.BonusMath.gain(4, 1, 3) == 0, "a tool above the cap is never lowered");
        check(foundry.core.BonusMath.fortuneExtra(1, 2, 0.1) == 2, "a low roll doubles a Fortune I drop");
        check(foundry.core.BonusMath.fortuneExtra(1, 2, 0.5) == 0, "a high roll adds nothing");
        check(foundry.core.BonusMath.fortuneExtra(0, 2, 0.0) == 0, "no gain, no extra");
        check(foundry.core.BonusMath.lootingExtra(1, 0.0) == 0 && foundry.core.BonusMath.lootingExtra(1, 0.99) == 1,
                "Looting I adds 0 or 1");
        check(foundry.core.BonusMath.lootingExtra(2, 0.99) == 2, "Looting II reaches 2");
        String good = "{\"id\":\"kingdoms:azrak_fortune\",\"require_permission\":\"race:azrak\",\"kind\":\"fortune\","
                + "\"targets\":[\"minecraft:iron_ore\",\"#minecraft:coal_ores\"]}";
        var r = foundry.core.BonusParser.parse("t.json", good);
        check(r.def() != null && r.problems().isEmpty(), "a minimal bonus parses");
        check(r.def().level() == 1 && r.def().cap() == 3, "level defaults to 1 and cap to 3");
        check(r.def().kind() == foundry.core.BonusDef.Kind.FORTUNE && r.def().targets().size() == 2, "kind and targets read");
        check(foundry.core.BonusParser.parse("t.json", good.replace("fortune", "luck")).def() == null, "an unknown kind is refused");
        check(foundry.core.BonusParser.parse("t.json", good.replace("race:azrak", "azrak")).def() == null, "a bad node is refused");
        check(foundry.core.BonusParser.parse("t.json", good.replace("[\"minecraft:iron_ore\",\"#minecraft:coal_ores\"]", "[]")).def() == null,
                "empty targets are refused");
        check(foundry.core.BonusParser.parse("t.json", good.replace("}", ",\"level\":9}")).def() == null, "level 9 is refused");
        check(foundry.core.BonusParser.parse("t.json", good.replace("}", ",\"only_items\":[\"#a:b\"]}")).def() == null,
                "a tag in only_items is refused");
        check(foundry.core.BonusParser.parse("t.json", "[1]").def() == null, "a non-object file is refused");
        var shipped = foundry.core.BonusParser.load(java.nio.file.Path.of("examples/content"));
        check(shipped.problems().isEmpty(), "the example race bonuses have no problems: " + shipped.problems());
        check(shipped.bonuses().size() == 8, "the example content holds eight race bonuses, got " + shipped.bonuses().size());
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("bonus");
            java.nio.file.Path folder = dir.resolve("kingdoms").resolve("bonuses");
            java.nio.file.Files.createDirectories(folder);
            java.nio.file.Files.writeString(folder.resolve("a.json"), good);
            java.nio.file.Files.writeString(folder.resolve("b.json"), good);
            var loaded = foundry.core.BonusParser.load(dir);
            check(loaded.bonuses().size() == 1, "two files with one id load one");
            check(loaded.problems().stream().anyMatch(foundry.core.Problem::blocking), "and the duplicate is reported");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The Goblins (race_traits.json scrabble and iron_gut, and their looks). */
    private static void goblins() {
        var trait = foundry.core.RaceTraits.defaults().of("race:goblin");
        var s = trait.scrabble();
        check(s != null && s.kicks() == 3 && trait.ironGut() && trait.sense().name().equals("Burgle sense"), "Goblins scrabble, have an iron gut and a nose for chests");
        check(foundry.core.RaceTraits.defaults().of("race:azrak").scrabble() == null && !foundry.core.RaceTraits.defaults().of("race:azrak").ironGut(),
                "nobody else has them");
        check(java.util.Collections.disjoint(foundry.core.RaceTraits.BURGLE, foundry.core.RaceTraits.TREASURE), "Goblins and Humans sense different chests");
        check(foundry.core.RaceTraits.defaults().of("race:azrak").furnaceExp() == 0.5 && foundry.core.RaceTraits.defaults().of("race:aurelia").furnaceExp() == 0,
                "Dwarves get 50% more furnace exp, nobody else");
        check(foundry.core.RaceTraits.parse("{\"race:a\":{\"furnace_exp\":0.25}}").traits().of("race:a").furnaceExp() == 0.25, "furnace_exp is read from the file");
        check(!foundry.core.RaceTraits.parse("{\"race:a\":{\"furnace_exp\":9}}").problems().isEmpty(), "a wild furnace_exp is reported");
        check(foundry.core.RaceTraits.defaults().pveHitBy().equals(java.util.List.of("op", "kingdom:Mossbeard's Muddle"))
                && foundry.core.RaceTraits.parse("{}").traits().pveHitBy().equals(foundry.core.RaceTraits.defaults().pveHitBy()),
                "operators and the admin kingdom may hurt a PvE player unless the file says otherwise");
        check(foundry.core.RaceTraits.parse("{\"pveHitBy\":[\"op\",\" group.mods \",\"\"]}").traits().pveHitBy().equals(java.util.List.of("op", "group.mods")),
                "pveHitBy is read from the file, trimmed, blanks dropped");
        check(foundry.core.RaceTraits.parse("{\"pveHitBy\":[]}").traits().pveHitBy().isEmpty(), "an empty pveHitBy lets nobody through");
        check(!foundry.core.RaceTraits.parse("{\"pveHitBy\":\"op\"}").problems().isEmpty(), "a pveHitBy that is not a list is reported");
        try {
            var filed = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of("examples/config/race_traits.json")));
            check(filed.getAsJsonObject().getAsJsonObject("race:azrak").get("furnace_exp").getAsDouble() == 0.5, "the shipped race_traits.json keeps the Dwarves' furnace exp");
            var shippedTraits = foundry.core.RaceTraits.parse(java.nio.file.Files.readString(java.nio.file.Path.of("examples/config/race_traits.json")));
            var shippedFae = shippedTraits.traits().of("race:faeloria");
            check(shippedTraits.problems().isEmpty() && shippedFae.dash() == null && shippedFae.flight() != null
                    && shippedFae.flight().equals(shippedTraits.traits().of("race:everdelle").flight()) && shippedFae.flight().beats() == 3
                    && shippedTraits.traits().of("race:shel_dorian").dash() != null,
                    "the shipped race_traits.json flies the Fae on the Fairies' numbers, with no wing dash; the Shel'dorian keep theirs");
        } catch (java.io.IOException e) {
            check(false, "race_traits.json could not be read: " + e);
        }
        var k = new foundry.core.WallKick();
        check(!k.tick(true, true, true, 0, s), "a jump from the ground is no kick");
        check(!k.tick(false, false, true, 1, s) && !k.tick(true, false, true, 2, s), "not in the first ticks off the ground");
        check(!k.tick(false, false, true, 3, s) && !k.tick(false, false, true, 4, s) && !k.tick(true, false, false, 5, s), "no wall, no kick");
        check(!k.tick(false, false, true, 6, s) && k.tick(true, false, true, 7, s) && k.left(s) == 2, "a fresh press beside a wall kicks");
        check(!k.tick(false, false, true, 8, s) && !k.tick(true, false, true, 9, s), "not again inside the gap");
        check(!k.tick(false, false, true, 13, s) && k.tick(true, false, true, 14, s), "again after the gap");
        check(!k.tick(false, false, true, 20, s) && k.tick(true, false, true, 21, s) && k.left(s) == 0, "three kicks");
        check(!k.tick(false, false, true, 30, s) && !k.tick(true, false, true, 31, s), "and no more in the air");
        check(!k.tick(false, true, false, 40, s) && k.left(s) == 3, "landing gives them all back");
        var parsed = foundry.core.RaceTraits.parse("{\"race:goblin\":{\"scrabble\":{\"kicks\":2,\"lift\":0.5},\"iron_gut\":true}}");
        check(parsed.problems().isEmpty() && parsed.traits().of("race:goblin").scrabble().kicks() == 2
                && parsed.traits().of("race:goblin").ironGut(), "scrabble and iron_gut are read from the file");
        check(!foundry.core.RaceTraits.parse("{\"race:goblin\":{\"scrabble\":{\"lift\":9}}}").problems().isEmpty(), "a wild lift is reported");
        check(foundry.core.RaceTraits.defaults().of("race:goblin").scale() == 0.5 && foundry.core.RaceTraits.defaults().of("race:everdelle").scale() == 0.5
                && foundry.core.RaceTraits.defaults().of("race:azrak").scale() == 1, "Goblins and Fairies are half size, nobody else");
        check(foundry.core.RaceTraits.parse("{\"race:a\":{\"scale\":0.75}}").traits().of("race:a").scale() == 0.75, "scale is read from the file");
        check(!foundry.core.RaceTraits.parse("{\"race:a\":{\"scale\":9}}").problems().isEmpty(), "a wild scale is reported");
        // the Skarn (owner, 2026-11-27): Northern Build and the sea passives, built in and in the shipped file alike
        var skarn = foundry.core.RaceTraits.defaults().of("race:skarn");
        check(skarn.scale() == 1.2 && skarn.health() == 4 && skarn.reach() == 0.2, "the Skarn are a fifth bigger, 2 hearts tougher, a fifth longer");
        check(skarn.stride().bonus() == 0.08 && skarn.stride().ground() == foundry.core.RaceTraits.Ground.COLD, "the Skarn are 8% faster on cold ground");
        check(skarn.sea() != null && skarn.sea().coldBorn() && skarn.sea().icebreaker() == 3 && skarn.sea().seaHarvest() == 2,
                "Cold Born, a 3 block Icebreaker and Luck 2 Sea Harvest");
        check(skarn.sense().radius() == 16 && skarn.sense().blocks().equals(foundry.core.RaceTraits.WRECKS), "Wreck sense, 16 blocks");
        check(foundry.core.RaceTraits.defaults().of("race:goblin").sea() == null && foundry.core.RaceTraits.defaults().of("race:goblin").health() == 0,
                "nobody else gets the Skarn's passives");
        try {
            var shipped = foundry.core.RaceTraits.parse(java.nio.file.Files.readString(java.nio.file.Path.of("examples/config/race_traits.json")));
            check(shipped.problems().isEmpty() && shipped.traits().of("race:skarn").equals(skarn), "the shipped race_traits.json carries the Skarn as built in");
        } catch (java.io.IOException e) {
            check(false, "race_traits.json could not be read: " + e);
        }
        check(!foundry.core.RaceTraits.parse("{\"race:a\":{\"health\":40,\"reach\":3,\"icebreaker\":20}}").problems().isEmpty(),
                "wild health, reach and icebreaker numbers are reported");
        // the Drakari (owner, 2026-11-27): hunters, player size
        var drakari = foundry.core.RaceTraits.defaults().of("race:drakari");
        check(drakari.scale() == 1 && drakari.hunter() != null && drakari.hunter().naturalShears() && drakari.hunter().wildMeat() == 0.2
                && drakari.hunter().poisonCut() == 0.5 && drakari.hunter().leap() == 0.17, "the Drakari shear, hunt, shrug off poison and leap");
        check(drakari.hunter().prey().marks() == 3 && drakari.hunter().prey().seconds() == 30 && drakari.hunter().prey().radius() == 32
                && drakari.hunter().prey().players(), "Predator's Instinct: 3 marks, 30 s, 32 blocks, players too");
        check(skarn.hunter() == null, "nobody else gets the Drakari's passives");
        try {
            var shippedD = foundry.core.RaceTraits.parse(java.nio.file.Files.readString(java.nio.file.Path.of("examples/config/race_traits.json")));
            check(shippedD.problems().isEmpty() && shippedD.traits().of("race:drakari").equals(drakari), "the shipped race_traits.json carries the Drakari as built in");
        } catch (java.io.IOException e) {
            check(false, "race_traits.json could not be read: " + e);
        }
        check(!foundry.core.RaceTraits.parse("{\"race:a\":{\"treetop_leap\":3,\"prey_sense\":{\"marks\":40}}}").problems().isEmpty(),
                "wild leap and prey numbers are reported");
        // the Snaghook is a fishing rod with a grapple: 80 blocks, a short recharge, and the pull carries the whole way
        for (int tier = 1; tier <= 3; tier++) {
            try {
                var hook = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "examples/content/kingdoms/items/goblin_snaghook_" + tier + ".json"))).getAsJsonObject();
                var snag = hook.getAsJsonArray("mechanics").asList().stream().map(m -> m.getAsJsonObject())
                        .filter(m -> m.has("name") && m.get("name").getAsString().equals("Snag")).findFirst().orElseThrow();
                check(snag.get("cooldown_ticks").getAsInt() <= 40, "Snag " + tier + " recharges in 2 s or less");
                var bolt = snag.getAsJsonArray("actions").asList().stream().map(a -> a.getAsJsonObject())
                        .filter(a -> a.get("type").getAsString().equals("launch_bolt")).findFirst().orElseThrow();
                check(bolt.get("range").getAsInt() == 80 && bolt.get("grapple").getAsDouble() * 10 >= 80, "Snag " + tier + " reaches and pulls 80 blocks");
            } catch (java.io.IOException e) {
                check(false, "Snag " + tier + " could not be read: " + e);
            }
        }
        var cling = new foundry.core.WallKick();
        var two = new foundry.core.RaceTraits.Scrabble(1, 0.62, 0, 20);
        check(!cling.tick(false, true, false, 100, two) && !cling.tick(false, false, true, 101, two) && !cling.tick(false, false, true, 102, two)
                && !cling.tick(false, false, true, 103, two) && cling.tick(true, false, true, 104, two) && cling.left(two) == 0, "the kick is spent");
        check(!cling.cling(200, two) && !cling.cling(201, two) && cling.left(two) == 0, "a kick does not come back at once");
        boolean back = false;
        for (long t = 202; t <= 220; t++) back |= cling.cling(t, two);
        check(back && cling.left(two) == 1, "a kick comes back after a second of clinging");
        var gone = new foundry.core.WallKick();
        gone.tick(false, true, false, 300, two);
        for (long t = 301; t <= 304; t++) gone.tick(t == 304, false, true, t, two);
        gone.cling(310, two);
        gone.cling(325, two);   // let go in between: the wait starts again
        check(gone.left(two) == 0, "letting go starts the wait again");
        check(foundry.core.RaceTraits.defaults().of("race:goblin").stride().bonus() == 0.1
                && foundry.core.RaceTraits.defaults().of("race:goblin").stride().ground() == foundry.core.RaceTraits.Ground.ANYWHERE,
                "Goblins run 10% faster everywhere");
        var looks = foundry.core.WornPlacement.defaults().races().get("race:goblin");
        check(looks.size() == 2 && looks.get(0).item().equals("kingdoms:goblin_ears") && looks.get(1).item().equals("kingdoms:goblin_sack"),
                "Goblins wear ears and a sack");
    }

    /** Fairy flight (race_traits.json flight): armed by a crouch, a few wingbeats, and how they come back. */
    private static void wingFlight() {
        var f = foundry.core.RaceTraits.defaults().of("race:everdelle").flight();
        check(f != null && f.beats() == 3 && f.armTicks() == 30, "Fairies have three wingbeats, armed by a crouch within 1.5 s");
        check(f.equals(foundry.core.RaceTraits.defaults().of("race:faeloria").flight()), "the Fae fly as the Fairies do");
        check(foundry.core.RaceTraits.defaults().of("race:shel_dorian").flight() == null, "the Shel'dorian have no powered flight");
        var NONE = foundry.core.WingFlight.Act.NONE;
        var w = new foundry.core.WingFlight();
        check(w.tick(true, false, true, false, 0, f) == NONE && !w.armed(f), "a plain jump on the ground is just a jump");
        w.tick(false, false, false, false, 1, f);
        check(w.tick(true, false, false, true, 2, f) == NONE && !w.mayOpen(2, f), "unarmed, a press in the air neither beats nor opens");
        w.tick(false, true, true, false, 3, f);   // crouch
        w.tick(false, false, true, false, 4, f);
        check(w.mayOpen(4, f) && w.tick(true, false, true, false, 5, f) == NONE && w.armed(f), "crouch then jump arms the wings");
        w.tick(false, false, false, false, 6, f);
        check(w.tick(true, false, false, true, 7, f) == foundry.core.WingFlight.Act.BEAT, "the press that opens the glide beats");
        w.refund(1, f);
        int beats = 0;
        for (int t = 10; t < 30; t += 2) {
            w.tick(false, false, false, true, t, f);
            if (w.tick(true, false, false, true, t + 1, f) == foundry.core.WingFlight.Act.BEAT) beats++;
        }
        check(beats == 3 && w.charges() == 0, "three wingbeats while gliding, then none, beat " + beats);
        w.tick(false, false, false, true, 30 + f.refill(), f);
        check(w.charges() == 1, "one wingbeat comes back slowly in the air");
        for (int t = 0; t < 12; t++) w.tick(false, false, true, false, 1000 + t, f);
        check(w.charges() == 3, "landing for a moment brings them all back");
        check(!w.armed(f), "landing disarms the wings");
        check(w.tick(true, false, false, true, 1500, f) == NONE, "after landing, no beat without a new crouch");
        var held = new foundry.core.WingFlight();
        held.tick(false, true, true, false, 0, f);  // sneak pressed and held on
        for (int t = 1; t < 60; t++) held.tick(false, true, t < 10, t >= 10, t, f);
        check(held.tick(true, true, false, true, 60, f) == NONE && !held.armed(f) && !held.mayOpen(60, f),
                "sneak held from long ago does not arm");
        var tap = new foundry.core.WingFlight();
        tap.tick(false, false, false, false, 0, f);
        tap.tick(false, true, false, false, 1, f);   // a crouch tap in mid air
        tap.tick(false, false, false, false, 2, f);
        check(tap.mayOpen(3, f) && tap.tick(true, false, false, true, 3, f) == foundry.core.WingFlight.Act.BEAT,
                "a crouch tap in mid air arms: the next jump opens and beats");
        tap.tick(false, false, false, true, 4, f);
        check(tap.tick(true, false, false, true, 80, f) == foundry.core.WingFlight.Act.BEAT, "armed is armed until landing");
        var off = new foundry.core.WingFlight();
        var free = new foundry.core.RaceTraits.Flight(3, 0.55, 0.3, 200, 1.2, 0);
        check(off.mayOpen(0, free) && off.tick(true, false, false, true, 0, free) == foundry.core.WingFlight.Act.BEAT,
                "arm_ticks 0 needs no crouch");
        var gap = new foundry.core.WingFlight();
        gap.tick(false, true, false, false, 0, f);
        check(gap.tick(true, false, false, true, 1, f) == foundry.core.WingFlight.Act.BEAT, "a crouch in the tick before arms");
        gap.tick(false, false, false, true, 2, f);
        check(gap.tick(true, false, false, true, 3, f) == NONE && gap.charges() == 2, "a press inside beat_gap is refused, not spent");
        gap.tick(false, false, false, true, 4, f);
        check(gap.tick(true, false, false, true, 5, f) == foundry.core.WingFlight.Act.BEAT, "a press after beat_gap beats");
        var same = new foundry.core.WingFlight();
        check(same.tick(true, true, false, true, 0, f) == NONE && !same.armed(f), "a crouch and a jump seen in one tick do not arm");
        check(foundry.core.RaceTraits.parse("{\"race:everdelle\":{\"flight\":{\"beats\":3,\"leap\":1.05,\"leap_cooldown\":100,"
                + "\"beat_clearance\":2}}}").problems().isEmpty(), "the old leap and clearance keys are read past");
        check(w.tick(true, false, false, false, 2000, f) == NONE, "no wingbeat unless gliding");
        var noFold = new foundry.core.WingFlight();
        boolean anyAct = false;
        for (int i = 0; i < 40; i++) anyAct |= noFold.tick(false, i % 4 == 0, false, true, i, f) != NONE;
        check(!anyAct, "sneak in the air only arms: there is no folding");
        double[] up = foundry.core.WingFlight.beat(0.5, -0.8, 0, 1, 0, f, f.maxSpeed());
        check(up[1] == f.beatLift() && Math.abs(up[0] - 0.8) < 1e-9, "a beat cancels the fall, lifts, and pushes the way they look");
        double[] fast = foundry.core.WingFlight.beat(1.15, 0, 0, 1, 0, f, f.maxSpeed());
        check(Math.abs(Math.hypot(fast[0], fast[2]) - f.maxSpeed()) < 1e-9, "beats never push past the speed cap (far below a rocket's)");
        double[] dive = foundry.core.WingFlight.beat(0, -0.3, 2.5, 0, 1, f, f.maxSpeed());
        check(Math.abs(Math.hypot(dive[0], dive[2]) - 2.5) < 1e-9 && dive[1] == f.beatLift(),
                "a beat out of a fast dive keeps the speed: it adds none and never brakes (" + dive[2] + ")");
        check(!foundry.core.RaceTraits.parse("{\"race:everdelle\":{\"flight\":{\"beats\":50}}}").problems().isEmpty(),
                "too many wingbeats are reported");
    }

    /** The Fae wing dash (race_traits.json wing_dash): charges, refills in the air, the slow fall, the burst and the ceiling. */
    /** FoundryCooldowns.shift moves only recharges still running when the pause began, never the "never set" mark. */
    private static void cooldownShift() {
        check(foundry.core.Cooldowns.shifted(200, 50, 100) == 300, "a recharge running at the pause moves on by it");
        check(foundry.core.Cooldowns.shifted(500, 490, 30) == 530, "one that ran out during the pause keeps what it had left");
        check(foundry.core.Cooldowns.shifted(730, 735, 5) == 730, "one ready before the pause stays ready");
        check(foundry.core.Cooldowns.shifted(Long.MIN_VALUE, -100, 100) == Long.MIN_VALUE, "never set stays never set");
        check(foundry.core.Cooldowns.shifted(200, 50, 0) == 200, "no pause, no change");
        check(foundry.core.Cooldowns.shifted(Long.MAX_VALUE - 1, 0, 10) == Long.MAX_VALUE, "no overflow");

        var jump = new foundry.core.AirJump();
        jump.shift(0, 100);
        check(jump.waiting(0) == 0, "an air jump never used is still ready after a pause");
        var flight = new foundry.core.WingFlight();
        flight.shift(0, 100);
        check(!flight.armed(foundry.core.RaceTraits.defaults().of("race:everdelle").flight()), "a pause arms nothing");
        var runner = new foundry.core.mechanics.MechanicRunner();
        var host = new foundry.core.mechanics.MechanicRunner.Host() {
            long now;
            public long nowTick() { return now; }
            public boolean holds(foundry.core.mechanics.Step c) { return true; }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) {}
        };
        var def = new foundry.core.mechanics.MechanicDef(foundry.core.mechanics.Trigger.ON_USE, java.util.List.of(), java.util.List.of(), 200, 1.0);
        check(runner.fire("a", "x", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "fires at 0");
        check(runner.fire("ab", "x", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "another actor fires at 0");
        host.now = 50;
        runner.shift("a", -50, 100);
        check(runner.cooldownLeft("a", "x", 0, 50) == 250, "the paused actor's recharge moved on");
        check(runner.cooldownLeft("ab", "x", 0, 50) == 150, "an actor whose id starts the same is left alone");
    }

    private static void wingDash() {
        var d = foundry.core.RaceTraits.Dash.DEFAULT;
        check(foundry.core.RaceTraits.defaults().of("race:faeloria").dash() == null, "the Fae have no wing dash of their own");
        var w = new foundry.core.WingDash();
        check(!w.tick(true, false, true, 0, d), "a jump from the ground is a normal jump");
        check(!w.tick(true, false, false, 1, d) && !w.tick(false, false, false, 2, d) && w.tick(true, false, false, 3, d),
                "the jump that left the ground is not a burst; a fresh press in the air is");
        check(w.charges() == d.charges() - 1 && w.slowFall(3), "a burst spends a charge and starts the slow fall");
        w.tick(false, false, false, 4, d);
        check(!w.tick(true, false, false, 5, d) && w.refused() && w.waiting(5, d) == d.gap() - 2, "bursts are a short gap apart");
        long t = 6;
        int bursts = 1;
        while (t < 4 + d.gap() * 3L) {
            w.tick(false, false, false, t++, d);
            if (w.tick(true, false, false, t++, d)) bursts++;
        }
        check(bursts == d.charges() && w.charges() == 0, "three bursts, then none: " + bursts);
        check(!w.tick(false, false, false, t, d) && w.slowFall(t), "the slow fall holds with no charges left");
        long refill = t;
        while (w.charges() == 0 && t < refill + 100) w.tick(false, false, false, ++t, d);
        check(w.charges() == 1 && t - refill <= d.refill(), "a charge comes back in the air within " + d.refill() + " ticks");
        // paced at the refill, the bursts never run out
        var paced = new foundry.core.WingDash();
        paced.tick(true, false, true, 0, d);
        int pacedBursts = 0;
        for (long n = 1; n < 2000; n++) {
            boolean press = n % d.refill() == 0;
            if (paced.tick(press, false, false, n, d)) pacedBursts++;
        }
        check(pacedBursts >= 2000 / d.refill() - 1, "a Fae who paces the bursts stays up: " + pacedBursts);
        paced.tick(false, true, false, 2000, d);
        check(!paced.slowFall(2000), "a press of sneak ends the slow fall");
        var held = new foundry.core.WingDash();
        held.tick(false, true, true, 0, d);
        for (int n = 1; n <= 3; n++) held.tick(false, true, false, n, d);
        check(held.tick(true, true, false, 4, d) && held.slowFall(4), "sneak held from before (a Bedrock toggle) does not cancel it");
        held.hit(5, d);
        check(!held.slowFall(5) && held.charges() == d.charges() - 2 && held.slowFall(5 + d.hitDrop()), "a hit takes a charge and drops them for a moment");
        held.tick(false, true, true, 30, d);
        check(held.charges() == d.charges() && !held.slowFall(31), "landing brings every charge back and ends the slow fall");
        // a mace in hand folds the wings: the slow fall ends until a burst made without it
        var dive = new foundry.core.WingDash();
        dive.tick(false, false, true, 0, d);
        for (int n = 1; n <= 3; n++) dive.tick(false, false, false, n, d);
        check(!dive.dive(), "folding before any burst ends no slow fall");
        check(dive.tick(true, false, false, 4, d) && dive.slowFall(4), "a burst starts the slow fall");
        check(dive.dive() && !dive.slowFall(5), "a mace in hand ends the slow fall");
        check(!dive.dive() && !dive.tick(false, false, false, 5, d) && !dive.slowFall(6), "it stays ended with the mace still held");
        check(dive.charges() == d.charges() - 1, "folding costs no charge");
        check(dive.tick(true, false, false, 4 + d.gap(), d) && dive.slowFall(4 + d.gap()), "the next burst without a mace floats again");
        double[] diveUp = foundry.core.WingDash.dive(0, -0.7, 0, 0f, -90f, d);
        check(diveUp[1] == -0.7, "a dive burst looking straight up neither climbs nor slows the drop");
        double[] diveLevel = foundry.core.WingDash.dive(0, -0.7, 0, 0f, 0f, d);
        double[] plainLevel = foundry.core.WingDash.burst(0, -0.7, 0, 0f, 0f, d, false);
        check(diveLevel[1] == -0.7 && diveLevel[2] == plainLevel[2] && diveLevel[0] == plainLevel[0],
                "a dive burst steers across the ground as far as a plain one");
        check(foundry.core.WingDash.dive(0, 0.4, 0, 0f, -90f, d)[1] == 0.4, "rising when the mace comes out, a dive burst adds no lift");
        // wing height is no smash: only the drop below where the wings first climbed counts
        var smash = new foundry.core.WingDash();
        check(smash.credit(9, 60) == 9, "a drop with no burst (a cliff, a wind charge) counts in full");
        smash.climbedFrom(80);
        smash.climbedFrom(76);
        smash.climbedFrom(83);
        check(smash.credit(12, 79) == 0, "climbed with the wings, then the mace out above the climb: no smash");
        check(smash.credit(12, 70) == 6, "below the lowest climb only that drop counts: " + smash.credit(12, 70));
        check(smash.credit(3, 60) == 3, "never more than the fall itself");
        smash.tick(false, false, true, 100, d);
        check(smash.credit(9, 60) == 9, "landing forgets the climb");
        double[] level = foundry.core.WingDash.burst(0, -0.3, 0, 0f, 0f, d, false);
        check(Math.abs(level[2] - d.forward()) < 1e-9 && Math.abs(level[0]) < 1e-9 && Math.abs(level[1] - d.up() / 2) < 1e-9,
                "looking level (south): a push forward and half the lift");
        double[] up = foundry.core.WingDash.burst(0, 0, 0, 0f, -90f, d, false);
        check(Math.abs(up[1] - d.up()) < 1e-9 && Math.hypot(up[0], up[2]) < 1e-6, "looking straight up: all lift");
        double[] down = foundry.core.WingDash.burst(0, -0.2, 0, 0f, 60f, d, false);
        check(down[1] < d.up() / 8 && down[2] > 0.2, "looking well down: hardly any lift, still a push");
        check(foundry.core.WingDash.burst(0, -0.2, 0, 0f, 90f, d, false)[1] == 0, "looking straight down: no lift");
        double[] capped = foundry.core.WingDash.burst(0, 0, 0.6, 0f, 0f, d, false);
        check(Math.hypot(capped[0], capped[2]) <= d.maxSpeed() + 1e-9 && d.maxSpeed() < 1.7, "bursts never stack past the speed cap, below a rocket's");
        // a burst looking level carries about 13 blocks (air drag 0.91 a tick until the next charge), twice the first 0.6
        check(burstReach(d) >= 2 * burstReach(new foundry.core.RaceTraits.Dash(3, 30, 8, 0.8, 0.6, 0.65, 12, 20)) - 0.01
                && burstReach(d) > 12, "a level burst carries twice as far as the first wing dash: " + burstReach(d));
        double[] high = foundry.core.WingDash.burst(0, 0.3, 0, 0f, -90f, d, true);
        check(high[1] == 0, "over the ceiling a burst no longer climbs");
        // vanilla falling: 0.08 gravity rising, Slow Falling's 0.01 falling, 0.98 drag; one burst per refill
        check(heightPerBeat(d, -45f) > 0, "a Fae beating at the refill pace and looking half up holds height: " + heightPerBeat(d, -45f));
        check(heightPerBeat(d, 0f) < 0, "looking level at that pace they slowly come down: " + heightPerBeat(d, 0f));
        var parsed = foundry.core.RaceTraits.parse("{\"race:faeloria\":{\"wing_dash\":{\"charges\":2,\"up\":0.9}}}");
        var pd = parsed.traits().of("race:faeloria").dash();
        check(parsed.problems().isEmpty() && pd.charges() == 2 && pd.up() == 0.9 && pd.refill() == d.refill(),
                "wing_dash reads its numbers, the rest from the defaults");
        check(!foundry.core.RaceTraits.parse("{\"race:faeloria\":{\"wing_dash\":{\"up\":5}}}").problems().isEmpty(),
                "a wing dash out of range is reported");
    }

    /** Blocks a burst looking level carries a Fae across the ground before the next charge, by vanilla's air drag. */
    private static double burstReach(foundry.core.RaceTraits.Dash d) {
        double v = foundry.core.WingDash.burst(0, 0, 0, 0f, 0f, d, false)[2], reach = 0;
        for (int t = 0; t < d.refill(); t++) {
            reach += v;
            v *= 0.91;
        }
        return reach;
    }

    /** Blocks gained (or lost) per burst, bursting once per refill at this pitch for 30 seconds, by vanilla's falling. */
    private static double heightPerBeat(foundry.core.RaceTraits.Dash d, float pitch) {
        double y = 0, vy = 0;
        int ticks = 600;
        for (int t = 0; t < ticks; t++) {
            if (t % d.refill() == 0) vy = foundry.core.WingDash.burst(0, vy, 0, 0f, pitch, d, false)[1];
            y += vy;
            vy = (vy - (vy <= 0 ? 0.01 : 0.08)) * 0.98;
        }
        return y / (ticks / d.refill());
    }

    /** The race traits (race_traits.json): every race one movement and one sense, the parser and the double jump drift. */
    private static void raceTraits() {
        // the Human crouch slide is gone (owner, 2026-11-21): nobody slides, and an old slide block is read past quietly
        var oldSlide = foundry.core.RaceTraits.parse("{\"race:aurelia\":{\"slide\":{\"speed\":9}}}");
        check(oldSlide.problems().isEmpty() && oldSlide.traits().of("race:aurelia").slide() == null, "an old slide block is read past");
        check(foundry.core.RaceTraits.defaults().races().values().stream().allMatch(r -> r.slide() == null), "no race slides");
        var t = foundry.core.RaceTraits.defaults();
        for (String race : java.util.List.of("race:azrak", "race:aurelia", "race:faeloria", "race:azurius", "race:everdelle",
                "race:mossbeard_s_muddle")) {
            var trait = t.of(race);
            check(trait.sense() != null && trait.sense().radius() <= 12 && !trait.sense().blocks().isEmpty(),
                    race + " has a sense of at most 12 blocks");
        }
        check(t.of("race:azrak").stride().ground() == foundry.core.RaceTraits.Ground.UNDERGROUND
                && t.of("race:azrak").stride().bonus() == 0.15, "Dwarves stride faster underground");
        check(t.of("race:aurelia").mount().speed() == 0.2 && t.of("race:aurelia").mount().jump() == 0.1, "Humans ride faster");
        check(t.of("race:aurelia").tradeDiscount() == 0.1 && t.of("race:azrak").tradeDiscount() == 0, "only Humans trade cheaper");
        check(foundry.core.RaceTraits.discount(10, 0.1) == 1 && foundry.core.RaceTraits.discount(3, 0.1) == 0
                && foundry.core.RaceTraits.discount(1, 0.5) == 0 && foundry.core.RaceTraits.discount(2, 0.5) == 1
                && foundry.core.RaceTraits.discount(64, 0.1) == 6, "a trade discount rounds and never takes a price below one");
        var dwarfOres = t.of("race:azrak").sense().blocks();
        check(!dwarfOres.contains("minecraft:diamond_ore") && !dwarfOres.contains("minecraft:ancient_debris")
                && dwarfOres.contains("minecraft:iron_ore") && dwarfOres.contains("minecraft:redstone_ore")
                && dwarfOres.contains("minecraft:coal_ore") && dwarfOres.contains("minecraft:deepslate_coal_ore"),
                "Dwarves smell coal, gold, lapis, emerald, iron, copper and redstone, not diamond or ancient debris");
        var gems = t.of("race:everdelle").sense();
        check(gems.blocks().contains("minecraft:diamond_ore") && !gems.blocks().contains("minecraft:glowstone")
                && gems.radius() >= 6 && gems.radius() <= 8 && gems.every() > 40, "Fairies sense gems, close and slowly");
        check(t.races().values().stream().noneMatch(r -> r.sense() != null && r.sense().blocks().contains("minecraft:ancient_debris")),
                "ancient debris is nobody's to sense");
        var treasure = t.of("race:aurelia").sense();
        check(treasure.radius() == 8 && treasure.blocks().stream().allMatch(b -> b.startsWith(foundry.core.RaceTraits.LOOT_PREFIX))
                && treasure.blocks().stream().noneMatch(b -> b.contains("ancient_city") || b.contains("end_city")
                        || b.contains("bastion") || b.contains("trial")), "Humans sense surface structure loot only, within 8 blocks");
        check(t.of("race:faeloria").fallDamage() == 0.5, "the Fae land on half the fall damage");
        check(t.of("race:faeloria").flight() != null && t.of("race:faeloria").flight().equals(t.of("race:everdelle").flight())
                && t.of("race:faeloria").dash() == null && t.of("race:shel_dorian").dash() != null,
                "by default the Fae fly on the Fairies' numbers with no wing dash; the Shel'dorian keep theirs");
        check(t.of("race:mossbeard_s_muddle").stride().ground() == foundry.core.RaceTraits.Ground.WILD,
                "the folk of Mossbeard's Muddle stride faster on living ground");
        check(t.of("race:nobody").sense() == null && t.of("race:nobody").stride() == null, "a player of no race has no trait");
        check(foundry.core.WornPlacement.FAE_DOUBLE_JUMP == 45, "the Fae double jump cooldown is 45 ticks (10 percent less)");
        for (var race : t.races().values()) {
            if (race.sense() == null) continue;  // the Drakari point at prey, not blocks
            for (String b : race.sense().blocks()) {
                check(b.equals(foundry.core.RaceTraits.LOOT_CHEST) || b.startsWith(foundry.core.RaceTraits.LOOT_PREFIX)
                        || foundry.core.RaceTraits.BlockMatch.parse(b) != null,
                        b + " is a block a sense can look for");
            }
        }
        var cocoa = foundry.core.RaceTraits.BlockMatch.parse("minecraft:cocoa[age=2]");
        check(cocoa.id().equals("minecraft:cocoa") && cocoa.state().equals(java.util.Map.of("age", "2")), "a block with a state value parses");
        check(foundry.core.RaceTraits.BlockMatch.parse("not a block") == null && foundry.core.RaceTraits.BlockMatch.parse("minecraft:x[age]") == null,
                "a bad block id is refused");
        var tuned = foundry.core.RaceTraits.parse("{\"race:azrak\":{\"stride\":{\"bonus\":0.1,\"ground\":\"anywhere\"}}}");
        check(tuned.problems().isEmpty() && tuned.traits().of("race:azrak").stride().bonus() == 0.1
                && tuned.traits().of("race:azrak").sense() == null && tuned.traits().of("race:aurelia").mount() != null,
                "a race in the file replaces its built in traits; the others keep theirs");
        check(!foundry.core.RaceTraits.parse("{\"race:azrak\":{\"stride\":{\"bonus\":3}}}").problems().isEmpty(),
                "a speed share over 1 is reported");
        check(!foundry.core.RaceTraits.parse("{\"race:azrak\":{\"sense\":{\"blocks\":[\"minecraft:stone\"],\"radius\":64}}}").problems().isEmpty(),
                "a sense radius over 16 is reported (a sense never reaches far)");
        check(foundry.core.RaceTraits.parse("nope").problems().size() == 1, "a broken file falls back to the defaults");
        double[] drift = foundry.core.AirJump.push(0f, false, false, false, false, 0.15);
        check(Math.abs(drift[2] - 0.15) < 1e-9 && Math.abs(drift[0]) < 1e-9 && drift[1] > 0.5,
                "a Fae double jump with no key held still carries a little forward");
        double[] run = foundry.core.AirJump.push(0f, true, false, false, false, 0.15);
        check(Math.abs(run[2] - 0.53) < 1e-9, "running forward the drift adds to the hop");
        check(foundry.core.RaceTraits.nearest(new double[] {9, 4, 16}) == 1 && foundry.core.RaceTraits.nearest(new double[0]) == -1,
                "the sense points at the nearest find");
    }

    /**
     * The shipped Geyser mappings: every item has a creative category, or Bedrock leaves its recipes out of the recipe
     * book (Geyser's custom item docs). Race weapons go under equipment.
     */
    private static void bedrockMappings() throws Exception {
        var root = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
                java.nio.file.Path.of("examples/bedrock/custom_mappings/foundry.json"))).getAsJsonObject();
        int total = 0, missing = 0;
        boolean staff = false;
        for (var base : root.getAsJsonObject("items").entrySet()) {
            for (var e : base.getValue().getAsJsonArray()) {
                var o = e.getAsJsonObject();
                var options = o.getAsJsonObject("bedrock_options");
                String category = options.has("creative_category") ? options.get("creative_category").getAsString() : "none";
                total++;
                if (category.equals("none")) missing++;
                if (o.get("bedrock_identifier").getAsString().equals("kingdoms:faeloria_staff_2")) staff = category.equals("equipment");
            }
        }
        check(total > 0 && missing == 0, "every Bedrock item mapping has a creative category, so its recipes show in the recipe book ("
                + missing + " of " + total + " have none)");
        check(staff, "the race weapons are filed under equipment");
        // the Charter Currency coins: vanilla nuggets stamped with an item_model the pack serves, mapped for Bedrock by it
        for (String[] coin : new String[][] {{"minecraft:gold_nugget", "gold_sovereign"}, {"minecraft:iron_nugget", "iron_crown"},
                {"minecraft:copper_nugget", "copper_mark"}}) {
            String model = "chartercurrency:" + coin[1];
            boolean mapped = false;
            for (var e : root.getAsJsonObject("items").getAsJsonArray(coin[0])) mapped |= e.getAsJsonObject().get("model").getAsString().equals(model);
            check(mapped, model + " is mapped for Bedrock on " + coin[0]);
            var assets = java.nio.file.Path.of("examples/assets/chartercurrency");
            check(java.nio.file.Files.isRegularFile(assets.resolve("items/" + coin[1] + ".json"))
                    && java.nio.file.Files.isRegularFile(assets.resolve("models/item/" + coin[1] + ".json"))
                    && java.nio.file.Files.isRegularFile(assets.resolve("textures/item/" + coin[1] + ".png")),
                    model + " has its item definition, model and texture in the pack");
        }
    }

    /**
     * The Bottle of Stored XP (owner, 2026-12-02: "Have them store 16 XP each and stack up to 64"): filling takes exactly
     * 16 points and emptying gives exactly 16 back, at any level; 15 points cannot fill one; it stacks to 64, says it
     * holds 16 XP, has no recipe and is mapped for Bedrock at 64 a stack.
     */
    private static void xpBottle() throws Exception {
        check(foundry.core.XpPoints.BOTTLE == 16, "a bottle holds 16 points");
        for (int level = 0; level <= 40; level++) {
            for (int into = 0; into < foundry.core.XpPoints.needed(level); into += 3) {
                float progress = (float) into / foundry.core.XpPoints.needed(level);
                int total = foundry.core.XpPoints.total(level, progress);
                int[] at = foundry.core.XpPoints.split(total);
                check(at[0] == level && at[1] == into, "level " + level + " plus " + into + " points reads back the same");
                if (total < 16) continue;
                int[] filled = foundry.core.XpPoints.split(total - 16);
                int after = foundry.core.XpPoints.total(filled[0], (float) filled[1] / foundry.core.XpPoints.needed(filled[0]));
                check(total - after == 16, "filling at level " + level + " plus " + into + " takes exactly 16 points");
                int[] emptied = foundry.core.XpPoints.split(after + 16);
                check(foundry.core.XpPoints.total(emptied[0], (float) emptied[1] / foundry.core.XpPoints.needed(emptied[0])) == total,
                        "emptying at level " + level + " plus " + into + " gives exactly 16 points back");
            }
        }
        check(!foundry.core.XpPoints.canFill(15), "15 points cannot fill a bottle");
        check(foundry.core.XpPoints.canFill(16), "16 points fill a bottle");
        check(foundry.core.XpPoints.total(0, 15f / 7) == 15 && foundry.core.XpPoints.split(16)[0] == 2
                && foundry.core.XpPoints.split(16)[1] == 0, "16 points are level 2 exactly (7 then 9)");

        var def = ItemParser.parse("xp_bottle.json", Files.readString(Path.of("examples/content/kingdoms/items/xp_bottle.json"))).def();
        check(def != null && def.id().toString().equals("kingdoms:xp_bottle"), "the Bottle of Stored XP loads");
        check(def.stackSize() == 64, "the Bottle of Stored XP stacks to 64");
        check(def.lore().equals(java.util.List.of("Holds 16 XP")), "its lore reads Holds 16 XP");
        check(def.displayName().equals("Bottle of Stored XP"), "it is named Bottle of Stored XP");
        check(def.mechanics().size() == 1 && def.mechanics().get(0).trigger() == foundry.core.mechanics.Trigger.ON_USE
                && def.mechanics().get(0).actions().stream().map(foundry.core.mechanics.Step::type).toList().equals(java.util.List.of("release_xp")),
                "right click releases the stored XP and nothing else");
        check(!Files.exists(Path.of("examples/content/kingdoms/recipes/xp_bottle.json")), "the Bottle of Stored XP has no recipe");
        var mappings = com.google.gson.JsonParser.parseString(Files.readString(
                Path.of("examples/bedrock/custom_mappings/foundry.json"))).getAsJsonObject().getAsJsonObject("items");
        boolean mapped = false;
        if (mappings.has("minecraft:experience_bottle")) {
            for (var e : mappings.getAsJsonArray("minecraft:experience_bottle")) {
                var o = e.getAsJsonObject();
                mapped |= o.get("bedrock_identifier").getAsString().equals("kingdoms:xp_bottle")
                        && o.getAsJsonObject("components").get("minecraft:max_stack_size").getAsInt() == 64;
            }
        }
        check(mapped, "the Bottle of Stored XP is mapped for Bedrock, 64 a stack");
    }

    /**
     * The Dwarf beard stays below the nose, on Java (the worn model, alone and on a helmet) and in the Bedrock skin, so a
     * skin with low set eyes is not covered ("the beard is in their face"). In the head model the face is z 1.6 and the
     * nose row starts at y 4.8; in the Bedrock bone the face is z -4 and the nose row starts at y 26. The sideburns run
     * along the sides of the head and are left out.
     */
    private static void dwarfBeardClearsTheFace() throws Exception {
        for (String name : new String[] {"dwarf_beard", "dwarf_beard_on_iron"}) {
            var model = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
                    java.nio.file.Path.of("examples/assets/kingdoms/models/item/worn/" + name + ".json"))).getAsJsonObject();
            double top = -99;
            for (var e : model.getAsJsonArray("elements")) {
                var el = e.getAsJsonObject();
                var from = el.getAsJsonArray("from");
                var to = el.getAsJsonArray("to");
                if (!"#0".equals(el.getAsJsonObject("faces").entrySet().iterator().next().getValue().getAsJsonObject()
                        .get("texture").getAsString())) continue;  // the helmet shell
                if (from.get(2).getAsDouble() >= 1.6 || to.get(0).getAsDouble() <= 2.2 || from.get(0).getAsDouble() >= 13.8) continue;
                double angle = 0, ox = 0, oy = 0;
                if (el.has("rotation")) {
                    var r = el.getAsJsonObject("rotation");
                    angle = Math.toRadians(r.get("angle").getAsDouble());
                    ox = r.getAsJsonArray("origin").get(0).getAsDouble();
                    oy = r.getAsJsonArray("origin").get(1).getAsDouble();
                }
                top = Math.max(top, highest(from.get(0).getAsDouble(), from.get(1).getAsDouble(), to.get(0).getAsDouble(),
                        to.get(1).getAsDouble(), ox, oy, angle));
            }
            check(top > 0 && top <= 4.8, "the " + name + " model in front of the face stays below the nose (top y " + top + ")");
        }
        var bedrock = resourceJson("dwarf_beard.json").getAsJsonObject();
        double top = -99;
        for (var b : bedrock.getAsJsonArray("bones")) {
            for (var c : b.getAsJsonObject().getAsJsonArray("cubes")) {
                var cube = c.getAsJsonObject();
                var o = cube.getAsJsonArray("origin");
                var size = cube.getAsJsonArray("size");
                double x0 = o.get(0).getAsDouble(), y0 = o.get(1).getAsDouble(), z0 = o.get(2).getAsDouble();
                double x1 = x0 + size.get(0).getAsDouble(), y1 = y0 + size.get(1).getAsDouble();
                if (z0 >= -4 || x1 <= -3.625 || x0 >= 3.625) continue;
                double angle = 0, px = 0, py = 0;
                if (cube.has("rotation")) {
                    angle = Math.toRadians(cube.getAsJsonArray("rotation").get(2).getAsDouble());
                    px = cube.getAsJsonArray("pivot").get(0).getAsDouble();
                    py = cube.getAsJsonArray("pivot").get(1).getAsDouble();
                }
                // either turning sense, since Bedrock's is the one a device confirms
                top = Math.max(top, Math.max(highest(x0, y0, x1, y1, px, py, angle), highest(x0, y0, x1, y1, px, py, -angle)));
            }
        }
        check(top > 24 && top <= 26, "the Bedrock beard in front of the face stays below the nose (top y " + top + ")");
    }

    /** The highest y of a box's x y corners turned by angle about (ox, oy). */
    private static double highest(double x0, double y0, double x1, double y1, double ox, double oy, double angle) {
        double best = -99;
        for (double x : new double[] {x0, x1}) {
            for (double y : new double[] {y0, y1}) {
                best = Math.max(best, oy + (x - ox) * Math.sin(angle) + (y - oy) * Math.cos(angle));
            }
        }
        return best;
    }

    /** The race looks added to Bedrock skins: the composed image, the geometry and the looks the jar carries. */
    private static void bedrockSkins() throws Exception {
        var humanoid = resourceJson("humanoid.json").getAsJsonObject();
        check(humanoid.getAsJsonArray("wide").size() == 26 && humanoid.getAsJsonArray("slim").size() == 26,
                "the jar has the standard wide and slim humanoid bones, armour bones included");
        // Without these empty bones a Bedrock client draws no armour on the skin (a Fae could not show a helmet).
        for (String shape : new String[] {"wide", "slim"}) {
            var parents = new java.util.HashMap<String, String>();
            for (var b : humanoid.getAsJsonArray(shape)) {
                var o = b.getAsJsonObject();
                parents.put(o.get("name").getAsString(), o.has("parent") ? o.get("parent").getAsString() : "");
            }
            check("head".equals(parents.get("helmet")) && "body".equals(parents.get("bodyArmor")) && "body".equals(parents.get("belt"))
                    && "rightArm".equals(parents.get("rightArmArmor")) && "leftArm".equals(parents.get("leftArmArmor"))
                    && "rightLeg".equals(parents.get("rightLegging")) && "leftLeg".equals(parents.get("leftLegging"))
                    && "rightLeg".equals(parents.get("rightBoot")) && "leftLeg".equals(parents.get("leftBoot"))
                    && "body".equals(parents.get("cape")),
                    shape + ": every armour bone hangs from the bone it covers, so a helmet shows with a race look");
        }
        var looks = resourceJson("looks.json").getAsJsonArray();
        check(looks.size() == 17, "the jar has Bedrock bones for the seventeen head looks, has " + looks.size());
        for (var e : looks) {
            String name = e.getAsString().substring(e.getAsString().indexOf(':') + 1);
            var look = resourceJson(name + ".json").getAsJsonObject();
            int tw = look.getAsJsonArray("texture_size").get(0).getAsInt(), th = look.getAsJsonArray("texture_size").get(1).getAsInt();
            boolean inside = tw <= 64 && th <= 64;
            for (var c : look.getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("cubes")) {
                for (var f : c.getAsJsonObject().getAsJsonObject("uv").entrySet()) {
                    var uv = f.getValue().getAsJsonObject().getAsJsonArray("uv");
                    var size = f.getValue().getAsJsonObject().getAsJsonArray("uv_size");
                    inside &= uv.get(0).getAsInt() >= 0 && uv.get(1).getAsInt() >= 0
                            && uv.get(0).getAsInt() + size.get(0).getAsInt() <= tw && uv.get(1).getAsInt() + size.get(1).getAsInt() <= th;
                }
            }
            check(inside, name + ": its Bedrock texture fits a quarter of the skin and every face's uv is inside it");
            check("head".equals(look.getAsJsonArray("bones").get(0).getAsJsonObject().get("parent").getAsString()),
                    name + " hangs from the head bone");
        }
        byte[] skin = new byte[64 * 64 * 4];
        skin[0] = 10; skin[1] = 20; skin[2] = 30; skin[3] = (byte) 255;
        var bones = new com.google.gson.JsonArray();
        bones.add(com.google.gson.JsonParser.parseString(
                "{\"name\":\"foundry_x\",\"parent\":\"head\",\"pivot\":[0,24,0],\"cubes\":[{\"origin\":[0,24,0],\"size\":[1,1,1],"
                        + "\"uv\":{\"north\":{\"uv\":[2,3],\"uv_size\":[1,1]}}}]}"));
        int[] argb = new int[4 * 4];
        argb[0] = 0xff112233;
        var piece = new foundry.core.BedrockSkin.Piece("kingdoms:dwarf_beard", bones, 4, 4, argb);
        var made = foundry.core.BedrockSkin.make(skin, "http://textures/abc", false, humanoid, java.util.List.of(piece));
        check(made != null && made.rgba().length == 128 * 128 * 4, "a 64 by 64 skin becomes 128 by 128");
        check(made.rgba()[0] == 10 && made.rgba()[1] == 20 && made.rgba()[2] == 30, "the original skin stays in the top left");
        int at = 64 * 4;
        check((made.rgba()[at] & 0xff) == 0x11 && (made.rgba()[at + 3] & 0xff) == 0xff, "the look's texture goes in the top right quarter");
        var geo = com.google.gson.JsonParser.parseString(made.geometryData()).getAsJsonObject().getAsJsonArray("minecraft:geometry")
                .get(0).getAsJsonObject();
        check(geo.getAsJsonArray("bones").size() == 27 && geo.getAsJsonObject("description").get("texture_width").getAsInt() == 128,
                "the geometry is the 26 humanoid bones plus the look's, on a 128 texture");
        var uv = geo.getAsJsonArray("bones").get(26).getAsJsonObject().getAsJsonArray("cubes").get(0).getAsJsonObject()
                .getAsJsonObject("uv").getAsJsonObject("north").getAsJsonArray("uv");
        check(uv.get(0).getAsInt() == 66 && uv.get(1).getAsInt() == 3, "the look's uvs move to its quarter");
        check(made.geometryName().contains(geo.getAsJsonObject("description").get("identifier").getAsString()),
                "the geometry name points at the geometry");
        check(made.id().startsWith("foundry:dwarf_beard:") && made.id().endsWith("http://textures/abc"),
                "the new skin's id is unique to the look and the skin, so a client never shows its cached plain skin");
        check(!foundry.core.BedrockSkin.make(skin, "a", true, humanoid, java.util.List.of(piece)).geometryData()
                .equals(made.geometryData()), "a slim skin gets the slim bones");
        check(foundry.core.BedrockSkin.make(new byte[64 * 32 * 4], "a", false, humanoid, java.util.List.of(piece)) != null,
                "an old style 64 by 32 skin is widened and dressed");
        check(foundry.core.BedrockSkin.make(new byte[128 * 128 * 4], "a", false, humanoid, java.util.List.of(piece)) == null,
                "a skin already 128 by 128 is left alone (no room for the look)");
        check(foundry.core.BedrockSkin.make(skin, "a", false, humanoid, java.util.List.of()) == null, "no look, no change");
        check(foundry.core.BedrockSkin.plain("{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}")
                && foundry.core.BedrockSkin.plain("{\"geometry\":{\"default\":\"geometry.humanoid.customSlim\"}}")
                && !foundry.core.BedrockSkin.plain("{\"geometry\":{\"default\":\"geometry.persona_abc\"}}"),
                "a plain classic or slim Bedrock skin is dressed, a persona skin is left alone");
    }

    private static com.google.gson.JsonElement resourceJson(String name) throws Exception {
        try (var in = CoreSuite.class.getResourceAsStream("/foundry/bedrock/" + name)) {
            if (in == null) throw new AssertionError("missing resource foundry/bedrock/" + name);
            return com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            System.err.println("FAILED: " + what);
            System.exit(1);
        }
    }

    private static void identifiers() {
        check(Ident.parse("myserver:crystal_sword") != null, "plain id parses");
        check(Ident.parse("myserver:items/crystal.sword") != null, "path with slash and dot parses");
        check(Ident.parse("crystal_sword") == null, "missing namespace rejected");
        check(Ident.parse("My:Sword") == null, "uppercase rejected");
        check(Ident.parse("a:") == null, "empty path rejected");
        check(Ident.parse(null) == null, "null rejected");
    }

    private static final String GOOD = """
            { "schema_version": 1, "id": "t:sword", "display_name": "Sword",
              "base_item": "minecraft:diamond_sword", "stack_size": 1, "durability": 500 }
            """;

    private static void parsing() {
        var ok = ItemParser.parse("good.json", GOOD);
        check(ok.def() != null && ok.problems().isEmpty(), "valid item parses with no problems");
        check(ok.def().rarity().equals("common"), "rarity defaults to common");
        check(ItemParser.parse("x", "{ not json").def() == null, "broken json yields no def");
        var missing = ItemParser.parse("m.json", "{}");
        check(missing.def() == null && missing.problems().size() >= 3, "empty object reports every missing field");
        var badId = ItemParser.parse("b.json", GOOD.replace("t:sword", "Bad Id"));
        check(badId.def() == null, "invalid id blocks the def");
    }

    /**
     * The two ability weapons' new types (2026-11-14 plan): combo only on a blow, mark_pull only on a bolt's hit, pull only
     * on a right click, thorns on a right click or when struck, and the on_hurt trigger.
     */
    private static void twoAbility() {
        String combo = "{\"type\":\"combo\",\"window\":30,\"steps\":3}";
        check(ItemParser.parse("c.json", withMechanics("[{\"trigger\":\"on_hit_entity\",\"actions\":[" + combo + "]},"
                + "{\"trigger\":\"on_hit_entity\",\"conditions\":[{\"type\":\"combo\",\"count\":3}],"
                + "\"actions\":[{\"type\":\"damage\",\"amount\":9,\"ignore_hit_delay\":true}]}]")).def() != null,
                "a combo on a blow, and a step that reads it, parse");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[" + combo + "]}]"), "only in on_hit_entity"),
                "a combo off a blow is refused");
        String mark = "{\"type\":\"mark_pull\",\"window\":60,\"range\":20}";
        check(ItemParser.parse("p.json", withMechanics("[{\"trigger\":\"on_bolt_hit\",\"tag\":\"t\",\"actions\":[" + mark + "]},"
                + "{\"trigger\":\"on_use\",\"conditions\":[{\"type\":\"pull_ready\",\"value\":true}],"
                + "\"actions\":[{\"type\":\"pull\",\"stop\":2}]}]")).def() != null, "a pull and its mark parse");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[" + mark + "]}]"), "only in on_bolt_hit"),
                "mark_pull off a bolt's hit is refused");
        check(hasError(withMechanics("[{\"trigger\":\"on_swing\",\"actions\":[{\"type\":\"pull\"}]}]"), "only works on an on_use"),
                "a pull off a right click is refused");
        check(ItemParser.parse("w.json", withMechanics("[{\"trigger\":\"on_hurt\",\"cooldown_ticks\":360,"
                + "\"conditions\":[{\"type\":\"melee_hit\",\"value\":true}],"
                + "\"actions\":[{\"type\":\"thorns\",\"window\":40,\"amount\":3}]}]")).def() != null,
                "a ward that rises when struck parses");
        check(hasError(withMechanics("[{\"trigger\":\"on_swing\",\"actions\":[{\"type\":\"thorns\",\"window\":40,\"amount\":3}]}]"),
                "on_use or on_hurt"), "thorns on a left click is refused");
    }

    private static String withMechanics(String mechanics) {
        return GOOD.replace("\"durability\": 500", "\"durability\": 500, \"mechanics\": " + mechanics);
    }

    private static final String ONE = "[{\"trigger\":\"on_use\",\"cooldown_ticks\":40,\"conditions\":[{\"type\":\"has_permission\",\"level\":0}],"
            + "\"actions\":[{\"type\":\"play_sound\",\"sound\":\"minecraft:block.amethyst_block.chime\"},"
            + "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":100,\"amplifier\":1}]}]";

    private static void mechanics() {
        var ok = ItemParser.parse("m.json", withMechanics(ONE));
        check(ok.def() != null && ok.def().mechanics().size() == 1, "valid mechanic parses");
        var m = ok.def().mechanics().get(0);
        check(m.trigger() == foundry.core.mechanics.Trigger.ON_USE && m.actions().size() == 2 && m.cooldownTicks() == 40,
                "mechanic fields");

        check(hasError(withMechanics("[{\"trigger\":\"on_sneeze\",\"actions\":[]}]"), "trigger"), "unknown trigger");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"run_command\"}]}]"), "Unknown action type"),
                "unregistered action type is refused, no commands");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\"}]}]"), "needs the parameter"),
                "missing required parameter");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":999999}]}]"), "between"),
                "out of range parameter");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"play_sound\",\"sound\":\"minecraft:x\",\"bogus\":1}]}]"), "no parameter"),
                "unknown parameter");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[]}]"), "at least one action"), "empty actions");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"chance\":2,\"actions\":[{\"type\":\"give_item\",\"item\":\"minecraft:stick\"}]}]"), "chance"),
                "chance range");

        // The target selector: self is the default everywhere; hit only on on_hit_entity.
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":10,\"target\":\"hit\"}]}]"),
                "only works with an on_hit_entity"), "hit target refuses a non-hit trigger");
        check(hasError(withMechanics("[{\"trigger\":\"on_hit_entity\",\"actions\":[{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":10,\"target\":\"splash\"}]}]"),
                "is not valid"), "unknown target value");
        check(hasError(withMechanics("[{\"trigger\":\"on_use\",\"conditions\":[{\"type\":\"has_permission\",\"level\":1,\"target\":\"hit\"}],\"actions\":[{\"type\":\"give_item\",\"item\":\"minecraft:stick\"}]}]"),
                "only works with an on_hit_entity"), "hit condition refuses a non-hit trigger");
        var hitOk = ItemParser.parse("h.json", withMechanics(
                "[{\"trigger\":\"on_hit_entity\",\"actions\":[{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":10,\"target\":\"hit\"}]}]"));
        check(hitOk.def() != null, "hit target parses on on_hit_entity");

        StringBuilder many = new StringBuilder("[{\"trigger\":\"on_use\",\"actions\":[");
        for (int i = 0; i < 17; i++) many.append(i > 0 ? "," : "").append("{\"type\":\"give_item\",\"item\":\"minecraft:stick\"}");
        many.append("]}]");
        check(hasError(withMechanics(many.toString()), "At most 16 actions"), "action count limit");
        StringBuilder lots = new StringBuilder("[");
        for (int i = 0; i < 9; i++) lots.append(i > 0 ? "," : "").append("{\"trigger\":\"on_use\",\"actions\":[{\"type\":\"give_item\",\"item\":\"minecraft:stick\"}]}");
        lots.append("]");
        check(hasError(withMechanics(lots.toString()), "at most 8 mechanics"), "mechanics per item limit");

        runner();
        weapons();
    }

    private static String mech(String trigger, String extra, String actions) {
        return "[{\"trigger\":\"" + trigger + "\"" + extra + ",\"actions\":[" + actions + "]}]";
    }

    private static final String BOLT = "{\"type\":\"launch_bolt\",\"tag\":\"spark\"}";

    private static void weapons() {
        check(ItemParser.parse("w.json", withMechanics(mech("on_swing", "", BOLT))).def() != null, "on_swing with a bolt parses");
        var landing = ItemParser.parse("w.json", withMechanics("[" + mech("on_swing", "", BOLT).substring(1, mech("on_swing", "", BOLT).length() - 1)
                + "," + mech("on_bolt_hit", ",\"tag\":\"spark\"",
                "{\"type\":\"damage\",\"amount\":3,\"target\":\"hit\"}").substring(1)));
        check(landing.def() != null && landing.def().mechanics().get(1).tag().equals("spark"), "on_bolt_hit with a tag and damage on the hit target parses");
        check(hasError(withMechanics(mech("on_bolt_hit", "", "{\"type\":\"damage\",\"amount\":3,\"target\":\"hit\"}")),
                "needs a tag"), "on_bolt_hit without a tag is an error");
        check(hasError(withMechanics(mech("on_use", ",\"tag\":\"spark\"", BOLT)), "only belongs on an on_bolt_hit"),
                "a tag on any other trigger is an error");
        check(hasError(withMechanics(mech("on_bolt_hit", ",\"tag\":\"spark\"", BOLT)), "cannot launch another bolt"),
                "a bolt cannot launch a bolt");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"damage\",\"amount\":3,\"target\":\"hit\"}")),
                "only works with an on_hit_entity"), "damage target hit needs a striking trigger");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"damage\",\"amount\":0}")), "between"),
                "damage amount has a floor");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"launch_bolt\",\"tag\":\"Bad Tag\"}")), "1 to 32 characters"),
                "bolt tag must be a plain name");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"launch_bolt\",\"tag\":\"a\",\"range\":129}")), "between"),
                "bolt range is capped");
        check(ItemParser.parse("w.json", withMechanics(mech("on_use", "",
                "{\"type\":\"apply_effect\",\"effect\":\"minecraft:regeneration\",\"duration\":20,\"target\":\"area\",\"radius\":5,"
                        + "\"require_permission\":\"race:fairy\"}"))).def() != null, "area effect with a permission filter parses");
        check(hasError(withMechanics(mech("on_use", "",
                "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":20,\"target\":\"area\"}")), "needs a radius"),
                "area without a radius is an error");
        check(hasError(withMechanics(mech("on_use", "",
                "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":20,\"radius\":5}")), "only apply with target"),
                "radius without area is an error");
        check(hasError(withMechanics(mech("on_use", "",
                "{\"type\":\"play_sound\",\"sound\":\"minecraft:block.stone.hit\",\"target\":\"area\"}")), "works only on apply_effect, damage, knockback and ignite"),
                "area is for apply_effect only");
        check(hasError(withMechanics(mech("on_use", ",\"conditions\":[{\"type\":\"is_sneaking\",\"value\":\"maybe\"}]", BOLT)),
                "true or false"), "is_sneaking value must be a boolean");
        check(ItemParser.parse("w.json", withMechanics(mech("on_use", ",\"name\":\"Mischief\",\"conditions\":[{\"type\":\"is_sneaking\",\"value\":false}]",
                BOLT))).def().mechanics().get(0).name().equals("Mischief"), "a mechanic name is kept");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"send_message\",\"message\":\"" + "x".repeat(81) + "\"}")),
                "1 to 80 characters"), "messages are length capped");

        // Melee numbers: a hit's whole damage and the swing rate, defaulting to a sword's.
        var melee = ItemParser.parse("a.json", GOOD.replace("\"durability\": 500", "\"durability\": 500, \"attack_damage\": 6"));
        check(melee.def() != null && melee.def().attackDamage() == 6 && melee.def().attackSpeed() == ItemDef.DEFAULT_ATTACK_SPEED
                && melee.def().hasMeleeStats(), "attack_damage alone uses the sword's swing rate");
        var slow = ItemParser.parse("a.json", GOOD.replace("\"durability\": 500", "\"durability\": 500, \"attack_damage\": 7, \"attack_speed\": 1.2"));
        check(slow.def() != null && slow.def().attackSpeed() == 1.2, "attack_speed is kept");
        check(!ItemParser.parse("a.json", GOOD).def().hasMeleeStats(), "an item with no melee numbers keeps its base item's");
        check(ItemParser.parse("a.json", GOOD.replace("\"durability\": 500", "\"durability\": 500, \"attack_damage\": 0.5")).def() == null,
                "attack_damage below one is an error");
        check(ItemParser.parse("a.json", GOOD.replace("\"durability\": 500", "\"durability\": 500, \"attack_damage\": 500")).def() == null,
                "attack_damage is capped");

        // Hold to charge: an on_use mechanic that fires at release after charge_ticks.
        var charged = ItemParser.parse("c.json", withMechanics(mech("on_use", ",\"charge_ticks\":20", BOLT)));
        check(charged.def() != null && charged.def().mechanics().get(0).charged()
                && charged.def().mechanics().get(0).chargeTicks() == 20, "charge_ticks on an on_use mechanic parses");
        check(!ItemParser.parse("c.json", withMechanics(mech("on_use", "", BOLT))).def().mechanics().get(0).charged(),
                "a mechanic with no charge_ticks fires at once");
        check(hasError(withMechanics(mech("on_swing", ",\"charge_ticks\":20", BOLT)), "only belongs on an on_use"),
                "charge_ticks belongs on on_use only");
        check(hasError(withMechanics(mech("on_use", ",\"charge_ticks\":999", BOLT)), "0 to"), "charge_ticks is capped");

        // A bolt that comes back, with its own tag for what it strikes on the way.
        check(ItemParser.parse("r.json", withMechanics(mech("on_use", "",
                "{\"type\":\"launch_bolt\",\"tag\":\"out\",\"returns\":true,\"return_tag\":\"back\"}"))).def() != null,
                "a returning bolt with a return tag parses");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"launch_bolt\",\"tag\":\"out\",\"returns\":\"maybe\"}")),
                "true or false"), "returns must be a boolean");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"launch_bolt\",\"tag\":\"out\",\"return_tag\":\"Bad Tag\"}")),
                "1 to 32 characters"), "return_tag must be a plain name");

        // A bonus hit that must land in full asks to clear the target's hit window.
        check(ItemParser.parse("d.json", withMechanics(mech("on_hit_entity", "",
                "{\"type\":\"damage\",\"amount\":2,\"target\":\"hit\",\"ignore_hit_delay\":true}"))).def() != null,
                "ignore_hit_delay parses on a damage action");
        check(hasError(withMechanics(mech("on_hit_entity", "",
                "{\"type\":\"damage\",\"amount\":2,\"target\":\"hit\",\"ignore_hit_delay\":\"yes\"}")), "true or false"),
                "ignore_hit_delay must be a boolean");

        // The runner reports a power's cooldown, and checks conditions before it so a sneak power on cooldown stays quiet.
        var run = new foundry.core.mechanics.MechanicRunner();
        long[] tick = {0};
        boolean[] sneaking = {true};
        foundry.core.mechanics.MechanicRunner.Host host = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return tick[0]; }
            public boolean holds(foundry.core.mechanics.Step c) { return sneaking[0]; }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) { }
        };
        var power = new foundry.core.mechanics.MechanicDef(foundry.core.mechanics.Trigger.ON_USE,
                java.util.List.of(new foundry.core.mechanics.Step("is_sneaking", java.util.Map.of())),
                java.util.List.of(new foundry.core.mechanics.Step("send_message", java.util.Map.of("message", "hi"))), 100, 1.0);
        check(run.fire("a", "t:w", 0, power, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "power runs");
        tick[0] = 30;
        check(run.cooldownLeft("a", "t:w", 0, tick[0]) == 70, "cooldown left is reported in ticks");
        sneaking[0] = false;
        check(run.fire("a", "t:w", 0, power, host) == foundry.core.mechanics.MechanicRunner.Outcome.CONDITION_FAILED,
                "a failed condition wins over the cooldown");
        sneaking[0] = true;
        check(run.fire("a", "t:w", 0, power, host) == foundry.core.mechanics.MechanicRunner.Outcome.ON_COOLDOWN, "then it is on cooldown");
        check(run.cooldownLeft("a", "t:w", 0, 200) == 0, "cooldown left is zero once ready");

        // The shipped example wand must stay valid.
        try {
            var text = java.nio.file.Files.readString(java.nio.file.Path.of("examples/content/kingdoms/items/everdelle_wand_1.json"));
            var wand = ItemParser.parse("everdelle_wand_1.json", text);
            check(wand.def() != null && wand.def().mechanics().size() == 3, "the Everdelle wand parses with three mechanics");
            var moved = ItemParser.parse("fairy_wand.json",
                    java.nio.file.Files.readString(java.nio.file.Path.of("examples/content/demo/items/fairy_wand.json")));
            check(moved.def() != null && "kingdoms:everdelle_wand_1".equals(String.valueOf(moved.def().replacedBy()))
                    && moved.def().mechanics().isEmpty(), "the old fairy wand is a placeholder replaced by the Everdelle wand");
        } catch (java.io.IOException e) {
            check(false, "the fairy wand example is readable: " + e);
        }
    }

    /** Quickcast takes ticks off a cooldown through the host, never below one; enchantable items join their tags. */
    private static void enchanting() {
        var m = ItemParser.parse("q.json", withMechanics(
                "[{\"trigger\":\"on_swing\",\"cooldown_ticks\":16,\"actions\":[{\"type\":\"play_sound\",\"sound\":\"minecraft:block.stone.hit\"}]}]"))
                .def().mechanics().get(0);
        int[] cut = {0};
        var host = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return 100; }
            public boolean holds(foundry.core.mechanics.Step c) { return true; }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) { }
            @Override public int cooldownCut(foundry.core.mechanics.MechanicDef d) { return cut[0]; }
        };
        var run = new foundry.core.mechanics.MechanicRunner();
        run.fire("a", "t:w", 0, m, host);
        check(run.cooldownLeft("a", "t:w", 0, 100) == 16, "with no Quickcast the cooldown is the item's own");
        cut[0] = 2;
        run.fire("b", "t:w", 0, m, host);
        check(run.cooldownLeft("b", "t:w", 0, 100) == 14, "Quickcast II takes two ticks off");
        cut[0] = 99;
        run.fire("c", "t:w", 0, m, host);
        check(run.cooldownLeft("c", "t:w", 0, 100) == 1, "a cut never takes a cooldown below one tick");
        try {
            Path assets = Path.of("examples/assets");
            var set = ContentLoader.load(Path.of("examples/content"), i -> true, p -> Files.isRegularFile(assets.resolve(p)), p -> {
                try {
                    return Files.readString(assets.resolve(p));
                } catch (java.io.IOException e) {
                    return null;
                }
            });
            // no recipe makes more than its item stacks to: the recipe book cannot send one, and every player who knows it is
            // kicked on join (Message in a Bottle, 2026-11-22)
            for (var r : set.recipes().values()) {
                var made = set.items().get(r.result());
                check(made == null || r.count() <= made.stackSize(),
                        r.id() + " makes " + r.count() + " but " + r.result() + " stacks to " + (made == null ? "?" : made.stackSize()));
            }
            var tags = foundry.core.PackFiles.itemTags(set);
            String melee = tags.get("data/minecraft/tags/item/enchantable/melee_weapon.json");
            String magic = tags.get("data/foundry/tags/item/enchantable/magic.json");
            check(melee != null && melee.contains("kingdoms:azrak_pick_1") && melee.contains("kingdoms:aurelia_oathblade_3")
                    && melee.contains("kingdoms:azurius_trident_2") && !melee.contains("staff") && melee.contains("\"replace\":false"),
                    "the melee weapons join the melee weapon enchanting tag, adding to it");
            String excellent = tags.get("data/excellentenchants/tags/item/swords_axes.json");
            check(excellent != null && excellent.contains("kingdoms:azurius_trident_1") && !excellent.contains("wand")
                    && !excellent.contains("staff"), "the melee weapons, and only they, take Excellent Enchants' weapon enchantments");
            check(excellent.contains("kingdoms:quake_maul") && excellent.contains("kingdoms:tidebreaker")
                    && excellent.contains("kingdoms:glimmerlance") && excellent.contains("kingdoms:gutting_knife"),
                    "the two maces and the Glimmerlance take them too");
            for (String out : java.util.List.of("kingdoms:arquebus", "kingdoms:windbreak", "kingdoms:trackers_sling", "kingdoms:tide_net",
                    "kingdoms:stoneward", "kingdoms:war_drum", "kingdoms:climbing_hook")) {
                check(!excellent.contains("\"" + out + "\""), out + " takes no Excellent Enchants weapon enchantment");
            }
            check(!tags.containsKey("data/excellentenchants/tags/item/bow_crossbow.json")
                            && !tags.containsKey("data/minecraft/tags/item/enchantable/bow.json"),
                    "no Foundry item joins the bow enchantments: Ghast and Ender Bow swap an arrow, and Foundry bolts are not arrows");
            // Incendium's one enchantment, Poison Protection, is for armour; the only Foundry armour is Runesteel (owner,
            // 2026-11-17) and the Goblin Helm (owner, 2026-11-28), which take armour enchantments as vanilla armour does
            for (String armour : java.util.List.of("armor", "head_armor", "chest_armor", "leg_armor", "foot_armor", "equippable")) {
                String members = tags.getOrDefault("data/minecraft/tags/item/enchantable/" + armour + ".json", "");
                check(members.isEmpty() || members.replaceAll("\"kingdoms:(runesteel_[a-z]+|goblin_helm_[1-4])\"", "").replaceAll(",", "").strip()
                                .equals("{\"replace\":false\"values\":[]}"),
                        "only Runesteel armour and the Goblin Helm join enchantable/" + armour + ": " + members);
            }
            check(!tags.keySet().stream().anyMatch(k -> k.startsWith("data/incendium/")), "no Foundry item joins an Incendium tag");
            Path venomCopy = Path.of("src/gametest/resources/data/excellentenchants/enchantment/venom.json");
            Path venomReal = Path.of("../excellentenchants/src/main/resources/data/excellentenchants/enchantment/venom.json");
            if (Files.isRegularFile(venomReal)) {
                check(Files.readString(venomCopy).replace("\r", "").equals(Files.readString(venomReal).replace("\r", "")),
                        "the gametests' Venom is the same as ExcellentEnchants' own");
            }
            String picks = tags.get("data/minecraft/tags/item/pickaxes.json");
            check(picks != null && picks.contains("kingdoms:azrak_pick_1") && picks.contains("kingdoms:azrak_pick_3")
                    && !picks.contains("oathblade") && !picks.contains("trident"), "the War Picks, and only they, count as pickaxes for enchanting");
            check(magic != null && magic.contains("kingdoms:faeloria_staff_1") && magic.contains("kingdoms:everdelle_wand_3")
                    && !magic.contains("pick"), "the staves and wands join Foundry's magic enchanting tag");
        } catch (Exception e) {
            check(false, "the example content loads for the enchanting tags: " + e);
        }
    }

    /** A charged mechanic is checked when the hold starts and fired at release, whatever the conditions say by then. */
    private static void charging() {
        var def = ItemParser.parse("c.json", withMechanics(
                "[{\"trigger\":\"on_use\",\"cooldown_ticks\":100,\"charge_ticks\":20,"
                        + "\"conditions\":[{\"type\":\"is_sneaking\",\"value\":false}],"
                        + "\"actions\":[{\"type\":\"play_sound\",\"sound\":\"minecraft:block.stone.hit\"}]}]")).def().mechanics().get(0);
        var run = new foundry.core.mechanics.MechanicRunner();
        long[] tick = {0};
        boolean[] sneaking = {false};
        int[] performed = {0};
        foundry.core.mechanics.MechanicRunner.Host host = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return tick[0]; }
            public boolean holds(foundry.core.mechanics.Step c) { return sneaking[0] == Boolean.parseBoolean(c.param("value", "true")); }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) { performed[0]++; }
        };
        check(run.ready("a", "t:s", 0, def, host), "a charged mechanic may start when its conditions hold");
        check(performed[0] == 0, "checking readiness runs nothing");
        sneaking[0] = true;
        check(!run.ready("a", "t:s", 0, def, host), "and may not start when they do not");
        sneaking[0] = false;
        check(run.ready("a", "t:s", 0, def, host), "ready again once they hold");
        sneaking[0] = true;   // the player starts sneaking midway through the hold
        check(run.fire("a", "t:s", 0, def, host, false) == foundry.core.mechanics.MechanicRunner.Outcome.RAN && performed[0] == 1,
                "the armed mechanic still fires at release, conditions were checked at the start");
        check(!run.ready("a", "t:s", 0, def, host) && run.cooldownLeft("a", "t:s", 0, 0) == 100, "then it is on cooldown");
        sneaking[0] = false;
        check(!run.ready("a", "t:s", 0, def, host), "and a cooldown blocks the next hold");
        tick[0] = 100;
        check(run.ready("a", "t:s", 0, def, host), "until it runs out");
    }

    /** The shipped weapons: every tier parses within the mechanic limit, and each upgrade starts from the tier below. */
    private static void itemLocks() {
        String base = "{ \"schema_version\": 1, \"id\": \"t:axe\", \"display_name\": \"Axe\", \"base_item\": \"minecraft:iron_axe\"";
        var plain = ItemParser.parse("t.json", base + " }");
        check(!plain.def().locked() && !plain.def().keepOnDeath(), "an item is open and droppable by default");
        var locked = ItemParser.parse("t.json", base + ", \"require_permission\": \"race:azrak\", \"keep_on_death\": true,"
                + " \"locked_message\": \"Dwarves only.\" }");
        check(locked.def().locked() && locked.def().requirePermission().equals("race:azrak"), "require_permission is read");
        check(locked.def().keepOnDeath() && locked.def().lockedMessage().equals("Dwarves only."), "keep_on_death and locked_message are read");
        var held = ItemParser.parse("t.json", base + ", \"texture\": \"t:item/axe\", \"handheld\": true }");
        check(held.def().handheld() && !plain.def().handheld(), "handheld is read and off by default");
        var model = foundry.core.PackFiles.generate(new foundry.core.ContentSet(java.util.Map.of(held.def().id(), held.def()),
                java.util.Map.of(), java.util.List.of(), java.util.Map.of()));
        check(model.values().stream().anyMatch(v -> v.contains("minecraft:item/handheld")), "a handheld item gets the tool model parent");
        var bad = ItemParser.parse("t.json", base + ", \"require_permission\": \"Not A Node\" }");
        check(bad.def() == null && bad.problems().stream().anyMatch(p -> p.blocking() && p.toString().contains("require_permission")),
                "a malformed node is refused");
    }

    /**
     * tools/gen_weapons.py is the source of the kingdom weapon files ("never hand edit"). Its --check mode regenerates
     * everything in memory and compares it with the committed JSON, so a rebalance that was hand edited into a file, or a
     * generator that forgot something (the War Pick's tool, its pickaxes tag), fails here. Skipped when no python is
     * on the path; the parsed War Pick is checked either way.
     */
    private static void generatorMatchesCommittedContent() throws Exception {
        for (int t = 1; t <= 3; t++) {
            String name = "azrak_pick_" + t + ".json";
            var r = ItemParser.parse(name, Files.readString(Path.of("examples/content/kingdoms/items", name)));
            var def = r.def();
            check(def != null && def.tool() != null && "pickaxe".equals(def.tool().kind()), name + " mines as a pickaxe");
            check(def.enchantableAs().contains("minecraft:pickaxes"), name + " takes pickaxe enchantments");
            check(def.lore().stream().anyMatch(l -> l.startsWith("Mines as ")), name + " says how it mines");
        }
        // the Oathblade's Weakness is a one in four chance on a hit, never every hit (audit FO-5)
        for (int t = 1; t <= 3; t++) {
            String name = "aurelia_oathblade_" + t + ".json";
            var def = ItemParser.parse(name, Files.readString(Path.of("examples/content/kingdoms/items", name))).def();
            for (var m : def.mechanics()) {
                boolean weakens = m.actions().stream().anyMatch(a -> a.type().equals("apply_effect")
                        && a.param("effect", "").equals("minecraft:weakness"));
                if (weakens && m.trigger() == foundry.core.mechanics.Trigger.ON_HIT_ENTITY) {
                    check(m.probability() <= 0.25, name + " Weakness on a hit has a chance of at most 0.25");
                }
            }
        }
        String python = null;
        for (String candidate : new String[] {"python", "python3", "py"}) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version").redirectErrorStream(true).start();
                probe.getInputStream().readAllBytes();
                if (probe.waitFor() == 0) {
                    python = candidate;
                    break;
                }
            } catch (java.io.IOException e) {
                // not installed under this name
            }
        }
        if (python == null) {
            System.out.println("SKIP generator comparison: no python on the path");
            return;
        }
        Process run = new ProcessBuilder(python, "tools/gen_weapons.py", "--check").redirectErrorStream(true).start();
        String output = new String(run.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        check(run.waitFor() == 0, "the committed weapon content matches tools/gen_weapons.py: " + output.trim());
        // the race crafts of 2026-11-20 (buff food, elixirs, sea charms) come from their own generator
        Process crafts = new ProcessBuilder(python, "tools/gen_race_crafts.py", "--check").redirectErrorStream(true).start();
        String craftsOut = new String(crafts.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        check(crafts.waitFor() == 0, "the committed race crafts match tools/gen_race_crafts.py: " + craftsOut.trim());
    }

    /**
     * Runesteel (owner, 2026-11-17, docs/2026-11-17-dwarf-alloy-plan.md) is a side-grade to netherite: no piece is
     * strictly better than its netherite twin. Armour matches netherite's armour and toughness, gains knockback
     * resistance and pays with speed and fire; the sword and axe hit harder a blow but no harder a second, and are not
     * fireproof. Every recipe is for Dwarves; no item is locked to a race. The generator matches the committed files.
     */
    private static void runesteelIsASideGrade() throws Exception {
        java.util.Map<String, double[]> netherite = java.util.Map.of(
                "helmet", new double[] {3, 3}, "chestplate", new double[] {8, 3}, "leggings", new double[] {6, 3}, "boots", new double[] {3, 3});
        for (var e : netherite.entrySet()) {
            String name = "runesteel_" + e.getKey() + ".json";
            var def = ItemParser.parse(name, Files.readString(Path.of("examples/content/kingdoms/items", name))).def();
            check(def != null && def.gear() != null, name + " parses with gear");
            var g = def.gear();
            check(g.armour() == e.getValue()[0] && g.toughness() == e.getValue()[1], name + " has netherite's armour and toughness");
            check(g.knockbackResistance() > 0.1 && g.speed() < 0 && !g.fireproof(),
                    name + " gains knockback resistance and pays with speed and fire");
            check(!def.locked(), name + " is worn by any race");
            check(def.lore().stream().noneMatch(l -> l.contains("\u2014") || l.contains(" -- ")), name + " lore has no dashes");
        }
        double[][] weapons = {{8, 1.6}, {10, 1.0}};
        String[] names = {"runesteel_sword", "runesteel_axe"};
        for (int i = 0; i < 2; i++) {
            var def = ItemParser.parse(names[i], Files.readString(Path.of("examples/content/kingdoms/items", names[i] + ".json"))).def();
            double dps = def.attackDamage() * def.attackSpeed();
            check(def.attackDamage() > weapons[i][0] && dps <= weapons[i][0] * weapons[i][1] + 1e-9,
                    names[i] + " hits harder a blow but no harder a second than netherite (" + dps + ")");
            check(dps <= 12.8 + 1e-9, names[i] + " is under the sword yardstick");
            check(def.gear() != null && !def.gear().fireproof() && !def.locked(), names[i] + " is not fireproof and any race wields it");
        }
        // the two Dwarf weapon types: under the yardstick, the Knuckles at the top of their build
        var hammer = ItemParser.parse("w", Files.readString(Path.of("examples/content/kingdoms/items/runesteel_warhammer.json"))).def();
        check(hammer.attackDamage() * hammer.attackSpeed() <= 12.8 + 1e-9 && !hammer.locked(), "the Warhammer is under the yardstick, any race");
        var knuckles = ItemParser.parse("k", Files.readString(Path.of("examples/content/kingdoms/items/rune_knuckles.json"))).def();
        double top = 0;
        for (var m : knuckles.mechanics()) for (var a : m.actions()) if (a.type().equals("damage")) top = Math.max(top, a.decimalParam("amount", 0));
        check((knuckles.attackDamage() + top) * knuckles.attackSpeed() <= 12.8 + 1e-9 && !knuckles.locked(),
                "the Rune Knuckles at the top of their build are under the yardstick, any race");
        check(knuckles.mechanics().stream().filter(m -> m.trigger() == foundry.core.mechanics.Trigger.ON_USE).count() == 1,
                "the Knuckles have one right click power");
        // the Axe of Dwarven Lords: admin only (no recipe), any race, kept on death, its swing under the yardstick
        var lords = ItemParser.parse("l", Files.readString(Path.of("examples/content/kingdoms/items/axe_of_dwarven_lords.json"))).def();
        check(lords != null && !lords.locked() && lords.keepOnDeath() && lords.attackDamage() * lords.attackSpeed() <= 12.8 + 1e-9,
                "the Axe of Dwarven Lords is any race, kept on death, its swing under the yardstick");
        check(!Files.exists(Path.of("examples/content/kingdoms/recipes/axe_of_dwarven_lords.json")), "the Axe of Dwarven Lords has no recipe");
        check(lords.mechanics().stream().filter(m -> m.trigger() == foundry.core.mechanics.Trigger.ON_USE).count() == 2,
                "the Axe of Dwarven Lords has two actives");
        for (String r : java.util.List.of("runesteel_ingot", "runesteel_helmet", "runesteel_chestplate", "runesteel_leggings",
                "runesteel_boots", "runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles")) {
            var def = foundry.core.RecipeParser.parse(r, Files.readString(Path.of("examples/content/kingdoms/recipes", r + ".json"))).def();
            check(def != null && "race:azrak".equals(def.unlockPermission()), r + " is crafted by Dwarves only");
        }
        Path assets = Path.of("examples/assets");
        var set = ContentLoader.load(Path.of("examples/content"), i -> true, a -> Files.isRegularFile(assets.resolve(a)), a -> {
            try {
                return Files.readString(assets.resolve(a));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        var tags = foundry.core.PackFiles.itemTags(set);
        check(tags.getOrDefault("data/foundry/tags/item/repairs/kingdoms/runesteel_ingot.json", "").contains("kingdoms:runesteel_ingot"),
                "the Runesteel Ingot is in the repair tag its armour names");
        check(set.problems().stream().noneMatch(pr -> pr.blocking() && pr.toString().contains("runesteel")),
                "the Runesteel content loads with no blocking problem");
    }

    private static void weaponTiers() throws Exception {
        int items = 0;
        int recipes = 0;
        int starters = 0;
        for (String ns : java.util.List.of("kingdoms")) {
            Path itemDir = Path.of("examples/content", ns, "items");
            Path recipeDir = Path.of("examples/content", ns, "recipes");
            try (var files = Files.list(itemDir)) {
                for (Path f : files.toList()) {
                    String name = f.getFileName().toString();
                    if (!name.matches("(azrak_pick|aurelia_oathblade|azurius_trident|faeloria_staff|everdelle_wand|goblin_snaghook)_[123]\\.json")) continue;
                    var r = ItemParser.parse(name, Files.readString(f));
                    check(r.def() != null && r.problems().stream().noneMatch(Problem::blocking), name + " parses with no blocking problem");
                    check(r.def().mechanics().size() <= foundry.core.mechanics.MechanicDef.MAX_MECHANICS_PER_ITEM, name + " is within the mechanic limit");
                    check(r.def().lore().stream().noneMatch(l -> l.contains("—") || l.contains(" -- ")), name + " lore has no dashes");
                    check(r.def().locked() && r.def().requirePermission().startsWith("race:"), name + " is locked to a race node");
                    check(r.def().keepOnDeath(), name + " stays with its owner on death");
                    balance(name, r.def());
                    check(r.def().heldModel() != null && Files.isRegularFile(Path.of("examples/assets/kingdoms/models/item/held",
                            name)), name + " has its 3D held model");
                    items++;
                }
            }
            if (!Files.isDirectory(recipeDir)) continue;
            try (var files = Files.list(recipeDir)) {
                for (Path f : files.toList()) {
                    String name = f.getFileName().toString();
                    if (!name.matches("(azrak_pick|aurelia_oathblade|azurius_trident|faeloria_staff|everdelle_wand|goblin_snaghook)_[23]\\.json")) continue;
                    var r = foundry.core.RecipeParser.parse(name, Files.readString(f));
                    check(r.def() != null, name + " parses");
                    String result = r.def().result().toString();
                    int tier = Integer.parseInt(result.substring(result.length() - 1));
                    String previous = result.substring(0, result.length() - 1) + (tier - 1);
                    check(r.def().ingredients().get(0).equals(previous), name + " upgrades from the tier below (" + previous + ")");
                    check(Ident.parse(foundry.core.RecipeFiles.unlockItem(r.def())) != null, name + " has an item that unlocks it");
                    recipes++;
                }
            }
            // the rank 1 starters: a race's own recipe book only, small enough for the 2 by 2 grid, no pickup unlock
            try (var files = Files.list(recipeDir)) {
                for (Path f : files.toList()) {
                    String name = f.getFileName().toString();
                    if (!name.matches("(azrak_pick|aurelia_oathblade|azurius_trident|faeloria_staff|everdelle_wand|goblin_snaghook)_1\\.json")) continue;
                    var r = foundry.core.RecipeParser.parse(name, Files.readString(f));
                    check(r.def() != null, name + " parses");
                    String race = name.substring(0, name.indexOf('_'));
                    check(("race:" + race).equals(r.def().unlockPermission()), name + " unlocks for race:" + race + " only");
                    check(r.def().ingredients().size() <= 4, name + " fits the 2 by 2 grid");
                    check(r.def().ingredients().stream().noneMatch(i -> i.startsWith("kingdoms:")), name + " is made from plain materials");
                    var generated = foundry.core.RecipeFiles.generate(java.util.Map.of(r.def().id(), r.def()));
                    check(generated.size() == 1 && !generated.containsKey(foundry.core.RecipeFiles.advancementPath(r.def().id())),
                            name + " gets no pickup advancement (that would show it to every race)");
                    starters++;
                }
            }
        }
        check(items == 18 && recipes == 12, "six weapons of three tiers and twelve upgrades are shipped (" + items + " items, " + recipes + " recipes)");
        check(starters == 6, "every race weapon has a rank 1 recipe (" + starters + ")");
    }

    /**
     * The weapon balance (tools/gen_weapons.py): a tier's melee damage a second (base plus extra on hit, times attack
     * speed) is at most a vanilla sword of that tier (iron 9.6, diamond 11.2, netherite 12.8), and its left click bolt's
     * damage a second (every hit on that bolt, wet bonus included) at most 70 percent of it.
     */
    private static void balance(String name, foundry.core.ItemDef def) {
        int tier = Integer.parseInt(name.substring(name.length() - 6, name.length() - 5));
        double yard = new double[] {9.6, 11.2, 12.8}[tier - 1];
        double melee = def.attackDamage();
        String bolt = null;
        int swingCooldown = 0;
        // a combo's steps: a blow that pays only on one step of it pays once in that many blows
        int steps = 1;
        for (var m : def.mechanics()) for (var a : m.actions()) if (a.type().equals("combo")) steps = a.intParam("steps", 1);
        for (var m : def.mechanics()) {
            if (m.trigger() == foundry.core.mechanics.Trigger.ON_HIT_ENTITY) {
                boolean onStep = m.conditions().stream().anyMatch(c -> c.type().equals("combo"));
                for (var a : m.actions()) if (a.type().equals("damage")) melee += a.decimalParam("amount", 0) / (onStep ? steps : 1);
            }
            if (m.trigger() == foundry.core.mechanics.Trigger.ON_SWING) {
                swingCooldown = m.cooldownTicks();
                for (var a : m.actions()) if (a.type().equals("launch_bolt")) bolt = a.param("tag", "");
            }
        }
        double meleeDps = melee * def.attackSpeed();
        // the Oathblade's three hit combo is knowingly over (owner, 2026-11-14, third hit "15"; ranks I and II matched):
        // 11.2, 12.8 and 14.4 a second, about what the blade did with its bleed
        if (name.startsWith("aurelia_oathblade")) yard = new double[] {11.2, 12.8, 14.4}[tier - 1];
        // the Tide Trident's hit in water or rain is knowingly over (owner, 2026-11-17: "tide trident needs to deal more
        // extra damage and that should be piercing", 2, 2.5 and 3): 9.9, 11.55 and 13.2 a second, wet only; dry it is 7.7 to 9.9
        if (name.startsWith("azurius_trident")) yard = new double[] {9.9, 11.55, 13.2}[tier - 1];
        check(meleeDps <= yard + 0.01, name + " melee " + meleeDps + " a second is at most a tier " + tier + " sword's " + yard);
        // Bramble Burst on the left click (owner, 2026-11-14, ruled C), knowingly over the bolt yardstick: a 0.9s recharge
        // since 2026-11-18 ("a bit too much" spam) keeps it to 6.7, 7.8 and 8.9 a second in its burst
        if (name.startsWith("faeloria_staff")) bolt = null;
        if (bolt != null) {
            double hit = 0;
            for (var m : def.mechanics()) {
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_BOLT_HIT && bolt.equals(m.tag())) {
                    for (var a : m.actions()) if (a.type().equals("damage")) hit += a.decimalParam("amount", 0);
                }
            }
            double rangedDps = hit * 20.0 / Math.max(1, swingCooldown);
            check(rangedDps <= yard * 0.7 + 0.01, name + " left click bolt " + rangedDps + " a second is at most 70 percent of " + yard);
        }
    }

    private static boolean hasError(String json, String fragment) {
        var r = ItemParser.parse("e.json", json);
        return r.def() == null && r.problems().stream().anyMatch(p -> p.blocking() && p.message().contains(fragment)
                && !p.fix().isBlank());
    }

    /** The Oathblade's Mikiri (parry) and Quickdraw (part-charged dash strike): parsing, the charge maths and the refund. */
    /** Target "impact": where an on_bolt_hit bolt landed, for a bolt that bursts on a block as well as on a body. */
    private static void impact() {
        String burst = "{\"type\":\"damage\",\"amount\":5,\"target\":\"impact\",\"radius\":3.5,\"exclude_permission\":\"race:everdelle\"}";
        check(ItemParser.parse("i.json", withMechanics(mech("on_bolt_hit", ",\"tag\":\"m\"", burst))).def() != null,
                "an on_bolt_hit may hurt everything around the impact, sparing a node");
        check(ItemParser.parse("s.json", withMechanics(mech("on_bolt_hit", ",\"tag\":\"m\"",
                "{\"type\":\"particle_shape\",\"shape\":\"ring\",\"radius\":3,\"target\":\"impact\"}"))).def() != null,
                "a shape may be drawn at the impact");
        check(hasError(withMechanics(mech("on_use", "", burst)), "on_bolt_hit"), "impact is for on_bolt_hit only");
        check(hasError(withMechanics(mech("on_bolt_hit", ",\"tag\":\"m\"",
                "{\"type\":\"damage\",\"amount\":5,\"target\":\"impact\"}")), "needs a radius"), "an impact hit needs a radius");
        check(hasError(withMechanics(mech("on_bolt_hit", ",\"tag\":\"m\"",
                "{\"type\":\"give_item\",\"item\":\"minecraft:stick\",\"target\":\"impact\"}")), "works only"),
                "impact does not give items");
        check(ItemParser.parse("b.json", withMechanics(mech("on_use", "",
                "{\"type\":\"launch_bolt\",\"tag\":\"m\",\"bursts\":true}"))).def() != null, "a bolt may burst");
    }

    /**
     * The engine pieces of the PvP arms (2026-11-09): remove_effect, disable_shield on dash_strike, from_above on parry,
     * wet_range on launch_bolt, same_kingdom on apply_effect, and the hurt_within and melee_hit conditions.
     */
    private static void armsEngine() {
        String strip = "{\"type\":\"remove_effect\",\"effect\":\"minecraft:absorption\",\"target\":\"hit\"}";
        check(ItemParser.parse("r.json", withMechanics(mech("on_hit_entity", ",\"cooldown_ticks\":160", strip))).def() != null,
                "remove_effect on the entity a blow struck parses");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"remove_effect\",\"effect\":\"minecraft:absorption\"}")),
                "remove_effect takes an effect off the entity struck"), "remove_effect never aims at the caster");
        check(hasError(withMechanics(mech("on_use", "", strip)), "remove_effect takes an effect off the entity struck"),
                "remove_effect needs a trigger that strikes something");
        String ram = "{\"type\":\"dash_strike\",\"range\":4,\"amount\":6,\"disable_shield\":120}";
        check(ItemParser.parse("d.json", withMechanics(mech("on_use", ",\"charge_ticks\":15", ram))).def() != null,
                "a dash may break shields");
        check(hasError(withMechanics(mech("on_use", "", ram.replace("120", "400"))), "between"), "a shield breaks for 10s at most");
        String brace = "{\"type\":\"parry\",\"window\":30,\"refund\":0.5,\"from_above\":2}";
        check(ItemParser.parse("p.json", withMechanics(mech("on_use", ",\"cooldown_ticks\":280", brace))).def() != null,
                "a parry may wait for a blow from above");
        check(hasError(withMechanics(mech("on_use", "", brace.replace("\"from_above\":2", "\"from_above\":0"))), "between"),
                "from_above is at least half a block");
        check(ItemParser.parse("w.json", withMechanics(mech("on_use", "",
                "{\"type\":\"launch_bolt\",\"tag\":\"net\",\"range\":24,\"wet_range\":32}"))).def() != null, "a bolt may reach further wet");
        String drum = "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":160,\"target\":\"area\",\"radius\":8,"
                + "\"same_kingdom\":true}";
        check(ItemParser.parse("k.json", withMechanics(mech("on_use", "", drum))).def() != null, "an area effect may cheer one kingdom");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":160,"
                + "\"same_kingdom\":true}")), "same_kingdom only narrows"), "same_kingdom needs an area");
        check(hasError(withMechanics(mech("on_use", "", drum.replace("\"same_kingdom\":true", "\"same_kingdom\":true,\"mobs\":true"))),
                "same_kingdom only narrows"), "same_kingdom is for players, not mobs");
        String hurt = "[{\"trigger\":\"on_use\",\"conditions\":[{\"type\":\"hurt_within\",\"ticks\":60,\"value\":false}],"
                + "\"actions\":[{\"type\":\"play_sound\",\"sound\":\"minecraft:block.chain.place\"}]}]";
        check(ItemParser.parse("h.json", withMechanics(hurt)).def() != null, "hurt_within parses");
        check(hasError(withMechanics(hurt.replace("\"ticks\":60,", "")), "needs the parameter \"ticks\""), "hurt_within needs ticks");
        String melee = "[{\"trigger\":\"on_block\",\"conditions\":[{\"type\":\"melee_hit\",\"value\":true}],"
                + "\"actions\":[{\"type\":\"damage\",\"amount\":3,\"target\":\"hit\",\"physical\":true}]}]";
        check(ItemParser.parse("m.json", withMechanics(melee)).def() != null, "an on_block may ask whether it was a melee hit");
        check(hasError(withMechanics(melee.replace("on_block", "on_use").replace(",\"target\":\"hit\"", "")),
                "melee_hit asks about the hit"), "melee_hit belongs on a trigger raised by a hit");
        // the pure rules the Minecraft layer asks
        check(foundry.core.mechanics.Combat.fromAbove(2.5, 0, 2) && foundry.core.mechanics.Combat.fromAbove(0.5, 6, 2),
                "a blow counts from above when the attacker stands 2 higher or has fallen 2");
        check(!foundry.core.mechanics.Combat.fromAbove(1.2, 1.25, 2), "a jump crit on level ground is not from above");
        check(foundry.core.mechanics.Combat.fromAbove(0, 0, 0), "no height asks nothing");
        check(foundry.core.mechanics.Combat.hurtWithin(100, 160, 60) && !foundry.core.mechanics.Combat.hurtWithin(100, 161, 60),
                "hurt within 60 ticks ends after the 60th");
        check(!foundry.core.mechanics.Combat.hurtWithin(-1, 50, 60), "never hurt is never within");
        check(foundry.core.mechanics.Combat.boltRange(24, 32, true) == 32 && foundry.core.mechanics.Combat.boltRange(24, 32, false) == 24
                && foundry.core.mechanics.Combat.boltRange(24, 0, true) == 24, "a wet bolt reaches its wet range, if it has one");
        check(foundry.core.mechanics.Combat.sameKingdom(java.util.Optional.of("Azrak"), java.util.Optional.of("Azrak"))
                && !foundry.core.mechanics.Combat.sameKingdom(java.util.Optional.of("Azrak"), java.util.Optional.of("Aurelia"))
                && !foundry.core.mechanics.Combat.sameKingdom(java.util.Optional.empty(), java.util.Optional.empty()),
                "two players are allies only when both are in the same kingdom");
    }

    /** The nine PvP arms (tools/gen_arms.py): each loads whole, stays under the yardstick and has a recipe. */
    static final String[] ARMS = {"windbreak", "trackers_sling", "gutting_knife", "guardbreaker", "brace_pike", "stoneward",
            "tide_net", "climbing_hook", "war_drum", "tidebreaker", "glimmerlance", "arquebus", "quake_maul", "thornglaive",
            "sticky_shiv", "clanger"};

    private static void arms() throws Exception {
        Path assets = Path.of("examples/assets");
        var set = ContentLoader.load(Path.of("examples/content"), i -> true, p -> Files.isRegularFile(assets.resolve(p)), p -> {
            try {
                return Files.readString(assets.resolve(p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        int found = 0;
        for (String name : ARMS) {
            Path file = Path.of("examples/content/kingdoms/items", name + ".json");
            if (!Files.isRegularFile(file)) continue;
            found++;
            var def = set.items().get(Ident.parse("kingdoms:" + name));
            check(def != null, name + " loads with its look: " + set.problems().stream().filter(p -> p.content().contains(name)).toList());
            check(def.lore().stream().noneMatch(l -> l.contains("—") || l.contains(" -- ")), name + " lore has no dashes");
            check(def.lore().stream().allMatch(l -> l.length() <= 80), name + " lore lines are short");
            // a left click shot only from a loaded gun (the Arquebus): never a free left click bolt
            check(def.mechanics().stream().filter(m -> m.trigger() == foundry.core.mechanics.Trigger.ON_SWING)
                            .allMatch(m -> m.conditions().stream().anyMatch(c -> c.type().equals("flag"))),
                    name + " has no left click bolt, unless it must be loaded first");
            // the yardstick: melee (with what each blow adds) plus every bolt and block answer on its recharge
            double perSecond = 0, melee = def.attackDamage();
            // a load to hold before each left click shot: the slowest charged right click, plus a quarter second to fire
            int load = 0;
            double shots = 0;
            for (var m : def.mechanics()) {
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_USE && m.charged()) load = Math.max(load, m.chargeTicks());
            }
            // a gun is measured fully enchanted (owner, 2026-11-09): Quick Charge III's shorter load, Power V on each shot
            if (load > 0 && def.takes(foundry.core.GunEnchants.QUICK_CHARGE)) {
                load = foundry.core.GunEnchants.charge(load, foundry.core.GunEnchants.QUICK_CHARGE_MAX);
            }
            double powerShot = def.takes(foundry.core.GunEnchants.POWER)
                    ? foundry.core.GunEnchants.POWER_DAMAGE_PER_LEVEL * foundry.core.GunEnchants.POWER_MAX : 0;
            for (var m : def.mechanics()) {
                double hit = 0;
                for (var a : m.actions()) if (a.type().equals("damage")) hit += a.decimalParam("amount", 0);
                // a bloom comes no more often than its marks allow on one target
                int bloomWait = 0;
                if (m.conditions().stream().anyMatch(c -> c.type().equals("bloomed"))) {
                    for (var h : def.mechanics()) for (var a : h.actions()) {
                        if (a.type().equals("mark")) bloomWait = Math.max(bloomWait, a.intParam("bloom_cooldown", 0));
                    }
                }
                int every = Math.max(m.cooldownTicks(), bloomWait);
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_HIT_ENTITY && every == 0) melee += hit;
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_HIT_ENTITY && every > 0) perSecond += hit * 20.0 / every;
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_BLOCK) perSecond += hit * 20.0 / Math.max(20, m.cooldownTicks());
                for (var a : m.actions()) {
                    // a slam on its recharge (the shorter, underground one if it has it), with Density V's 5 more
                    if (a.type().equals("shockwave")) {
                        int cd = Math.min(m.cooldownTicks(), a.intParam("deep_cooldown", m.cooldownTicks()));
                        perSecond += (a.decimalParam("amount", 0) + 5) * 20.0 / Math.max(1, cd);
                    }
                    // a thorn answers one blow per ward
                    if (a.type().equals("thorns")) perSecond += a.decimalParam("amount", 0) * 20.0 / Math.max(1, m.cooldownTicks());
                }
                if (m.trigger() == foundry.core.mechanics.Trigger.ON_SWING) {
                    for (var a : m.actions()) {
                        if (!a.type().equals("launch_bolt")) continue;
                        double shot = 0;
                        for (var h : def.mechanics()) {
                            if (h.trigger() != foundry.core.mechanics.Trigger.ON_BOLT_HIT || !h.tag().equals(a.param("tag", ""))) continue;
                            for (var d : h.actions()) if (d.type().equals("damage")) shot += d.decimalParam("amount", 0) + powerShot;
                        }
                        check(load > 0, name + " must load before each left click shot");
                        shots = Math.max(shots, shot * 20.0 / (load + 5));
                    }
                }
            }
            perSecond += shots;
            for (var m : def.mechanics()) {
                if (m.trigger() != foundry.core.mechanics.Trigger.ON_USE) continue;
                for (var a : m.actions()) {
                    if (a.type().equals("dash_strike")) perSecond += a.decimalParam("amount", 0) * 20.0 / Math.max(1, m.cooldownTicks());
                    if (!a.type().equals("launch_bolt")) continue;
                    double hit = 0;
                    for (var h : def.mechanics()) {
                        if (h.trigger() != foundry.core.mechanics.Trigger.ON_BOLT_HIT || !h.tag().equals(a.param("tag", ""))) continue;
                        for (var d : h.actions()) if (d.type().equals("damage")) hit += d.decimalParam("amount", 0);
                    }
                    perSecond += hit * 20.0 / Math.max(1, m.cooldownTicks());
                }
            }
            // the Quake Maul's swing takes Density V too: half a damage a level (owner, 2026-11-13)
            // so does the Clanger's (owner, 2026-11-27: "Give it mace enchants like the quake maul does"), counted as if every
            // swing were a Drop Bonk; plain, 12 a second, under 12.8
            if (name.equals("clanger")) check(Math.abs(melee * def.attackSpeed() + perSecond - 12) < 0.01,
                    "the Clanger, every swing a Drop Bonk, does 12 a second unenchanted");
            if (name.equals("quake_maul") || name.equals("clanger")) melee += 0.5 * 5;
            double total = melee * def.attackSpeed() + perSecond;
            // owner, 2026-11-13: the maul and the gun were raised past the 12.8 yardstick, to stay level with a gliding spear;
            // the Clanger with Density V shares the maul's line, the price of its mace enchants (2026-11-27)
            double cap = name.equals("arquebus") ? 14.5 : name.equals("quake_maul") || name.equals("clanger") ? 14.6 : 12.8;
            check(total <= cap + 0.01, name + " does " + total + " damage a second, at most the " + cap + " yardstick");
            if (name.equals("arquebus")) {
                // fully enchanted it stays under the cap (a 10 shot since Steady Aim went, 2026-11-14), and it takes the
                // five enchantments and nothing else by id
                double full = 3 + (10 + foundry.core.GunEnchants.POWER_DAMAGE_PER_LEVEL * foundry.core.GunEnchants.POWER_MAX) * 20.0
                        / (foundry.core.GunEnchants.charge(25, foundry.core.GunEnchants.QUICK_CHARGE_MAX) + 5);
                check(Math.abs(total - full) < 0.01 && foundry.core.GunEnchants.charge(25, 3) == 22
                        && foundry.core.GunEnchants.charge(2, 3) == 1, "the Arquebus at Power V, Quick Charge III does "
                        + total + " a second");
                check(def.enchantments().equals(java.util.List.of("minecraft:breach", "minecraft:power", "minecraft:punch",
                        "minecraft:quick_charge", "minecraft:flame")), "the Arquebus takes Breach, Power, Punch, Quick Charge, Flame");
                check(def.enchantableAs().isEmpty(), "the Arquebus joins no enchantment tag (no Infinity, no Multishot)");
            } else if (name.equals("thornglaive")) {
                // owner, 2026-11-11: Piercing and Punch by id (MeleeEnchants makes each work on a blade); Lunge is built in
                // since 2026-11-20 ("Built-in, no book"), so no Lunge book
                check(def.enchantments().equals(java.util.List.of("minecraft:piercing", "minecraft:punch")),
                        "the Thornglaive takes Piercing and Punch by id, and no Lunge");
            } else if (name.equals("tidebreaker")) {
                check(def.enchantments().equals(java.util.List.of("minecraft:lunge")), "the Tidebreaker takes Lunge by id");
            } else {
                check(def.enchantments().isEmpty(), name + " takes no enchantment by id");
            }
            var recipe = set.recipes().get(Ident.parse("kingdoms:" + name));
            check(recipe != null && recipe.result().toString().equals("kingdoms:" + name), name + " has a recipe");
            check(recipe.ingredients().stream().noneMatch(i -> i.startsWith("kingdoms:")), name + " is made from plain materials");
            if (def.locked()) {
                // a race lock, or the War Drum's war reward lock (2026-11-09): either way the recipe shows only to the same node
                String node = def.requirePermission();
                check((node.startsWith("race:") || node.equals("kingdoms:war_drum")) && node.equals(recipe.unlockPermission()),
                        name + " shows its recipe to " + node + " only");
            }
        }
        check(found == ARMS.length, "all " + ARMS.length + " PvP arms are shipped (" + found + ")");
        String python = null;
        for (String candidate : new String[] {"python", "python3", "py"}) {
            try {
                Process probe = new ProcessBuilder(candidate, "--version").redirectErrorStream(true).start();
                probe.getInputStream().readAllBytes();
                if (probe.waitFor() == 0) {
                    python = candidate;
                    break;
                }
            } catch (java.io.IOException e) {
                // not installed under this name
            }
        }
        if (python == null) {
            System.out.println("SKIP arms generator comparison: no python on the path");
            return;
        }
        Process run = new ProcessBuilder(python, "tools/gen_arms.py", "--check").redirectErrorStream(true).start();
        String output = new String(run.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        check(run.waitFor() == 0, "the committed arms match tools/gen_arms.py: " + output.trim());
    }

    /** The race arms of 2026-11-09, second wave: the pure rules under each (tools/gen_arms.py). */
    private static void raceArms() {
        // Tidebreaker: water momentum with a mace's kind of falloff
        check(foundry.core.Momentum.bonus(1.4, 30) == 0, "under 1.5 blocks of momentum is no crash");
        check(foundry.core.Momentum.bonus(2, 30) == 6 && foundry.core.Momentum.bonus(4, 30) == 12, "3 a block for the first 4");
        check(foundry.core.Momentum.bonus(10, 30) == 21, "1.5 a block for blocks 5 to 10");
        check(foundry.core.Momentum.bonus(20, 30) == 26, "0.5 a block after 10");
        check(foundry.core.Momentum.bonus(60, 30) == 30 && foundry.core.Momentum.capBlocks(30) == 28, "capped at 30, reached at 28 blocks");
        check(foundry.core.Momentum.density(1.0, 8, 30) == 8 && foundry.core.Momentum.density(2.5, 100, 30) == 70
                && foundry.core.Momentum.density(0.5, 1, 30) == 0, "Density adds its per block amount up to the cap's reach");
        check(Math.abs(foundry.core.Momentum.windBurstLift(1) - 0.9223) < 0.001 && foundry.core.Momentum.windBurstLift(0) == 0
                && foundry.core.Momentum.windBurstLift(3) > foundry.core.Momentum.windBurstLift(2), "Wind Burst throws harder each level");
        var m = new foundry.core.Momentum();
        for (int t = 0; t < 10; t++) m.tick(t, 0.5, true);
        check(Math.abs(m.blocks(9) - 5) < 1e-9, "ten wet ticks of half a block are 5 blocks");
        m.tick(10, 0.5, false);
        m.tick(11, 30, true);
        check(Math.abs(m.blocks(11) - 5) < 1e-9, "a teleport is dropped, a dry step adds nothing");
        check(m.blocks(11 + foundry.core.Momentum.GRACE) > 0 && m.blocks(12 + foundry.core.Momentum.GRACE) == 0,
                "the momentum lasts a second out of the water");
        var old = new foundry.core.Momentum();
        old.tick(0, 1, true);
        for (int t = 1; t <= 45; t++) old.tick(t, t < 30 ? 0 : 0.1, true);
        check(old.blocks(45) < 2, "movement older than 2 seconds is forgotten: " + old.blocks(45));
        m.reset();
        check(m.blocks(11) == 0, "a blow spends it");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"crash\"}")), "only in on_hit_entity"),
                "crash belongs to a melee blow");
        // Glimmerlance and Quake Maul: wingbeats and wing dashes given back and taken
        var flight = foundry.core.RaceTraits.defaults().of("race:everdelle").flight();
        var wings = new foundry.core.WingFlight();
        check(wings.spend(0, flight) && wings.charges() == flight.beats() - 1, "a shockwave takes a wingbeat");
        wings.refund(3, flight);
        check(wings.charges() == flight.beats(), "a refund never goes past the most");
        var dash = foundry.core.RaceTraits.Dash.DEFAULT;
        var leaves = new foundry.core.WingDash();
        check(leaves.spend(0, dash) && leaves.charges() == dash.charges() - 1, "a shockwave takes a wing dash");
        // the new steps go only where they make sense
        check(hasError(withMechanics(mech("on_hit_entity", "", "{\"type\":\"shockwave\",\"range\":10,\"amount\":7}")),
                "only works on an on_use"), "a slam is a right click");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"mark\",\"name\":\"thorn\"}")), "only in on_hit_entity"),
                "a thorn mark needs a blow");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"steal\"}")), "only in on_hit_entity"), "stealing needs a blow");
        check(hasError(withMechanics(mech("on_hit_entity", "", "{\"type\":\"thorns\",\"window\":40,\"amount\":3}")),
                "only works on an on_use"), "a ward is a right click");
        check(ItemParser.parse("g.json", withMechanics(mech("while_charging", "", "{\"type\":\"set_flag\",\"flag\":\"loaded\",\"value\":true}")))
                .def() != null, "while_charging is a trigger and set_flag an action");
    }

    /** ignite, chain, mobs and only_hurt on apply_effect, and the on_block trigger (the nether arsenal, 2026-11-07). */
    private static void netherMechanics() {
        String hitDamage = "{\"type\":\"damage\",\"amount\":4,\"target\":\"hit\"}";
        String ignite = "{\"type\":\"ignite\",\"seconds\":3,\"target\":\"hit\"}";
        var burns = ItemParser.parse("i.json", withMechanics(mech("on_hit_entity", "", ignite)));
        check(burns.def() != null, "ignite on what a blow struck parses: " + burns.problems());
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"ignite\",\"seconds\":3}")), "never burns the caster"),
                "ignite cannot aim at the caster");
        check(hasError(withMechanics(mech("on_hit_entity", "", "{\"type\":\"ignite\",\"seconds\":30,\"target\":\"hit\"}")),
                "between"), "ignite lasts 10 seconds at most");
        check(ItemParser.parse("a.json", withMechanics(mech("on_bolt_hit", ",\"tag\":\"e\"",
                "{\"type\":\"ignite\",\"seconds\":3,\"target\":\"impact\",\"radius\":2.5}"))).def() != null,
                "ignite may reach around a bolt's impact");
        check(hasError(withMechanics(mech("on_bolt_hit", ",\"tag\":\"e\"",
                "{\"type\":\"ignite\",\"seconds\":3,\"target\":\"impact\"}")), "needs a radius"), "an impact ignite needs a radius");
        String chain = "{\"type\":\"chain\",\"jumps\":3,\"radius\":5,\"amount\":5,\"falloff\":0.8,\"ignite_seconds\":2,"
                + "\"ignite_chance\":0.5,\"exclude\":[\"villagers\",\"tamed\"]}";
        var chained = ItemParser.parse("c.json", withMechanics(mech("on_bolt_hit", ",\"tag\":\"s\"", hitDamage + "," + chain)));
        check(chained.def() != null, "a chain from a bolt's target parses: " + chained.problems());
        check(hasError(withMechanics(mech("on_use", "", chain)), "chain jumps from the entity struck"), "chain needs something struck");
        check(hasError(withMechanics(mech("on_bolt_hit", ",\"tag\":\"s\"", chain.replace("\"jumps\":3", "\"jumps\":7"))),
                "between"), "a chain jumps 6 times at most");
        String mobs = "{\"type\":\"apply_effect\",\"effect\":\"minecraft:poison\",\"duration\":80,\"target\":\"area\","
                + "\"radius\":4,\"mobs\":true,\"only_hurt\":true}";
        var ward = ItemParser.parse("w.json", withMechanics(mech("on_block", "",
                "{\"type\":\"damage\",\"amount\":2,\"target\":\"area\",\"radius\":4}," + mobs)));
        check(ward.def() != null, "a shield's on_block may hurt and poison the mobs around it: " + ward.problems());
        check(ward.def().mechanics().get(0).trigger() == foundry.core.mechanics.Trigger.ON_BLOCK, "on_block is a trigger");
        check(ItemParser.parse("w2.json", withMechanics(mech("on_block", "", hitDamage))).def() != null,
                "on_block may answer the attacker with target hit");
        check(hasError(withMechanics(mech("on_hit_entity", "",
                "{\"type\":\"apply_effect\",\"effect\":\"minecraft:poison\",\"duration\":80,\"target\":\"hit\",\"mobs\":true}")),
                "mobs only changes"), "mobs is for target area only");
    }

    /**
     * The retired first nether arsenal (2026-11-07): every item still parses, so stacks left in chests load, and each
     * goes back to the Incendium original it came from (the owner chose the originals on 2026-11-08). The race weapon
     * yardstick no longer applies to nether items: the originals keep Incendium's own numbers.
     */
    private static void netherItems() {
        Path assets = Path.of("examples/assets");
        var set = ContentLoader.load(Path.of("examples/content"), i -> true, p -> Files.isRegularFile(assets.resolve(p)), p -> {
            try {
                return Files.readString(assets.resolve(p));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        for (var e : foundry.core.NetherSwap.TABLE.entrySet()) {
            check(set.items().containsKey(Ident.parse(e.getKey())), e.getKey() + " still loads, so a stack in a chest is not lost");
            check(e.getValue().lootTable().startsWith("incendium:artifact/") && e.getValue().lootTable().endsWith("/" + e.getValue().name()),
                    e.getKey() + " goes back through the original's own loot table: " + e.getValue());
        }
        check(foundry.core.NetherSwap.TABLE.size() == 8, "the eight first batch items go back: " + foundry.core.NetherSwap.TABLE.size());
        check(foundry.core.NetherSwap.original("kingdoms:sunburst_arbalest").name().equals("sentrys_wrath"),
                "the Sunburst goes back to Sentry's Wrath, the only one held when it shipped");
        check(foundry.core.NetherSwap.original("kingdoms:azrak_pick_3") == null && foundry.core.NetherSwap.original(null) == null
                && foundry.core.NetherSwap.original("") == null, "anything else is left alone");
        for (String gone : new String[] {"bloodthorn_knife", "martyrs_cleaver", "forgeburst_axe", "last_stand_helm"}) {
            check(!set.items().containsKey(Ident.parse("kingdoms:" + gone)), gone + " never shipped and is gone");
        }
    }

    /** Foundry pieces added 2026-11-08 (on_kill, heal, pay_health, health_below, armour bases), kept for content to use. */
    private static void secondBatch() {
        String heal = "{\"type\":\"heal\",\"amount\":6}";
        var kill = ItemParser.parse("k.json", withMechanics(mech("on_kill", ",\"cooldown_ticks\":60", heal
                + ",{\"type\":\"play_sound\",\"sound\":\"minecraft:entity.warden.heartbeat\",\"target\":\"hit\"}")));
        check(kill.def() != null, "on_kill may heal and sound where the slain fell: " + kill.problems());
        check(kill.def().mechanics().get(0).trigger() == foundry.core.mechanics.Trigger.ON_KILL, "on_kill is a trigger");
        check(hasError(withMechanics(mech("on_hit_entity", "", "{\"type\":\"heal\",\"amount\":6,\"target\":\"hit\"}")),
                "acting player only"), "heal never reaches anyone but the wielder");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"heal\",\"amount\":40}")), "between"), "heal is 10 hearts at most");
        check(hasError(withMechanics(mech("on_kill", "", "{\"type\":\"chain\",\"jumps\":2,\"amount\":3}")), "chain jumps"),
                "chain needs a living target, not the slain");
        check(ItemParser.parse("p.json", withMechanics(mech("on_hit_entity", ",\"conditions\":[{\"type\":\"health_below\",\"fraction\":0.5,"
                + "\"value\":false}]", "{\"type\":\"pay_health\",\"amount\":2}"))).def() != null, "a blood price above half health parses");
        check(hasError(withMechanics(mech("on_hit_entity", "", "{\"type\":\"pay_health\",\"amount\":20}")), "between"),
                "a blood price is 5 hearts at most");
        check(hasError(withMechanics(mech("on_use", ",\"conditions\":[{\"type\":\"health_below\",\"fraction\":0}]", heal)), "between"),
                "health_below needs a real fraction");
        String worn = mech("while_worn", "", "{\"type\":\"apply_effect\",\"effect\":\"minecraft:speed\",\"duration\":40}");
        check(hasError(withMechanics(worn), "needs worn_slots"), "while_worn on a plain base still needs a worn slot");
        var helm = ItemParser.parse("h.json", withMechanics(worn).replaceFirst("\"base_item\": \"[a-z:_]+\"",
                "\"base_item\": \"minecraft:iron_helmet\""));
        check(helm.def() != null && helm.def().worn(), "while_worn on an armour base needs no worn slot: " + helm.problems());
        check(java.util.Arrays.equals(foundry.core.ItemDef.armorPiece(Ident.parse("minecraft:golden_boots")), new String[] {"golden", "boots"})
                && java.util.Arrays.equals(foundry.core.ItemDef.armorPiece(Ident.parse("minecraft:chainmail_leggings")),
                        new String[] {"chainmail", "leggings"}), "armour bases name their material and piece");
        for (String not : new String[] {"minecraft:shield", "minecraft:turtle_helmet", "kingdoms:netherite_helmet", "minecraft:diamond_sword",
                "minecraft:elytra"}) {
            check(foundry.core.ItemDef.armorPiece(Ident.parse(not)) == null, not + " is not an armour base");
        }
    }

    /** Our nether mobs: which mob becomes what, from its type and an Incendium structure tag or the biome. */
    private static void netherMobs() {
        var R = foundry.core.NetherMobRules.class;
        java.util.Set<String> none = java.util.Set.of();
        var keeper = foundry.core.NetherMobRules.match("minecraft:blaze", java.util.Set.of("in.sentry"), null, false);
        check(keeper != null && keeper.name().equals("Flue Keeper") && keeper.kind() == foundry.core.NetherMobRules.Kind.FLUE_KEEPER,
                "a pipeline blaze is a Flue Keeper");
        check(foundry.core.NetherMobRules.match("minecraft:blaze", java.util.Set.of("in.sentry", foundry.core.NetherMobRules.STAMPED),
                null, false) == null, "a stamped mob is never matched again");
        var spark = foundry.core.NetherMobRules.match("minecraft:blaze", none, foundry.core.NetherMobRules.INFERNAL_DUNES, false);
        check(spark != null && spark.name().equals("Sandspark") && spark.scale() == 0.7, "a dune blaze is a small Sandspark");
        check(foundry.core.NetherMobRules.match("minecraft:blaze", none, foundry.core.NetherMobRules.INFERNAL_DUNES, true) == null,
                "a fortress blaze in the dunes is left alone");
        check(foundry.core.NetherMobRules.match("minecraft:blaze", none, "minecraft:nether_wastes", false) == null,
                "a blaze anywhere else is left alone");
        var cube = foundry.core.NetherMobRules.match("minecraft:magma_cube", none, foundry.core.NetherMobRules.TOXIC_HEAP, false);
        check(cube != null && cube.kind() == foundry.core.NetherMobRules.Kind.SLUDGE_CONVERT, "a Toxic Heap magma cube becomes a Sludger");
        check(foundry.core.NetherMobRules.match("minecraft:slime", none, foundry.core.NetherMobRules.TOXIC_HEAP, false).kind()
                == foundry.core.NetherMobRules.Kind.SLUDGER, "a slime split in the heap is a Sludger too");
        check(foundry.core.NetherMobRules.match("minecraft:zombie", java.util.Set.of("in.sentry"), null, false) == null,
                "an unlisted type is never matched");
        check(foundry.core.NetherMobRules.match("minecraft:pillager", java.util.Set.of("in.sanctum_guardian"), null, false).name()
                .equals("Vault Keeper"), "the sanctum guardian is a Vault Keeper");
        check(foundry.core.NetherMobRules.match("minecraft:piglin_brute", java.util.Set.of("blacksmith"), null, false).health() == 50,
                "the castle blacksmith keeps its 50 health");
        check(foundry.core.NetherMobRules.roomForSludger(23, 24) && !foundry.core.NetherMobRules.roomForSludger(24, 24),
                "the Sludger cap is a plain count");
        java.util.Set<String> incendiumNames = java.util.Set.of("Pipeline Sentry", "Desert Blaze", "Toxic Slime", "Sanctum Guardian",
                "Torte", "Radiation Director", "Reactor Worker", "Reactor Sentry", "Piglin Archer", "Piglin Knight");
        for (var r : foundry.core.NetherMobRules.RULES) {
            check(!incendiumNames.contains(r.name()), r.name() + " is our own name");
            check(r.name().length() <= 20 && !r.name().contains("\u2014"), r.name() + " is short");
            for (var d : r.drops()) check(d.chance() > 0 && d.chance() <= 0.5, r.name() + " drops are rare or even odds at most");
            check(r.health() <= 50, r.name() + " is no tank");
        }
        check(R != null, "rules class loads");
    }

    /** The Nether Warden's plan (2026-11-27): refusals, stats, phases, attack choice, minions and loot. */
    private static void netherWardenPlan() {
        var P = foundry.core.NetherWardenPlan.class;
        var R = foundry.core.NetherWardenPlan.Refusal.class;
        check(foundry.core.NetherWardenPlan.refusal(false, true, false) == foundry.core.NetherWardenPlan.Refusal.NOT_NETHER,
                "only in the Nether");
        check(foundry.core.NetherWardenPlan.refusal(true, false, false) == foundry.core.NetherWardenPlan.Refusal.NO_ROOM,
                "never inside solid rock or a low corridor");
        check(foundry.core.NetherWardenPlan.refusal(true, true, true) == foundry.core.NetherWardenPlan.Refusal.KINGDOM_LAND,
                "never on kingdom land");
        check(foundry.core.NetherWardenPlan.refusal(true, true, false) == null, "anywhere else in the Nether it starts");
        check(foundry.core.NetherWardenPlan.Refusal.values().length == 3, "no structure, height, limit or cooldown rule");
        check(foundry.core.NetherWardenPlan.maxHealth() == 1024, "1,024 health, the game's cap, however many come");
        check(Math.abs(foundry.core.NetherWardenPlan.maxHealth() / foundry.core.NetherWardenPlan.damageScale() - 1500) < 1e-6,
                "with every hit scaled, it lasts as long as 1,500 health");
        check(Math.abs(foundry.core.NetherWardenPlan.MELEE * 1.5 - foundry.core.NetherWardenPlan.MELEE_ON_HARD) <= 0.6,
                "a melee hit lands as about 30 on Hard");
        check(foundry.core.NetherWardenPlan.phase(1, false) == 1 && foundry.core.NetherWardenPlan.phase(0.67, false) == 1
                && foundry.core.NetherWardenPlan.phase(0.66, false) == 2 && foundry.core.NetherWardenPlan.phase(0.34, true) == 2
                && foundry.core.NetherWardenPlan.phase(0.33, true) == 3, "phases at two thirds and one third");
        check(foundry.core.NetherWardenPlan.phase(0.1, false) == 2, "no enrage before the shield has been broken");
        check(foundry.core.NetherWardenPlan.phase(0.95, true) == 2, "healed above two thirds after the shield, it stays in phase 2");
        check(foundry.core.NetherWardenPlan.pullSpeed(0.5) == 0, "no pull straight above or below the boss");
        check(foundry.core.NetherWardenPlan.pullSpeed(3) == 0, "no pull when already close");
        check(Math.abs(foundry.core.NetherWardenPlan.pullSpeed(17) * foundry.core.NetherWardenPlan.PULL_CARRY - 14) < 1e-9,
                "17 blocks out lands about 3 short of it");
        check(foundry.core.NetherWardenPlan.pullSpeed(200) == foundry.core.NetherWardenPlan.KITE_PULL, "the pull is capped");
        check(foundry.core.NetherWardenPlan.raiseShield(0.66, false) && !foundry.core.NetherWardenPlan.raiseShield(0.66, true)
                && !foundry.core.NetherWardenPlan.raiseShield(0.7, false) && foundry.core.NetherWardenPlan.raiseShield(0.05, false),
                "the shield goes up once, at two thirds or below, even after a huge hit");
        check(foundry.core.NetherWardenPlan.interval(3) < foundry.core.NetherWardenPlan.interval(2)
                && foundry.core.NetherWardenPlan.interval(2) < foundry.core.NetherWardenPlan.interval(1), "each phase is quicker");
        check(Math.abs(foundry.core.NetherWardenPlan.anchorHeal(4) - 0.2) < 1e-9 && foundry.core.NetherWardenPlan.anchorHeal(0) == 0,
                "each anchor left standing heals 5 percent a pulse");
        check(foundry.core.NetherWardenPlan.nextAnchorPulse(100) == 700, "a pulse every 30 s");
        check(!foundry.core.NetherWardenPlan.kiteDue(-1, 500) && !foundry.core.NetherWardenPlan.kiteDue(0, 99)
                && foundry.core.NetherWardenPlan.kiteDue(0, 100), "pulled after 5 s beyond 16 blocks");
        check(!foundry.core.NetherWardenPlan.regenDue(0, 199) && foundry.core.NetherWardenPlan.regenDue(0, 200)
                && !foundry.core.NetherWardenPlan.regenDue(0, 210) && foundry.core.NetherWardenPlan.regenDue(0, 220),
                "untouched 10 s, it heals once a second");
        check(foundry.core.NetherWardenPlan.BOOM_MIN == 300 && foundry.core.NetherWardenPlan.BOOM_MAX == 400, "Soul Boom every 15 to 20 s");
        var random = new java.util.Random(3);
        var A = foundry.core.NetherWardenPlan.Attack.class;
        check(foundry.core.NetherWardenPlan.next(2, true, 10, 0, 0, 0, null, random) == foundry.core.NetherWardenPlan.Attack.RENDING_ROAR,
                "phase 2 roars when a roar is due");
        check(foundry.core.NetherWardenPlan.next(1, true, 10, 0, 0, 0, null, random) != foundry.core.NetherWardenPlan.Attack.RENDING_ROAR,
                "never a roar in phase 1");
        check(foundry.core.NetherWardenPlan.next(3, true, 10, 0, 0, 0, null, random) == foundry.core.NetherWardenPlan.Attack.RENDING_ROAR,
                "it roars in phase 3 too");
        for (int i = 0; i < 200; i++) {
            var a = foundry.core.NetherWardenPlan.next(1 + i % 3, false, i % 20, i % 4, i, i % 7, null, random);
            check(a != foundry.core.NetherWardenPlan.Attack.SOUL_BOOM && a != foundry.core.NetherWardenPlan.Attack.SOUL_RINGS,
                    "Soul Boom and the rings keep their own clocks");
        }
        for (int i = 0; i < 40; i++) {
            check(foundry.core.NetherWardenPlan.next(1, false, 15, 0, 0, 0, null, random) == foundry.core.NetherWardenPlan.Attack.SOUL_CONDUIT,
                    "a far fighter gets the Soul Conduit");
            check(foundry.core.NetherWardenPlan.next(1, false, 2, 3, 0, 0, foundry.core.NetherWardenPlan.Attack.SOUL_CONDUIT, random)
                    == foundry.core.NetherWardenPlan.Attack.NETHERQUAKE, "a crowd at its feet gets the Netherquake");
            var a = foundry.core.NetherWardenPlan.next(1, false, 3, 1, 2, 0, foundry.core.NetherWardenPlan.Attack.NETHERQUAKE, random);
            check(a != foundry.core.NetherWardenPlan.Attack.NETHERQUAKE, "never the same attack twice in a row");
            check(foundry.core.NetherWardenPlan.next(1, false, 3, 1, 2, 6, null, random) != foundry.core.NetherWardenPlan.Attack.SOUL_SUMMON,
                    "no summon with six minions up");
        }
        for (var a : foundry.core.NetherWardenPlan.Attack.values()) check(a.telegraph >= 20, a + " gives a second of warning");
        check(foundry.core.NetherWardenPlan.summonCount(1, 0) == 2 && foundry.core.NetherWardenPlan.summonCount(2, 0) == 3
                && foundry.core.NetherWardenPlan.summonCount(2, 5) == 1 && foundry.core.NetherWardenPlan.summonCount(2, 6) == 0,
                "two minions, three in phase 2, never past six");
        // one set per kill, split by damage one item at a time (owner 2026-11-28 and 2026-11-30: "Big haul")
        int trophies = 0, altWins = 0;
        var gappleCounts = new java.util.HashSet<Integer>();
        var lr = new java.util.Random(1);
        for (int i = 0; i < 20000; i++) {
            var set = foundry.core.NetherWardenPlan.lootSet(lr);
            var want = new java.util.LinkedHashMap<String, Integer>();
            for (var prize : set) want.merge(prize.item(), prize.count(), Integer::sum);
            check(want.get("minecraft:netherite_ingot") == 2 && want.get(foundry.core.NetherWardenPlan.ANCIENT_EMBER) == 1
                    && want.get(foundry.core.NetherWardenPlan.SOUL_SHARD) == 2 && want.get(foundry.core.NetherWardenPlan.ARMOUR_PRIZE) == 1,
                    "2 ingots, 1 Ember, 2 Shards and one armour piece every kill");
            check(want.get(foundry.core.NetherWardenPlan.EGAP) == 1, "an enchanted golden apple every kill");
            int gapples = want.get(foundry.core.NetherWardenPlan.GAPPLE);
            check(gapples >= 1 && gapples <= 8, "1 to 8 golden apples every kill, got " + gapples);
            gappleCounts.add(gapples);
            check(set.stream().noneMatch(p -> p.item().contains("gold_ingot") || p.item().contains("gold_nugget")
                    || p.item().contains("raw_gold") || p.item().contains("coin")), "no gold ingots or nuggets (coin is paid apart)");
            if (want.containsKey(foundry.core.NetherWardenPlan.TROPHY)) trophies++;
            var damage = new java.util.LinkedHashMap<String, Double>();
            damage.put("main", 599.0);
            damage.put("alt", 1.0);
            damage.put("idle", 0.0);
            var split = foundry.core.NetherWardenPlan.split(set, damage, lr);
            var got = new java.util.LinkedHashMap<String, Integer>();
            for (var lines : split.values()) for (var prize : lines) got.merge(prize.item(), prize.count(), Integer::sum);
            check(got.equals(want), "every item of the set goes to exactly one fighter, never more than one set");
            check(!split.containsKey("idle"), "a fighter who dealt no damage gets nothing");
            if (split.containsKey("alt")) altWins++;
        }
        check(trophies > 4600 && trophies < 5400, "the Trophy about 25 percent, got " + trophies + " in 20000");
        check(gappleCounts.size() == 8, "every golden apple count from 1 to 8 turns up: " + gappleCounts);
        check(altWins > 0 && altWins < 900, "a 1 damage alt wins only by weight (about 1 in 600 an item), got " + altWins);
        check(foundry.core.NetherWardenPlan.split(java.util.List.of(new foundry.core.NetherWardenPlan.Prize("x", 1)),
                new java.util.LinkedHashMap<String, Double>(), lr).isEmpty(), "nobody dealt damage: nobody gets anything");
        var dmg = new java.util.LinkedHashMap<String, Double>();
        dmg.put("a", 300.0);
        dmg.put("b", 200.0);
        dmg.put("c", 100.0);
        dmg.put("d", 0.0);
        var coins = foundry.core.NetherWardenPlan.coinShares(500, dmg);
        check(coins.values().stream().mapToInt(Integer::intValue).sum() == 500, "the coin shares add up to 500");
        check(coins.get("a") == 251 && coins.get("b") == 166 && coins.get("c") == 83 && !coins.containsKey("d"),
                "coin by damage share, whole Sovereigns, the remainder to the top damage dealer: " + coins);
        var solo = new java.util.LinkedHashMap<String, Double>();
        solo.put("only", 50.0);
        check(foundry.core.NetherWardenPlan.coinShares(500, solo).get("only") == 500, "a lone fighter gets all 500");
        check(foundry.core.NetherWardenPlan.coinShares(500, new java.util.LinkedHashMap<String, Double>()).isEmpty(),
                "nobody hurt it: nobody is paid");
        check(foundry.core.NetherWardenPlan.inArena(0, 64, 0, 23, 64, 0) && !foundry.core.NetherWardenPlan.inArena(0, 64, 0, 25, 64, 0),
                "the arena is a 24 block circle");
        check(foundry.core.NetherWardenPlan.nearLine(0, 0, 10, 0, 5, 1, 1.6) && !foundry.core.NetherWardenPlan.nearLine(0, 0, 10, 0, 5, 3, 1.6)
                && !foundry.core.NetherWardenPlan.nearLine(0, 0, 10, 0, 13, 0, 1.6), "the Conduit hits along its line only");
        check(P != null && R != null && A != null, "plan classes load");
    }

    /** The race mob table (2026-11-27). */
    private static void raceMobs() {
        var R = foundry.core.RaceMobRules.class;
        var kinds = foundry.core.RaceMobRules.KINDS;
        check(kinds.stream().map(foundry.core.RaceMobRules.Kind::id).distinct().count() == kinds.size(), "each kind once");
        check(kinds.stream().map(foundry.core.RaceMobRules.Kind::race).distinct().count() == kinds.size(), "one per race");
        for (var k : kinds) {
            check(k.head() != null || k.back() != null, k.id() + " wears a race look");
            check(k.scale() > 0.5 && k.scale() <= 1.2, k.id() + " stays near its mob's size");
            check(k.head() == null || !k.head().equals(k.back()), k.id() + " looks differ");
        }
        for (var s : foundry.core.RaceMobRules.SWAPS) {
            check(foundry.core.RaceMobRules.byId(s.kind()).isPresent(), s.kind() + " is a kind");
            check(foundry.core.RaceMobRules.THEMES.contains(s.theme()), s.theme() + " is a theme");
        }
        for (var k : kinds) {
            check(foundry.core.RaceMobRules.SWAPS.stream().anyMatch(s -> s.kind().equals(k.id())), k.id() + " turns up in the wild");
        }
        for (String id : foundry.core.RaceMobRules.WARDEN_KINDS) {
            var k = foundry.core.RaceMobRules.byId(id);
            check(k.isPresent() && !k.get().base().equals("minecraft:drowned") && !k.get().base().equals("minecraft:witch"),
                    id + " can stand in the Nether");
        }
        for (var k : kinds) check(k.dropsShard() == !k.id().equals("drakari_wight"), k.id() + " shard rule (never the Drakari Wight)");
        // owner 2026-11-30: each holds its race's own weapon (a witch only throws potions), a Warden minion a tier better
        for (var k : kinds) {
            boolean witch = k.base().equals("minecraft:witch");
            check(witch == (k.weapon() == null), k.id() + " holds its race weapon unless a witch");
            if (k.weapon() == null) continue;
            check(k.weapon().startsWith("kingdoms:"), k.id() + " holds a Foundry race weapon");
            check(foundry.core.RaceMobRules.weaponFor(k, false).equals(k.weapon() + "_1")
                    && foundry.core.RaceMobRules.weaponFor(k, true).equals(k.weapon() + "_2"), k.id() + " weapon tiers");
            check(java.nio.file.Files.isRegularFile(java.nio.file.Path.of("examples/content/kingdoms/items",
                    foundry.core.RaceMobRules.weaponFor(k, false).substring("kingdoms:".length()) + ".json")), k.id() + " weapon exists");
        }
        // owner 2026-11-30: "Hooks pull players, Drakari venom, Ranged bolts"
        var ability = new java.util.HashMap<String, foundry.core.RaceMobRules.Ability>();
        for (var k : kinds) ability.put(k.id(), foundry.core.RaceMobRules.abilityOf(k));
        check(ability.get("goblin_raider") == foundry.core.RaceMobRules.Ability.HOOK
                && ability.get("skarn_reaver") == foundry.core.RaceMobRules.Ability.HOOK, "the hooks pull");
        check(ability.get("drakari_wight") == foundry.core.RaceMobRules.Ability.VENOM, "the claws poison");
        check(ability.get("drowned_merfolk") == foundry.core.RaceMobRules.Ability.BOLT && ability.get("rogue_fae") == foundry.core.RaceMobRules.Ability.BOLT
                && ability.get("zombie_fairy") == foundry.core.RaceMobRules.Ability.BOLT, "the trident, staff and wand shoot");
        check(ability.get("skeletal_dwarf") == foundry.core.RaceMobRules.Ability.NONE
                && ability.get("sheldorian_hexer") == foundry.core.RaceMobRules.Ability.NONE, "the pick and the witch have none");
        check(foundry.core.RaceMobRules.HOOK_MIN < foundry.core.RaceMobRules.HOOK_MAX && foundry.core.RaceMobRules.HOOK_PULL_BLOCKS <= 4,
                "the hook stays short");
        check(foundry.core.RaceMobRules.VENOM_WILD_TICKS < foundry.core.RaceMobRules.VENOM_MINION_TICKS
                && foundry.core.RaceMobRules.VENOM_MINION_TICKS <= 100, "venom is short and mild");
        // owner 2026-11-30 loot picks: race parts, rare vanilla treasure, 5% wild and 10% minion, minion parts twice
        for (var k : kinds) {
            check(foundry.core.RaceMobRules.COMMONS.containsKey(k.id()) && foundry.core.RaceMobRules.RARES.containsKey(k.id()), k.id() + " has loot");
            for (var d : foundry.core.RaceMobRules.COMMONS.get(k.id())) {
                check(d.item().startsWith("minecraft:") && d.min() >= 1 && d.max() <= 4 && d.chance() > 0 && d.chance() <= 1, k.id() + " part " + d.item() + " is sane");
            }
            check(!foundry.core.RaceMobRules.COMMONS.get(k.id()).stream().anyMatch(d -> d.item().equals(k.weapon())), k.id() + " never drops its weapon");
            var high = foundry.core.RaceMobRules.roll(k, false, () -> 0.999);
            long sure = foundry.core.RaceMobRules.COMMONS.get(k.id()).stream().filter(d -> d.chance() >= 1).count();
            check(high.size() == sure && high.stream().noneMatch(r -> r.item().equals(foundry.core.RaceMobRules.RARES.get(k.id()).item())),
                    k.id() + " drops only its sure parts on high rolls");
            var all = foundry.core.RaceMobRules.roll(k, false, () -> 0.0);
            check(all.size() == foundry.core.RaceMobRules.COMMONS.get(k.id()).size() + 1, k.id() + " drops every part and the rare on low rolls");
            var minion = foundry.core.RaceMobRules.roll(k, true, () -> 0.0);
            check(minion.size() == 2 * foundry.core.RaceMobRules.COMMONS.get(k.id()).size() + 1, k.id() + " minion parts come twice");
        }
        check(foundry.core.RaceMobRules.RARE_WILD == 0.05 && foundry.core.RaceMobRules.RARE_MINION == 0.10, "rare chances as picked");
        var mid = foundry.core.RaceMobRules.roll(foundry.core.RaceMobRules.byId("goblin_raider").orElseThrow(), false, () -> 0.07);
        check(mid.stream().noneMatch(r -> r.item().equals("minecraft:emerald")), "a 7% roll misses the 5% rare");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:skeleton", java.util.Set.of("deep")).get().id().equals("skeletal_dwarf"),
                "deep skeletons become dwarves");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:skeleton", java.util.Set.of("forest")).get().id().equals("rogue_fae"),
                "forest skeletons become fae");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:zombie", java.util.Set.of("forest")).get().id().equals("zombie_fairy"),
                "forest zombies become fairies");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:zombie", java.util.Set.of("plains")).get().id().equals("goblin_raider"),
                "plains zombies become goblins");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:drowned", java.util.Set.of("water")).get().id().equals("drowned_merfolk"),
                "drowned in water become merfolk");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:witch", java.util.Set.of()).get().id().equals("sheldorian_hexer"),
                "any witch can be a Hexer");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:zombie", java.util.Set.of("swamp")).isEmpty(), "no theme, no swap");
        check(foundry.core.RaceMobRules.forSpawn("minecraft:creeper", java.util.Set.of("forest")).isEmpty(), "a creeper is never one");
        check(foundry.core.RaceMobRules.BASES.contains("minecraft:husk") && !foundry.core.RaceMobRules.BASES.contains("minecraft:creeper"),
                "only listed types are marked at spawn");
        check(!foundry.core.RaceMobRules.wildSwap(true, true, false, 0.0), "a mob with tags or a name of its own is never changed");
        check(!foundry.core.RaceMobRules.wildSwap(false, false, false, 0.0), "a spawner, egg or command mob is never changed");
        check(!foundry.core.RaceMobRules.wildSwap(true, false, true, 0.0), "never on kingdom land");
        check(foundry.core.RaceMobRules.wildSwap(true, false, false, 0.01) && !foundry.core.RaceMobRules.wildSwap(true, false, false, 0.5),
                "3 in 100 in the wild");
        check(R != null, "rules load");
    }

    /** The Cinder Warden's plan: refusals, health, phases, pace and loot. */
    private static void wardenPlan() {
        var P = foundry.core.WardenPlan.class;
        check(foundry.core.WardenPlan.refusal(false, false, false, 0) == foundry.core.WardenPlan.Refusal.NOT_NETHER, "Nether only");
        check(foundry.core.WardenPlan.refusal(true, true, false, 0) == foundry.core.WardenPlan.Refusal.RUNNING, "one fight at a time");
        check(foundry.core.WardenPlan.refusal(true, false, true, 0) == foundry.core.WardenPlan.Refusal.KINGDOM_LAND, "never on kingdom land");
        check(foundry.core.WardenPlan.refusal(true, false, false, 5) == foundry.core.WardenPlan.Refusal.COOLING, "a shrine cools down");
        check(foundry.core.WardenPlan.refusal(true, false, false, 0) == null, "otherwise it starts");
        check(foundry.core.WardenPlan.maxHealth(1) == 400 && foundry.core.WardenPlan.maxHealth(3) == 600
                && foundry.core.WardenPlan.maxHealth(9) == 700 && foundry.core.WardenPlan.maxHealth(0) == 400, "health scales and caps");
        check(foundry.core.WardenPlan.phase(1) == 1 && foundry.core.WardenPlan.phase(0.5) == 2 && foundry.core.WardenPlan.phase(0.2) == 3,
                "three phases");
        check(foundry.core.WardenPlan.interval(1) > foundry.core.WardenPlan.interval(2)
                && foundry.core.WardenPlan.interval(2) > foundry.core.WardenPlan.interval(3), "it speeds up");
        check(!foundry.core.WardenPlan.attacks(1).contains(foundry.core.WardenPlan.Attack.KINDLING_CALL), "no helpers in phase 1");
        var random = new java.util.Random(7);
        var last = foundry.core.WardenPlan.Attack.EMBER_VOLLEY;
        for (int i = 0; i < 50; i++) {
            var a = foundry.core.WardenPlan.next(2, last, random);
            check(a != last, "never the same attack twice in a row");
            check(a.telegraph >= 20, a + " always gives a second of warning");
            last = a;
        }
        check(foundry.core.WardenPlan.LOOT_TABLE.equals("incendium:hovering_inferno"),
                "the Warden gives what Incendium's Hovering Inferno gave");
        check(foundry.core.WardenPlan.inArena(0, 64, 0, 19, 64, 0) && !foundry.core.WardenPlan.inArena(0, 64, 0, 21, 64, 0)
                && !foundry.core.WardenPlan.inArena(0, 64, 0, 0, 50, 0), "the arena is a 20 block circle");
        check(P != null, "plan class loads");
    }

    private static void iaijutsu() {
        String dash = "{\"type\":\"dash_strike\",\"range\":8,\"min_range\":3,\"amount\":6,\"min_damage\":0.5}";
        var quick = ItemParser.parse("q.json", withMechanics(mech("on_use", ",\"charge_ticks\":20,\"min_charge_ticks\":5", dash)));
        check(quick.def() != null, "a dash_strike with a part charge parses: " + quick.problems());
        var q = quick.def().mechanics().get(0);
        check(q.minChargeTicks() == 5 && q.releaseTicks() == 5, "min_charge_ticks is kept and is the shortest hold");
        check(q.chargeOf(5) == 0 && q.chargeOf(20) == 1 && q.chargeOf(60) == 1 && Math.abs(q.chargeOf(12) - 7 / 15.0) < 1e-9,
                "the charge runs from 0 at the shortest hold to 1 at the full one");
        var plain = ItemParser.parse("c.json", withMechanics(mech("on_use", ",\"charge_ticks\":20", BOLT))).def().mechanics().get(0);
        check(plain.releaseTicks() == 20 && plain.chargeOf(20) == 1, "without min_charge_ticks a hold must be full and is full");
        check(hasError(withMechanics(mech("on_use", ",\"charge_ticks\":20,\"min_charge_ticks\":20", dash)), "below charge_ticks"),
                "min_charge_ticks must be below charge_ticks");
        check(hasError(withMechanics(mech("on_use", ",\"min_charge_ticks\":5", dash)), "below charge_ticks"),
                "min_charge_ticks needs a charge");
        check(hasError(withMechanics(mech("on_hit_entity", "", dash)), "only works on an on_use"), "dash_strike is a right click only");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"dash_strike\",\"range\":40,\"amount\":6}")), "between"),
                "the dash range is capped");
        check(ItemParser.parse("p.json", withMechanics(mech("on_use", "", "{\"type\":\"parry\",\"window\":15,\"refund\":0.5}"))).def() != null,
                "a parry parses");
        check(hasError(withMechanics(mech("on_use", "", "{\"type\":\"parry\",\"window\":200}")), "between"), "a parry window is capped");
        check(hasError(withMechanics(mech("on_swing", "", "{\"type\":\"parry\",\"window\":15}")), "only works on an on_use"),
                "a parry is a right click only");
        check(ItemParser.parse("a.json", withMechanics(mech("on_parry", "",
                "{\"type\":\"damage\",\"amount\":6,\"target\":\"hit\"}"))).def() != null, "on_parry may strike the attacker");
        check(ItemParser.parse("f.json", withMechanics(mech("on_use", ",\"conditions\":[{\"type\":\"on_foot\",\"value\":true}]", BOLT))).def() != null,
                "on_foot is a condition");

        check(foundry.core.Iai.reach(0, 3, 8) == 3 && foundry.core.Iai.reach(1, 3, 8) == 8 && foundry.core.Iai.reach(0.5, 3, 8) == 5.5,
                "the dash reaches 3 blocks at the shortest hold, 8 at full");
        check(foundry.core.Iai.damage(0, 6, 0.5) == 3 && foundry.core.Iai.damage(1, 6, 0.5) == 6 && foundry.core.Iai.damage(2, 6, 0.5) == 6,
                "the shortest hold cuts for half, a full one for the whole amount, never more");
        check(foundry.core.Iai.meter(0.5, 10).equals("▮".repeat(5) + "▯".repeat(5)), "the meter fills with the charge");
        check(foundry.core.ChargeMeter.line("Load", 0, 25).equals("Load □□□□□"), "an empty charge meter is all empty cells");
        check(foundry.core.ChargeMeter.line("Slam", 10, 20).equals("Slam ■■□□□"), "half a charge fills half the cells, rounded down");
        check(foundry.core.ChargeMeter.line("Load", 24, 25).equals("Load ■■■■□"), "the bar is full only when the charge is");
        check(foundry.core.ChargeMeter.line("Load", 25, 25).equals("Load Ready"), "a full charge says Ready");
        check(foundry.core.ChargeMeter.line("", 40, 25).equals("Charge Ready"), "a nameless charge is called Charge");
        check(foundry.core.ChargeMeter.bar(1, 5).equals("■■■■■") && foundry.core.ChargeMeter.bar(-1, 5).equals("□□□□□"),
                "the bar is clamped to empty and full");

        var run = new foundry.core.mechanics.MechanicRunner();
        long[] tick = {0};
        foundry.core.mechanics.MechanicRunner.Host host = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return tick[0]; }
            public boolean holds(foundry.core.mechanics.Step c) { return true; }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) { }
        };
        var parry = new foundry.core.mechanics.MechanicDef(foundry.core.mechanics.Trigger.ON_USE, java.util.List.of(),
                java.util.List.of(new foundry.core.mechanics.Step("parry", java.util.Map.of("window", "15"))), 240, 1.0);
        run.fire("a", "k:blade", 0, parry, host);
        tick[0] = 10;
        check(run.refund("a", "k:blade", 0, 120, tick[0]) == 120 && run.cooldownLeft("a", "k:blade", 0, tick[0]) == 110,
                "a parry that lands gives back half the recharge");
        check(run.refund("a", "k:blade", 0, 500, tick[0]) == 10 && run.cooldownLeft("a", "k:blade", 0, tick[0]) == 0,
                "a refund never goes past ready");
        check(run.refund("b", "k:blade", 0, 120, tick[0]) == 10, "a refund with nothing recharging changes nothing");
    }

    private static void runner() {
        var def = ItemParser.parse("r.json", withMechanics(ONE)).def().mechanics().get(0);
        var run = new foundry.core.mechanics.MechanicRunner();
        long[] tick = {0};
        int[] performed = {0};
        boolean[] allowed = {true};
        boolean[] chance = {true};
        foundry.core.mechanics.MechanicRunner.Host host = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return tick[0]; }
            public boolean holds(foundry.core.mechanics.Step c) { return !"hit".equals(c.param("target", "self")) && allowed[0]; }
            public boolean roll(double p) { return chance[0]; }
            public void perform(foundry.core.mechanics.Step a) { performed[0]++; }
        };
        var O = foundry.core.mechanics.MechanicRunner.Outcome.class;
        check(run.fire("a", "t:sword", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN && performed[0] == 2, "runs both actions");
        check(run.fire("a", "t:sword", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.ON_COOLDOWN, "second use is on cooldown");
        check(run.fire("b", "t:sword", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "cooldown is per actor");
        tick[0] = 40;
        check(run.fire("a", "t:sword", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "cooldown expires");
        allowed[0] = false;
        tick[0] = 100;
        check(run.fire("a", "t:sword", 0, def, host) == foundry.core.mechanics.MechanicRunner.Outcome.CONDITION_FAILED, "permission condition blocks");
        allowed[0] = true;
        var gamble = new foundry.core.mechanics.MechanicDef(def.trigger(), java.util.List.of(), def.actions(), 0, 0.5);
        chance[0] = false;
        check(run.fire("a", "t:g", 0, gamble, host) == foundry.core.mechanics.MechanicRunner.Outcome.CHANCE_FAILED, "failed roll skips");

        // Rate limit: 20 firings per 20 ticks per actor, then refused until the window moves on.
        var free = new foundry.core.mechanics.MechanicDef(def.trigger(), java.util.List.of(), def.actions(), 0, 1.0);
        tick[0] = 1000;
        int ran = 0;
        for (int i = 0; i < 30; i++) if (run.fire("spam", "t:s", 0, free, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN) ran++;
        check(ran == foundry.core.mechanics.MechanicRunner.MAX_FIRES_PER_WINDOW, "rate limit stops a burst at 20");
        tick[0] = 1020;
        check(run.fire("spam", "t:s", 0, free, host) == foundry.core.mechanics.MechanicRunner.Outcome.RAN, "rate limit recovers");

        // Re-entrancy: an action that tries to fire another mechanic is refused.
        var nested = new foundry.core.mechanics.MechanicRunner.Outcome[1];
        var inner = new foundry.core.mechanics.MechanicRunner();
        foundry.core.mechanics.MechanicRunner.Host loop = new foundry.core.mechanics.MechanicRunner.Host() {
            public long nowTick() { return 0; }
            public boolean holds(foundry.core.mechanics.Step c) { return true; }
            public boolean roll(double p) { return true; }
            public void perform(foundry.core.mechanics.Step a) { nested[0] = inner.fire("x", "t:loop", 0, free, this); }
        };
        inner.fire("x", "t:loop", 0, free, loop);
        check(nested[0] == foundry.core.mechanics.MechanicRunner.Outcome.REENTERED, "a mechanic cannot trigger itself");

        // A has_permission condition with target hit asks the host about the hit entity, not the actor.
        var guarded = ItemParser.parse("g.json", withMechanics(
                "[{\"trigger\":\"on_hit_entity\",\"conditions\":[{\"type\":\"has_permission\",\"level\":1,\"target\":\"hit\"}],"
                        + "\"actions\":[{\"type\":\"give_item\",\"item\":\"minecraft:stick\"}]}]")).def().mechanics().get(0);
        check(run.fire("a", "t:g", 0, guarded, host) == foundry.core.mechanics.MechanicRunner.Outcome.CONDITION_FAILED,
                "hit permission condition asks about the hit entity");
    }

    private static final String DESK = """
            { "id": "t:desk", "placed_by": "t:deskitem", "display": { "block": "minecraft:crafting_table" },
              "scale": 1.0, "interaction": { "width": 1.0, "height": 1.0 } }
            """;

    private static void furniture() {
        var ok = foundry.core.FurnitureParser.parse("desk.json", DESK);
        check(ok.def() != null && ok.def().solid(), "furniture parses and is solid by default");
        check(foundry.core.FurnitureParser.parse("x", DESK.replace("\"block\": \"minecraft:crafting_table\"",
                "\"block\": \"minecraft:crafting_table\", \"item\": \"minecraft:stick\"")).def() == null,
                "block and item together is an error");
        check(foundry.core.FurnitureParser.parse("x", DESK.replace("\"display\": { \"block\": \"minecraft:crafting_table\" },", "")).def() == null,
                "missing display is an error");
        check(foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 9")).def() == null,
                "scale out of range is an error");
        // what a piece is made of (2026-11-11): its tool and sound; a wrong word is an error; none mines like planks
        check(ok.def().material() == null && ok.def().tool() == null, "furniture with no material has no tool");
        var wood = foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"material\": \"wood\""));
        var metal = foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"material\": \"metal\""));
        check(wood.def() != null && "axe".equals(wood.def().tool()) && metal.def() != null && "pickaxe".equals(metal.def().tool()),
                "wood mines with an axe, metal with a pickaxe");
        check(foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"material\": \"cheese\"")).def() == null,
                "an unknown material is an error");
        var needsTool = foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"material\": \"stone\", \"requires_tool\": true"));
        check(needsTool.def() != null && needsTool.def().requiresTool() && "pickaxe".equals(needsTool.def().tool()), "requires_tool reads, with its material's tool");
        check(!foundry.core.FurnitureParser.parse("x", DESK).def().requiresTool(), "a piece drops by hand unless it says requires_tool");
        check(foundry.core.FurnitureParser.parse("x", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"requires_tool\": true")).def() == null,
                "requires_tool with no material is an error");
        try {
            var shippedFurniture = new java.util.TreeMap<String, foundry.core.FurnitureDef>();
            try (var files = java.nio.file.Files.list(java.nio.file.Path.of("examples/content/kingdoms/furniture"))) {
                for (var f : files.toList()) {
                    var r = foundry.core.FurnitureParser.parse(f.getFileName().toString(), java.nio.file.Files.readString(f));
                    check(r.def() != null, f + " parses: " + r.problems());
                    if (r.def() != null) shippedFurniture.put(r.def().id().path(), r.def());
                }
            }
            var expect = java.util.Map.of("bounty_board", "wood 2.0", "guild_board", "wood 2.0", "order_board", "wood 2.0", "charter_desk", "wood 2.0",
                    "bank_strongbox", "metal 5.0", "mint_press", "metal 5.0", "fortune_machine", "metal 5.0", "ember_shrine", "stone 50.0", "the_forge", "stone 3.0",
                    "enchant_stripper", "stone 5.0");
            for (var e : expect.entrySet()) {
                var d = shippedFurniture.get(e.getKey());
                check(d != null && (d.material() + " " + d.hardness()).equals(e.getValue()),
                        e.getKey() + " is " + e.getValue() + ", got " + (d == null ? "nothing" : d.material() + " " + d.hardness()));
            }
            check(shippedFurniture.values().stream().allMatch(d -> d.material() != null), "every shipped piece says what it is made of");
            var set = new foundry.core.ContentSet(java.util.Map.of(), java.util.Map.of(), java.util.List.of(), java.util.Map.of(),
                    shippedFurniture.values().stream().collect(java.util.stream.Collectors.toMap(foundry.core.FurnitureDef::id, d -> d)));
            var tags = PackFiles.mineableTags(set);
            check(tags.keySet().equals(java.util.Set.of("data/minecraft/tags/block/mineable/axe.json", "data/minecraft/tags/block/mineable/pickaxe.json"))
                    && tags.get("data/minecraft/tags/block/mineable/axe.json").contains("\"kingdoms:bounty_board\"")
                    && tags.get("data/minecraft/tags/block/mineable/pickaxe.json").contains("\"kingdoms:bank_strongbox\"")
                    && !tags.get("data/minecraft/tags/block/mineable/axe.json").contains("strongbox")
                    && tags.get("data/minecraft/tags/block/mineable/axe.json").contains("\"replace\":false"),
                    "the wood pieces join the axe tag and the metal and stone ones the pickaxe tag, got " + tags);
        } catch (java.io.IOException e) {
            check(false, "the shipped furniture could not be read: " + e);
        }
        // station blocks (2026-11-10): the owner's commands, the Bedrock block, who may place it
        check(ok.def().station() == null && ok.def().bedrockBlock() == null, "plain furniture is no station");
        String stationJson = DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"bedrock_block\": \"minecraft:lectern\", "
                + "\"station\": { \"on_place\": \"/charter admin terminal add %x% %y% %z%\", "
                + "\"on_break\": \"charter admin terminal remove %x% %y% %z%\" }");
        var station = foundry.core.FurnitureParser.parse("s", stationJson);
        check(station.def() != null && station.def().station() != null && station.def().bedrockBlock().toString().equals("minecraft:lectern")
                && station.def().station().placePermission().equals(foundry.core.Station.DEFAULT_PERMISSION)
                && station.def().station().onUse().isEmpty() && station.problems().isEmpty(), "a station parses: " + station.problems());
        check(foundry.core.Station.fill(station.def().station().onPlace(), java.util.Map.of("x", "1", "y", "-2", "z", "30"))
                .equals("charter admin terminal add 1 -2 30"), "a station command is filled in, its slash dropped");
        check(foundry.core.FurnitureParser.parse("s", DESK.replace("\"scale\": 1.0", "\"scale\": 1.0, \"station\": {}")).def() == null,
                "a station with nothing to run is an error");
        check(foundry.core.FurnitureParser.parse("s", DESK.replace("\"scale\": 1.0",
                "\"scale\": 1.0, \"station\": { \"on_place\": \"a b\" }")).problems().stream()
                .anyMatch(p -> p.where().equals("station.on_break") && !p.blocking()), "a station never unregistered is a warning");
        check(foundry.core.FurnitureParser.validate(java.util.List.of(new foundry.core.FurnitureParser.Sourced("s", station.def())),
                java.util.Map.of(ItemParser.parse("i.json", GOOD.replace("t:sword", "t:deskitem")).def().id(),
                        ItemParser.parse("i.json", GOOD.replace("t:sword", "t:deskitem")).def()),
                b -> !b.toString().equals("minecraft:lectern"), i -> true, new java.util.ArrayList<>()).isEmpty(),
                "a Bedrock block that does not exist drops the piece");
        var item = ItemParser.parse("i.json", GOOD.replace("t:sword", "t:deskitem")).def();
        var items = java.util.Map.of(item.id(), item);
        var problems = new java.util.ArrayList<Problem>();
        var good = foundry.core.FurnitureParser.validate(java.util.List.of(new foundry.core.FurnitureParser.Sourced("a", ok.def())),
                items, b -> true, i -> true, problems);
        check(good.size() == 1 && problems.isEmpty(), "furniture with a loaded placing item is accepted");
        var noItem = foundry.core.FurnitureParser.validate(java.util.List.of(new foundry.core.FurnitureParser.Sourced("a", ok.def())),
                java.util.Map.of(), b -> true, i -> true, problems);
        check(noItem.isEmpty() && problems.stream().anyMatch(p -> p.where().equals("placed_by") && p.blocking()),
                "furniture whose placing item is not loaded is dropped with a fix");
        var other = foundry.core.FurnitureParser.parse("b", DESK.replace("t:desk\"", "t:desk2\"")).def();
        var twice = foundry.core.FurnitureParser.validate(java.util.List.of(new foundry.core.FurnitureParser.Sourced("a", ok.def()),
                new foundry.core.FurnitureParser.Sourced("b", other)), items, b -> true, i -> true, new java.util.ArrayList<>());
        check(twice.size() == 1, "one placing item cannot place two pieces");
        var badBlock = foundry.core.FurnitureParser.validate(java.util.List.of(new foundry.core.FurnitureParser.Sourced("a", ok.def())),
                items, b -> false, i -> true, new java.util.ArrayList<>());
        check(badBlock.isEmpty(), "an unknown display block drops the piece");
    }

    /**
     * No z-fighting (owner report, 2026-11-11): no two faces of a model we ship face the same way in one plane and
     * overlap. Covers every Java block and item model, the Bedrock head looks and the Bedrock pack's block geometry.
     * tools/zfight.py --fix moves the overlay out; the generators call it before writing.
     */
    private static void noZFighting() throws Exception {

        var lap = com.google.gson.JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[16,4,16],"faces":{"up":{"uv":[0,0,16,16],"texture":"#0"}}},
                 {"from":[4,0,4],"to":[8,4,8],"faces":{"up":{"uv":[0,0,4,4],"texture":"#0"}}},
                 {"from":[0,4,0],"to":[16,8,16],"faces":{"down":{"uv":[0,0,16,16],"texture":"#0"}}}]}""").getAsJsonObject();
        var found = foundry.core.ModelOverlap.javaModel(lap);
        check(found.size() == 1 && found.get(0).a() == 0 && found.get(0).b() == 1 && Math.abs(found.get(0).area() - 16) < 1e-6,
                "a stud flush with the slab top fights it; a box sitting on the slab does not: " + found);
        var turned = com.google.gson.JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[4,4,4],"rotation":{"angle":45,"axis":"y","origin":[2,2,2]},"faces":{"north":{"uv":[0,0,4,4],"texture":"#0"}}},
                 {"from":[1,1,0],"to":[3,3,4],"rotation":{"angle":45,"axis":"y","origin":[2,2,2]},"faces":{"north":{"uv":[0,0,4,4],"texture":"#0"}}},
                 {"from":[1,1,0],"to":[3,3,4],"faces":{"north":{"uv":[0,0,4,4],"texture":"#0"}}}]}""").getAsJsonObject();
        found = foundry.core.ModelOverlap.javaModel(turned);
        check(found.size() == 1 && found.get(0).b() == 1, "turned faces fight only when they turn together: " + found);
        java.util.List<String> bad = new java.util.ArrayList<>();
        java.nio.file.Path assets = java.nio.file.Path.of("examples/assets");
        int models = 0;
        try (var walk = java.nio.file.Files.walk(assets)) {
            for (var p : walk.filter(f -> f.toString().replace('\\', '/').contains("/models/") && f.toString().endsWith(".json")).sorted().toList()) {
                var root = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p));
                if (!root.isJsonObject() || !root.getAsJsonObject().has("elements")) continue;
                models++;
                for (var pair : foundry.core.ModelOverlap.javaModel(root.getAsJsonObject())) bad.add(assets.relativize(p) + ": " + pair);
            }
        }
        int looks = 0;
        try (var list = java.nio.file.Files.list(java.nio.file.Path.of("src/main/resources/foundry/bedrock"))) {
            for (var p : list.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                var cubes = foundry.core.ModelOverlap.cubesOf(com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p)));
                if (cubes.isEmpty()) continue;
                looks++;
                for (var pair : foundry.core.ModelOverlap.bedrockCubes(cubes)) bad.add("bedrock " + p.getFileName() + ": " + pair);
            }
        }
        try (var zip = new java.util.zip.ZipFile("examples/bedrock/foundry_bedrock.mcpack")) {
            for (var e : java.util.Collections.list(zip.entries())) {
                if (!e.getName().endsWith(".geo.json")) continue;
                looks++;
                var cubes = foundry.core.ModelOverlap.cubesOf(com.google.gson.JsonParser.parseString(
                        new String(zip.getInputStream(e).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
                for (var pair : foundry.core.ModelOverlap.bedrockCubes(cubes)) bad.add("bedrock pack " + e.getName() + ": " + pair);
            }
        }
        check(models > 150 && looks > 10, "the z-fighting check reads the models (" + models + " Java, " + looks + " Bedrock)");
        check(bad.isEmpty(), "no z-fighting in any model (run python tools/zfight.py --fix):\n  " + String.join("\n  ", bad));
    }

    private static void packFiles() {
        String withTexture = GOOD.replace("t:sword", "t:gem").replace("\"stack_size\": 1, \"durability\": 500",
                "\"texture\": \"t:item/gem\"");
        var parsed = ItemParser.parse("gem.json", withTexture);
        check(parsed.def() != null && parsed.def().texture().toString().equals("t:item/gem"), "texture field parses");
        var both = ItemParser.parse("both.json", withTexture.replace("\"texture\"", "\"model\": \"t:item/m\", \"texture\""));
        check(both.def() == null, "model and texture together is an error");

        var good = Validator.validate(java.util.List.of(new Validator.Sourced("gem.json", parsed.def())),
                java.util.List.of(), i -> true, p -> p.equals("t/textures/item/gem.png"), p -> null, java.util.List.of());
        check(!good.hasErrors(), "present texture validates");
        var missing = Validator.validate(java.util.List.of(new Validator.Sourced("gem.json", parsed.def())),
                java.util.List.of(), i -> true, p -> false, p -> null, java.util.List.of());
        check(missing.problems().stream().anyMatch(p -> p.where().equals("texture") && p.blocking()
                && p.message().contains("t/textures/item/gem.png")), "missing texture is an error naming the path");

        var files = PackFiles.generate(good);
        check(files.keySet().equals(java.util.Set.of("t/models/item/gem.json", "t/items/gem.json")), "generated paths");
        check(files.get("t/items/gem.json").contains("\"model\":\"t:item/gem\""), "client item points at the model");
        check(files.get("t/models/item/gem.json").contains("\"layer0\":\"t:item/gem\""), "model uses the texture");
        check(PackFiles.generate(good).toString().equals(files.toString()), "generation is deterministic");
        var plain = ItemParser.parse("p.json", GOOD);
        var plainSet = Validator.validate(java.util.List.of(new Validator.Sourced("p.json", plain.def())), java.util.List.of(), i -> true, p -> false, p -> null, java.util.List.of());
        check(PackFiles.generate(plainSet).isEmpty(), "an item with no custom look generates nothing");

        // A shield with its own model lifts when blocking: a using_item switch to a generated raised model.
        var shield = ItemParser.parse("ward.json", GOOD.replace("t:sword", "t:ward").replace("minecraft:diamond_sword", "minecraft:shield")
                .replace("\"durability\": 500", "\"durability\": 336, \"model\": \"t:item/held/ward\""));
        var shieldSet = Validator.validate(java.util.List.of(new Validator.Sourced("ward.json", shield.def())), java.util.List.of(), i -> true,
                p -> p.equals("t/models/item/held/ward.json"), p -> "{\"parent\":\"minecraft:item/shield\"}", java.util.List.of());
        var shieldFiles = PackFiles.generate(shieldSet);
        check(!shieldSet.hasErrors() && shieldFiles.keySet().equals(java.util.Set.of("t/items/ward.json", "t/models/item/held/ward_blocking.json")),
                "a modelled shield generates its client item and a raised model, got " + shieldFiles.keySet() + " " + shieldSet.problems());
        var shieldItem = com.google.gson.JsonParser.parseString(shieldFiles.get("t/items/ward.json")).getAsJsonObject().getAsJsonObject("model");
        check(shieldItem.get("type").getAsString().equals("minecraft:condition") && shieldItem.get("property").getAsString().equals("minecraft:using_item")
                && shieldItem.getAsJsonObject("on_true").get("model").getAsString().equals("t:item/held/ward_blocking")
                && shieldItem.getAsJsonObject("on_false").get("model").getAsString().equals("t:item/held/ward"),
                "the shield switches to the raised model while in use, got " + shieldItem);
        var raised = com.google.gson.JsonParser.parseString(shieldFiles.get("t/models/item/held/ward_blocking.json")).getAsJsonObject();
        check(raised.get("parent").getAsString().equals("t:item/held/ward")
                && raised.getAsJsonObject("display").getAsJsonObject("thirdperson_righthand").getAsJsonArray("rotation").get(0).getAsInt() == 45
                && raised.getAsJsonObject("display").has("firstperson_lefthand"),
                "the raised model is the shield's own model with the blocking hand poses, got " + raised);
        var swordModel = ItemParser.parse("s.json", GOOD.replace("\"durability\": 500", "\"durability\": 500, \"model\": \"t:item/held/s\""));
        var swordSet = Validator.validate(java.util.List.of(new Validator.Sourced("s.json", swordModel.def())), java.util.List.of(), i -> true,
                p -> true, p -> "{}", java.util.List.of());
        check(PackFiles.generate(swordSet).equals(java.util.Map.of("t/items/sword.json", "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"t:item/held/s\"}}\n")),
                "a modelled non-shield is unchanged, got " + PackFiles.generate(swordSet));

        // Trimmable armour with a flat icon of its own (Runesteel, owner 2026-11-19): the icon shows every vanilla trim.
        String helmJson = GOOD.replace("t:sword", "t:helm").replace("minecraft:diamond_sword", "minecraft:netherite_helmet")
                .replace("\"durability\": 500", "\"durability\": 407, \"texture\": \"t:item/helm\", "
                        + "\"enchantable\": {\"value\": 15, \"as\": [\"minecraft:head_armor\", \"minecraft:trimmable_armor\"]}");
        var helm = ItemParser.parse("h.json", helmJson);
        var helmSet = Validator.validate(java.util.List.of(new Validator.Sourced("h.json", helm.def())), java.util.List.of(), i -> true,
                p -> true, p -> "{}", java.util.List.of());
        var helmFiles = PackFiles.generate(helmSet);
        check(PackFiles.trimPiece(helm.def()).equals("helmet"), "a trimmable helmet base is a helmet piece");
        check(helmFiles.size() == 2 + PackFiles.TRIM_MATERIALS.size(), "one model per trim material, got " + helmFiles.keySet());
        var helmItem = com.google.gson.JsonParser.parseString(helmFiles.get("t/items/helm.json")).getAsJsonObject().getAsJsonObject("model");
        check(helmItem.get("type").getAsString().equals("minecraft:select") && helmItem.get("property").getAsString().equals("minecraft:trim_material")
                && helmItem.getAsJsonArray("cases").size() == 11 && helmItem.getAsJsonObject("fallback").get("model").getAsString().equals("t:item/helm"),
                "the icon picks a model by trim material, the plain one without, got " + helmItem);
        var quartz = com.google.gson.JsonParser.parseString(helmFiles.get("t/models/item/helm_quartz_trim.json")).getAsJsonObject().getAsJsonObject("textures");
        check(quartz.get("layer0").getAsString().equals("t:item/helm") && quartz.get("layer1").getAsString().equals("minecraft:trims/items/helmet_trim_quartz"),
                "a trimmed icon is the item's own texture with vanilla's trim overlay, got " + quartz);
        var untrimmable = ItemParser.parse("u.json", helmJson.replace(", \"minecraft:trimmable_armor\"", ""));
        check(PackFiles.trimPiece(untrimmable.def()) == null, "armour that takes no trim gets no trim icons");

        // A hand-written model must have every non-vanilla texture it names on disk.
        String modelDef = GOOD.replace("t:sword", "t:staff").replace("\"stack_size\": 1, \"durability\": 500",
                "\"model\": \"t:item/staff\"");
        var staff = ItemParser.parse("staff.json", modelDef).def();
        String modelJson = "{\"parent\":\"minecraft:item/handheld\",\"textures\":{\"layer0\":\"t:item/staff\"}}";
        java.util.function.Function<String, String> text = p -> p.equals("t/models/item/staff.json") ? modelJson : null;
        var modelOk = Validator.validate(java.util.List.of(new Validator.Sourced("staff.json", staff)),
                java.util.List.of(), i -> true, p -> p.equals("t/models/item/staff.json") || p.equals("t/textures/item/staff.png"), text, java.util.List.of());
        check(!modelOk.hasErrors(), "a model whose texture exists validates");
        var modelNoTex = Validator.validate(java.util.List.of(new Validator.Sourced("staff.json", staff)),
                java.util.List.of(), i -> true, p -> p.equals("t/models/item/staff.json"), text, java.util.List.of());
        check(modelNoTex.problems().stream().anyMatch(p -> p.blocking() && p.message().contains("t/textures/item/staff.png")),
                "a texture the model names but that is missing is an error");
        var modelBadJson = Validator.validate(java.util.List.of(new Validator.Sourced("staff.json", staff)),
                java.util.List.of(), i -> true, p -> p.equals("t/models/item/staff.json"), p -> "{", java.util.List.of());
        check(modelBadJson.problems().stream().anyMatch(p -> p.blocking() && p.message().contains("not a valid JSON")),
                "an unreadable model file is an error");
        String vanillaTexModel = "{\"textures\":{\"layer0\":\"minecraft:item/diamond\"}}";
        var modelVanilla = Validator.validate(java.util.List.of(new Validator.Sourced("staff.json", staff)),
                java.util.List.of(), i -> true, p -> p.equals("t/models/item/staff.json"), p -> vanillaTexModel, java.util.List.of());
        check(!modelVanilla.hasErrors(), "a model may use vanilla textures without a local file");
        String offAtlasModel = "{\"textures\":{\"0\":\"t:worn/staff\"}}";
        var modelOffAtlas = Validator.validate(java.util.List.of(new Validator.Sourced("staff.json", staff)),
                java.util.List.of(), i -> true, p -> true, p -> offAtlasModel, java.util.List.of());
        check(modelOffAtlas.problems().stream().anyMatch(p -> p.blocking() && p.message().contains("pink and black")),
                "a model texture outside textures/item/ and textures/block/ is an error (the client would draw it missing)");
    }

    /** Wrong shaped content costs a problem line, never the boot (audit FO-3); exclude lists are a closed set (FO-4). */
    private static void wrongShapesAndExcludeLists() throws Exception {
        String[][] bad = {
            {"lore", "\"lore\": [{\"text\": \"hi\"}]"},
            {"value", "\"enchantable\": {\"value\": \"high\"}"},
            {"enchantable", "\"enchantable\": {\"value\": 10, \"as\": [{\"x\": 1}]}"},
            {"enchantments", "\"enchantments\": \"minecraft:power\""},
            {"enchantments", "\"enchantments\": [{\"id\": \"minecraft:power\"}]"},
            {"glint", "\"glint\": {\"on\": true}"},
            {"keep_on_death", "\"keep_on_death\": \"yes\""},
            {"tool", "\"tool\": {\"kind\": {\"a\": 1}, \"tier\": \"iron\"}"},
        };
        for (String[] b : bad) {
            String json = GOOD.replace("\"stack_size\": 1,", "\"stack_size\": 1, " + b[1] + ",");
            var r = ItemParser.parse("bad.json", json);
            check(r.def() == null && r.problems().stream().anyMatch(p -> p.where().equals(b[0]) && p.blocking()),
                    b[0] + " of the wrong shape is a problem, not an exception: " + b[1]);
        }
        // and through the loader, a RuntimeException from any parser is a problem on that file, the rest still loads
        Path root = Files.createTempDirectory("foundry-shapes");
        Path items = Files.createDirectories(root.resolve("t").resolve("items"));
        Files.writeString(items.resolve("sword.json"), GOOD);
        Files.writeString(items.resolve("broken.json"), GOOD.replace("t:sword", "t:broken")
                .replace("\"stack_size\": 1,", "\"stack_size\": 1, \"lore\": [{\"text\": \"hi\"}],"));
        Files.writeString(items.resolve("mech.json"), GOOD.replace("t:sword", "t:mech").replace("\"stack_size\": 1,",
                "\"stack_size\": 1, \"mechanics\": {\"not\": \"a list\"},"));
        ContentSet set = ContentLoader.load(root, i -> VANILLA.contains(i.toString()), p -> false, p -> null);
        check(set.items().containsKey(Ident.parse("t:sword")) && !set.items().containsKey(Ident.parse("t:broken")),
                "a file of the wrong shape is skipped and the others still load");
        check(set.problems().stream().anyMatch(p -> p.content().contains("broken.json") && p.blocking()), "the broken file is named");

        String mech = "\"mechanics\": [{\"trigger\": \"on_use\", \"actions\": [{\"type\": \"damage\", \"amount\": 2, "
                + "\"target\": \"area\", \"radius\": 3, \"exclude\": %s}]}]";
        String sword = GOOD.replace("\"durability\": 500", "\"durability\": 500, %s");
        check(ItemParser.parse("m.json", sword.formatted(mech.formatted("[\"villagers\", \"tamed\", \"passive\", \"players\"]"))).def() != null,
                "every named exclude is accepted");
        var unknown = ItemParser.parse("m.json", sword.formatted(mech.formatted("[\"cows\"]")));
        check(unknown.def() == null && unknown.problems().stream().anyMatch(p -> p.message().contains("cows")), "an unknown exclude is refused");
        check(ItemParser.parse("m.json", sword.formatted(mech.formatted("\"villagers\""))).def() == null, "exclude must be a list");
        var single = ItemParser.parse("m.json", sword.formatted(
                "\"mechanics\": [{\"trigger\": \"on_use\", \"actions\": [{\"type\": \"damage\", \"amount\": 2, \"exclude\": [\"tamed\"]}]}]"));
        check(single.def() == null, "exclude only applies with an area target");
        var shipped = ItemParser.parse("azrak_pick_1.json", Files.readString(Path.of("examples/content/kingdoms/items/azrak_pick_1.json"))).def();
        var slam = shipped.mechanics().stream().flatMap(m -> m.actions().stream())
                .filter(a -> a.type().equals("damage") && "area".equals(a.params().get("target"))).findFirst().orElseThrow();
        check(foundry.core.mechanics.MechanicTypes.excluded(slam).equals(java.util.List.of("villagers", "tamed")),
                "the shipped Ground Slam spares villagers and tamed animals");
        for (String f : new String[] {"aurelia_oathblade_3", "azurius_trident_1", "faeloria_staff_2", "everdelle_wand_3"}) {
            var d = ItemParser.parse(f + ".json", Files.readString(Path.of("examples/content/kingdoms/items/" + f + ".json"))).def();
            boolean allSpare = d.mechanics().stream().flatMap(m -> m.actions().stream())
                    .filter(a -> a.type().equals("dash_strike") || (java.util.Set.of("damage", "knockback", "apply_effect").contains(a.type())
                            && ("area".equals(a.params().get("target")) || "impact".equals(a.params().get("target")))))
                    .allMatch(a -> foundry.core.mechanics.MechanicTypes.excluded(a).containsAll(java.util.List.of("villagers", "tamed")));
            check(allSpare, f + " area actions all spare villagers and tamed animals");
        }
    }

    private static void loading() throws Exception {
        Path root = Files.createTempDirectory("foundry-core");
        Path items = Files.createDirectories(root.resolve("t").resolve("items"));
        Files.writeString(items.resolve("sword.json"), GOOD);
        Files.writeString(items.resolve("dupe.json"), GOOD);
        Files.writeString(items.resolve("stackable.json"), GOOD.replace("t:sword", "t:both").replace("\"stack_size\": 1", "\"stack_size\": 16"));
        Files.writeString(items.resolve("fake.json"), GOOD.replace("t:sword", "t:fake").replace("minecraft:diamond_sword", "minecraft:nope"));

        ContentSet set = ContentLoader.load(root, i -> VANILLA.contains(i.toString()), p -> false, p -> null);
        check(set.items().containsKey(Ident.parse("t:sword")), "first definition of a duplicated id is kept");
        check(set.problems().stream().anyMatch(p -> p.message().contains("Another file already defines")), "duplicate reported");
        check(set.problems().stream().anyMatch(p -> p.where().equals("stack_size") && p.blocking()), "durability with stack > 1 blocks");
        check(set.problems().stream().anyMatch(p -> p.where().equals("base_item")), "unknown base item reported");
        check(set.hasErrors(), "set reports errors");
        check(!set.items().containsKey(Ident.parse("t:fake")), "an item with an unknown base item is not loaded");
        check(!set.items().containsKey(Ident.parse("t:both")), "an item with a blocking problem is not loaded");
        check(set.items().size() == 1, "only the one valid item is loaded");
        check(set.problems().stream().allMatch(p -> !p.fix().isBlank()), "every problem carries a fix");

        ContentSet empty = ContentLoader.load(root.resolve("missing"), i -> true, p -> true, p -> null);
        check(empty.items().isEmpty() && !empty.hasErrors() && empty.problems().get(0).severity() == Problem.Severity.WARNING,
                "missing folder is a warning, not an error");
    }

    private static void packInputs() throws Exception {
        Path a = Files.createTempDirectory("foundry-in-a");
        Path b = Files.createTempDirectory("foundry-in-b");
        Files.writeString(Files.createDirectories(a.resolve("t/items")).resolve("one.json"), "{\"a\":1}");
        Files.writeString(Files.createDirectories(b.resolve("t/textures/item")).resolve("x.png"), "png-bytes");
        check(foundry.core.PackInputs.digest(a, b).equals(foundry.core.PackInputs.digest(a, b)), "input digest is deterministic");
        check(foundry.core.PackInputs.digest(b, a).equals(foundry.core.PackInputs.digest(a, b)), "root order does not matter");
        Files.writeString(b.resolve("t/textures/item/x.png"), "other-bytes");
        check(!foundry.core.PackInputs.digest(a, b).equals(foundry.core.PackInputs.digest(a)), "a changed file changes the digest");
        check(!foundry.core.PackInputs.digest(a).isBlank(), "a missing root still digests");
    }

    private static void recipes() {
        String shapeless = """
                { "schema_version": 1, "id": "t:gem", "type": "shapeless",
                  "ingredients": ["minecraft:stick", "#minecraft:coals"], "result": "t:gem", "count": 2 }
                """;
        var ok = foundry.core.RecipeParser.parse("gem.json", shapeless);
        check(ok.def() != null && ok.problems().isEmpty(), "valid shapeless recipe parses");
        check(ok.def().result().toString().equals("t:gem") && ok.def().count() == 2, "recipe fields");

        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shapeless\" }", "ingredients"), "shapeless without ingredients");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shaped\", \"pattern\": [\"X\"], \"result\": \"t:x\" }",
                "needs a key"), "shaped without key");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shaped\", \"pattern\": [\"XX\", \"X\"], \"key\": {\"X\": \"minecraft:stick\"}, \"result\": \"t:x\" }",
                "same length"), "ragged pattern");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shaped\", \"pattern\": [\"X\"], \"key\": {\"X\": \"minecraft:stick\", \"Y\": \"minecraft:stick\"}, \"result\": \"t:x\" }",
                "never appears"), "unused key symbol");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shaped\", \"pattern\": [\"X\"], \"key\": {}, \"result\": \"t:x\" }",
                "no key"), "pattern character without a key");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"baked\", \"result\": \"t:x\" }", "recipe type"), "unknown type");
        check(hasRecipeError("{ \"id\": \"t:x\", \"type\": \"shapeless\", \"ingredients\": [\"minecraft:stick\"], \"result\": \"t:x\", \"count\": 100 }",
                "count"), "count out of range");

        // Cross checks: ids resolve against vanilla plus the loaded item set; duplicates and bad refs are errors.
        var item = ItemParser.parse("i.json", GOOD.replace("t:sword", "t:gem")).def();
        var recipe = ok.def();
        var set = Validator.validate(java.util.List.of(new Validator.Sourced("i.json", item)),
                java.util.List.of(new Validator.SourcedRecipe("gem.json", recipe)),
                i -> VANILLA.contains(i.toString()), p -> false, p -> null, java.util.List.of());
        check(set.recipes().containsKey(Ident.parse("t:gem")), "a recipe whose result is a Foundry item validates");
        var dup = Validator.validate(java.util.List.of(new Validator.Sourced("i.json", item)),
                java.util.List.of(new Validator.SourcedRecipe("a.json", recipe), new Validator.SourcedRecipe("b.json", recipe)),
                i -> VANILLA.contains(i.toString()), p -> false, p -> null, java.util.List.of());
        check(dup.problems().stream().anyMatch(p -> p.message().contains("already defines recipe")), "duplicate recipe id reported");
        var badRef = foundry.core.RecipeParser.parse("r.json",
                "{ \"id\": \"t:r\", \"type\": \"shapeless\", \"ingredients\": [\"minecraft:nope\"], \"result\": \"t:gem\" }").def();
        var missing = Validator.validate(java.util.List.of(new Validator.Sourced("i.json", item)),
                java.util.List.of(new Validator.SourcedRecipe("r.json", badRef)),
                i -> VANILLA.contains(i.toString()), p -> false, p -> null, java.util.List.of());
        check(missing.recipes().isEmpty() && missing.problems().stream().anyMatch(
                p -> p.where().equals("ingredients") && p.blocking()), "an unknown ingredient blocks the recipe");

        var files = foundry.core.RecipeFiles.generate(set.recipes());
        check(files.size() == 2 && files.containsKey("data/t/recipe/gem.json"), "generated recipe path");
        // Each recipe comes with the advancement that adds it to the recipe book and raises the "New recipe" toast.
        String unlock = files.get("data/t/advancement/recipes/foundry/gem.json");
        check(unlock != null && unlock.contains("\"parent\":\"minecraft:recipes/root\"")
                && unlock.contains("\"trigger\":\"minecraft:inventory_changed\"")
                && unlock.contains("\"recipes\":[\"t:gem\"]")
                && unlock.contains("\"items\":\"" + foundry.core.RecipeFiles.unlockItem(set.recipes().values().iterator().next()) + "\""),
                "generated unlock advancement");
        check(files.get("data/t/recipe/gem.json").contains("\"type\":\"minecraft:crafting_shapeless\"")
                && files.get("data/t/recipe/gem.json").contains("\"count\":2"), "generated recipe body");
        var gated = foundry.core.RecipeParser.parse("g.json", "{ \"id\": \"t:g\", \"type\": \"shapeless\","
                + " \"unlock_permission\": \"race:azrak\", \"ingredients\": [\"minecraft:stick\"], \"result\": \"t:gem\" }");
        check(gated.def() != null && "race:azrak".equals(gated.def().unlockPermission()), "unlock_permission is read");
        check(foundry.core.RecipeFiles.generate(java.util.Map.of(gated.def().id(), gated.def())).keySet()
                .equals(java.util.Set.of("data/t/recipe/g.json")), "a recipe with an unlock permission gets no pickup advancement");
        var badGate = foundry.core.RecipeParser.parse("g.json", "{ \"id\": \"t:g\", \"type\": \"shapeless\","
                + " \"unlock_permission\": \"Not A Node\", \"ingredients\": [\"minecraft:stick\"], \"result\": \"t:gem\" }");
        check(badGate.def() == null && badGate.problems().stream().anyMatch(p -> p.toString().contains("unlock_permission")),
                "a malformed unlock_permission is refused");
        var shaped = foundry.core.RecipeParser.parse("s.json",
                "{ \"id\": \"t:s\", \"type\": \"shaped\", \"pattern\": [\"X\"], \"key\": {\"X\": \"minecraft:stick\"}, \"result\": \"t:gem\" }").def();
        var shapedSet = Validator.validate(java.util.List.of(new Validator.Sourced("i.json", item)),
                java.util.List.of(new Validator.SourcedRecipe("s.json", shaped)),
                i -> VANILLA.contains(i.toString()), p -> false, p -> null, java.util.List.of());
        check(foundry.core.RecipeFiles.generate(shapedSet.recipes()).get("data/t/recipe/s.json")
                .contains("\"pattern\":[\"X\"]"), "generated shaped body");
    }

    private static void renames() {
        var files = new java.util.LinkedHashMap<String, String>();
        files.put("t/items/gem.json", "{ \"id\": \"t:gem\", \"display_name\": \"Gem\", \"base_item\": \"minecraft:stick\" }");
        files.put("t/recipes/gem.json", "{ \"id\": \"t:gem\", \"type\": \"shapeless\", "
                + "\"ingredients\": [\"t:gem\"], \"result\": \"t:gem\" }");
        files.put("t/items/other.json", "{ \"id\": \"t:other\", \"display_name\": \"t:gem lookalike\" }");
        files.put("x/items/gem.json", "{ \"id\": \"x:gem\" }");
        var taken = java.util.Set.of(Ident.parse("t:gem"), Ident.parse("t:other"), Ident.parse("x:gem"));

        var r = foundry.core.Rename.plan(Ident.parse("t:gem"), Ident.parse("t:opal"), taken, files, p -> false);
        check(!r.refused(), "a valid rename plans");
        check(r.plan().edits().stream().anyMatch(e -> e.path().equals("t/items/gem.json")
                && e.content().contains("\"t:opal\"")), "the definition file is rewritten");
        check(r.plan().moves().stream().anyMatch(m -> m.from().equals("t/items/gem.json")
                && m.to().equals("t/items/opal.json")), "the file moves to the new name");
        check(r.plan().moves().stream().anyMatch(m -> m.from().equals("t/recipes/gem.json")
                && m.to().equals("t/recipes/opal.json")), "a recipe sharing the id moves too");
        check(r.plan().edits().stream().filter(e -> e.path().equals("t/recipes/gem.json")).count() == 1
                && r.plan().references() == 2, "recipe references are rewritten and counted");
        check(r.plan().edits().stream().noneMatch(e -> e.path().equals("x/items/gem.json")),
                "a same-named file in another namespace is untouched");

        check(foundry.core.Rename.plan(Ident.parse("t:missing"), Ident.parse("t:z"), taken, files, p -> false)
                .refusals().stream().anyMatch(s -> s.contains("Nothing defines")), "renaming nothing refuses");
        check(foundry.core.Rename.plan(Ident.parse("t:gem"), Ident.parse("t:other"), taken, files, p -> false)
                .refusals().stream().anyMatch(s -> s.contains("already defined")), "a taken target refuses");
        check(foundry.core.Rename.plan(Ident.parse("t:gem"), Ident.parse("x:gem"), taken, files, p -> false)
                .refusals().stream().anyMatch(s -> s.contains("already defined")), "a cross-namespace clash refuses");
        var clash = foundry.core.Rename.plan(Ident.parse("t:gem"), Ident.parse("t:file_there"), taken, files,
                p -> p.equals("t/items/file_there.json"));
        check(clash.refusals().stream().anyMatch(s -> s.contains("already sits")), "an existing target file refuses");
    }

    private static void orphans() {
        var first = foundry.core.Orphans.update(null,
                java.util.Map.of(Ident.parse("t:a"), "t/items/a.json", Ident.parse("t:b"), "t/items/b.json"), "now1");
        check(first.added().isEmpty() && first.active().isEmpty(), "first run records no orphans");
        var second = foundry.core.Orphans.update(first.json(),
                java.util.Map.of(Ident.parse("t:a"), "t/items/a.json"), "now2");
        check(second.added().size() == 1 && second.added().get(0).id().equals("t:b")
                && second.added().get(0).file().equals("t/items/b.json"), "a vanished id becomes an orphan");
        var third = foundry.core.Orphans.update(second.json(),
                java.util.Map.of(Ident.parse("t:a"), "t/items/a.json", Ident.parse("t:b"), "t/items/b2.json"), "now3");
        check(third.healed().size() == 1 && third.active().isEmpty(), "a returning id heals");
        var corrupt = foundry.core.Orphans.update("not json {", java.util.Map.of(Ident.parse("t:a"), "f"), "now4");
        check(corrupt.json().contains("t:a"), "a corrupt ledger rebuilds without throwing");
    }

    private static boolean hasRecipeError(String json, String fragment) {
        var r = foundry.core.RecipeParser.parse("e.json", json);
        return r.def() == null && r.problems().stream().anyMatch(p -> p.blocking() && p.message().contains(fragment)
                && !p.fix().isBlank());
    }

    private static void hints() {
        var book = new foundry.core.HintBook();
        check(!book.show("glide", 100, true), "a busy player gets no hint");
        check(book.show("glide", 100, false), "the first calm moment shows the hint");
        check(book.holding(150) && !book.holding(100 + foundry.core.HintBook.HOLD), "a shown hint holds the action bar for a moment");
        check(!book.show("glide", 200, false), "the same hint waits thirty seconds");
        check(!book.show("leap", 200, false), "any other hint waits a minute");
        check(book.show("glide", 100 + foundry.core.HintBook.EVERY, false), "after a minute it shows again");
        check(book.show("glide", 100 + 2 * foundry.core.HintBook.EVERY, false), "a third time");
        check(!book.show("glide", 100 + 3 * foundry.core.HintBook.EVERY, false) && book.mark("glide").shown() == 3,
                "then it gives up for good");
        check(book.learn("leap") && !book.learn("leap"), "learning is recorded once");
        check(!book.show("leap", 100 + 9 * foundry.core.HintBook.EVERY, false), "a learned hint never shows");
        var fresh = new foundry.core.HintBook();
        check(fresh.learn("slide") && !fresh.show("slide", 5, false), "learned beats shown: a hint never seen is still done");
        for (var e : foundry.core.HintBook.LINES.entrySet()) {
            check(e.getValue().length() <= foundry.core.HintBook.LINE_MAX, e.getKey() + " line fits a phone action bar");
            check(!e.getValue().contains("\u2014") && !e.getValue().contains("--"), e.getKey() + " line has no dash");
        }
        String senseLine = foundry.core.HintBook.senseLine("Kindred sense", "Muddlefolk");
        check(senseLine.equals("Kindred sense: follow the dust. Only Muddlefolk have it.") && senseLine.length() <= foundry.core.HintBook.LINE_MAX,
                "the sense line reads right and fits: " + senseLine);
        java.util.UUID a = java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a");
        var saved = foundry.core.HintBook.json(new java.util.LinkedHashMap<>(java.util.Map.of(a, book)));
        var back = foundry.core.HintBook.parse(saved);
        check(back.containsKey(a) && back.get(a).learned("leap") && back.get(a).mark("glide").shown() == 3
                && !back.get(a).learned("glide"), "marks survive the file: " + saved);
        check(!back.get(a).show("glide", 5, false), "a hint that gave up stays given up after a restart");
        check(foundry.core.HintBook.parse("not json").isEmpty() && foundry.core.HintBook.parse("").isEmpty(), "a bad file is an empty book");
        back.get(a).raceChanged();
        check(!back.get(a).learned("leap") && back.get(a).mark("glide").shown() == 0, "a race change forgets the race hints");
        var shared = new foundry.core.HintBook();
        shared.learn("first_blade");
        shared.raceChanged();
        check(shared.learned("first_blade"), "and keeps the shared ones");
        book.reset(null);
        check(book.isEmpty(), "reset forgets everything");
    }

    private static void primer() {
        var races = foundry.core.Primer.defaults();
        check(races.size() == 6, "six kingdoms have a Primer");
        var dwarf = races.get("race:azrak");
        String one = foundry.core.Primer.pageOne(dwarf, "Ore sense");
        check(one.equals("You are a Dwarf of Azrak. Your sense: ore glows in the rock. The Nexus takes you home. Everything else, you find out."),
                "page one reads right: " + one);
        String north = foundry.core.Primer.pageOne(dwarf.withDirection("north"), "Ore sense");
        check(north.contains("Your keep is north; the Nexus takes you home."), "a known direction is named: " + north);
        check(foundry.core.Primer.oneOf("Fairies").equals("a Fairy") && foundry.core.Primer.oneOf("Fae").equals("one of the Fae")
                && foundry.core.Primer.oneOf("Humans").equals("a Human") && foundry.core.Primer.oneOf("Merfolk").equals("one of the Merfolk")
                && foundry.core.Primer.oneOf("Elves").equals("an Elf"), "the singular of each people reads right");
        check(foundry.core.Primer.title(dwarf).equals("Primer of the Dwarves")
                && foundry.core.Primer.title(races.get("race:mossbeard_s_muddle")).length() <= foundry.core.Primer.TITLE_MAX,
                "titles fit a written book");
        String blade = foundry.core.Primer.bladePage("Runed War Pick",
                java.util.List.of("minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:copper_ingot", "minecraft:cobbled_deepslate"), false);
        check(blade.equals("Runed War Pick: 2 iron ingots, a copper ingot and a cobbled deepslate. Rank 2 is made from this one."),
                "the blade page lists the recipe: " + blade);
        String sense = foundry.core.Primer.sensePage(dwarf, "Ore sense", 8);
        check(sense.startsWith("Ore sense: ore glows in the rock within 8 blocks") && sense.endsWith(dwarf.never()), "the sense page: " + sense);
        var blank = foundry.core.Primer.pages(dwarf, "Ore sense", false, false, false, sense, blade);
        check(blank.size() == 5 && blank.get(1).endsWith(dwarf.stride()) && blank.get(2).endsWith(foundry.core.Primer.UNWRITTEN)
                && blank.get(3).endsWith(foundry.core.Primer.UNWRITTEN) && blank.get(4).equals(foundry.core.Primer.REST),
                "a Dwarf stride is written from the start, the rest is not: " + blank);
        var human = races.get("race:aurelia");
        var blankHuman = foundry.core.Primer.pages(human, "Treasure sense", false, false, false, sense, blade);
        check(blankHuman.get(1).endsWith("Horses go faster under you.") && !blankHuman.get(1).contains("slide"),
                "a Human stride (horses) is written from the start, with no slide: " + blankHuman.get(1));
        var full = foundry.core.Primer.pages(human, "Treasure sense", true, true, true, sense, blade);
        check(full.get(1).endsWith(human.stride()) && full.get(2).endsWith(dwarf.never()) && full.get(3).contains("Rank 2"),
                "earned pages are written");
        var noSense = foundry.core.Primer.pages(human, "", false, false, false, null, null);
        check(noSense.size() == 3, "a race with no sense and no blade has fewer pages");
        for (var r : races.values()) {
            var pages = foundry.core.Primer.pages(r, "Some sense", true, true, true,
                    foundry.core.Primer.sensePage(r, "Glimmer sense", 12), blade);
            check(foundry.core.Primer.tooLong(pages).isEmpty(), r.node() + " pages fit a Bedrock page: " + foundry.core.Primer.tooLong(pages));
            for (String p : pages) check(!p.contains("\u2014") && !p.contains("--"), r.node() + " page has no dash");
        }
        var parsed = foundry.core.Primer.parse("{\"race:azrak\": {\"direction\": \"north\", \"people\": \"Deep Dwarves\"}, \"_note\": 1}");
        check(parsed.problems().isEmpty() && parsed.races().get("race:azrak").direction().equals("north")
                && parsed.races().get("race:azrak").people().equals("Deep Dwarves")
                && parsed.races().get("race:azrak").kingdom().equals("Azrak"), "the file overrides one field at a time: " + parsed);
        var bad = foundry.core.Primer.parse("[1]");
        check(bad.problems().size() == 1 && bad.races().size() == 6, "a bad file keeps the defaults and says so");
        var extra = foundry.core.Primer.parse("{\"race:orcs\": {\"people\": \"Orcs\"}}");
        check(extra.races().containsKey("race:orcs") && extra.races().get("race:orcs").people().equals("Orcs"), "a new race can be added");
    }
}
