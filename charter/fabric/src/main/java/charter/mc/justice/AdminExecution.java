package charter.mc.justice;

import charter.contract.actions.AdminExecute;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.org.actions.SetRace;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The whole of an admin execution in one step: the race change if there is one, the death with items kept, the
 * frozen wait the method sets, and the announcement. The rules set the waits, so they are named here rather than typed.
 */
public final class AdminExecution {

    private static final long HOUR = 3_600_000L;

    /** How they go. The wait is the rules' time off, and {@code SERVED} is for someone who has already sat it out. */
    public enum Method {
        HANGING(HOUR), FIRE(4 * HOUR), BEHEADING(24 * HOUR), SERVED(0);

        public final long waitMillis;

        Method(long waitMillis) {
            this.waitMillis = waitMillis;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String label() {
            return Text.get("admin.execute.method." + id());
        }

        public static Optional<Method> of(String id) {
            return Arrays.stream(values()).filter(m -> m.id().equalsIgnoreCase(id)).findFirst();
        }

        public static List<String> ids() {
            return Arrays.stream(values()).map(Method::id).toList();
        }
    }

    private AdminExecution() {
    }

    /** The line everyone sees. A blank crime leaves the reason out. */
    public static String announcement(String player, String crime) {
        return crime == null || crime.isBlank() ? Text.get("execution.announce_plain", "player", player)
                : Text.get("execution.announce", "player", player, "crime", crime.strip());
    }

    /** Carries it out. Returns null when done, else why not; a refused race change stops it before anyone dies. */
    public static String run(String operator, PlayerId target, Method method, OrgId race, String crime) {
        CharterRuntime rt = CharterServer.runtime();
        MinecraftServer server = CharterServer.server();
        if (server == null || server.getPlayerList().getPlayer(target.value()) == null) {
            return Text.get("admin.execute.offline", "player", rt.describe.player(target));
        }
        Actor actor = new Actor.Admin(operator);
        if (race != null) {
            Outcome changed = rt.engine.run(actor, new SetRace(target, race));
            if (changed instanceof Outcome.Refused(Reason reason)) return Chat.reason(reason);
        }
        String text = crime == null ? "" : crime.strip();
        Outcome done = rt.engine.run(actor, new AdminExecute(target, method.waitMillis, text));
        if (done instanceof Outcome.Refused(Reason reason)) return Chat.reason(reason);
        server.getPlayerList().broadcastSystemMessage(
                Component.literal(announcement(rt.describe.player(target), text)).withStyle(ChatFormatting.RED), false);
        return null;
    }
}
