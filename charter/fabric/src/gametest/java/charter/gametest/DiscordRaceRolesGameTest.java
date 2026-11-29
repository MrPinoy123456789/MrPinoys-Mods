package charter.gametest;

import charter.id.OrgId;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.RoleBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.List;
import java.util.Map;

/**
 * Owner, 2026-11-29: "why they not tagged by charter bot?" about a Goblin. A race made with createrace, which has no
 * kingdom, gets a Discord role in the role plan, a hand-made role with its name is adopted rather than made twice, and a
 * kingdom's own race is left alone.
 */
public final class DiscordRaceRolesGameTest {

    @GameTest(maxTicks = 100)
    public void aRaceWithNoKingdomGetsARole(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            var src = kit.server.createCommandSourceStack().withSuppressedOutput();
            String raceName = "Grgob" + Long.toString(System.nanoTime() & 0xFFFFL, 36);
            kit.server.getCommands().performPrefixedCommand(src, "charter admin faction createrace \"" + raceName + "\"");
            OrgId race = rt.state.orgNamed(raceName).map(o -> o.id).orElse(null);
            helper.assertTrue(race != null, "createrace made no kingdomless race");
            var lord = kit.faction("Roles");
            OrgId kingdom = rt.state.root(kit.orgOf(lord));

            List<RoleBook.Race> races = DiscordBridge.races(rt);
            helper.assertTrue(races.stream().anyMatch(r -> r.id().equals(race) && r.kingdomless()), "The new race is not read as kingdomless: " + races);
            helper.assertTrue(races.stream().anyMatch(r -> r.id().equals(kingdom) && !r.kingdomless()), "A kingdom's race was read as kingdomless");

            RoleBook book = new RoleBook();
            var plan = book.plan(DiscordBridge.kingdoms(rt), races, Map.of());
            helper.assertTrue(plan.create().stream().anyMatch(c -> c.key().equals(RoleBook.raceKey(race)) && c.name().equals(raceName)),
                    "The plan makes no role for the kingdomless race: " + plan.create());
            helper.assertTrue(plan.create().stream().noneMatch(c -> c.key().equals(RoleBook.raceKey(kingdom))),
                    "The plan makes a race role for a kingdom's own race");

            // Staff made the role by hand before Charter did: it is adopted, and the plan no longer makes it.
            var guild = List.of(new RoleBook.GuildRole("900", raceName, 30));
            helper.assertTrue(book.adoptRaces(charter.mc.discord.RoleMap.kingdomsOfFantasy(), races, guild)
                    && "900".equals(book.role(RoleBook.raceKey(race))), "The hand-made race role was not adopted");
            var after = book.plan(DiscordBridge.kingdoms(rt), races, Map.of("900", raceName));
            helper.assertTrue(after.create().stream().noneMatch(c -> c.key().equals(RoleBook.raceKey(race))),
                    "The adopted race role would be made twice: " + after.create());
            helper.succeed();
        }
    }
}
