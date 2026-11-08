package charter.mc;

import charter.config.Knobs;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static charter.mc.FabricSuite.check;

/** Read-or-create for {@code charter.json} against a real temporary folder. */
final class ConfigTest {

    private ConfigTest() {
    }

    static void run() throws Exception {
        missingFileIsWrittenWithDefaults();
        missingKeysKeepTheirDefaults();
        aPartialSpawnSectionKeepsTheOtherRules();
        brokenFileRunsOnDefaultsAndIsLeftAlone();
        unusableValuesRunOnDefaultsAndAreLeftAlone();
        oneBadValueCostsOnlyThatKnob();
        profilesGiveShippedAndTestValues();
    }

    static void missingFileIsWrittenWithDefaults() throws Exception {
        Path dir = Files.createTempDirectory("charter-config").resolve("charter");
        List<String> info = new ArrayList<>();
        Knobs knobs = CharterConfig.readOrCreate(dir, info::add, s -> { });
        Path file = dir.resolve(CharterConfig.FILE_NAME);
        check("config: a missing file is created", Files.exists(file));
        check("config: defaults are returned", knobs.keepPriceMarks == 2048 && knobs.timeScale == 1.0);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        check("config: the written file names every knob", text.contains("\"granaryMaxChests\"") && text.contains("\"labourTerms\""));
        check("config: writing the defaults is logged", info.stream().anyMatch(s -> s.contains("Wrote default config")));
        Knobs again = CharterConfig.readOrCreate(dir, s -> { }, s -> { });
        check("config: the written file reads back to the same values", again.storageLimitHours == 84 && again.campCapacityClaims == 4);
    }

