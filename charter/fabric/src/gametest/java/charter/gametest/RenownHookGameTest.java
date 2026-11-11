package charter.gametest;

import charter.id.OrgId;
import charter.land.LandGraph;
import charter.org.Organization;
import charter.siege.WarImmunity;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The console hooks Charter Currency's Renown catalogue runs: 1 on success, 0 on a refusal with nothing changed,
 * because a 0 is what Currency refunds on.
 */
public final class RenownHookGameTest {

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static String quoted(Object o) {
        return "\"" + o + "\"";
    }

    @GameTest(maxTicks = 200)
    public void immunityGrantsOnceByOrgId(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Imm");
            OrgId org = kit.orgOf(lord);
            Organization o = kit.rt.state.org(org).orElseThrow();
            helper.assertTrue(console(kit, "charter admin immunity check " + quoted(org)) == 1, "A kingdom at peace failed the check");
            helper.assertTrue(o.immuneUntil == 0, "The check changed something");
            long before = kit.rt.clock.now();
            helper.assertTrue(console(kit, "charter admin immunity grant " + quoted(org) + " 48") == 1, "The grant was refused");
            helper.assertTrue(WarImmunity.active(kit.rt.state, org, kit.rt.clock.now()), "The grant did not start immunity");
            helper.assertTrue(o.immuneUntil >= before + Durations.hours(48), "The grant did not last 48 hours");
            long until = o.immuneUntil;
            helper.assertTrue(console(kit, "charter admin immunity grant " + quoted(org) + " 48") == 0, "A second grant was not refused");
            helper.assertTrue(o.immuneUntil == until, "A refused grant changed the immunity");
            helper.assertTrue(console(kit, "charter admin immunity status " + quoted(org)) == 1, "Status failed");
            helper.assertTrue(console(kit, "charter admin immunity grant \"No Such Kingdom\" 48") == 0, "An unknown kingdom was not refused");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void landBonusAddsByNameUpToTheCeiling(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Land");
            OrgId org = kit.orgOf(lord);
            Organization o = kit.rt.state.org(org).orElseThrow();
            String name = quoted(o.name());
            int base = new LandGraph(kit.rt.state, kit.rt.knobs).landCap(org, kit.rt.clock.now());
            for (int i = 1; i <= 4; i++) {
                helper.assertTrue(console(kit, "charter admin land bonus " + name + " 16") == 1, "Buy " + i + " was refused");
            }
            int cap = new LandGraph(kit.rt.state, kit.rt.knobs).landCap(org, kit.rt.clock.now());
            helper.assertTrue(cap == base + 64, "Four buys gave " + (cap - base) + " claims, not 64");
            helper.assertTrue(console(kit, "charter admin land bonus " + quoted(org) + " 16") == 0, "A fifth buy was granted");
            helper.assertTrue(o.renownLandClaims == 64, "A refused buy changed the claims: " + o.renownLandClaims);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theCatalogueFormTakesStepsAndBedrockBuyers(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Cat");
            OrgId org = kit.orgOf(lord);
            Organization o = kit.rt.state.org(org).orElseThrow();
            String k = quoted(org);
            helper.assertTrue(console(kit, "charter admin renown immunity check " + k + " .BedrockLord") == 1, "Check with a Bedrock buyer failed");
            helper.assertTrue(console(kit, "charter admin renown immunity grant " + k + " .BedrockLord") == 1, "Grant with a Bedrock buyer failed");
            helper.assertTrue(console(kit, "charter admin renown immunity grant " + k + " .BedrockLord") == 0, "A second grant was not refused");
            helper.assertTrue(console(kit, "charter admin renown land check " + k + " 2 .BedrockLord") == 0, "Step 2 passed before step 1");
            helper.assertTrue(console(kit, "charter admin renown land check " + k + " 1 .BedrockLord") == 1, "Step 1 failed the check");
            helper.assertTrue(o.renownLandClaims == 0, "The check changed the land");
            helper.assertTrue(console(kit, "charter admin renown land grant " + k + " 1 .BedrockLord") == 1, "Step 1 was refused");
            helper.assertTrue(console(kit, "charter admin renown land grant " + k + " 1 .BedrockLord") == 0, "A replayed step 1 was granted");
            helper.assertTrue(o.renownLandClaims == 16, "Step 1 gave " + o.renownLandClaims + " claims, not 16");
            helper.assertTrue(console(kit, "charter admin land bonus " + k + " 3") == 1, "Staff could not add claims by hand");
            helper.assertTrue(console(kit, "charter admin renown land grant " + k + " 2") == 0, "A step after a part grant was not refused");
            helper.succeed();
        }
    }
}
