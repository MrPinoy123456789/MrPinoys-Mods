package chartercurrency;

import chartercurrency.core.EarnService;
import chartercurrency.core.KingdomSource;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code /chartercurrency earn} returns the Valor paid, so a mod running it from the console (Wild Dungeons) reads
 * the real amount: the full award, a clipped one, 0 at the cap, 0 for an unknown player or source.
 */
public final class EarnResultGameTest {

    private record NoKingdoms() implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return Optional.empty();
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.empty();
        }

        @Override
        public String displayName(String kingdomId) {
            return kingdomId;
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of();
        }
    }

    private static int run(GameTestHelper helper, String command) {
        CommandSourceStack console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, console);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest(maxTicks = 100)
    public void anEarnReturnsTheValorPaid(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        s.kingdoms.use(new NoKingdoms(), "gametest");
        EarnService.Config before = s.earn.config();
        Map<String, EarnService.Source> sources = new LinkedHashMap<>(before.sources());
        // 5 + 1 a level, no soft cap, 10 a day, no Renown.
        sources.put("gt_result", new EarnService.Source("gt_result", 5, 1, 0, 10, 0));
        s.earn.setConfig(new EarnService.Config(sources, before.perPlayerDailyCap(), before.runWindowSeconds(),
                before.probationDays()));
        try {
            UUID id = UUID.randomUUID();
            String name = "gtEarn" + id.toString().substring(0, 6);
            s.names.see(id, name);
            helper.assertTrue(run(helper, "chartercurrency earn " + name + " gt_result 3 r1") == 8,
                    "A full award did not return the 8 Valor paid");
            helper.assertTrue(run(helper, "chartercurrency earn " + name + " gt_result 3 r2") == 2,
                    "An award clipped by the daily cap did not return the 2 Valor paid");
            helper.assertTrue(run(helper, "chartercurrency earn " + name + " gt_result 3 r3") == 0,
                    "An award at the daily cap did not return 0");
            helper.assertTrue(run(helper, "chartercurrency earn nobodyEverSeen9 gt_result 3 r4") == 0,
                    "An unknown player did not return 0");
            helper.assertTrue(run(helper, "chartercurrency earn " + name + " no_such_source 3 r5") == 0,
                    "An unknown source did not return 0");
        } finally {
            s.earn.setConfig(before);
        }
        helper.succeed();
    }
}
