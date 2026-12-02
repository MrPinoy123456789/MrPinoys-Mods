package charter.gametest;

import charter.mc.moderation.CommandLog;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** Every command a player types reaches the server log as one line; a private message's text does not. */
public final class CommandLogGameTest {

    /** Collects the Charter logger's lines while a test runs, beside the config's own appenders, which still write the log. */
    private static final class Lines extends AbstractAppender implements AutoCloseable {
        final List<String> seen = new CopyOnWriteArrayList<>();
        private final Logger logger = (Logger) LogManager.getLogger("charter");

        Lines() {
            super("command-log-test-" + System.nanoTime(), null, null, true, Property.EMPTY_ARRAY);
            start();
            logger.get().addAppender(this, null, null);
        }

        @Override
        public void append(LogEvent event) {
            if ("charter".equals(event.getLoggerName())) seen.add(event.getMessage().getFormattedMessage());
        }

        List<String> of(ServerPlayer player) {
            String tag = CommandLog.PREFIX + player.getPlainTextName() + " (" + player.getUUID() + ")";
            return seen.stream().filter(line -> line.startsWith(tag)).toList();
        }

        @Override
        public void close() {
            logger.get().removeAppender(getName());
            stop();
        }
    }

    private static void run(ServerPlayer player, String command) {
        player.level().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
    }

    private static String where(ServerPlayer p) {
        return CommandLog.PREFIX + p.getPlainTextName() + " (" + p.getUUID() + ") at " + p.getBlockX() + " " + p.getBlockY()
                + " " + p.getBlockZ() + " in " + p.level().dimension().identifier() + ": ";
    }

    @GameTest
    public void aPlayersSpawnAndMessageAreLoggedWithTheTextHidden(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try (Lines lines = new Lines()) {
            run(player, "/spawn");
            run(player, "msg " + player.getPlainTextName() + " meet at the gate");
            List<String> want = List.of(where(player) + "/spawn",
                    where(player) + "/msg " + player.getPlainTextName() + " " + CommandLog.HIDDEN);
            helper.assertTrue(lines.of(player).equals(want), "Expected " + want + ", got " + lines.of(player));
            helper.assertTrue(lines.seen.stream().noneMatch(line -> line.contains("meet at the gate")), "The message text was logged");
        }
        helper.succeed();
    }

    @GameTest
    public void anOperatorsCommandIsLogged(GameTestHelper helper) {
        ServerPlayer op = helper.makeMockServerPlayerInLevel();
        var players = op.level().getServer().getPlayerList();
        players.op(op.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
        try (Lines lines = new Lines()) {
            run(op, "minecraft:gamemode creative");
            List<String> want = List.of(where(op) + "/minecraft:gamemode creative");
            helper.assertTrue(lines.of(op).equals(want), "Expected " + want + ", got " + lines.of(op));
        } finally {
            players.deop(op.nameAndId());
        }
        helper.succeed();
    }

    @GameTest
    public void theConsoleIsNotLogged(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        String marker = "commandlogconsole" + System.nanoTime();
        try (Lines lines = new Lines()) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "say " + marker);
            helper.assertTrue(lines.seen.stream().noneMatch(line -> line.startsWith(CommandLog.PREFIX) && line.contains(marker)),
                    "A console command was logged");
        }
        helper.succeed();
    }
}
