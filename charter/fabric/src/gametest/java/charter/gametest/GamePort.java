package charter.gametest;

import charter.api.PaymentPort;
import charter.id.OrgId;
import charter.mc.CharterRuntime;

import java.util.HashMap;
import java.util.Map;

/** An in-memory payment port for the gametests, installed on the live runtime's state on first use. */
final class GamePort implements PaymentPort {

    private final Map<String, Long> balances = new HashMap<>();
    private final Map<java.util.UUID, Long> wallets = new HashMap<>();

    static GamePort of(CharterRuntime rt) {
        if (rt.state.payment instanceof GamePort port) return port;
        GamePort port = new GamePort();
        rt.state.payment = port;
        return port;
    }

    long marks(OrgId org) {
        return balance(org.toString());
    }

    long wallet(charter.id.PlayerId player) {
        return wallets.getOrDefault(player.value(), 0L);
    }

    @Override
    public boolean paysPlayers() {
        return true;
    }

    /** Every player charge, credit and flush in order, as "charge reason", "credit reason" and "flush", for tests of order. */
    final java.util.List<String> events = new java.util.ArrayList<>();

    @Override
    public boolean creditPlayer(java.util.UUID player, long marks, String reason) {
        wallets.merge(player, marks, Long::sum);
        events.add("credit " + reason);
        return true;
    }

    @Override
    public void flush() {
        events.add("flush");
    }

    void fundWallet(charter.id.PlayerId player, long marks) {
        wallets.merge(player.value(), marks, Long::sum);
    }

    void bank(charter.id.PlayerId player, long marks) {
        wallets.put(player.value(), marks);
    }

    @Override
    public long balanceOfPlayer(java.util.UUID player) {
        return wallets.getOrDefault(player, 0L);
    }

    @Override
    public boolean chargePlayer(java.util.UUID player, long marks, String reason) {
        if (balanceOfPlayer(player) < marks) return false;
        wallets.merge(player, -marks, Long::sum);
        events.add("charge " + reason);
        return true;
    }

    void drain(OrgId org) {
        balances.remove(org.toString());
    }

    void fund(OrgId org, long marks) {
        balances.merge(org.toString(), marks, Long::sum);
    }

    @Override
    public long balance(String orgId) {
        return balances.getOrDefault(orgId, 0L);
    }

    @Override
    public boolean charge(String orgId, long marks, String reason) {
        if (balance(orgId) < marks) return false;
        balances.merge(orgId, -marks, Long::sum);
        return true;
    }

    @Override
    public void credit(String orgId, long marks, String reason) {
        balances.merge(orgId, marks, Long::sum);
    }
}
