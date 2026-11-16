package chartercurrency;

import chartercurrency.core.KingdomSource;
import chartercurrency.core.Treasury;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code /chartercurrency renown earn}: Renown earned outside the earn endpoint (warfare's Pay the Turnout) counts
 * toward lifetime, so {@code /renown top} ranks it. {@code renown add} counts too since 2026-11-16.
 */
public final class RenownEarnGameTest {

    private static final String KINGDOM = "org:43484152-5445-5200-0000-0000000002aa";

    private record One() implements KingdomSource {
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
            return KINGDOM.equals(kingdomId) ? "Award Hold" : kingdomId;
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(KINGDOM);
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
    public void anEarnCountsTowardLifetimeAndAnAddDoesNot(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        s.kingdoms.use(new One(), "gametest");
        try {
            long renown = s.treasury.renown(KINGDOM);
            long lifetime = s.treasury.renownLifetime(KINGDOM);

            helper.assertTrue(run(helper, "chartercurrency renown earn \"Award Hold\" 25 battle_turnout") == 1,
                    "An earn by quoted name was refused");
            helper.assertTrue(s.treasury.renown(KINGDOM) == renown + 25, "The earn did not add 25 Renown");
            helper.assertTrue(s.treasury.renownLifetime(KINGDOM) == lifetime + 25,
                    "The earn did not count toward lifetime Renown");
            Treasury.Entry last = s.treasury.ledger(KINGDOM, "renown").get(0);
            helper.assertTrue("earned".equals(last.kind) && "battle_turnout".equals(last.note),
                    "The ledger line is not earned with its source: " + last.kind + " " + last.note);

            helper.assertTrue(run(helper, "chartercurrency renown earn \"" + KINGDOM + "\" 5 assault_turnout") == 1,
                    "An earn by quoted id was refused");
            helper.assertTrue(run(helper, "chartercurrency renown earn \"" + KINGDOM + "\" 5") == -1,
                    "An earn with no source was accepted");
            helper.assertTrue(s.treasury.renownLifetime(KINGDOM) == lifetime + 30, "The id earn did not count");

            helper.assertTrue(run(helper, "chartercurrency renown add \"" + KINGDOM + "\" 10") == 1, "renown add was refused");
            helper.assertTrue(s.treasury.renown(KINGDOM) == renown + 40, "renown add did not add");
            // Owner, 2026-11-16: a staff add counts toward the ranking.
            helper.assertTrue(s.treasury.renownLifetime(KINGDOM) == lifetime + 40,
                    "renown add did not count toward lifetime");

            helper.assertTrue(run(helper, "chartercurrency renown earn nowhere 5 battle_turnout") == 0, "An unknown kingdom was credited");
            helper.assertTrue(run(helper, "chartercurrency renown earn \"" + KINGDOM + "\" 0 battle_turnout") == -1,
                    "An earn of 0 was accepted");
        } finally {
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }
}