    static void missingKeysKeepTheirDefaults() throws Exception {
        Path dir = Files.createTempDirectory("charter-config");
        Files.writeString(dir.resolve(CharterConfig.FILE_NAME), "{ \"timeScale\": 24, \"keepPriceMarks\": 10 }");
        Knobs knobs = CharterConfig.readOrCreate(dir, s -> { }, s -> { });
        check("config: a value in the file is used", knobs.timeScale == 24 && knobs.keepPriceMarks == 10);
        check("config: a key missing from the file keeps its default", knobs.storageLimitHours == 84 && knobs.drainPerMouthPerHour == 10);
        check("config: a missing list keeps its default", knobs.claimDimensions.equals(List.of("minecraft:overworld")));
        check("config: a file from before teleportDimensions still gets all three vanilla dimensions", knobs.teleportDimensions.equals(
                List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")));
        check("config: a file without spawn rules gets them all on", knobs.spawnRulesEnabled && knobs.spawnRules != null
                && knobs.spawnRules.spawnNoPvp && knobs.spawnRules.spawnInvulnerable && !knobs.explosionsInKingdoms && !knobs.fireInKingdoms);
    }

    /** One rule switched off in the spawnRules section leaves every other rule at its default. */
    static void aPartialSpawnSectionKeepsTheOtherRules() throws Exception {
        Path dir = Files.createTempDirectory("charter-config");
        Files.writeString(dir.resolve(CharterConfig.FILE_NAME),
                "{ \"spawnRules\": { \"spawnNoPvp\": false, \"spawnAllowedUse\": [\"minecraft:lever\"] }, \"explosionsInKingdoms\": true }");
        Knobs knobs = CharterConfig.readOrCreate(dir, s -> { }, s -> { });
        check("config: a spawn rule in the file is used", !knobs.spawnRules.spawnNoPvp && knobs.explosionsInKingdoms);
        check("config: the spawn rules the file leaves out stay on", knobs.spawnRules.spawnInvulnerable && knobs.spawnRules.spawnNoBuild
                && knobs.spawnRules.spawnRemoveHostiles && knobs.spawnRules.spawnEntryNotice && knobs.spawnRulesEnabled);
        check("config: the allowlist in the file replaces the default", knobs.spawnRules.spawnAllowedUse.equals(List.of("minecraft:lever")));
        Files.writeString(dir.resolve(CharterConfig.FILE_NAME), "{ \"spawnRules\": null }");
        check("config: a null spawn section runs on defaults", CharterConfig.readOrCreate(dir, s -> { }, s -> { }).spawnRules.spawnNoPvp);
    }

    /** Shipped is for balance, test makes every timer short; the file names one and its own keys still win. */
    static void profilesGiveShippedAndTestValues() throws Exception {
        Knobs shipped = Knobs.shipped();
        Knobs test = Knobs.test();
        check("config: shipped keeps the balance values", shipped.profile.equals("shipped") && shipped.timeScale == 1.0
                && shipped.presenceMinMemberSeconds == 3 * 86_400 && shipped.teleportWarmupSeconds == 5 && shipped.npcWaveMinutes == 5);
        check("config: test makes the raiders' expiry and a few slow governance timers short", test.profile.equals("test")
                && test.npcExpireDays == 1 && test.joinRequestDays == 1 && test.breakawayHours == 1 && test.foundSecedeCooldownDays == 0);
        check("config: test keeps siege time, a trip's wait, votes, presence, the raiders' waves and crumble and the absent Lord as shipped",
                test.timeScale == shipped.timeScale && test.npcWaveMinutes == shipped.npcWaveMinutes
                && test.npcCrumbleTicksPerLayer == shipped.npcCrumbleTicksPerLayer && test.absentLordDays == shipped.absentLordDays
                && test.teleportWarmupSeconds == shipped.teleportWarmupSeconds && test.teleportCooldownSeconds == shipped.teleportCooldownSeconds
                && test.voteDurationHours == shipped.voteDurationHours && test.voteEligibilityDays == shipped.voteEligibilityDays
                && test.seatVoteHours == shipped.seatVoteHours && test.presenceMinMemberSeconds == shipped.presenceMinMemberSeconds);
        check("config: the test values are still usable", test.problems().isEmpty());

        Path dir = Files.createTempDirectory("charter-config");
        Files.writeString(dir.resolve(CharterConfig.FILE_NAME), "{ \"profile\": \"test\", \"npcWaveMinutes\": 4 }");
        Knobs read = CharterConfig.readOrCreate(dir, s -> { }, s -> { });
        check("config: a file naming the test profile starts from the test values", read.profile.equals("test") && read.joinRequestDays == 1);
        check("config: and a key in the file wins over them", read.npcWaveMinutes == 4);

        Path other = Files.createTempDirectory("charter-config");
        Files.writeString(other.resolve(CharterConfig.FILE_NAME), "{ \"profile\": \"nonsense\" }");
        Knobs unknown = CharterConfig.readOrCreate(other, s -> { }, s -> { });
        check("config: an unknown profile is the shipped values", unknown.timeScale == 1.0 && unknown.joinRequestDays == 7);
    }

    static void brokenFileRunsOnDefaultsAndIsLeftAlone() throws Exception {
        Path dir = Files.createTempDirectory("charter-config");
        Path file = dir.resolve(CharterConfig.FILE_NAME);
        String broken = "{ \"timeScale\": 24, oops";
        Files.writeString(file, broken);
        List<String> warn = new ArrayList<>();
        Knobs knobs = CharterConfig.readOrCreate(dir, s -> { }, warn::add);
        check("config: a broken file falls back to defaults", knobs.timeScale == 1.0);
        check("config: a broken file is not overwritten", Files.readString(file).equals(broken));
        check("config: a broken file is reported", !warn.isEmpty());
    }

    static void unusableValuesRunOnDefaultsAndAreLeftAlone() throws Exception {
        Path dir = Files.createTempDirectory("charter-config");
        Path file = dir.resolve(CharterConfig.FILE_NAME);
        String bad = "{ \"timeScale\": 0, \"granaryMaxChests\": 0 }";
        Files.writeString(file, bad);
        List<String> warn = new ArrayList<>();
        Knobs knobs = CharterConfig.readOrCreate(dir, s -> { }, warn::add);
        check("config: unusable values fall back to defaults", knobs.timeScale == 1.0 && knobs.granaryMaxChests == 8);
        check("config: each unusable value is named", warn.stream().anyMatch(s -> s.contains("timeScale")) && warn.stream().anyMatch(s -> s.contains("granaryMaxChests")));
        check("config: a file with unusable values is not overwritten", Files.readString(file).equals(bad));
    }

    /** Review 2026-11-08, H3: one bad value used to put every knob back to its default, devTools and keepClaims included. */
    static void oneBadValueCostsOnlyThatKnob() throws Exception {
        Path dir = Files.createTempDirectory("charter-config");
        Path file = dir.resolve(CharterConfig.FILE_NAME);
        String mixed = "{ \"timeScale\": 0, \"granaryMaxChests\": \"lots\", \"devTools\": false, \"keepClaims\": false,"
                + " \"playerFounding\": false, \"keepRadiusChunks\": 4 }";
        Files.writeString(file, mixed);
        List<String> warn = new ArrayList<>();
        Knobs knobs = CharterConfig.readOrCreate(dir, s -> { }, warn::add);
        check("config: a knob below its floor falls back to its own default", knobs.timeScale == 1.0);
        check("config: a knob of the wrong type falls back to its own default", knobs.granaryMaxChests == 8);
        check("config: every good value in the same file is still used",
                !knobs.devTools && !knobs.keepClaims && !knobs.playerFounding && knobs.keepRadiusChunks == 4);
        check("config: each fallen back knob is named in the log",
                warn.stream().anyMatch(s -> s.contains("timeScale")) && warn.stream().anyMatch(s -> s.contains("granaryMaxChests")));
        check("config: the fallen back knobs leave a usable set", knobs.problems().isEmpty());
        check("config: a file with one bad value is not overwritten", Files.readString(file).equals(mixed));

        // A rule over two knobs, broken by the second one it names, still costs only those knobs.
        String pair = "{ \"confinementMaxHours\": 0, \"devTools\": false, \"devtools\": true }";
        Files.writeString(file, pair);
        List<String> warned = new ArrayList<>();
        Knobs paired = CharterConfig.readOrCreate(dir, s -> { }, warned::add);
        check("config: a two knob rule broken by its second knob keeps every other value", !paired.devTools && paired.problems().isEmpty());
        check("config: a two knob rule names the knob that was wrong", warned.stream().anyMatch(s -> s.contains("confinementMaxHours")));
        check("config: a key that names no knob is reported", warned.stream().anyMatch(s -> s.contains("devtools") && s.contains("not a knob")));
    }
}
