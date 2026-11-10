package chartercurrency;

import chartercurrency.core.KingdomSource;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Operators see and type kingdom names, never Charter's {@code org:} codes (owner, 2026-11-10): tab suggestions, replies
 * and log lines all name the kingdom, the log keeps the id in brackets, and a name with a space works quoted.
 */
public final class KingdomNamesGameTest {

    private static final String FAELORIA = "org:43484152-5445-5200-0000-0000000001aa";
    private static final String FAE_LORIA = "org:43484152-5445-5200-0000-0000000001bb";

    /** Two kingdoms named the way Charter names them, one with a space. */
    private static final class Named implements KingdomSource {
        final Map<String, String> names = new LinkedHashMap<>(Map.of(FAELORIA, "Faeloria", FAE_LORIA, "Fae Loria"));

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
            return names.getOrDefault(kingdomId, kingdomId);
        }

        @Override
        public Collection<String> kingdomIds() {
            return names.keySet();
        }
    }

    /** The console, with every line it is told kept for the checks. */
    private record Console(CommandSourceStack stack, List<String> lines) {
    }

    private static Console console(GameTestHelper helper) {
        List<String> lines = new ArrayList<>();
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                lines.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        return new Console(helper.getLevel().getServer().createCommandSourceStack().withSource(sink), lines);
    }

    private static int run(GameTestHelper helper, Console console, String command) {
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, console.stack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            console.lines().add("SYNTAX: " + e.getMessage());
            return -1;
        }
    }

    private static List<String> suggestions(GameTestHelper helper, String typed) {
        CommandDispatcher<CommandSourceStack> d = helper.getLevel().getServer().getCommands().getDispatcher();
        var parse = d.parse(typed, console(helper).stack());
        return d.getCompletionSuggestions(parse).join().getList().stream().map(Suggestion::getText).toList();
    }

    private static String lastLogLine() throws java.io.IOException {
        Path log = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency").resolve("transactions.log");
        List<String> all = Files.readAllLines(log);
        return all.isEmpty() ? "" : all.get(all.size() - 1);
    }

    @GameTest
    public void operatorsSeeKingdomNamesNotCodes(GameTestHelper helper) throws Exception {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        s.kingdoms.use(new Named(), "gametest");
        long before = s.treasury.balance(FAE_LORIA);
        try {
            // Tab suggestions for every kingdom argument are names, quoted when they hold a space.
            for (String typed : List.of("chartercurrency treasury add ", "chartercurrency treasury remove ",
                    "chartercurrency treasury pay ", "chartercurrency treasury give ", "chartercurrency bank forget ",
                    "chartercurrency renown add ", "treasury ")) {
                List<String> offered = suggestions(helper, typed);
                helper.assertTrue(offered.contains("Faeloria") && offered.contains("\"Fae Loria\""),
                        "'" + typed + "' does not offer the names: " + offered);
                helper.assertTrue(offered.stream().noneMatch(o -> o.contains("org:")),
                        "'" + typed + "' offers an org code: " + offered);
            }
            helper.assertTrue(suggestions(helper, "chartercurrency renown add ").contains("Commons"),
                    "renown add does not offer the Commons");
            List<String> partial = suggestions(helper, "chartercurrency treasury add fae");
            helper.assertTrue(partial.contains("Faeloria") && partial.contains("\"Fae Loria\""),
                    "a typed start does not find both names: " + partial);

            // A quoted name with a space works, and the reply and the log name the kingdom.
            Console c = console(helper);
            helper.assertTrue(run(helper, c, "chartercurrency treasury add \"Fae Loria\" 2") == 1,
                    "treasury add with a quoted name failed: " + c.lines());
            helper.assertTrue(s.treasury.balance(FAE_LORIA) == before + 2 * 64, "the treasury did not get 2 Sovereigns");
            String reply = String.join(" | ", c.lines());
            helper.assertTrue(reply.contains("to Fae Loria") && !reply.contains("org:"), "the reply shows a code: " + reply);
            String logged = lastLogLine();
            helper.assertTrue(logged.contains("Fae Loria (" + FAE_LORIA + ")"),
                    "the log line does not name the kingdom with its id: " + logged);

            // The id still works, for anyone tracing a log line back.
            Console byId = console(helper);
            helper.assertTrue(run(helper, byId, "chartercurrency treasury remove \"" + FAE_LORIA + "\" 2") == 1,
                    "treasury remove by id failed: " + byId.lines());
            helper.assertTrue(String.join(" ", byId.lines()).contains("from Fae Loria"),
                    "a reply to a command typed with the id shows the code: " + byId.lines());

            // The ledger takes a name with a space, with no quotes, and titles it by name.
            Console ledger = console(helper);
            helper.assertTrue(run(helper, ledger, "treasury ledger Fae Loria") == 1, "the ledger refused the name: " + ledger.lines());
            helper.assertTrue(ledger.lines().stream().anyMatch(l -> l.contains("FAE LORIA LEDGER")),
                    "the ledger is not titled by name: " + ledger.lines());

            // Stats name every kingdom.
            s.treasury.credit(FAELORIA, 64, "admin_add", "gametest", "");
            Console stats = console(helper);
            run(helper, stats, "chartercurrency stats");
            String said = String.join(" | ", stats.lines());
            helper.assertTrue(said.contains("Faeloria:") && !said.contains(FAELORIA), "stats show a code: " + said);
            s.treasury.charge(FAELORIA, 64, "admin_remove", "gametest", "");
            helper.assertTrue(s.treasury.balance(FAE_LORIA) == before, "the gametest left coin in the treasury");
        } finally {
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }
}
