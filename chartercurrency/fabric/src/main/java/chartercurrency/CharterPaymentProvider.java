package chartercurrency;

import chartercurrency.core.Analytics;
import charter.api.KingdomView;
import charter.api.PaymentPort;
import charter.api.PaymentProvider;

/**
 * What Charter finds under the Fabric entrypoint key {@code charter:payment}.
 *
 * <p>Charter owns the rights (who may spend, how much without a vote); this mod owns the
 * money. Every organization's balance is its treasury in Marks, so a Charter charge and
 * a member's {@code /treasury deposit} move the same number. Charter looks the provider
 * up itself, so this class is only loaded on a server that has Charter, and a server
 * without Charter never touches {@code charter.api}.
 */
public final class CharterPaymentProvider implements PaymentProvider {

    private final PaymentPort port = new PaymentPort() {
        @Override
        public long balance(String orgId) {
            Services s = Services.current;
            return s == null ? 0L : s.treasury.balance(orgId);
        }

        @Override
        public boolean charge(String orgId, long marks, String reason) {
            Services s = Services.current;
            if (s == null || marks <= 0) return false;
            boolean ok = s.treasury.charge(orgId, marks, "charter", "Charter", reason);
            if (ok) s.log.tx("Charter charged " + marks + " Marks to the " + chartercurrency.core.KingdomNames.traced(s.kingdoms.source(), orgId) + " treasury: " + reason,
                    Analytics.Event.of(Analytics.CHARTER_CHARGE).kingdom(orgId).currency(Analytics.COIN)
                            .amount(marks).balanceAfter(s.treasury.balance(orgId))
                            .put("from", "treasury").put("reason", reason));
            return ok;
        }

        @Override
        public void credit(String orgId, long marks, String reason) {
            Services s = Services.current;
            if (s == null || marks <= 0) return;
            if (s.treasury.credit(orgId, marks, "charter", "Charter", reason)) {
                s.log.tx("Charter credited " + marks + " Marks to the " + chartercurrency.core.KingdomNames.traced(s.kingdoms.source(), orgId) + " treasury: " + reason,
                        Analytics.Event.of(Analytics.CHARTER_CREDIT).kingdom(orgId).currency(Analytics.COIN)
                                .amount(marks).balanceAfter(s.treasury.balance(orgId))
                                .put("to", "treasury").put("reason", reason));
            }
        }

        /** A player's own wallet is their bank coin balance. */
        @Override
        public long balanceOfPlayer(java.util.UUID player) {
            Services s = Services.current;
            return s == null || player == null ? 0L : s.economy.getBalance(player, s.coin());
        }

        @Override
        public boolean chargePlayer(java.util.UUID player, long marks, String reason) {
            Services s = Services.current;
            if (s == null || player == null || marks <= 0) return false;
            boolean ok = s.economy.withdraw(player, s.coin(), marks).ok();
            if (ok) s.log.tx("Charter charged " + marks + " Marks to the wallet of " + s.names.nameOf(player) + " (" + player + "): " + reason,
                    Analytics.Event.of(Analytics.CHARTER_CHARGE).player(player, s.names.nameOf(player))
                            .currency(Analytics.COIN).amount(marks)
                            .balanceAfter(s.economy.getBalance(player, s.coin()))
                            .put("from", "wallet").put("reason", reason));
            return ok;
        }

        @Override
        public boolean paysPlayers() {
            return true;
        }

        /** Mercenary Guild pay: into the bank balance, so it reaches a player who is offline. */
        @Override
        public boolean creditPlayer(java.util.UUID player, long marks, String reason) {
            Services s = Services.current;
            if (s == null || player == null || marks <= 0) return false;
            boolean ok = s.economy.deposit(player, s.coin(), marks).ok();
            if (ok) s.log.tx("Charter credited " + marks + " Marks to the wallet of " + s.names.nameOf(player) + " (" + player + "): " + reason,
                    Analytics.Event.of(Analytics.CHARTER_CREDIT).player(player, s.names.nameOf(player))
                            .currency(Analytics.COIN).amount(marks)
                            .balanceAfter(s.economy.getBalance(player, s.coin()))
                            .put("to", "wallet").put("reason", reason));
            return ok;
        }

        @Override
        public void flush() {
            Services s = Services.current;
            if (s != null) s.flushMoney.run();
        }

        /** Writes now; true only when balances, treasuries and player records really reached disk. */
        @Override
        public boolean flushOk() {
            Services s = Services.current;
            return s != null && s.flushMoneyOk.getAsBoolean();
        }

        // ---- reads for Charter's Discord bot (owner, 2026-11-12). Nothing here writes. ----

        @Override
        public java.util.OptionalLong valorOfPlayer(java.util.UUID player) {
            Services s = Services.current;
            if (s == null || player == null) return java.util.OptionalLong.empty();
            return s.currencies.byId("valor").map(v -> java.util.OptionalLong.of(s.economy.getBalance(player, v)))
                    .orElse(java.util.OptionalLong.empty());
        }

        @Override
        public java.util.OptionalLong renownOf(String orgId) {
            Services s = Services.current;
            if (s == null || orgId == null || orgId.isBlank()) return java.util.OptionalLong.empty();
            return java.util.OptionalLong.of(s.treasury.renown(orgId));
        }

        @Override
        public java.util.OptionalLong renownLifetimeOf(String orgId) {
            Services s = Services.current;
            if (s == null || orgId == null || orgId.isBlank()) return java.util.OptionalLong.empty();
            return java.util.OptionalLong.of(s.treasury.renownLifetime(orgId));
        }

        @Override
        public java.util.concurrent.CompletableFuture<java.util.List<java.util.Map<String, Object>>> paymentsOfPlayer(
                java.util.UUID player, int limit) {
            Services s = Services.current;
            if (s == null || player == null || s.analytics == null) {
                return java.util.concurrent.CompletableFuture.completedFuture(java.util.List.of());
            }
            return PaymentLookup.lookup(s.analytics.directory(), java.time.LocalDate.ofEpochDay(s.settings.today()),
                    player, limit).thenApply(lines -> lines.stream().map(chartercurrency.core.PaymentHistory.Line::toMap).toList());
        }
    };

    @Override
    public PaymentPort port() {
        return port;
    }

    /** Charter's coin buttons on Bedrock wear the Sovereign while coins wear their looks. */
    @Override
    public String coinIcon() {
        return CoinStacks.formIcon("gold");
    }

    @Override
    public void bind(KingdomView view) {
        Services s = Services.current;
        if (s == null) {
            CharterCurrencyMod.LOG.warn("Charter bound its kingdom view before Charter Currency was ready");
            return;
        }
        s.kingdoms.use(new CharterKingdomSource(view), "Charter");
        CharterCurrencyMod.LOG.info("Kingdoms, members and Lords now come from Charter "
                + "(kingdoms.json is ignored)");
    }
}
