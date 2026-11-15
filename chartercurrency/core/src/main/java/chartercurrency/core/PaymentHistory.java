package chartercurrency.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * One player's coin payments, read back from the analytics event lines ({@link Analytics}): what came in and what
 * went out, with the other party. Pure: the fabric side reads the files and hands each parsed line here.
 *
 * <p>Counted, from the player's side: {@code /pay} both ways, a treasury paying or giving to them, staff adding,
 * removing or fining, another mod's charge or credit (Fortune), and Charter charging or paying their wallet.
 * Deposits, withdrawals, the Mint and the shop move a player's own coin and are not payments.
 */
public final class PaymentHistory {

    private PaymentHistory() {}

    public static final String IN = "in";
    public static final String OUT = "out";

    /**
     * One payment as the player saw it.
     *
     * @param at        epoch millis
     * @param direction {@link #IN} or {@link #OUT}
     * @param kind      {@code pay}, {@code treasury_pay}, {@code treasury_give}, {@code admin}, {@code fine},
     *                  {@code external} or {@code charter}
     * @param other     the other party as the line names them: a player's name, an org id for a treasury, a staff
     *                  name, or a reason
     * @param otherId   the other player's UUID or the org id; null when there is none
     * @param marks     always above 0 (64 Marks to a Gold Sovereign)
     * @param reason    the reason another mod or Charter gave; null for none
     */
    public record Line(long at, String direction, String kind, String other, String otherId, long marks,
                       String reason) {

        /** The line as the port hands it to Charter: JDK types only. */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", at);
            m.put("direction", direction);
            m.put("kind", kind);
            m.put("other", other);
            m.put("otherId", otherId);
            m.put("marks", marks);
            m.put("reason", reason);
            return m;
        }
    }

    /** The payment an event line is for this player, or empty when it is not a coin payment of theirs. */
    public static Optional<Line> lineFor(Map<String, Object> event, String playerId) {
        if (event == null || playerId == null) return Optional.empty();
        if (!Analytics.COIN.equals(text(event.get("currency")))) return Optional.empty();
        String type = text(event.get("type"));
        long at = Analytics.number(event.get("ts"));
        long amount = Analytics.number(event.get("amount"));
        String player = text(event.get("player"));
        boolean mine = playerId.equalsIgnoreCase(player == null ? "" : player);
        if (type == null) return Optional.empty();
        return switch (type) {
            case Analytics.PAY -> {
                String to = text(event.get("to"));
                if (mine) yield line(at, OUT, "pay", text(event.get("toName")), to, amount, null);
                if (playerId.equalsIgnoreCase(to == null ? "" : to)) {
                    yield line(at, IN, "pay", text(event.get("name")), player, amount, null);
                }
                yield Optional.empty();
            }
            case Analytics.TREASURY_PAY, Analytics.TREASURY_GIVE -> {
                if (!mine) yield Optional.empty();
                String org = text(event.get("kingdom"));
                yield line(at, IN, type, org, org, amount, by(event));
            }
            case Analytics.ADMIN_BALANCE -> {
                if (!mine) yield Optional.empty();
                long delta = Analytics.number(event.get("delta"));
                if ("fine".equals(text(event.get("op")))) {
                    String to = text(event.get("to"));
                    yield line(at, OUT, "fine", text(event.get("by")), "destroyed".equals(to) ? null : to,
                            Math.abs(delta), null);
                }
                yield line(at, delta >= 0 ? IN : OUT, "admin", text(event.get("by")), null, Math.abs(delta), null);
            }
            case Analytics.EXTERNAL_CHARGE, Analytics.EXTERNAL_CREDIT -> {
                if (!mine) yield Optional.empty();
                String reason = text(event.get("reason"));
                yield line(at, Analytics.EXTERNAL_CREDIT.equals(type) ? IN : OUT, "external", reason, null, amount,
                        reason);
            }
            case Analytics.INCOME -> {
                if (!mine) yield Optional.empty();
                String source = text(event.get("source"));
                yield line(at, IN, "external", source, null, amount, source);
            }
            case Analytics.CHARTER_CHARGE, Analytics.CHARTER_CREDIT -> {
                if (!mine) yield Optional.empty();
                boolean credit = Analytics.CHARTER_CREDIT.equals(type);
                // A treasury's own Charter lines carry no player; a wallet's do.
                if (!(credit ? "wallet".equals(text(event.get("to"))) : "wallet".equals(text(event.get("from"))))) {
                    yield Optional.empty();
                }
                yield line(at, credit ? IN : OUT, "charter", "Charter", null, amount, text(event.get("reason")));
            }
            default -> Optional.empty();
        };
    }

    private static Optional<Line> line(long at, String direction, String kind, String other, String otherId,
                                       long marks, String reason) {
        if (marks <= 0) return Optional.empty();
        return Optional.of(new Line(at, direction, kind, other == null ? "?" : other, otherId, marks, reason));
    }

    private static String by(Map<String, Object> event) {
        String by = text(event.get("by"));
        return by == null ? null : "by " + by;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
