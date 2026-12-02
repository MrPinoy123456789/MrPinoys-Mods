package chartercurrency.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The testing requirements from all three specs, as far as they can be checked
 * without Minecraft running -- which is nearly all of them, because the inventory
 * rules are arithmetic in {@link Wallet} and the purchase transaction takes delivery
 * as a callback.
 *
 * <p>A plain {@code main()} rather than JUnit: no test framework on the classpath, no
 * network needed to resolve one, runs anywhere a JDK exists.
 *
 * <pre>
 *   javac -d /tmp/out $(find core/src -name '*.java')
 *   java -cp /tmp/out chartercurrency.core.EconomyTest
 * </pre>
 */
public final class EconomyTest {

    private static int passed = 0;
    private static final List<String> failures = new ArrayList<>();

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID JAMIE = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    private static final UUID TAYLOR = UUID.fromString("00000000-0000-0000-0000-0000000000a4");

    /**
     * The fork's generic two-currency tests keep running against an ordinary payable,
     * withdrawable second currency (GEM), because Valor is deliberately not payable.
     * Coin is the real coin; the shipped registry (coin + valor) is tested separately.
     */
    private static final Currency COIN = CurrencyRegistry.COIN;
    private static final Currency VALOR = CurrencyRegistry.VALOR;
    private static final Currency GEM = Currency.of("gem", "Gem", "gem", "gems",
            "minecraft:diamond", "gems", "dia");
    private static final CurrencyRegistry REGISTRY = testRegistry();

    private static CurrencyRegistry testRegistry() {
        CurrencyRegistry r = new CurrencyRegistry();
        r.register(COIN);
        r.register(GEM);
        return r;
    }

    /** Names used for the leaderboard tie-break. */
    private static final Map<UUID, String> NAMES = new HashMap<>();
    static {
        NAMES.put(ALEX, "Alex");
        NAMES.put(STEVE, "Steve");
        NAMES.put(JAMIE, "Jamie");
        NAMES.put(TAYLOR, "Taylor");
    }

    public static void main(String[] args) {
        currencyRegistry();
        depositing();
        withdrawal();
        payments();
        multiCurrencyIndependence();
        compoundPrices();
        adminOps();
        persistence();
        security();
        denominations();
        kingdomSource();
        kingdomNames();
        mintPlanner();
        mintTax();
        banks();
        treasury();
        earnMerge();
        earnRules();
        renownRules();
        renownCatalogue();
        earnConcurrency();
        valor();
        inventoryMath();
        formatting();
        shopCatalog();
        shopStarter();
        purchasing();
        commandListings();
        pledges();
        leaderboards();
        leaderboardMultiCurrency();
        analytics();
        paymentHistory();
        kingdomOrders();
        spawnBuyer();
        serverRounds();
        happyHour();
        lifetimeValor();
        votes();
        marketBook();
        statsBoard();
        kingdomTitles();
        dungeonIncome();
        playerTextInSovereigns();
        typedAmounts();
        casino();

        System.out.println();
        for (String f : failures) System.out.println("FAIL  " + f);
        System.out.printf("%n%d passed, %d failed%n", passed, failures.size());
        if (!failures.isEmpty()) System.exit(1);
    }

    // ---- banks ----------------------------------------------------------------

    private static void banks() {
        section("Banks");
        java.util.Optional<String> red = java.util.Optional.of("org:red");
        java.util.Optional<String> blue = java.util.Optional.of("org:blue");
        java.util.Optional<String> none = java.util.Optional.empty();
        Banks banks = new Banks();

        check("a Lord places a Bank on their own land",
                banks.check(false, red, true, true, red).equals(new Banks.Placement(Banks.Refusal.NONE, red)));
        check("a member who is not a Lord is refused",
                banks.check(false, red, false, true, red).refusal() == Banks.Refusal.NOT_A_LORD);
        check("a player in no kingdom is refused",
                banks.check(false, none, false, true, red).refusal() == Banks.Refusal.NO_KINGDOM);
        check("a Lord on another kingdom's land is refused",
                banks.check(false, red, true, true, blue).refusal() == Banks.Refusal.NOT_YOUR_LAND);
        check("a Lord on nobody's land is refused",
                banks.check(false, red, true, true, none).refusal() == Banks.Refusal.NOT_YOUR_LAND);
        check("without land records only an operator places one",
                banks.check(false, red, true, false, none).refusal() == Banks.Refusal.NO_LAND
                        && banks.check(true, red, false, false, none).allowed());
        check("an operator's Bank belongs to whoever holds the land",
                banks.check(true, red, false, true, blue).kingdom().equals(blue));

        String site = Banks.key("minecraft:overworld", -3, 64, 40);
        check("a placed Bank is recorded", banks.add(site, red) && banks.isBank(site));
        check("one Bank per kingdom",
                banks.check(false, red, true, true, red).refusal() == Banks.Refusal.ALREADY_HAS_ONE);
        check("an operator is held to one per kingdom too",
                banks.check(true, red, false, true, red).refusal() == Banks.Refusal.ALREADY_HAS_ONE);
        check("another kingdom may still place theirs", banks.check(false, blue, true, true, blue).allowed());
        check("Banks on nobody's land are not limited",
                banks.add(Banks.key("minecraft:overworld", 500, 70, 500), none)
                        && banks.check(true, none, false, true, none).allowed());
        check("a Bank knows its kingdom", banks.kingdomOf(site).equals(red) && banks.siteOf("org:red").equals(java.util.Optional.of(site)));
        check("its chunk is found, negative coordinates included",
                banks.inChunk("minecraft:overworld", -1, 2) && !banks.inChunk("minecraft:overworld", 0, 2)
                        && !banks.inChunk("minecraft:the_nether", -1, 2));
        check("a removed Bank frees the kingdom's slot",
                banks.remove(site) && banks.check(false, red, true, true, red).allowed()
                        && !banks.inChunk("minecraft:overworld", -1, 2));
        check("stored sites load back",
                new Banks(java.util.Map.of(site, "org:red")).kingdomOf(site).equals(red));

        // The menu's treasury Take buttons: shown to ops, and to whoever the spending governor says may spend that much.
        KingdomSource lordOnly = new KingdomSource() {
            public java.util.Optional<String> kingdomOf(UUID player) { return red; }
            public java.util.Optional<UUID> lordOf(String id) { return java.util.Optional.of(STEVE); }
            public String displayName(String id) { return id; }
            public java.util.Collection<String> kingdomIds() { return java.util.List.of("org:red"); }
        };
        check("menu: the Lord sees Take, with no limit by default",
                Banks.showsTreasuryTake(lordOnly, "org:red", STEVE, false, 6400));
        check("menu: a member does not", !Banks.showsTreasuryTake(lordOnly, "org:red", ALEX, false, 64));
        check("menu: an op always does", Banks.showsTreasuryTake(lordOnly, "org:red", ALEX, true, 64));
        check("menu: nothing for a zero amount, a missing kingdom or a missing player",
                !Banks.showsTreasuryTake(lordOnly, "org:red", STEVE, true, 0)
                        && !Banks.showsTreasuryTake(lordOnly, null, STEVE, false, 64)
                        && !Banks.showsTreasuryTake(lordOnly, "org:red", null, false, 64)
                        && !Banks.showsTreasuryTake(null, "org:red", STEVE, false, 64));
        // Review 2026-11-08, H1: Charter's /charter vault withdraw is typed in Sovereigns. "Take 1" sent the Marks (64),
        // which Charter read as 64 Sovereigns.
        check("menu: Take 1 Sovereign through Charter asks for 1 Sovereign, not 64",
                "charter vault withdraw 1".equals(Banks.treasuryTakeCommand(true, 1, "gold", 64)));
        check("menu: Take 100 Sovereigns through Charter asks for 100",
                "charter vault withdraw 100".equals(Banks.treasuryTakeCommand(true, 100, "gold", 64)));
        check("menu: this mod's own door still takes the count and the coin",
                "treasury withdraw 10 gold".equals(Banks.treasuryTakeCommand(false, 10, "gold", 64)));
        check("menu: no Charter button for an amount that is not whole Sovereigns",
                Banks.treasuryTakeCommand(true, 3, "silver", 8) == null
                        && "charter vault withdraw 1".equals(Banks.treasuryTakeCommand(true, 8, "silver", 8)));
        KingdomSource granted = new KingdomSource() {
            public java.util.Optional<String> kingdomOf(UUID player) { return red; }
            public java.util.Optional<UUID> lordOf(String id) { return java.util.Optional.of(STEVE); }
            public String displayName(String id) { return id; }
            public java.util.Collection<String> kingdomIds() { return java.util.List.of("org:red"); }
            public boolean governsSpending() { return true; }
            public boolean maySpend(String id, UUID player, long marks) { return player.equals(ALEX) && marks <= 640; }
        };
        check("menu: a governor that knows grants decides, limit included",
                Banks.showsTreasuryTake(granted, "org:red", ALEX, false, 640)
                        && !Banks.showsTreasuryTake(granted, "org:red", ALEX, false, 641)
                        && !Banks.showsTreasuryTake(granted, "org:red", STEVE, false, 64));
        check("menu: the default maySpend follows the spend limit",
                lordOnly.maySpend("org:red", STEVE, Long.MAX_VALUE) && !lordOnly.maySpend("org:red", ALEX, 1)
                        && !lordOnly.maySpend("org:red", STEVE, 0));
        check("menu: the Give and Take presets are in Sovereigns, small to large",
                java.util.Arrays.equals(Banks.TREASURY_GIVES, new int[]{1, 10})
                        && java.util.Arrays.equals(Banks.TREASURY_TAKES, new int[]{1, 10, 100}));
    }

    // ---- currency registry --------------------------------------------------

    private static void currencyRegistry() {
        section("Currency registry");

        check("resolves canonical id", REGISTRY.resolve("coin").orElseThrow().equals(COIN));
        check("resolves alias", REGISTRY.resolve("coins").orElseThrow().equals(COIN));
        check("resolves case-insensitively", REGISTRY.resolve("COIN").orElseThrow().equals(COIN));
        check("resolves plural alias", REGISTRY.resolve("gems").orElseThrow().equals(GEM));
        check("unknown currency is empty", REGISTRY.resolve("emeralds").isEmpty());
        check("blank is empty", REGISTRY.resolve("  ").isEmpty());
        check("null is empty", REGISTRY.resolve(null).isEmpty());
        check("both currencies registered", REGISTRY.all().size() == 2);
        check("coin is listed first", REGISTRY.all().iterator().next().equals(COIN));
        check("a plain currency maps to its item", GEM.itemId().equals("minecraft:diamond"));
        check("coin has no single item, it has denominations",
                COIN.itemId() == null && COIN.denominations().size() == 3);

        check("singular wording", GEM.describe(1).equals("1 gem"));
        check("plural wording", GEM.describe(37).equals("37 gems"));
        check("plural wording groups digits", GEM.describe(12481).equals("12,481 gems"));

        // An alias claimed by two currencies would make /pay ambiguous, so it is fatal.
        CurrencyRegistry clashing = new CurrencyRegistry();
        clashing.register(COIN);
        boolean rejected = false;
        try {
            clashing.register(Currency.of("granite", "Granite", "granite", "granite",
                    "minecraft:granite", "coin"));
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("clashing alias is rejected at registration", rejected);

        // Denomination words are aliases too: a currency may not steal "crowns".
        boolean denomRejected = false;
        try {
            clashing.register(Currency.of("crownland", "Crownland", "crown", "crowns",
                    "minecraft:granite", "crowns"));
        } catch (IllegalArgumentException e) {
            denomRejected = true;
        }
        check("clashing denomination alias is rejected at registration", denomRejected);
    }

    // ---- depositing ---------------------------------------------------------

    private static void depositing() {
        section("Depositing");
        EconomyService e = fresh();

        check("deposit exact amount", e.deposit(ALEX, COIN, 500).ok());
        check("balance reflects deposit", e.getBalance(ALEX, COIN) == 500);

        e.deposit(ALEX, COIN, 1_842);
        check("deposits accumulate", e.getBalance(ALEX, COIN) == 2_342);

        check("deposit zero rejected",
                e.deposit(ALEX, COIN, 0).status() == TxStatus.INVALID_AMOUNT);
        check("deposit negative rejected",
                e.deposit(ALEX, COIN, -500).status() == TxStatus.INVALID_AMOUNT);
        check("rejected deposits do not move the balance", e.getBalance(ALEX, COIN) == 2_342);
        check("null currency rejected",
                e.deposit(ALEX, null, 100).status() == TxStatus.UNKNOWN_CURRENCY);

        EconomyService brim = fresh();
        brim.set(ALEX, COIN, Long.MAX_VALUE - 10);
        check("overflow rejected rather than wrapping negative",
                brim.deposit(ALEX, COIN, 100).status() == TxStatus.OVERFLOW);
        check("rejected overflow leaves the balance intact",
                brim.getBalance(ALEX, COIN) == Long.MAX_VALUE - 10);
        check("a deposit that exactly fills the range still works",
                brim.deposit(ALEX, COIN, 10).ok()
                        && brim.getBalance(ALEX, COIN) == Long.MAX_VALUE);
    }

    // ---- withdrawal ---------------------------------------------------------

    private static void withdrawal() {
        section("Withdrawal");
        EconomyService e = fresh();
        e.deposit(ALEX, COIN, 1_000);

        check("withdraw part of balance", e.withdraw(ALEX, COIN, 400).ok());
        check("balance reduced", e.getBalance(ALEX, COIN) == 600);
        check("withdraw exact balance", e.withdraw(ALEX, COIN, 600).ok());
        check("balance now zero", e.getBalance(ALEX, COIN) == 0);

        check("withdraw more than balance rejected",
                e.withdraw(ALEX, COIN, 1).status() == TxStatus.INSUFFICIENT_FUNDS);
        check("withdraw zero rejected",
                e.withdraw(ALEX, COIN, 0).status() == TxStatus.INVALID_AMOUNT);
        check("withdraw negative rejected",
                e.withdraw(ALEX, COIN, -50).status() == TxStatus.INVALID_AMOUNT);

        e.deposit(STEVE, COIN, 100);
        e.withdraw(STEVE, COIN, 500);
        check("failed withdrawal leaves balance untouched", e.getBalance(STEVE, COIN) == 100);
        check("failed withdrawal reports current balance",
                e.withdraw(STEVE, COIN, 500).actorBalance() == 100);
    }

    // ---- payments -----------------------------------------------------------

    private static void payments() {
        section("Payments");
        EconomyService e = fresh();
        e.deposit(ALEX, COIN, 5_000);
        e.deposit(STEVE, COIN, 2_250);

        TxResult r = e.transfer(ALEX, STEVE, COIN, 500);
        check("successful payment", r.ok());
        check("sender debited", e.getBalance(ALEX, COIN) == 4_500);
        check("recipient credited", e.getBalance(STEVE, COIN) == 2_750);
        check("result carries sender balance", r.actorBalance() == 4_500);
        check("result carries recipient balance", r.targetBalance() == 2_750);
        check("result carries the currency", r.currency().equals(COIN));

        check("insufficient funds rejected",
                e.transfer(ALEX, STEVE, COIN, 999_999).status() == TxStatus.INSUFFICIENT_FUNDS);
        check("failed payment moves nothing",
                e.getBalance(ALEX, COIN) == 4_500 && e.getBalance(STEVE, COIN) == 2_750);

        check("self payment rejected",
                e.transfer(ALEX, ALEX, COIN, 100).status() == TxStatus.SELF_TRANSFER);
        check("self payment does not double money", e.getBalance(ALEX, COIN) == 4_500);

        check("zero payment rejected",
                e.transfer(ALEX, STEVE, COIN, 0).status() == TxStatus.INVALID_AMOUNT);
        check("negative payment rejected",
                e.transfer(ALEX, STEVE, COIN, -100).status() == TxStatus.INVALID_AMOUNT);
        check("negative payment cannot drain the recipient",
                e.getBalance(STEVE, COIN) == 2_750);

        // Offline recipients are not special: an account is a UUID and some numbers.
        check("payment to an account never seen before",
                e.transfer(ALEX, JAMIE, COIN, 250).ok());
        check("previously unknown recipient credited", e.getBalance(JAMIE, COIN) == 250);
        check("null recipient rejected",
                e.transfer(ALEX, null, COIN, 100).status() == TxStatus.INVALID_AMOUNT);

        long before = e.totalSupply(COIN);
        e.transfer(ALEX, STEVE, COIN, 1_000);
        check("transfer conserves total supply", e.totalSupply(COIN) == before);
    }

    // ---- multi-currency independence ---------------------------------------

    private static void multiCurrencyIndependence() {
        section("Multi-currency independence");
        EconomyService e = fresh();
        e.set(ALEX, COIN, 12_480);
        e.set(ALEX, GEM, 37);

        check("both balances held at once",
                e.getBalance(ALEX, COIN) == 12_480 && e.getBalance(ALEX, GEM) == 37);

        e.deposit(ALEX, COIN, 1_000);
        check("depositing cobblestone leaves diamonds alone", e.getBalance(ALEX, GEM) == 37);
        e.deposit(ALEX, GEM, 3);
        check("depositing diamonds leaves cobblestone alone",
                e.getBalance(ALEX, COIN) == 13_480);

        e.withdraw(ALEX, COIN, 480);
        check("withdrawing cobblestone leaves diamonds alone", e.getBalance(ALEX, GEM) == 40);
        e.withdraw(ALEX, GEM, 10);
        check("withdrawing diamonds leaves cobblestone alone",
                e.getBalance(ALEX, COIN) == 13_000);

        e.set(STEVE, COIN, 100);
        e.set(STEVE, GEM, 5);
        e.transfer(ALEX, STEVE, COIN, 500);
        check("paying cobblestone leaves the sender's diamonds alone",
                e.getBalance(ALEX, GEM) == 30);
        check("paying cobblestone leaves the recipient's diamonds alone",
                e.getBalance(STEVE, GEM) == 5);

        e.transfer(ALEX, STEVE, GEM, 2);
        check("paying diamonds leaves the sender's cobblestone alone",
                e.getBalance(ALEX, COIN) == 12_500);
        check("paying diamonds leaves the recipient's cobblestone alone",
                e.getBalance(STEVE, COIN) == 600);
        check("diamond payment landed", e.getBalance(STEVE, GEM) == 7);

        // Running out of one currency must not be answerable with the other.
        EconomyService poor = fresh();
        poor.set(ALEX, COIN, 1_000_000);
        check("a cobblestone fortune does not buy a diamond",
                poor.withdraw(ALEX, GEM, 1).status() == TxStatus.INSUFFICIENT_FUNDS);
        check("the failed diamond withdrawal did not spend cobblestone",
                poor.getBalance(ALEX, COIN) == 1_000_000);

        check("getBalances reports every currency", fresh() != null
                && e.getBalances(ALEX).size() == 2);
        check("emptying one currency leaves the account", drainedAccountKeepsOther());
    }

    private static boolean drainedAccountKeepsOther() {
        EconomyService e = fresh();
        e.set(ALEX, COIN, 50);
        e.set(ALEX, GEM, 5);
        e.withdraw(ALEX, COIN, 50);
        return e.getBalance(ALEX, COIN) == 0
                && e.getBalance(ALEX, GEM) == 5
                && e.getBalances(ALEX).size() == 1;
    }

    // ---- compound prices ----------------------------------------------------

    private static void compoundPrices() {
        section("Compound prices");
        EconomyService e = fresh();
        e.set(ALEX, COIN, 1_000);
        e.set(ALEX, GEM, 3);

        Map<Currency, Long> price = new LinkedHashMap<>();
        price.put(COIN, 500L);
        price.put(GEM, 1L);

        check("compound charge succeeds when both are affordable", e.charge(ALEX, price).ok());
        check("cobblestone debited", e.getBalance(ALEX, COIN) == 500);
        check("diamond debited", e.getBalance(ALEX, GEM) == 2);

        // The case the whole map-shaped price exists for: affordable in one currency,
        // not the other. Neither may be taken.
        Map<Currency, Long> steep = new LinkedHashMap<>();
        steep.put(COIN, 100L);
        steep.put(GEM, 99L);
        TxResult failed = e.charge(ALEX, steep);
        check("compound charge fails if any line is unaffordable",
                failed.status() == TxStatus.INSUFFICIENT_FUNDS);
        check("failure names the currency that was short", failed.currency().equals(GEM));
        check("affordable line was NOT debited on failure", e.getBalance(ALEX, COIN) == 500);
        check("unaffordable line was not debited", e.getBalance(ALEX, GEM) == 2);

        e.refund(ALEX, price);
        check("refund restores cobblestone", e.getBalance(ALEX, COIN) == 1_000);
        check("refund restores diamonds", e.getBalance(ALEX, GEM) == 3);

        check("empty price rejected",
                e.charge(ALEX, Map.of()).status() == TxStatus.INVALID_AMOUNT);
        check("non-positive price line rejected",
                e.charge(ALEX, Map.of(COIN, 0L)).status() == TxStatus.INVALID_AMOUNT);
    }

    // ---- admin operations ---------------------------------------------------

    private static void adminOps() {
        section("Admin operations");
        EconomyService e = fresh();

        check("set from nothing", e.set(ALEX, COIN, 84_231).ok());
        check("set applied", e.getBalance(ALEX, COIN) == 84_231);
        check("set overwrites rather than adds",
                e.set(ALEX, COIN, 100).ok() && e.getBalance(ALEX, COIN) == 100);
        check("set to zero allowed",
                e.set(ALEX, COIN, 0).ok() && e.getBalance(ALEX, COIN) == 0);
        check("set negative rejected",
                e.set(ALEX, COIN, -1).status() == TxStatus.INVALID_AMOUNT);

        check("admin add is a deposit", e.deposit(ALEX, GEM, 50).ok());
        check("admin remove is a withdrawal", e.withdraw(ALEX, GEM, 50).ok());
        check("admin remove past zero rejected",
                e.withdraw(ALEX, GEM, 1).status() == TxStatus.INSUFFICIENT_FUNDS);

        e.set(STEVE, COIN, 500);
        e.set(STEVE, GEM, 5);
        e.set(STEVE, GEM, 0);
        check("admin clearing one currency spares the other",
                e.getBalance(STEVE, COIN) == 500 && e.getBalance(STEVE, GEM) == 0);
    }

    // ---- persistence --------------------------------------------------------

    private static void persistence() {
        section("Persistence");
        RecordingStore store = new RecordingStore();
        EconomyService e = new CharterCurrency(store);

        e.deposit(ALEX, COIN, 12_481);
        e.deposit(ALEX, GEM, 37);
        e.deposit(STEVE, COIN, 932);

        check("both currencies reach the store",
                store.saved.get(ALEX).get("coin") == 12_481L
                        && store.saved.get(ALEX).get("gem") == 37L);
        check("multiple players persisted independently",
                store.saved.get(STEVE).get("coin") == 932L);

        // The restart: a brand new service reading what the old one wrote.
        EconomyService restarted = new CharterCurrency(store.asSourceOfTruth());
        check("cobblestone survives restart", restarted.getBalance(ALEX, COIN) == 12_481);
        check("diamonds survive restart", restarted.getBalance(ALEX, GEM) == 37);
        check("all accounts survive restart", restarted.balances(COIN).size() == 2);
        check("a player with only one currency reloads correctly",
                restarted.getBalance(STEVE, GEM) == 0);

        EconomyService big = fresh();
        big.set(ALEX, COIN, 9_000_000_000L);
        check("balances beyond int range are held exactly",
                big.getBalance(ALEX, COIN) == 9_000_000_000L);
        big.deposit(ALEX, COIN, 1L);
        check("large balances still arithmetic correctly",
                big.getBalance(ALEX, COIN) == 9_000_000_001L);

        EconomyService zeroed = fresh();
        zeroed.deposit(ALEX, COIN, 10);
        zeroed.withdraw(ALEX, COIN, 10);
        check("emptied accounts are not stored as rows of nothing",
                zeroed.balances(COIN).isEmpty());
        check("emptied account still reads as zero", zeroed.getBalance(ALEX, COIN) == 0);
    }

    // ---- security -----------------------------------------------------------

    private static void security() {
        section("Security");
        EconomyService e = fresh();
        e.set(ALEX, COIN, 1_000);

        // Command spam: 2,000 withdrawals of 1 against a balance of 1,000. Exactly
        // 1,000 must succeed -- one extra is duplicated currency.
        int ok = 0;
        for (int i = 0; i < 2_000; i++) if (e.withdraw(ALEX, COIN, 1).ok()) ok++;
        check("repeated commands cannot withdraw more than exists", ok == 1_000);
        check("spammed account lands exactly at zero", e.getBalance(ALEX, COIN) == 0);

        check("concurrent transfers neither duplicate nor destroy", raceTransfers());
        check("concurrent withdrawals never overdraw", raceWithdrawals());
        check("concurrent purchases cannot be double-spent", racePurchases());
    }

    /** 8 threads move money in a ring. Total supply must be unchanged at the end. */
    private static boolean raceTransfers() {
        EconomyService e = fresh();
        UUID[] players = new UUID[8];
        for (int i = 0; i < players.length; i++) {
            players[i] = UUID.randomUUID();
            e.set(players[i], COIN, 10_000);
        }
        long before = e.totalSupply(COIN);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int t = 0; t < 8; t++) {
            final int from = t;
            pool.submit(() -> {
                await(start);
                for (int i = 0; i < 2_000; i++) {
                    e.transfer(players[from], players[(from + 1) % players.length], COIN, 3);
                }
            });
        }
        start.countDown();
        shutdown(pool);
        return e.totalSupply(COIN) == before;
    }

    /** 8 threads race to drain one account. The sum withdrawn must equal the balance. */
    private static boolean raceWithdrawals() {
        EconomyService e = fresh();
        e.set(ALEX, COIN, 5_000);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<AtomicLong> tallies = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            AtomicLong tally = new AtomicLong();
            tallies.add(tally);
            pool.submit(() -> {
                await(start);
                for (int i = 0; i < 5_000; i++) {
                    if (e.withdraw(ALEX, COIN, 1).ok()) tally.incrementAndGet();
                }
            });
        }
        start.countDown();
        shutdown(pool);

        long withdrawn = tallies.stream().mapToLong(AtomicLong::get).sum();
        return withdrawn == 5_000 && e.getBalance(ALEX, COIN) == 0;
    }

    /**
     * The dupe a shop invites: several threads buying at once with only enough money
     * for a fixed number of purchases. Deliveries must exactly match successful charges.
     */
    private static boolean racePurchases() {
        EconomyService e = fresh();
        e.set(ALEX, COIN, 6_400);
        ShopEntry ice = ShopEntry.of("ice", "minecraft:ice", 64, COIN, 640, "Building");

        AtomicLong delivered = new AtomicLong();
        AtomicLong succeeded = new AtomicLong();

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int t = 0; t < 8; t++) {
            pool.submit(() -> {
                await(start);
                for (int i = 0; i < 200; i++) {
                    Shop.PurchaseResult result = Shop.buy(e, ALEX, ice, Long.MAX_VALUE,
                            (item, qty) -> {
                                delivered.incrementAndGet();
                                return true;
                            });
                    if (result.ok()) succeeded.incrementAndGet();
                }
            });
        }
        start.countDown();
        shutdown(pool);

        return succeeded.get() == 10
                && delivered.get() == 10
                && e.getBalance(ALEX, COIN) == 0;
    }

    // ---- denominations ------------------------------------------------------

    private static void denominations() {
        section("Denominations");
        int[] faces = Wallet.DEFAULT_FACE_VALUES;

        check("shipped face values are 1, 8, 64",
                java.util.Arrays.equals(COIN.faceValues(), new int[] {1, 8, 64}));
        // Every coin amount a player reads is in Sovereigns (owner, 2026-11-04).
        check("Sovereigns: whole amounts", Wallet.sovereigns(64).equals("1") && Wallet.sovereigns(640).equals("10")
                && Wallet.sovereigns(144_704).equals("2,261"));
        check("Sovereigns: a remainder is a decimal Sovereign, never Marks",
                Wallet.sovereigns(144_736).equals("2,261.5") && Wallet.sovereigns(96).equals("1.5")
                        && Wallet.sovereigns(80).equals("1.25") && Wallet.sovereigns(16).equals("0.25"));
        check("Sovereigns: the decimal is cut, never rounded up",
                Wallet.sovereigns(127).equals("1.98") && Wallet.sovereigns(63).equals("0.98")
                        && Wallet.sovereigns(1).equals("0.01") && Wallet.sovereigns(500).equals("7.81"));
        check("Sovereigns: large numbers group their digits",
                Wallet.sovereigns(64L * 1_234_567_890L).equals("1,234,567,890")
                        && Wallet.sovereigns(Long.MAX_VALUE).startsWith("144,115,188,075,855,871.98"));
        check("Sovereigns: zero and below", Wallet.sovereigns(0).equals("0") && Wallet.sovereigns(-96).equals("-1.5"));
        check("Sovereigns in words", Wallet.sovereignWords(64).equals("1 Sovereign")
                && Wallet.sovereignWords(32).equals("0.5 Sovereigns") && Wallet.sovereignWords(0).equals("0 Sovereigns")
                && Wallet.sovereignWords(144_704).equals("2,261 Sovereigns"));
        check("coin is described in Sovereigns", COIN.describe(213).equals("3.32 Sovereigns")
                && COIN.describe(512).equals("8 Sovereigns") && COIN.describe(64).equals("1 Sovereign"));
        check("small coin is a decimal Sovereign, never Marks or Crowns",
                COIN.describe(16).equals("0.25 Sovereigns") && COIN.describe(1).equals("0.01 Sovereigns"));
        check("zero coin is shown in Sovereigns", COIN.describe(0).equals("0 Sovereigns"));
        check("coins wording is the same Sovereigns", COIN.inCoins(512).equals("8 Sovereigns")
                && COIN.inCoins(213).equals("3.32 Sovereigns") && COIN.inCoins(0).equals("0 Sovereigns"));
        check("denomination words resolve",
                REGISTRY.resolveWord("Crowns").orElseThrow().denomination().id().equals("iron")
                        && REGISTRY.resolveWord("sov").orElseThrow().denomination().id().equals("gold")
                        && REGISTRY.resolveWord("MARK").orElseThrow().denomination().id().equals("copper"));
        check("the word coin names the currency, not a denomination",
                REGISTRY.resolveWord("coin").orElseThrow().denomination() == null);

        // deposit: mixed coins at face value
        int[] carried = {5, 3, 2};
        Wallet.DepositPlan all = Wallet.planDeposit(carried, 5 + 24 + 128);
        check("deposit of everything counts mixed coins at face value",
                all != null && all.credited() == 157 && all.change() == 0
                        && java.util.Arrays.equals(all.take(), carried));

        // deposit: exact
        Wallet.DepositPlan exact = Wallet.planDeposit(new int[] {10, 10, 10}, 75);
        check("exact deposit takes exact coins", exact != null && exact.taken() == 75
                && exact.change() == 0 && exact.credited() == 75);

        // deposit: overpay with change
        Wallet.DepositPlan over = Wallet.planDeposit(new int[] {0, 0, 2}, 100);
        check("overpay takes the smallest sufficient coins", over != null && over.taken() == 128
                && java.util.Arrays.equals(over.take(), new int[] {0, 0, 2}));
        check("overpay returns the difference as change",
                over != null && over.change() == 28
                        && java.util.Arrays.equals(over.changeCoins(), new int[] {4, 3, 0})
                        && over.credited() == 100);
        Wallet.DepositPlan prefer = Wallet.planDeposit(new int[] {0, 5, 1}, 60);
        check("smallest overpayment wins over fewer coins",
                prefer != null && prefer.taken() == 64);

        // deposit: not enough
        check("not enough in total returns null", Wallet.planDeposit(new int[] {3, 1, 0}, 12) == null);
        check("zero deposit returns null", Wallet.planDeposit(new int[] {3, 1, 0}, 0) == null);
        check("a plan never takes more than carried", exactNeverExceeds());

        // change
        check("makeChange gives the fewest coins: 200 is 3 Sovereigns and 1 Crown",
                java.util.Arrays.equals(Wallet.makeChange(200, faces), new int[] {0, 1, 3}));
        check("makeChange of 7 is seven Marks",
                java.util.Arrays.equals(Wallet.makeChange(7, faces), new int[] {7, 0, 0}));
        check("makeChange honours face values in any order",
                java.util.Arrays.equals(Wallet.makeChange(73, new int[] {64, 1, 8}), new int[] {1, 1, 1}));
        check("makeChange of zero is nothing",
                java.util.Arrays.equals(Wallet.makeChange(0, faces), new int[] {0, 0, 0}));

        // withdraw: joint fit, and rollback when there is no space
        long[] none = {0, 0, 0};
        check("withdrawal fits when empty slots cover every kind",
                Wallet.fitsAll(2, none, new long[] {0, 1, 3}, 64));
        check("withdrawal does not fit when kinds compete for one slot",
                !Wallet.fitsAll(1, none, new long[] {0, 1, 3}, 64));
        check("partial stacks absorb the need",
                Wallet.fitsAll(0, new long[] {10, 10, 10}, new long[] {5, 5, 5}, 64));
        check("a full inventory fits nothing",
                !Wallet.fitsAll(0, none, new long[] {1, 0, 0}, 64));

        EconomyService e = fresh();
        e.set(ALEX, COIN, 200);
        boolean fits = Wallet.fitsAll(1, none, new long[] {0, 1, 3}, 64);
        if (fits) e.withdraw(ALEX, COIN, 200);
        check("a withdrawal that does not fit leaves the balance untouched",
                !fits && e.getBalance(ALEX, COIN) == 200);
    }

    private static boolean exactNeverExceeds() {
        java.util.Random random = new java.util.Random(42);
        for (int trial = 0; trial < 400; trial++) {
            int[] c = {random.nextInt(40), random.nextInt(12), random.nextInt(5)};
            long total = c[0] + 8L * c[1] + 64L * c[2];
            if (total == 0) continue;
            long amount = 1 + (long) (random.nextDouble() * total);
            Wallet.DepositPlan p = Wallet.planDeposit(c, amount);
            if (p == null) return false;
            for (int i = 0; i < 3; i++) if (p.take()[i] > c[i] || p.take()[i] < 0) return false;
            if (p.credited() != amount || p.taken() < amount) return false;
        }
        return true;
    }

    // ---- valor --------------------------------------------------------------

    private static void valor() {
        section("Valor");
        EconomyService e = fresh();

        check("valor has no item and no coins", VALOR.itemId() == null && !VALOR.hasDenominations());
        check("valor is neither withdrawable nor payable",
                !VALOR.withdrawable() && !VALOR.payable());
        check("valor wording", VALOR.describe(24).equals("24 Valor"));
        check("valor coins wording is plain", VALOR.inCoins(24).equals("24 Valor"));
        e.set(ALEX, VALOR, 100);
        TxResult pay = e.transfer(ALEX, STEVE, VALOR, 10);
        check("paying valor is refused", pay.status() == TxStatus.NOT_PAYABLE);
        check("a refused payment moves nothing",
                e.getBalance(ALEX, VALOR) == 100 && e.getBalance(STEVE, VALOR) == 0);
        check("admin add still works", e.deposit(ALEX, VALOR, 5).ok()
                && e.getBalance(ALEX, VALOR) == 105);
        check("valor is charged by the shop path",
                e.charge(ALEX, Map.of(VALOR, 50L)).ok() && e.getBalance(ALEX, VALOR) == 55);

        // A compound price in coin and valor is both or neither.
        e.set(ALEX, COIN, 500);
        Map<Currency, Long> both = new LinkedHashMap<>();
        both.put(COIN, 100L);
        both.put(VALOR, 1_000L);
        check("coin plus valor price is refused when valor is short",
                e.charge(ALEX, both).status() == TxStatus.INSUFFICIENT_FUNDS
                        && e.getBalance(ALEX, COIN) == 500);

        CurrencyRegistry shipped = CurrencyRegistry.defaults();
        check("shipped registry is coin, valor, chips, play chips",
                shipped.all().size() == 4 && shipped.all().iterator().next().equals(COIN)
                        && shipped.byId("chips").orElseThrow().equals(CurrencyRegistry.CHIPS)
                        && shipped.byId("playchips").orElseThrow().equals(CurrencyRegistry.PLAY_CHIPS));
        check("valor resolves with no denomination",
                shipped.resolveWord("valor").orElseThrow().denomination() == null);
    }

    // ---- kingdom source -----------------------------------------------------

    /** Operators see and type kingdom names, never Charter's org: codes (owner, 2026-11-10). */
    private static void kingdomNames() {
        section("Kingdom names for operators");
        KingdomSource src = new KingdomSource() {
            final java.util.Map<String, String> names = new java.util.LinkedHashMap<>();
            {
                names.put("org:43484152-1", "Faeloria");
                names.put("org:43484152-2", "Fae Loria");
                names.put("org:43484152-3", "Twin");
                names.put("org:43484152-4", "twin");
                names.put("org:43484152-5", "");
            }
            public Optional<String> kingdomOf(UUID player) { return Optional.empty(); }
            public Optional<UUID> lordOf(String id) { return Optional.empty(); }
            public String displayName(String id) { return names.getOrDefault(id, id); }
            public java.util.Collection<String> kingdomIds() { return names.keySet(); }
        };
        check("a reply shows the name", KingdomNames.name(src, "org:43484152-1").equals("Faeloria"));
        check("the Commons is named", KingdomNames.name(src, Treasury.COMMONS).equals("Commons"));
        check("a blank name falls back to the id", KingdomNames.name(src, "org:43484152-5").equals("org:43484152-5"));
        check("a log line keeps the id in brackets",
                KingdomNames.traced(src, "org:43484152-1").equals("Faeloria (org:43484152-1)"));
        check("a log line with no name is the bare id",
                KingdomNames.traced(src, "org:43484152-5").equals("org:43484152-5"));
        List<String> offered = KingdomNames.suggestions(src, false);
        check("suggestions are names", offered.contains("Faeloria"));
        check("a name with a space is offered quoted", offered.contains("\"Fae Loria\""));
        check("a shared name is offered as the id so it picks one",
                offered.contains("\"org:43484152-3\"") && offered.contains("\"org:43484152-4\"") && !offered.contains("Twin"));
        check("no org: code is offered for a named kingdom",
                offered.stream().filter(o -> o.contains("org:")).count() == 3);
        check("Commons only when asked", !offered.contains("Commons") && KingdomNames.suggestions(src, true).contains("Commons"));
        check("typed text filters names, quote or not",
                KingdomNames.matching(offered, "fae").containsAll(List.of("Faeloria", "\"Fae Loria\""))
                        && KingdomNames.matching(offered, "\"Fae ").equals(List.of("\"Fae Loria\"")));
        check("a name resolves, any case", KingdomNames.resolve(src, "faeloria", false).equals(Optional.of("org:43484152-1")));
        check("a quoted name resolves", KingdomNames.resolve(src, "\"Fae Loria\"", false).equals(Optional.of("org:43484152-2"))
                && KingdomNames.resolve(src, "Fae Loria", false).equals(Optional.of("org:43484152-2")));
        check("an id still resolves", KingdomNames.resolve(src, "ORG:43484152-1", false).equals(Optional.of("org:43484152-1")));
        check("commons resolves only when allowed", KingdomNames.resolve(src, "Commons", true).equals(Optional.of(Treasury.COMMONS))
                && KingdomNames.resolve(src, "Commons", false).isEmpty());
        check("an unknown name does not resolve", KingdomNames.resolve(src, "Nowhere", false).isEmpty());
        check("quoting follows the bare word rule", KingdomNames.quoteIfNeeded("Azurius").equals("Azurius")
                && KingdomNames.quoteIfNeeded("King's Rest").equals("\"King's Rest\"")
                && KingdomNames.quoteIfNeeded("a\"b").equals("\"a\\\"b\""));
        check("unquote undoes quoting", KingdomNames.unquote(KingdomNames.quoteIfNeeded("a\"b")).equals("a\"b"));
    }

    private static void kingdomSource() {
        section("Kingdom source (manual stand-in)");
        ManualKingdomSource k = new ManualKingdomSource();
        check("create works", k.create("northreach", "Northreach"));
        check("duplicate create refused", !k.create("NorthReach", "Again"));
        check("unknown player is in no kingdom", k.kingdomOf(ALEX).isEmpty());
        check("setMember unknown kingdom refused", !k.setMember(ALEX, "nowhere"));
        check("setMember works", k.setMember(ALEX, "northreach")
                && k.kingdomOf(ALEX).orElse("").equals("northreach"));
        check("no lord until named", k.lordOf("northreach").isEmpty());
        check("naming a lord moves them in",
                k.setLord("northreach", STEVE) && k.kingdomOf(STEVE).isPresent()
                        && k.lordOf("northreach").orElseThrow().equals(STEVE));
        k.create("southmark", "Southmark");
        k.setMember(STEVE, "southmark");
        check("a lord who moves away vacates the office", k.lordOf("northreach").isEmpty());
        check("a player is in one kingdom only", k.memberCount("northreach") == 1
                && k.memberCount("southmark") == 1);
        check("member can leave", k.setMember(ALEX, null) && k.kingdomOf(ALEX).isEmpty());
        check("display name", k.displayName("southmark").equals("Southmark")
                && k.displayName("ghost").equals("ghost"));
        check("ids listed", k.kingdomIds().size() == 2);
        check("remove releases members", k.remove("southmark") && k.kingdomOf(STEVE).isEmpty());
        ManualKingdomSource copy = new ManualKingdomSource(k.snapshot(), () -> { });
        check("state round trips through a snapshot", copy.kingdomIds().size() == 1);
    }

    // ---- mint planner -------------------------------------------------------

    private static final Mint.Rules RULES = Mint.Rules.defaults();

    private static Mint.State freshMint() {
        return Mint.State.fresh(100);
    }

    private static Mint.State spentMint(long ingots) {
        Mint.State s = freshMint();
        s.ingotsToday = ingots;
        return s;
    }

    private static void mintPlanner() {
        section("Mint planner");

        check("the Mint strikes gold only, never the farmed copper or iron",
                Mint.strikes("gold") && !Mint.strikes("iron") && !Mint.strikes("copper"));
        check("the default soft cap is 320 ingots, falling off every 320",
                RULES.softCapIngots() == 320 && RULES.falloffEvery() == 320);

        check("a strike is 10 coins", Mint.COINS_PER_STRIKE == 10);
        Mint.Plan oneIngot = Mint.plan(freshMint(), RULES, "gold", 64, 1);
        check("one gold ingot strikes 10 Sovereigns",
                oneIngot.coinsStruck() == 10 && oneIngot.ingotsUsed() == 1 && oneIngot.marksStruck() == 640);

        Mint.Plan full = Mint.plan(freshMint(), RULES, "gold", 64, 10);
        check("under the soft cap 10 Sovereigns cost one ingot",
                full.coinsFull() == 100 && full.coinsReduced() == 0 && full.ingotsUsed() == 10);
        check("the day counts ingots spent, not coins", full.after().ingotsToday == 10);
        check("marks struck are face value", full.marksStruck() == 6400);

        Mint.Plan whole = Mint.plan(freshMint(), RULES, "gold", 64, 320);
        check("all 320 ingots at full rate: 3200 coins", whole.coinsFull() == 3200 && whole.coinsReduced() == 0);

        Mint.Plan straddle = Mint.plan(spentMint(318), RULES, "gold", 64, 6);
        check("past the soft cap: 2 strikes at full rate, then 2 at two ingots each",
                straddle.coinsFull() == 20 && straddle.coinsReduced() == 20 && straddle.ingotsUsed() == 6
                        && straddle.after().ingotsToday == 324);

        check("cost doubles every 320 ingots past the cap",
                Mint.ingotsPerStrike(0, RULES) == 1 && Mint.ingotsPerStrike(319, RULES) == 1
                        && Mint.ingotsPerStrike(320, RULES) == 2 && Mint.ingotsPerStrike(639, RULES) == 2
                        && Mint.ingotsPerStrike(640, RULES) == 4 && Mint.ingotsPerStrike(960, RULES) == 8
                        && Mint.ingotsPerStrike(1280, RULES) == 16 && Mint.ingotsPerStrike(1600, RULES) == 32
                        && Mint.ingotsPerStrike(1920, RULES) == 64);
        check("the cost tops out at 64 ingots, however far past",
                Mint.ingotsPerStrike(1_000_000, RULES) == Mint.MAX_INGOTS_PER_STRIKE
                        && Mint.ingotsPerStrike(Long.MAX_VALUE / 2, RULES) == Mint.MAX_INGOTS_PER_STRIKE);

        check("ingots until the cost rises",
                Mint.ingotsUntilFalloff(0, RULES) == 320 && Mint.ingotsUntilFalloff(300, RULES) == 20
                        && Mint.ingotsUntilFalloff(320, RULES) == 320 && Mint.ingotsUntilFalloff(700, RULES) == 260);
        check("no further rise once at the top", Mint.ingotsUntilFalloff(1920, RULES) == -1);

        Mint.Plan odd = Mint.plan(spentMint(320), RULES, "gold", 64, 5);
        check("an ingot short of the next strike is not consumed",
                odd.coinsStruck() == 20 && odd.ingotsUsed() == 4);
        Mint.Plan one = Mint.plan(spentMint(320), RULES, "gold", 64, 1);
        check("one ingot cannot buy a strike past the soft cap",
                !one.struck() && one.shortfall() == Mint.Shortfall.NEED_MORE_INGOTS && one.ingotsUsed() == 0);
        check("nothing offered", Mint.plan(freshMint(), RULES, "gold", 64, 0).shortfall()
                == Mint.Shortfall.NOTHING_OFFERED);

        Mint.Plan farm = Mint.plan(freshMint(), RULES, "gold", 64, 2304);
        check("a full inventory of gold (2304 ingots) yields 320 + 160 + 80 + 40 + 20 + 10 + 6 strikes",
                farm.coinsStruck() == 6360 && farm.coinsFull() == 3200 && farm.ingotsUsed() == 2304);

        Mint.Rules none = new Mint.Rules(0, 320);
        check("a soft cap of 0 starts at two ingots per strike", Mint.ingotsPerStrike(0, none) == 2);

        // the day
        Mint.State used = spentMint(500);
        used.day = 0;
        Mint.State next = Mint.rollTo(used, 1);
        check("a new day starts from nothing spent", next.ingotsToday == 0 && next.day == 1);
        check("no carry-over after a gap", Mint.rollTo(used, 5).ingotsToday == 0);
        check("the same day changes nothing", Mint.rollTo(used, 0).ingotsToday == 500);
        check("a past day changes nothing", Mint.rollTo(used, -3).day == 0);
        used.taxCounters.put("gold", 3);
        check("tax counters survive the new day", Mint.rollTo(used, 1).taxCounters.get("gold") == 3);
    }

    private static void mintTax() {
        section("Mint tax");

        Mint.Plan ten = Mint.plan(freshMint(), RULES, "gold", 64, 1);
        check("one ingot, 10 coins: 8 to the player, 2 to the kingdom",
                ten.coinsToPlayer() == 8 && ten.coinsToKingdom() == 2 && ten.marksToKingdom() == 128);
        check("the day counts the taxed coins' ingot", ten.after().ingotsToday == 1
                && ten.marksStruck() == 640 && ten.after().taxCounters.get("gold") == 0);
        Mint.Plan reduced = Mint.plan(spentMint(320), RULES, "gold", 64, 20);
        check("coins past the soft cap are taxed the same",
                reduced.coinsStruck() == 100 && reduced.coinsToKingdom() == 20);
        Mint.State three = freshMint();
        three.taxCounters.put("gold", 3);
        Mint.Plan carried = Mint.plan(three, RULES, "gold", 64, 1);
        check("a carried counter still takes exactly 2 of 10",
                carried.coinsToKingdom() == 2 && carried.coinsToPlayer() == 8
                        && carried.after().taxCounters.get("gold") == 3);
        Mint.State four = freshMint();
        four.taxCounters.put("gold", 4);
        check("a counter of 4 still takes 2 of 10",
                Mint.plan(four, RULES, "gold", 64, 1).marksToKingdom() == 128);
        Mint.State mixed = freshMint();
        mixed.taxCounters.put("iron", 4);
        Mint.Plan copper = Mint.plan(mixed, RULES, "copper", 1, 1);
        check("counters are per denomination",
                copper.after().taxCounters.get("iron") == 4 && copper.after().taxCounters.get("copper") == 0);

        // exactly 20 percent over 1,000 random strikes
        java.util.Random random = new java.util.Random(7);
        Mint.State big = freshMint();
        long struck = 0;
        long taxed = 0;
        for (int i = 0; i < 1000; i++) {
            Mint.Plan p = Mint.plan(big, RULES, "gold", 64, 1 + random.nextInt(20));
            struck += p.coinsStruck();
            taxed += p.coinsToKingdom();
            big = p.after();
        }
        check("exactly 20 percent over 1,000 random strikes",
                taxed == struck / 5 && big.taxCounters.get("gold") == struck % 5);

        // service: kingdom, no kingdom, and a change of kingdom
        Treasury treasury = new Treasury();
        PlayerBook book = new PlayerBook();
        MintService service = new MintService(book, treasury, RULES);
        long today = 100;
        Mint.Plan a = service.preview(ALEX, "gold", 64, 3, today);
        long paidNorth = service.commit(ALEX, a, "northreach", "Alex", today);
        Mint.Plan b = service.preview(ALEX, "gold", 64, 2, today);
        long paid = service.commit(ALEX, b, "southmark", "Alex", today);
        check("each strike pays the striker's kingdom of the moment",
                paidNorth == 384 && paid == 256 && treasury.balance("southmark") == 256
                        && treasury.balance("northreach") == 384);
        check("the tax lands in the treasury and its lifetime total",
                treasury.taxCollected("southmark") == 256);

        Mint.Plan c = service.preview(STEVE, "gold", 64, 10, today);
        long destroyedPaid = service.commit(STEVE, c, null, "Steve", today);
        check("no kingdom: the taxed coins are destroyed, nothing is credited",
                destroyedPaid == 0 && treasury.totalSupply() == 640);
        check("stats record minted and destroyed",
                book.stat(MintService.STAT_MINTED, today, 1) == 9600);
        check("destroyed tax is tracked", book.stat(MintService.STAT_TAX_DESTROYED, today, 1) == 1280);
        check("the day persists per player",
                service.state(ALEX, today).ingotsToday == 5
                        && service.state(STEVE, today).ingotsToday == 10);
        check("a new day starts the soft cap again",
                service.state(ALEX, today + 1).ingotsToday == 0);
        Mint.Plan late = service.preview(ALEX, "gold", 64, 330, today);
        check("the service applies the soft cap",
                late.coinsFull() == 3150 && late.coinsReduced() == 70 && late.ingotsUsed() == 329);
    }

    // ---- treasury -----------------------------------------------------------

    private static void treasury() {
        section("Treasury");
        Treasury t = new Treasury();
        check("deposit credits", t.credit("northreach", 500, "deposit", "Alex", "") && t.balance("northreach") == 500);
        check("zero deposit refused", !t.credit("northreach", 0, "deposit", "Alex", ""));
        check("withdraw takes exactly", t.charge("northreach", 200, "withdraw", "Steve", "") && t.balance("northreach") == 300);
        check("a short withdrawal changes nothing",
                !t.charge("northreach", 301, "withdraw", "Steve", "") && t.balance("northreach") == 300);
        check("an unknown treasury has nothing", !t.charge("ghost", 1, "withdraw", "x", "") && t.balance("ghost") == 0);
        check("ledger newest first", t.ledger("northreach", null).get(0).kind.equals("withdraw")
                && t.ledger("northreach", null).size() == 2);
        t.record("northreach", "renown", "earn", 24, 24, "Alex", "dungeon");
        check("ledger filters by currency", t.ledger("northreach", "renown").size() == 1
                && t.ledger("northreach", "coin").size() == 2);
        for (int i = 0; i < 600; i++) t.credit("northreach", 1, "deposit", "Alex", "");
        check("ledger keeps the last 500", t.ledger("northreach", null).size() == Treasury.LEDGER_LIMIT);

        ManualKingdomSource k = new ManualKingdomSource();
        k.create("northreach", "Northreach");
        k.setLord("northreach", STEVE);
        k.setMember(ALEX, "northreach");
        check("the Lord may withdraw", Treasury.mayWithdraw(k, "northreach", STEVE, false));
        check("an ordinary member may not", !Treasury.mayWithdraw(k, "northreach", ALEX, false));
        check("an op may", Treasury.mayWithdraw(k, "northreach", JAMIE, true));
        check("a stranger may not", !Treasury.mayWithdraw(k, "northreach", JAMIE, false));
        check("a vacant lordship allows only ops", !Treasury.mayWithdraw(k, "ghost", STEVE, false));
        // A kingdom with two Lords: either may take coin out, and a member still may not.
        KingdomSource twoLords = new KingdomSource() {
            public java.util.Optional<String> kingdomOf(UUID player) { return java.util.Optional.of("pair"); }
            public java.util.Optional<UUID> lordOf(String id) { return java.util.Optional.of(STEVE); }
            public java.util.List<UUID> lordsOf(String id) { return java.util.List.of(STEVE, JAMIE); }
            public String displayName(String id) { return id; }
            public java.util.Collection<String> kingdomIds() { return java.util.List.of("pair"); }
        };
        check("the first of two Lords may withdraw", Treasury.mayWithdraw(twoLords, "pair", STEVE, false));
        check("the second of two Lords may withdraw", Treasury.mayWithdraw(twoLords, "pair", JAMIE, false));
        check("a member of a two Lord kingdom may not", !Treasury.mayWithdraw(twoLords, "pair", ALEX, false));

        // The spend limit (EC-3): a Lord with a limit may take up to it and no more; an op is not limited.
        KingdomSource limited = new KingdomSource() {
            public java.util.Optional<String> kingdomOf(UUID player) { return java.util.Optional.of("ltd"); }
            public java.util.Optional<UUID> lordOf(String id) { return java.util.Optional.of(STEVE); }
            public String displayName(String id) { return id; }
            public java.util.Collection<String> kingdomIds() { return java.util.List.of("ltd"); }
            public java.util.OptionalLong spendLimit(String id, UUID player) {
                return player.equals(STEVE) ? java.util.OptionalLong.of(640) : java.util.OptionalLong.empty();
            }
        };
        check("a Lord may take exactly the limit", Treasury.mayWithdrawCoin(limited, "ltd", STEVE, false, 640));
        check("a Lord may not take one Mark over the limit", !Treasury.mayWithdrawCoin(limited, "ltd", STEVE, false, 641));
        check("a member with no spend right may not", !Treasury.mayWithdrawCoin(limited, "ltd", ALEX, false, 1));
        check("an op is not held to the limit", Treasury.mayWithdrawCoin(limited, "ltd", JAMIE, true, 1_000_000));
        check("with no limit set the Lord may take any amount (the live default of -1)",
                Treasury.mayWithdrawCoin(k, "northreach", STEVE, false, Long.MAX_VALUE));
        check("a member of a kingdom with no limit still may not", !Treasury.mayWithdrawCoin(k, "northreach", ALEX, false, 1));
        KingdomSource governed = new KingdomSource() {
            public java.util.Optional<String> kingdomOf(UUID player) { return java.util.Optional.of("g"); }
            public java.util.Optional<UUID> lordOf(String id) { return java.util.Optional.of(STEVE); }
            public String displayName(String id) { return id; }
            public java.util.Collection<String> kingdomIds() { return java.util.List.of("g"); }
            public boolean governsSpending() { return true; }
        };
        check("when Charter governs spending even the Lord is sent to Charter's Withdraw",
                !Treasury.mayWithdrawCoin(governed, "g", STEVE, false, 1));
        check("when Charter governs spending an op may still act", Treasury.mayWithdrawCoin(governed, "g", JAMIE, true, 1));
        check("Renown spending keeps the plain Lord rule", Treasury.mayWithdraw(governed, "g", STEVE, false));

        // never negative under concurrent withdrawals
        Treasury race = new Treasury();
        race.credit("a", 1_000, "deposit", "x", "");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        AtomicLong ok = new AtomicLong();
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 40; i++) {
            pool.submit(() -> {
                await(start);
                if (race.charge("a", 100, "withdraw", "t", "")) ok.incrementAndGet();
            });
        }
        start.countDown();
        shutdown(pool);
        check("40 racing withdrawals of 100 from 1,000: exactly 10 succeed, never negative",
                ok.get() == 10 && race.balance("a") == 0);

        Treasury taxes = new Treasury();
        ExecutorService pool2 = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        for (int i = 0; i < 800; i++) {
            pool2.submit(() -> {
                await(go);
                taxes.collectTax("a", 8, "t");
            });
        }
        go.countDown();
        shutdown(pool2);
        check("800 racing tax credits are never lost", taxes.balance("a") == 6_400
                && taxes.taxCollected("a") == 6_400);
    }

    // ---- earn defaults merge (EC-2) -----------------------------------------

    private static void earnMerge() {
        section("Earn defaults merge");
        Map<String, EarnService.Source> shipped = new LinkedHashMap<>();
        shipped.put("dungeon", new EarnService.Source("dungeon", 10, 2, 150, 0, 1.0));
        shipped.put("fortune", new EarnService.Source("fortune", 4, 2, 60, 0, 0.5));
        EarnService.Config defaults = new EarnService.Config(shipped, 120, 30, 7);

        // The live file: fortune already there with an operator's renownMultiplier of 1.0.
        Map<String, EarnService.Source> live = new LinkedHashMap<>();
        live.put("dungeon", new EarnService.Source("dungeon", 99, 9, 999, 0, 1.0));
        live.put("fortune", new EarnService.Source("fortune", 4, 2, 60, 0, 1.0));
        EarnService.Config liveCfg = new EarnService.Config(live, 500, 30, 7);
        check("a complete file reports nothing missing", liveCfg.missingFrom(defaults).isEmpty());
        EarnService.Config same = liveCfg.withMissingFrom(defaults);
        check("the operator's fortune renownMultiplier 1.0 is kept", same.sources().get("fortune").renownMultiplier() == 1.0);
        check("the operator's dungeon tuning is kept", same.sources().get("dungeon").base() == 99);
        check("the operator's settings outside sources are kept", same.perPlayerDailyCap() == 500);

        // An older file with no fortune source gets the shipped one and nothing else changes.
        Map<String, EarnService.Source> old = new LinkedHashMap<>();
        old.put("dungeon", new EarnService.Source("dungeon", 99, 9, 999, 0, 1.0));
        EarnService.Config oldCfg = new EarnService.Config(old, 500, 30, 7);
        check("fortune is reported missing", oldCfg.missingFrom(defaults).equals(java.util.List.of("fortune")));
        EarnService.Config merged = oldCfg.withMissingFrom(defaults);
        EarnService.Source fortune = merged.sources().get("fortune");
        check("the shipped fortune source is added", fortune != null && fortune.base() == 4 && fortune.perLevel() == 2
                && fortune.softCap() == 60 && fortune.hardCap() == 0 && fortune.renownMultiplier() == 0.5);
        check("merging does not touch what the operator set", merged.sources().get("dungeon").base() == 99);

        check("the external charge line names the player, the Marks and the reason",
                ExternalCharge.line("Alex", 320, "fortune_stake").equals("Alex was charged 320 Marks for fortune_stake"));
    }

    // ---- earn and renown ----------------------------------------------------

    private static final long DAY_MS = 86_400_000L;

    private static EarnService.Config earnConfig(int probationDays, long playerCap) {
        Map<String, EarnService.Source> sources = new LinkedHashMap<>();
        sources.put("dungeon", new EarnService.Source("dungeon", 10, 2, 150, 0, 1.0));
        sources.put("event", new EarnService.Source("event", 20, 0, 0, 0, 1.0));
        sources.put("soft", new EarnService.Source("soft", 100, 0, 150, 0, 1.0));
        sources.put("tiny", new EarnService.Source("tiny", 1, 0, 1, 0, 1.0));
        sources.put("hard", new EarnService.Source("hard", 60, 0, 0, 100, 1.0));
        sources.put("half", new EarnService.Source("half", 10, 0, 0, 0, 0.5));
        return new EarnService.Config(sources, playerCap, 30, probationDays);
    }

    private static final class EarnRig {
        final EconomyService economy = new CharterCurrency(AccountStore.inMemory());
        final PlayerBook book = new PlayerBook();
        final Treasury treasury = new Treasury();
        final AtomicLong now = new AtomicLong(1_000_000L * DAY_MS / 1_000_000L);
        final EarnService earn;

        EarnRig(int probationDays, long playerCap) {
            earn = new EarnService(book, economy, treasury, VALOR, earnConfig(probationDays, playerCap),
                    now::get);
        }

        long day() {
            return now.get() / DAY_MS;
        }

        EarnService.Result award(UUID who, String kingdom, String source, int level, String run) {
            return earn.award(who, "p", kingdom, source, level, run, day());
        }
    }

    private static void earnRules() {
        section("Earn rules");

        EarnRig r = new EarnRig(0, 0);
        check("formula without a level", r.award(ALEX, "k", "event", 0, null).valor() == 20);
        check("formula with a level", r.award(STEVE, "k", "dungeon", 7, null).valor() == 24);
        check("formula treats a missing level as 0", r.award(JAMIE, "k", "dungeon", 0, null).valor() == 10);
        check("valor reaches the balance", r.economy.getBalance(STEVE, VALOR) == 24);
        check("an unknown source is refused",
                r.award(ALEX, "k", "nope", 0, null).status() == EarnService.Status.UNKNOWN_SOURCE
                        && r.economy.getBalance(ALEX, VALOR) == 20);

        // soft cap: 150 pool, awards of 100
        EarnRig soft = new EarnRig(0, 0);
        long a1 = soft.award(ALEX, null, "soft", 0, null).valor();
        long a2 = soft.award(ALEX, null, "soft", 0, null).valor();
        EarnService.Result a3 = soft.award(ALEX, null, "soft", 0, null);
        check("awards inside the soft pool pay in full (the crossing award too)", a1 == 100 && a2 == 100);
        check("once the pool is spent awards are halved", a3.valor() == 50 && a3.halved());
        EarnRig tiny = new EarnRig(0, 0);
        tiny.award(ALEX, null, "tiny", 0, null);
        check("halving never goes below 1", tiny.award(ALEX, null, "tiny", 0, null).valor() == 1);

        // carry-over: skipped days refill, to at most 3x
        EarnRig carry = new EarnRig(0, 0);
        carry.award(ALEX, null, "soft", 0, null);
        carry.award(ALEX, null, "soft", 0, null);
        check("pool empty after two awards", carry.award(ALEX, null, "soft", 0, null).halved());
        carry.now.addAndGet(5 * DAY_MS);
        EarnService.Result back = carry.award(ALEX, null, "soft", 0, null);
        EarnService.Result back2 = carry.award(ALEX, null, "soft", 0, null);
        EarnService.Result back3 = carry.award(ALEX, null, "soft", 0, null);
        EarnService.Result back4 = carry.award(ALEX, null, "soft", 0, null);
        EarnService.Result back5 = carry.award(ALEX, null, "soft", 0, null);
        check("a skipped stretch refills the pool up to three days' worth (450, capped)",
                !back.halved() && !back2.halved() && !back3.halved() && !back4.halved()
                        && !back5.halved() && carry.award(ALEX, null, "soft", 0, null).halved());

        // hard cap: 100 a day, awards of 60
        EarnRig hard = new EarnRig(0, 0);
        long h1 = hard.award(ALEX, "k", "hard", 0, null).valor();
        EarnService.Result h2 = hard.award(ALEX, "k", "hard", 1, null);
        EarnService.Result h3 = hard.award(ALEX, "k", "hard", 2, null);
        check("an award that crosses the hard cap is clipped to the room", h1 == 60 && h2.valor() == 40
                && h2.hardCapped());
        check("past the hard cap an award pays 0 Valor and 0 Renown",
                h3.valor() == 0 && h3.renown() == 0 && h3.hardCapped());
        hard.now.addAndGet(DAY_MS);
        check("the hard cap resets at the day change", hard.award(ALEX, "k", "hard", 3, null).valor() == 60);

        // renown multiplier rounding
        EarnRig mult = new EarnRig(0, 0);
        check("renown follows the multiplier", mult.award(ALEX, "k", "half", 0, null).renown() == 5);
    }

    private static void renownRules() {
        section("Renown rules");

        // per player daily cap
        EarnRig cap = new EarnRig(0, 120);
        check("first big award credited in full", cap.award(ALEX, "k", "dungeon", 50, null).renown() == 110);
        EarnService.Result second = cap.award(ALEX, "k", "dungeon", 51, null);
        check("the award that crosses the player cap is clipped", second.renown() == 10);
        EarnService.Result third = cap.award(ALEX, "k", "dungeon", 52, null);
        check("past the cap Valor still pays but Renown does not",
                third.renown() == 0 && third.valor() > 0
                        && third.outcome() == EarnService.RenownOutcome.DAILY_CAP);
        check("the kingdom got exactly 120", cap.treasury.renown("k") == 120);
        cap.now.addAndGet(DAY_MS);
        check("the player cap resets daily", cap.award(ALEX, "k", "dungeon", 10, null).renown() == 30);

        // run de-duplication without a run id: window
        EarnRig win = new EarnRig(0, 0);
        win.award(ALEX, "k", "dungeon", 5, null);
        win.award(STEVE, "k", "dungeon", 5, null);
        win.award(JAMIE, "k", "dungeon", 5, null);
        EarnService.Result tay = win.award(TAYLOR, "k", "dungeon", 5, null);
        check("a party of four earns the kingdom one credit", win.treasury.renown("k") == 20
                && tay.outcome() == EarnService.RenownOutcome.DUPLICATE_RUN);
        check("each player still gets their own Valor", win.economy.getBalance(TAYLOR, VALOR) == 20
                && win.economy.getBalance(ALEX, VALOR) == 20);
        win.now.addAndGet(31_000);
        win.award(ALEX, "k", "dungeon", 5, null);
        check("outside the window it is a new run", win.treasury.renown("k") == 40);
        win.award(STEVE, "k", "dungeon", 9, null);
        check("a different level is a different run", win.treasury.renown("k") == 68);

        // run de-duplication with a run id: top-up to the largest award
        EarnRig run = new EarnRig(0, 0);
        run.award(ALEX, "k", "dungeon", 0, "run1");
        run.award(STEVE, "k", "dungeon", 10, "run1");
        check("a larger award in the same run tops the credit up", run.treasury.renown("k") == 30
                && run.treasury.renownLifetime("k") == 30);
        run.award(JAMIE, "k", "dungeon", 5, "run1");
        check("a smaller one adds nothing", run.treasury.renown("k") == 30);
        run.award(ALEX, "k", "dungeon", 0, "run2");
        check("another run id is another credit", run.treasury.renown("k") == 40);
        run.now.addAndGet(5 * 60_000L);
        run.award(TAYLOR, "k", "dungeon", 0, "run1");
        check("with a run id there is no time window", run.treasury.renown("k") == 40);
        run.award(ALEX, "other", "dungeon", 0, "run1");
        check("the key is per kingdom", run.treasury.renown("other") == 10);

        // probation
        EarnRig pro = new EarnRig(7, 0);
        EarnService.Result first = pro.award(ALEX, "k", "dungeon", 0, null);
        check("a new member earns Valor but no Renown", first.valor() == 10 && first.renown() == 0
                && first.outcome() == EarnService.RenownOutcome.PROBATION && first.probationDaysLeft() == 7);
        pro.now.addAndGet(4 * DAY_MS);
        check("days left count down", pro.award(ALEX, "k", "dungeon", 1, null).probationDaysLeft() == 3);
        pro.now.addAndGet(3 * DAY_MS);
        check("after the probation Renown counts", pro.award(ALEX, "k", "dungeon", 2, null).renown() == 14);
        pro.now.addAndGet(DAY_MS);
        EarnService.Result moved = pro.award(ALEX, "other", "dungeon", 3, null);
        check("a change of kingdom restarts the clock",
                moved.outcome() == EarnService.RenownOutcome.PROBATION && moved.probationDaysLeft() == 7);

        // an ineligible first settler does not claim the run
        EarnRig order = new EarnRig(7, 0);
        order.award(STEVE, "k", "dungeon", 0, "x");
        order.now.addAndGet(8 * DAY_MS);
        order.award(JAMIE, "k", "dungeon", 0, "warm");
        EarnService.Result fresh = order.award(ALEX, "k", "dungeon", 0, "y");
        check("a newcomer is on probation", fresh.renown() == 0);
        order.award(ALEX, "k", "dungeon", 0, "run9");
        EarnService.Result vet = order.award(STEVE, "k", "dungeon", 0, "run9");
        check("an eligible player still credits after an ineligible one", vet.renown() == 10);

        // Commons
        EarnRig commons = new EarnRig(7, 0);
        EarnService.Result free = commons.award(ALEX, null, "dungeon", 7, null);
        check("no kingdom: the Renown goes to the Commons, with no probation",
                free.renown() == 24 && Treasury.COMMONS.equals(free.renownTarget())
                        && commons.treasury.renown(Treasury.COMMONS) == 24);
        commons.award(STEVE, "k", "dungeon", 0, null);
        check("a later kingdom never receives the held Renown", commons.treasury.renown("k") == 0);
    }

    private static void renownCatalogue() {
        section("Renown catalogue");
        Treasury t = new Treasury();
        Treasury.CatalogEntry hamlet = new Treasury.CatalogEntry("tier_hamlet", "Hamlet", "", 300, false, null, List.of());
        Treasury.CatalogEntry village = new Treasury.CatalogEntry("tier_village", "Village", "", 900, false,
                "tier_hamlet", List.of());
        Treasury.CatalogEntry repeat = new Treasury.CatalogEntry("banner", "Banner", "", 100, true, null, List.of());

        t.creditRenown("k", 1_000, "earn", "x", "");
        check("insufficient balance is refused",
                t.buy("k", new Treasury.CatalogEntry("big", "Big", "", 5_000, false, null, List.of()), "x")
                        == Treasury.BuyStatus.INSUFFICIENT && t.renown("k") == 1_000);
        check("requires is enforced", t.buy("k", village, "x") == Treasury.BuyStatus.REQUIRES_MISSING
                && t.renown("k") == 1_000);
        check("a purchase deducts", t.buy("k", hamlet, "x") == Treasury.BuyStatus.OK && t.renown("k") == 700);
        check("a non-repeatable entry is bought once",
                t.buy("k", hamlet, "x") == Treasury.BuyStatus.ALREADY_BOUGHT && t.renown("k") == 700);
        check("the prerequisite now unlocks the next tier", t.buy("k", village, "x") == Treasury.BuyStatus.INSUFFICIENT);
        check("lifetime earned is untouched by spending", t.renownLifetime("k") == 1_000);
        check("admin add does not inflate lifetime", t.adjustRenown("k", 50, "op")
                && t.renownLifetime("k") == 1_000 && t.renown("k") == 750);
        check("admin remove cannot go negative", !t.adjustRenown("k", -5_000, "op") && t.renown("k") == 750);

        Treasury race = new Treasury();
        race.creditRenown("k", 1_000, "earn", "x", "");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        AtomicLong ok = new AtomicLong();
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 40; i++) {
            pool.submit(() -> {
                await(start);
                if (race.buy("k", repeat, "t") == Treasury.BuyStatus.OK) ok.incrementAndGet();
            });
        }
        start.countDown();
        shutdown(pool);
        check("40 racing buys against 1,000 Renown: exactly 10 succeed, never negative",
                ok.get() == 10 && race.renown("k") == 0 && race.bought("k", "banner") == 10);

        renownRewards();
    }

    /** The rewards the owner approved on 2026-11-11: growth, ceilings, a weekly limit, refunds, prizes, honours. */
    private static void renownRewards() {
        section("Renown rewards");
        long monday = 4 + 7 * 2900;
        Treasury t = new Treasury();
        t.creditRenown("k", 100_000, "earn", "x", "");
        Treasury.CatalogEntry land = new Treasury.CatalogEntry("more_land", "More Land", "", 1200, true, null,
                List.of("charter admin land bonus \"%kingdom%\" 16"), 4, 2, 0, null, false, true);
        long[] paid = new long[5];
        for (int i = 0; i < 5; i++) paid[i] = t.buy("k", land, "lord", monday).price();
        check("land doubles each time: 1,200, 2,400, 4,800, 9,600",
                paid[0] == 1200 && paid[1] == 2400 && paid[2] == 4800 && paid[3] == 9600);
        check("a fifth land purchase is refused and costs nothing",
                t.buy("k", land, "lord", monday).status() == Treasury.BuyStatus.MAXED
                        && t.renown("k") == 100_000 - 18_000 && t.bought("k", "more_land") == 4);

        Treasury.CatalogEntry prize = new Treasury.CatalogEntry("tournament_prize", "Sponsor a Tournament", "", 500,
                true, null, List.of(), 0, 1, 1, null, true, false);
        Treasury.Purchase first = t.buy("k", prize, "lord", monday);
        check("a tournament prize is bought with a prize line", first.status() == Treasury.BuyStatus.OK
                && first.prizeId() == 1 && t.openPrizes().size() == 1);
        check("a second tournament the same week is refused",
                t.buy("k", prize, "lord", monday + 6).status() == Treasury.BuyStatus.WEEK_LIMIT
                        && t.leftThisWeek("k", prize, monday + 6) == 0);
        Treasury.Purchase next = t.buy("k", prize, "lord", monday + 7);
        check("next Monday it can be bought again", next.status() == Treasury.BuyStatus.OK && next.prizeId() == 2);
        check("marking a prize paid takes it off the list",
                t.markPaid(1, "staff") != null && t.openPrizes().size() == 1 && t.openPrizes().get(0).prize().id == 2);
        check("a prize marked twice stays paid by the first", t.markPaid(1, "other").prize().paidBy.equals("staff"));
        check("an unknown prize is null", t.markPaid(99, "staff") == null);

        Treasury.CatalogEntry immunity = new Treasury.CatalogEntry("war_immunity", "War Immunity", "", 2000, true,
                null, List.of(), 0, 1, 0, null, false, true);
        long before = t.renown("k");
        Treasury.Purchase imm = t.buy("k", immunity, "lord", monday);
        check("a refused purchase refunds in full and is not counted",
                imm.status() == Treasury.BuyStatus.OK && t.refund("k", immunity, imm, "lord", monday)
                        && t.renown("k") == before && t.bought("k", "war_immunity") == 0);
        check("a refund cannot be taken twice", !t.refund("k", immunity, imm, "lord", monday) && t.renown("k") == before);
        check("a refund never counts as earned", t.renownLifetime("k") == 100_000);
        Treasury.Purchase week = t.buy("k", prize, "lord", monday + 14);
        check("a refunded prize frees the week and drops its prize line",
                t.refund("k", prize, week, "lord", monday + 14)
                        && t.buy("k", prize, "lord", monday + 14).status() == Treasury.BuyStatus.OK
                        && t.openPrizes().stream().noneMatch(r -> r.prize().id == week.prizeId()));

        Treasury.CatalogEntry laurel = new Treasury.CatalogEntry("honour_laurel", "Laurel of the Builders", "", 1000,
                false, null, List.of(), 0, 1, 0, "Laurel", false, false);
        Treasury.CatalogEntry crown = new Treasury.CatalogEntry("honour_crown", "Crown of the Realm", "", 6000,
                false, "tier_realm", List.of(), 0, 1, 0, "Crown", false, false);
        check("the Crown needs a Realm", t.buy("k", crown, "lord", monday).status() == Treasury.BuyStatus.REQUIRES_MISSING);
        t.buy("k", laurel, "lord", monday);
        check("an honour shows once bought", t.honours("k", List.of(laurel, crown)).equals(List.of("Laurel")));
        check("an honour is bought once", t.buy("k", laurel, "lord", monday).status() == Treasury.BuyStatus.ALREADY_BOUGHT);

        check("the old seven field entry keeps one price and no limits",
                new Treasury.CatalogEntry("a", "A", "", 300, true, null, List.of()).priceAfter(9) == 300);
        check("a growing price saturates instead of overflowing",
                new Treasury.CatalogEntry("a", "A", "", Long.MAX_VALUE / 2, true, null, List.of(), 0, 2, 0, null,
                        false, false).priceAfter(5) == Long.MAX_VALUE);
    }

    private static void earnConcurrency() {
        section("Earn concurrency");

        // eight threads, one run: the kingdom is credited once, never doubled
        EarnRig same = new EarnRig(0, 0);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 8; i++) {
            UUID who = UUID.fromString("00000000-0000-0000-0000-00000000b0" + (10 + i));
            pool.submit(() -> {
                await(start);
                same.award(who, "k", "dungeon", 5, "shared");
            });
        }
        start.countDown();
        shutdown(pool);
        check("eight threads in one run credit the kingdom exactly once", same.treasury.renown("k") == 20);

        // eight threads, distinct runs: every credit lands
        EarnRig many = new EarnRig(0, 0);
        ExecutorService pool2 = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        for (int i = 0; i < 400; i++) {
            int n = i;
            UUID who = UUID.fromString("00000000-0000-0000-0000-00000000c" + String.format("%03d", n));
            pool2.submit(() -> {
                await(go);
                many.award(who, "k", "dungeon", 0, "run" + n);
            });
        }
        go.countDown();
        shutdown(pool2);
        check("400 racing awards to one kingdom never lose or duplicate Renown",
                many.treasury.renown("k") == 4_000 && many.treasury.renownLifetime("k") == 4_000);
        check("and every player was paid their Valor", many.economy.totalSupply(VALOR) == 4_000);
    }

    // ---- inventory arithmetic ----------------------------------------------

    private static void inventoryMath() {
        section("Inventory arithmetic");

        check("counts across stacks", Wallet.count(new int[] {64, 64, 12}) == 140);
        check("counts an empty inventory", Wallet.count(new int[] {}) == 0);

        check("capacity of empty slots", Wallet.freeCapacity(5, new int[] {}, 64) == 320);
        check("capacity includes partial stacks",
                Wallet.freeCapacity(4, new int[] {32, 60}, 64) == 256 + 32 + 4);
        check("full inventory has no capacity",
                Wallet.freeCapacity(0, new int[] {64, 64}, 64) == 0);

        // Diamonds stack to 64 like everything else, but the arithmetic is driven by
        // the item's own stack size rather than a hardcoded 64, so a future
        // currency backed by a stack-of-16 item works with no changes here.
        check("capacity honours a smaller stack size",
                Wallet.freeCapacity(2, new int[] {8}, 16) == 32 + 8);
        check("stack split honours a smaller stack size",
                java.util.Arrays.equals(Wallet.splitIntoStacks(40, 16), new long[] {2, 8}));

        // The spec's worked example: 500 requested, 320 free, cancel entirely.
        check("insufficient capacity is visible before anything moves",
                Wallet.freeCapacity(5, new int[] {}, 64) < 500);

        int[] stacks = {64, 10, 64, 30};
        int[] plan = Wallet.planRemoval(stacks, 100);
        check("removal plan exists when affordable", plan != null);
        check("removal plan takes exactly the amount asked", sum(plan) == 100);
        check("removal plan never takes more than a slot holds", withinSlots(plan, stacks));
        check("removal of the exact total succeeds",
                sum(Wallet.planRemoval(stacks, 168)) == 168);
        check("deposit more than inventory contains yields no plan",
                Wallet.planRemoval(stacks, 169) == null);
        check("deposit from an empty inventory yields no plan",
                Wallet.planRemoval(new int[] {}, 1) == null);
        check("zero removal yields no plan", Wallet.planRemoval(stacks, 0) == null);
        check("negative removal yields no plan", Wallet.planRemoval(stacks, -5) == null);
        check("failed plan cannot be partially applied",
                Wallet.planRemoval(new int[] {5}, 10) == null);

        check("stack split is exact",
                java.util.Arrays.equals(Wallet.splitIntoStacks(5_000, 64), new long[] {78, 8}));
        check("stack split of a whole multiple has no remainder",
                java.util.Arrays.equals(Wallet.splitIntoStacks(128, 64), new long[] {2, 0}));
        check("stack split of zero is empty",
                java.util.Arrays.equals(Wallet.splitIntoStacks(0, 64), new long[] {0, 0}));
    }

    private static void formatting() {
        section("Formatting");
        check("thousands separated", Wallet.format(12_481).equals("12,481"));
        check("small numbers unchanged", Wallet.format(347).equals("347"));
        check("exact thousand", Wallet.format(1_000).equals("1,000"));
        check("millions", Wallet.format(9_000_000).equals("9,000,000"));
        check("zero", Wallet.format(0).equals("0"));
        check("negative", Wallet.format(-1_500).equals("-1,500"));
        check("long max does not throw", Wallet.format(Long.MAX_VALUE).length() > 0);
    }

    // ---- shop ---------------------------------------------------------------

    private static ShopCatalog sampleCatalog() {
        ShopCatalog catalog = new ShopCatalog();
        catalog.put(ShopEntry.of("ice", "minecraft:ice", 64, COIN, 640, "Building Materials"));
        catalog.put(ShopEntry.of("snow", "minecraft:snow_block", 64, COIN, 320, "Building Materials"));
        catalog.put(ShopEntry.of("packed_ice", "minecraft:packed_ice", 64, COIN, 1_280, "Building Materials"));
        catalog.put(ShopEntry.of("ancient_debris", "minecraft:ancient_debris", 1, GEM, 2, "Rare Resources"));
        return catalog;
    }

    private static void shopStarter() {
        section("Shop starter and restock");

        ShopCatalog starter = ShopStarter.catalog();
        check("the starter lists 105 entries, no key used twice", starter.size() == 105);
        boolean allValid = true;
        boolean noGold = true;
        boolean noFarmBooks = true;
        for (ShopEntry e : starter.all()) {
            allValid &= e.isValid() && e.enabled();
            noGold &= !e.itemId().contains("gold") || e.key().equals("gold_ingot");
            String c = e.components() == null ? "" : e.components();
            noFarmBooks &= !c.contains("looting") && !c.contains("fortune") && !c.contains("mending");
        }
        check("every starter entry is valid and enabled", allValid);
        check("nothing gold is sold but the ingot: other gold could be struck at the Mint", noGold);
        ShopEntry ingot = starter.find("gold_ingot").orElseThrow();
        check("a gold ingot costs exactly the 10 Sovereigns the Mint strikes from it",
                ingot.quantity() == 1 && ingot.price().get(CurrencyRegistry.COIN) == 640
                        && ingot.price().size() == 1 && ShopStarter.GOLD_INGOT_MARKS == 640);
        Mint.Plan restruck = Mint.plan(freshMint(), RULES, "gold", 64, 1);
        check("an ingot bought and struck again makes no money",
                restruck.marksStruck() == ingot.price().get(CurrencyRegistry.COIN)
                        && restruck.coinsToPlayer() * 64L < ingot.price().get(CurrencyRegistry.COIN));
        check("no Looting, Fortune or Mending books", noFarmBooks);
        check("categories in shelf order", starter.categories().equals(List.of(
                ShopStarter.BUILDING, ShopStarter.WOOD, ShopStarter.LIGHT, ShopStarter.DYES,
                ShopStarter.GARDEN, ShopStarter.WORKING, ShopStarter.BOOKS, ShopStarter.HONOURS,
                ShopStarter.GOLD)));
        boolean neverCheaper = true;
        for (ShopEntry old : ShopStarter.previous().all()) {
            ShopEntry now = starter.find(old.key()).orElseThrow();
            for (Map.Entry<Currency, Long> line : old.price().entrySet()) {
                neverCheaper &= now.price().getOrDefault(line.getKey(), 0L) >= line.getValue();
            }
        }
        check("no first starter listing got cheaper", neverCheaper);

        ShopCatalog untouched = ShopStarter.previous();
        ShopStarter.Restock first = ShopStarter.restock(untouched);
        check("an untouched old shop: 93 added, 9 repriced, none kept",
                first.added() == 93 && first.updated() == 9 && first.kept() == 0);
        check("it then matches the starter",
                untouched.size() == 105 && untouched.find("sand").orElseThrow().price().get(CurrencyRegistry.COIN) == 1280
                        && untouched.find("book_unbreaking").orElseThrow().category().equals(ShopStarter.BOOKS));
        ShopStarter.Restock again = ShopStarter.restock(untouched);
        check("a second restock changes nothing",
                again.added() == 0 && again.updated() == 0 && again.kept() == 0);

        check("coin prices are ten times the one-Sovereign-an-ingot starter",
                ShopStarter.PRICE_SCALE == 10
                        && starter.find("blue_ice").orElseThrow().price().get(CurrencyRegistry.COIN) == 10_240
                        && starter.find("book_sharpness").orElseThrow().price().get(CurrencyRegistry.COIN) == 12_800);
        check("Valor prices are not scaled",
                starter.find("champion_helm").orElseThrow().price().get(CurrencyRegistry.VALOR) == 150);
        ShopCatalog oneToOne = ShopStarter.atOneSovereignAnIngot();
        ShopStarter.Restock scaled = ShopStarter.restock(oneToOne);
        check("a shop at one Sovereign an ingot: every coin listing is repriced, the ingot added",
                scaled.added() == 1 && scaled.updated() == 101 && scaled.kept() == 0
                        && oneToOne.find("sand").orElseThrow().price().get(CurrencyRegistry.COIN) == 1280);

        ShopCatalog owned = ShopStarter.previous();
        ShopEntry sand = owned.find("sand").orElseThrow();
        owned.put(ShopEntry.of("sand", sand.itemId(), sand.quantity(), CurrencyRegistry.COIN, 40, sand.category()));
        ShopEntry ice = owned.find("ice").orElseThrow();
        owned.put(new ShopEntry(ice.key(), ice.itemId(), ice.quantity(), ice.price(), ice.category(), false,
                ice.components()));
        owned.put(ShopEntry.of("elytra", "minecraft:elytra", 1, CurrencyRegistry.COIN, 9000, "Rare"));
        ShopStarter.Restock mixed = ShopStarter.restock(owned);
        check("a price the owner set is kept",
                mixed.kept() == 1 && owned.find("sand").orElseThrow().price().get(CurrencyRegistry.COIN) == 40);
        check("a disabled starter entry is repriced but stays disabled",
                !owned.find("ice").orElseThrow().enabled()
                        && owned.find("ice").orElseThrow().price().get(CurrencyRegistry.COIN) == 2560);
        check("the owner's own listing is never touched",
                owned.find("elytra").orElseThrow().price().get(CurrencyRegistry.COIN) == 9000);
    }

    private static void shopCatalog() {
        section("Shop catalog");
        ShopCatalog catalog = sampleCatalog();

        check("entry found by key", catalog.find("ice").isPresent());
        check("lookup is case-insensitive", catalog.find("ICE").isPresent());
        check("unknown key is empty", catalog.find("elytra").isEmpty());
        check("blank key is empty", catalog.find("").isEmpty());

        check("categories preserve file order",
                catalog.categories().equals(List.of("Building Materials", "Rare Resources")));
        check("category listing filters correctly",
                catalog.inCategory("Rare Resources").size() == 1);
        check("all entries available by default", catalog.available().size() == 4);

        ShopEntry ice = catalog.find("ice").orElseThrow();
        check("price renders with the currency",
                ice.describePrice().equals("10 Sovereigns"));
        check("plain price uses the plural correctly",
                catalog.find("ancient_debris").orElseThrow().describePrice().equals("2 gems"));

        Map<Currency, Long> both = new LinkedHashMap<>();
        both.put(COIN, 500L);
        both.put(GEM, 1L);
        ShopEntry compound = new ShopEntry("elytra", "minecraft:elytra", 1, both, "Premium", true);
        check("compound price renders both lines",
                compound.describePrice().equals(
                        "7.81 Sovereigns + 1 gem"));

        // Malformed entries are the server owner's typo, and must not crash /shop.
        catalog.put(new ShopEntry("broken", "minecraft:ice", 0, Map.of(COIN, 10L), "X", true));
        check("zero-quantity entry is invalid", !catalog.find("broken").orElseThrow().isValid());
        check("invalid entries are hidden from players", catalog.available().size() == 4);
        catalog.put(new ShopEntry("free", "minecraft:ice", 1, Map.of(COIN, 0L), "X", true));
        check("zero-price entry is invalid", !catalog.find("free").orElseThrow().isValid());
        catalog.put(new ShopEntry("empty_price", "minecraft:ice", 1, Map.of(), "X", true));
        check("priceless entry is invalid", !catalog.find("empty_price").orElseThrow().isValid());

        ShopEntry disabled = new ShopEntry("hidden", "minecraft:ice", 64,
                Map.of(COIN, 10L), "X", false);
        catalog.put(disabled);
        check("disabled entry is still findable by admins", catalog.find("hidden").isPresent());
        check("disabled entry is hidden from players", !catalog.keys().contains("hidden"));

        check("removal works", catalog.remove("ice") && catalog.find("ice").isEmpty());
        check("removing a missing key reports false", !catalog.remove("ice"));
    }

    private static void purchasing() {
        section("Purchasing");
        ShopCatalog catalog = sampleCatalog();
        ShopEntry ice = catalog.find("ice").orElseThrow();
        ShopEntry debris = catalog.find("ancient_debris").orElseThrow();

        EconomyService e = fresh();
        e.set(ALEX, COIN, 1_000);
        e.set(ALEX, GEM, 5);

        List<String> delivered = new ArrayList<>();
        Shop.Delivery ok = (item, qty) -> {
            delivered.add(qty + "x" + item);
            return true;
        };

        Shop.PurchaseResult bought = Shop.buy(e, ALEX, ice, 640, ok);
        check("successful purchase", bought.ok());
        check("currency removed correctly", e.getBalance(ALEX, COIN) == 360);
        check("item granted correctly", delivered.equals(List.of("64xminecraft:ice")));
        check("purchase did not touch the other currency", e.getBalance(ALEX, GEM) == 5);

        Shop.PurchaseResult broke = Shop.buy(e, ALEX, ice, 640, ok);
        check("insufficient currency rejected",
                broke.status() == Shop.PurchaseStatus.INSUFFICIENT_FUNDS);
        check("rejected purchase charges nothing", e.getBalance(ALEX, COIN) == 360);
        check("rejected purchase delivers nothing", delivered.size() == 1);

        Shop.PurchaseResult cramped = Shop.buy(e, ALEX, debris, 0, ok);
        check("insufficient inventory space rejected",
                cramped.status() == Shop.PurchaseStatus.INSUFFICIENT_SPACE);
        check("no space means no charge", e.getBalance(ALEX, GEM) == 5);
        check("no space means no delivery", delivered.size() == 1);

        // The rollback the callback exists to make reachable.
        Shop.PurchaseResult failed = Shop.buy(e, ALEX, debris, 64, (item, qty) -> false);
        check("failed delivery is reported",
                failed.status() == Shop.PurchaseStatus.DELIVERY_FAILED);
        check("failed delivery refunds the money in full", e.getBalance(ALEX, GEM) == 5);

        // A charge that cannot be saved (2026-11-15): refunded before the goods, the save asked once.
        int[] asked = {0};
        Shop.PurchaseResult unsaved = Shop.buy(e, ALEX, "Alex", debris, 64, ok, null, null, 0, null,
                () -> { asked[0]++; return false; });
        check("an unsaved charge is reported", unsaved.status() == Shop.PurchaseStatus.NOT_SAVED);
        check("an unsaved charge is refunded", e.getBalance(ALEX, GEM) == 5);
        check("an unsaved charge delivers nothing", delivered.size() == 1);
        check("the save is asked once, after the charge", asked[0] == 1);
        Shop.PurchaseResult skipped = Shop.buy(e, ALEX, "Alex", debris, 0, ok, null, null, 0, null,
                () -> { asked[0]++; return false; });
        check("no save is asked when nothing was charged",
                skipped.status() == Shop.PurchaseStatus.INSUFFICIENT_SPACE && asked[0] == 1);

        // A delivery that throws must not leave a player charged either.
        boolean threw = false;
        try {
            Shop.buy(e, ALEX, debris, 64, (item, qty) -> {
                throw new IllegalStateException("inventory exploded");
            });
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check("a throwing delivery propagates", threw);
        check("a throwing delivery still refunds", e.getBalance(ALEX, GEM) == 5);

        check("invalid entry cannot be bought",
                Shop.buy(e, ALEX, new ShopEntry("x", "minecraft:ice", 0,
                        Map.of(COIN, 1L), "X", true), 64, ok).status()
                        == Shop.PurchaseStatus.UNAVAILABLE);
        check("disabled entry cannot be bought",
                Shop.buy(e, ALEX, new ShopEntry("x", "minecraft:ice", 1,
                        Map.of(COIN, 1L), "X", false), 64, ok).status()
                        == Shop.PurchaseStatus.UNAVAILABLE);
        check("null entry cannot be bought",
                Shop.buy(e, ALEX, null, 64, ok).status() == Shop.PurchaseStatus.UNAVAILABLE);

        // The shop is a currency sink: money spent leaves the economy entirely.
        EconomyService sink = fresh();
        sink.set(ALEX, COIN, 640);
        long before = sink.totalSupply(COIN);
        Shop.buy(sink, ALEX, ice, 640, ok);
        check("purchases destroy currency rather than moving it",
                sink.totalSupply(COIN) == before - 640);
    }

    // ---- leaderboards -------------------------------------------------------

    private static LeaderboardService board(EconomyService e) {
        return new LeaderboardService(e, NAMES::get);
    }

    private static void leaderboards() {
        section("Leaderboards");
        EconomyService e = fresh();
        e.set(STEVE, COIN, 82_410);
        e.set(ALEX, COIN, 61_290);
        e.set(JAMIE, COIN, 44_912);
        e.set(TAYLOR, COIN, 31_502);
        LeaderboardService board = board(e);

        List<LeaderboardService.Rank> top3 = board.top(COIN, 3);
        check("top 3 has three rows", top3.size() == 3);
        check("ranked highest first", top3.get(0).player().equals(STEVE));
        check("second place correct", top3.get(1).player().equals(ALEX));
        check("third place correct", top3.get(2).player().equals(JAMIE));
        check("rank numbers are 1-based", top3.get(0).rank() == 1 && top3.get(2).rank() == 3);
        check("balances carried through", top3.get(0).balance() == 82_410);

        check("rankOf finds a listed player", board.rankOf(TAYLOR, COIN) == 4);
        check("rankOf returns 0 for a player with no balance",
                board.rankOf(UUID.randomUUID(), COIN) == 0);
        check("participants counts holders", board.participants(COIN) == 4);

        // A hidden player (a staff kingdom's member) is off every board; those below move up; the money stays.
        board.hideWhen(STEVE::equals);
        check("a hidden player is not on the board", board.top(COIN, 4).stream().noneMatch(r -> r.player().equals(STEVE)));
        check("the next player moves up to first", board.top(COIN, 1).get(0).player().equals(ALEX)
                && board.rankOf(ALEX, COIN) == 1);
        check("a hidden player has no rank", board.rankOf(STEVE, COIN) == 0);
        check("a hidden player is not counted", board.participants(COIN) == 3);
        check("a hidden player keeps their money", e.getBalance(STEVE, COIN) == 82_410);
        board.hideWhen(p -> { throw new IllegalStateException("source not ready"); });
        check("a broken rule hides nobody", board.participants(COIN) == 4);
        board.hideWhen(null);
        check("no rule hides nobody", board.rankOf(STEVE, COIN) == 1);

        // Section 9 of the leaderboard spec: zero balances do not appear.
        e.set(TAYLOR, COIN, 0);
        check("zero balance drops off the leaderboard", board.participants(COIN) == 3);
        check("zero balance has no rank", board.rankOf(TAYLOR, COIN) == 0);

        // Section 8: fewer than three players shows only what exists, no filler rows.
        EconomyService sparse = fresh();
        sparse.set(STEVE, COIN, 12_480);
        sparse.set(ALEX, COIN, 4_200);
        LeaderboardService sparseBoard = board(sparse);
        check("two players yield two rows", sparseBoard.top(COIN, 3).size() == 2);
        check("one player yields one row", sparseBoard.top(GEM, 3).isEmpty());

        EconomyService empty = fresh();
        check("empty economy yields an empty leaderboard",
                board(empty).top(COIN, 3).isEmpty());
        check("empty economy does not throw on rank",
                board(empty).rankOf(ALEX, COIN) == 0);

        // Section 5: ties broken alphabetically by current username, deterministically.
        EconomyService tied = fresh();
        tied.set(STEVE, COIN, 100);
        tied.set(ALEX, COIN, 100);
        tied.set(JAMIE, COIN, 100);
        LeaderboardService tiedBoard = board(tied);
        List<LeaderboardService.Rank> order = tiedBoard.top(COIN, 3);
        check("equal balances sort alphabetically",
                order.get(0).player().equals(ALEX)
                        && order.get(1).player().equals(JAMIE)
                        && order.get(2).player().equals(STEVE));

        boolean stable = true;
        for (int i = 0; i < 20; i++) {
            if (!tiedBoard.top(COIN, 3).equals(order)) stable = false;
        }
        check("tie ordering is stable across calls", stable);

        // The bug the tie-break prevents: a name on two pages while another vanishes.
        EconomyService many = fresh();
        Map<UUID, String> names = new HashMap<>();
        for (int i = 0; i < 20; i++) {
            UUID id = UUID.randomUUID();
            names.put(id, "Player" + i);
            many.set(id, COIN, 100);
        }
        LeaderboardService manyBoard = new LeaderboardService(many, names::get);
        Map<UUID, Boolean> seen = new HashMap<>();
        boolean unique = true;
        for (int page = 0; page < 4; page++) {
            for (LeaderboardService.Rank row : manyBoard.top(COIN, 5, page * 5)) {
                if (seen.put(row.player(), true) != null) unique = false;
            }
        }
        check("tied balances paginate without repeats", unique);
        check("tied pagination covers everyone", seen.size() == 20);

        check("offset past the end is empty", manyBoard.top(COIN, 5, 999).isEmpty());
        check("zero limit is empty", manyBoard.top(COIN, 0).isEmpty());
        check("negative offset is empty", manyBoard.top(COIN, 5, -1).isEmpty());

        // Section 18: the login count is a parameter, never a hardcoded 3.
        check("top count is configurable upward", manyBoard.top(COIN, 5).size() == 5);
        check("top count is configurable downward", manyBoard.top(COIN, 1).size() == 1);

        // Section 20: identity is the UUID; a rename moves the label, not the account.
        EconomyService renamed = fresh();
        renamed.set(STEVE, COIN, 500);
        Map<UUID, String> mutable = new HashMap<>(NAMES);
        LeaderboardService renameBoard = new LeaderboardService(renamed, mutable::get);
        int rankBefore = renameBoard.rankOf(STEVE, COIN);
        mutable.put(STEVE, "SteveTheBuilder");
        check("a rename does not create a second account",
                renameBoard.participants(COIN) == 1);
        check("a rename preserves the balance", renamed.getBalance(STEVE, COIN) == 500);
        check("a rename preserves the rank",
                renameBoard.rankOf(STEVE, COIN) == rankBefore);
    }

    private static void leaderboardMultiCurrency() {
        section("Leaderboards across currencies");
        EconomyService e = fresh();
        e.set(STEVE, COIN, 82_410);
        e.set(ALEX, COIN, 61_290);
        e.set(JAMIE, COIN, 44_912);
        e.set(TAYLOR, GEM, 91);
        e.set(STEVE, GEM, 37);
        e.set(ALEX, GEM, 24);
        LeaderboardService board = board(e);

        check("cobblestone ranking is led by the cobblestone holder",
                board.top(COIN, 3).get(0).player().equals(STEVE));
        check("diamond ranking is led by the diamond holder",
                board.top(GEM, 3).get(0).player().equals(TAYLOR));
        check("a cobblestone-only player is absent from the diamond board",
                board.rankOf(JAMIE, GEM) == 0);
        check("a diamond-only player is absent from the cobblestone board",
                board.rankOf(TAYLOR, COIN) == 0);
        check("the same player holds different ranks in each currency",
                board.rankOf(STEVE, COIN) == 1 && board.rankOf(STEVE, GEM) == 2);

        // Section 25 of the leaderboard spec: the board tracks the economy live.
        e.deposit(JAMIE, COIN, 100_000);
        check("depositing updates the ranking",
                board.top(COIN, 1).get(0).player().equals(JAMIE));
        e.withdraw(JAMIE, COIN, 100_000);
        check("withdrawing updates the ranking",
                board.top(COIN, 1).get(0).player().equals(STEVE));

        int alexBefore = board.rankOf(ALEX, GEM);
        e.transfer(TAYLOR, ALEX, GEM, 80);
        check("paying updates the sender's rank", board.rankOf(TAYLOR, GEM) == 3);
        check("paying updates the recipient's rank",
                board.rankOf(ALEX, GEM) == 1 && alexBefore == 3);
        check("a diamond payment left the cobblestone board alone",
                board.top(COIN, 1).get(0).player().equals(STEVE));
    }

    // ---- harness ------------------------------------------------------------

    private static EconomyService fresh() {
        return new CharterCurrency(AccountStore.inMemory());
    }

    /** A store that actually keeps what it is told, so a restart can be simulated. */
    private static final class RecordingStore implements AccountStore {
        final Map<UUID, Map<String, Long>> saved = new HashMap<>();
        @Override public Map<UUID, Map<String, Long>> load() { return Map.of(); }
        @Override public void put(UUID player, Map<String, Long> balances) {
            saved.put(player, new HashMap<>(balances));
        }
        @Override public void flushNow() { }
        AccountStore asSourceOfTruth() {
            return new AccountStore() {
                @Override public Map<UUID, Map<String, Long>> load() { return new HashMap<>(saved); }
                @Override public void put(UUID p, Map<String, Long> b) {
                    saved.put(p, new HashMap<>(b));
                }
                @Override public void flushNow() { }
            };
        }
    }

    private static long sum(int[] plan) {
        if (plan == null) return -1;
        long t = 0;
        for (int p : plan) t += p;
        return t;
    }

    private static boolean withinSlots(int[] plan, int[] stacks) {
        if (plan == null) return false;
        for (int i = 0; i < plan.length; i++) {
            if (plan[i] < 0 || plan[i] > stacks[i]) return false;
        }
        return true;
    }

    private static void await(CountDownLatch latch) {
        try { latch.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }

    private static void shutdown(ExecutorService pool) {
        pool.shutdown();
        try { pool.awaitTermination(60, TimeUnit.SECONDS); }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }

    // ---- analytics -------------------------------------------------------------

    private static java.util.Map<String, Object> ev(Object... kv) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    /** A player's payments read back from event lines (owner, 2026-11-12, for staff and Charter's Discord bot). */
    private static void paymentHistory() {
        section("Payment history");
        String bob = "00000000-0000-0000-0000-0000000000b0";
        String amy = "00000000-0000-0000-0000-0000000000a0";
        java.util.function.Function<java.util.Map<String, Object>, Optional<PaymentHistory.Line>> forBob =
                e -> PaymentHistory.lineFor(e, bob);

        java.util.Map<String, Object> pay = ev("ts", 1000L, "type", "pay", "player", bob, "name", "Bob",
                "currency", "coin", "amount", 640L, "to", amy, "toName", "Amy");
        PaymentHistory.Line out = forBob.apply(pay).orElseThrow();
        check("a /pay is out for the payer, to the payee by name",
                out.direction().equals("out") && out.other().equals("Amy") && amy.equals(out.otherId())
                        && out.marks() == 640 && out.at() == 1000 && out.kind().equals("pay"));
        PaymentHistory.Line in = PaymentHistory.lineFor(pay, amy).orElseThrow();
        check("and in for the payee, from the payer", in.direction().equals("in") && in.other().equals("Bob")
                && bob.equals(in.otherId()));
        check("a third player does not see it",
                PaymentHistory.lineFor(pay, "00000000-0000-0000-0000-0000000000c0").isEmpty());
        check("a UUID in other case still matches", PaymentHistory.lineFor(pay, bob.toUpperCase()).isPresent());

        check("staff adding is in, by the staff name",
                forBob.apply(ev("ts", 2L, "type", "admin_balance", "player", bob, "currency", "coin", "amount", 64L,
                        "op", "add", "delta", 64L, "by", "Kris")).map(l -> l.direction().equals("in")
                        && l.other().equals("Kris") && l.marks() == 64 && l.kind().equals("admin")).orElse(false));
        check("staff removing is out, as a positive amount",
                forBob.apply(ev("ts", 2L, "type", "admin_balance", "player", bob, "currency", "coin", "amount", 0L,
                        "op", "remove", "delta", -128L, "by", "Kris")).map(l -> l.direction().equals("out")
                        && l.marks() == 128).orElse(false));
        check("a fine is out, with the kingdom it went to",
                forBob.apply(ev("ts", 2L, "type", "admin_balance", "player", bob, "currency", "coin", "amount", 0L,
                        "op", "fine", "delta", -320L, "to", "org:k", "by", "Kris")).map(l -> l.kind().equals("fine")
                        && "org:k".equals(l.otherId()) && l.marks() == 320).orElse(false));
        check("a set that changed nothing is not a payment",
                forBob.apply(ev("ts", 2L, "type", "admin_balance", "player", bob, "currency", "coin", "amount", 5L,
                        "op", "set", "delta", 0L, "by", "Kris")).isEmpty());
        check("Valor moved by staff is not a coin payment",
                forBob.apply(ev("ts", 2L, "type", "admin_balance", "player", bob, "currency", "valor", "amount", 5L,
                        "op", "add", "delta", 5L, "by", "Kris")).isEmpty());
        check("a treasury paying the player is in, from the kingdom",
                forBob.apply(ev("ts", 3L, "type", "treasury_pay", "player", bob, "kingdom", "org:k", "currency", "coin",
                        "amount", 192L, "to", "bank", "by", "Kris")).map(l -> l.direction().equals("in")
                        && "org:k".equals(l.otherId()) && "by Kris".equals(l.reason())).orElse(false));
        check("a Fortune Ticket's Sovereigns are in, with the reason",
                forBob.apply(ev("ts", 4L, "type", "external_credit", "player", bob, "currency", "coin", "amount", 640L,
                        "reason", "fortune_ticket")).map(l -> l.direction().equals("in") && l.kind().equals("external")
                        && "fortune_ticket".equals(l.reason())).orElse(false));
        check("a Fortune stake is out",
                forBob.apply(ev("ts", 4L, "type", "external_charge", "player", bob, "currency", "coin", "amount", 320L,
                        "reason", "fortune_stake")).map(l -> l.direction().equals("out")).orElse(false));
        check("Charter paying the wallet is in; charging it is out",
                forBob.apply(ev("ts", 5L, "type", "charter_credit", "player", bob, "currency", "coin", "amount", 64L,
                        "to", "wallet", "reason", "merc pay")).map(l -> l.direction().equals("in")).orElse(false)
                        && forBob.apply(ev("ts", 5L, "type", "charter_charge", "player", bob, "currency", "coin",
                        "amount", 64L, "from", "wallet", "reason", "bounty")).map(l -> l.direction().equals("out")).orElse(false));
        check("deposits, withdrawals, strikes and the shop are not payments",
                forBob.apply(ev("ts", 6L, "type", "deposit", "player", bob, "currency", "coin", "amount", 64L)).isEmpty()
                        && forBob.apply(ev("ts", 6L, "type", "withdraw", "player", bob, "currency", "coin", "amount", 64L)).isEmpty()
                        && forBob.apply(ev("ts", 6L, "type", "strike", "player", bob, "currency", "coin", "amount", 64L)).isEmpty()
                        && forBob.apply(ev("ts", 6L, "type", "shop_purchase", "player", bob, "currency", "coin", "amount", 64L)).isEmpty());
        check("the map Charter gets has every key",
                out.toMap().keySet().equals(java.util.Set.of("at", "direction", "kind", "other", "otherId", "marks", "reason")));
    }

    /** Weekly Kingdom Orders (owner, 2026-11-12): sizing, the half rule, Valor by share, the weekly cap, Renown. */
    /** Spawn turn-ins (owner, 2026-11-13): a few full stacks a day, in all or for each item, a new day starts fresh. */
    /** Coin earned from a dungeon clear (owner, 2026-11-14: "track it"). */
    private static void dungeonIncome() {
        section("Dungeon income");
        String bob = "00000000-0000-0000-0000-0000000000b0";
        java.util.Map<String, Object> clear = ev("ts", 5L, "type", "income", "player", bob, "name", "Bob",
                "currency", "coin", "amount", 11520L, "source", "dungeon");
        Analytics.DayFlows flows = new Analytics.DayFlows();
        flows.add(clear);
        flows.add(clear);
        check("income counts as coin created, under its source",
                flows.created.get("dungeon") == 23040L && flows.destroyed.isEmpty());
        PaymentHistory.Line line = PaymentHistory.lineFor(clear, bob).orElseThrow();
        check("income is in the player's payments, from its source",
                line.direction().equals("in") && line.other().equals("dungeon") && line.marks() == 11520
                        && line.kind().equals("external"));
        check("another player does not see it",
                PaymentHistory.lineFor(clear, "00000000-0000-0000-0000-0000000000c0").isEmpty());
        PlayerBook book = new PlayerBook();
        book.addIncome("dungeon", 100, 11520);
        book.addIncome("dungeon", 100, 16640);
        book.addIncome("dungeon", 99, 64);
        book.addIncome("dungeon", 100, 0);
        check("the day's dungeon income adds up",
                book.stat(PlayerBook.incomeStat("dungeon"), 100, 1) == 28160
                        && book.stat(PlayerBook.incomeStat("dungeon"), 100, 7) == 28224);
        check("the sources with income are listed", book.incomeSources().equals(new java.util.TreeSet<>(List.of("dungeon"))));
    }

    private static void kingdomTitles() {
        int[] dirty = {0};
        KingdomTitles titles = new KingdomTitles(new KingdomTitles.State(), () -> dirty[0]++);
        check("kingdom titles: none built in", titles.all().isEmpty() && titles.of("org:a").isEmpty() && titles.of(null).isEmpty());
        check("kingdom titles: plain short text passes",
                KingdomTitles.problem("Innkeepers of the Realm") == null && KingdomTitles.problem("  Gold  ") == null);
        check("kingdom titles: blank, too long and colour codes are refused",
                KingdomTitles.problem("") != null && KingdomTitles.problem("   ") != null && KingdomTitles.problem(null) != null
                        && KingdomTitles.problem("x".repeat(KingdomTitles.MAX_LENGTH + 1)) != null
                        && KingdomTitles.problem("x".repeat(KingdomTitles.MAX_LENGTH)) == null
                        && KingdomTitles.problem("Bad \u00a7cColour") != null && KingdomTitles.problem("two\nlines") != null);
        check("kingdom titles: set holds it, trimmed, and asks for a save",
                titles.set("org:a", "  Innkeepers of the Realm ").isEmpty()
                        && titles.of("org:a").orElse("").equals("Innkeepers of the Realm") && dirty[0] == 1);
        check("kingdom titles: setting again returns the old one",
                titles.set("org:a", "Tavern Kings").orElse("").equals("Innkeepers of the Realm")
                        && titles.of("org:a").orElse("").equals("Tavern Kings"));
        titles.set("org:b", "Bakers");
        check("kingdom titles: list is by kingdom id",
                titles.all().keySet().stream().toList().equals(java.util.List.of("org:a", "org:b")));
        KingdomTitles reloaded = new KingdomTitles(titles.locked(st -> st), null);
        check("kingdom titles: survive a restart", reloaded.of("org:b").orElse("").equals("Bakers")
                && reloaded.of("org:a").orElse("").equals("Tavern Kings"));
        check("kingdom titles: clear removes one and says whether it had one",
                titles.clear("org:a") && titles.of("org:a").isEmpty() && !titles.clear("org:a") && titles.of("org:b").isPresent());
        KingdomTitles.State hand = new KingdomTitles.State();
        hand.titles.put("org:ok", "  Bakers  ");
        hand.titles.put("org:colour", "Bad \u00a7cColour");
        hand.titles.put("org:long", "x".repeat(KingdomTitles.MAX_LENGTH + 1));
        hand.titles.put("org:blank", "   ");
        java.util.List<String> dropped = KingdomTitles.sanitize(hand);
        check("kingdom titles: a hand edited file loses the bad titles and keeps the good one trimmed",
                dropped.size() == 3 && dropped.containsAll(java.util.List.of("org:colour", "org:long", "org:blank"))
                        && hand.titles.size() == 1 && hand.titles.get("org:ok").equals("Bakers")
                        && KingdomTitles.sanitize(null).isEmpty());
        KingdomTitles.State blank = new KingdomTitles.State();
        blank.titles = null;
        check("kingdom titles: a missing or empty file state is tolerated",
                new KingdomTitles(null, null).all().isEmpty() && new KingdomTitles(blank, null).all().isEmpty());
    }

    private static void statsBoard() {
        check("short numbers: full to 9,999, then one cut decimal and a letter",
                Wallet.shortNumber(0).equals("0") && Wallet.shortNumber(9_999).equals("9,999")
                        && Wallet.shortNumber(10_000).equals("10K") && Wallet.shortNumber(12_449).equals("12.4K")
                        && Wallet.shortNumber(125_000).equals("125K") && Wallet.shortNumber(999_999).equals("999.9K")
                        && Wallet.shortNumber(1_250_000).equals("1.2M") && Wallet.shortNumber(3_400_000_000L).equals("3.4B")
                        && Wallet.shortNumber(-12_449).equals("-12.4K"));
        java.util.List<StatsBoard.Line> big = StatsBoard.lines(64L * 2_500_000, 215, 1_500_000, 125_000L, 10_400);
        check("stats sidebar: exact coin, the rest shortened like the name tag (owner, 2026-12-01)",
                big.get(1).text().equals("Sovereigns 2,500,000") && big.get(2).text().equals("Valor 215/1.5M")
                        && big.get(3).text().equals("Renown 125K") && big.get(4).text().endsWith(" 10.4K"));
        java.util.List<StatsBoard.Line> lines = StatsBoard.lines(64L * 2261 + 63, 215, 1500, 4300L, 1200);
        java.util.List<String> text = new java.util.ArrayList<>();
        for (StatsBoard.Line l : lines) text.add(l.text());
        check("stats sidebar: the owner's layout, whole Sovereigns with commas (" + text + ")",
                text.equals(java.util.List.of("------", "Sovereigns 2,261", "Valor 215/1,500", "Renown 4,300", "World PvP rating 1,200",
                        "--------")));
        java.util.List<StatsBoard.Line> bare = StatsBoard.lines(0, 0, 0, null, null);
        check("stats sidebar: a dash with no kingdom and no rating",
                bare.get(3).text().equals("Renown -") && bare.get(4).text().equals("World PvP rating -")
                        && bare.get(1).text().equals("Sovereigns 0") && bare.get(2).text().equals("Valor 0/0"));
        check("stats sidebar: lifetime Valor never shows below what is left",
                StatsBoard.lines(0, 300, 120, null, null).get(2).text().equals("Valor 300/300"));
        check("stats sidebar: an icon on each value line, none on the rules, never in the plain text",
                lines.get(0).icon() == 0 && lines.get(5).icon() == 0 && lines.get(1).icon() == StatsBoard.COIN
                        && lines.get(2).icon() == StatsBoard.STAR && lines.get(3).icon() == StatsBoard.CROWN
                        && lines.get(4).icon() == StatsBoard.SWORDS
                        && text.stream().noneMatch(x -> x.chars().anyMatch(c -> c >= 0xE000 && c <= 0xF8FF)));
        check("stats sidebar: every line name differs and fits 40 characters",
                new java.util.HashSet<>(text).size() == text.size() && text.stream().allMatch(x -> x.length() <= 40));
        int[] dirty = {0};
        java.util.UUID a = java.util.UUID.randomUUID();
        StatsBoard board = new StatsBoard(new StatsBoard.State(), () -> dirty[0]++);
        check("stats sidebar: on by default", board.shown(a));
        boolean on = board.toggle(a);
        check("stats sidebar: /stats turns it off and asks for a save", !on && !board.shown(a) && dirty[0] == 1);
        StatsBoard.State saved = board.locked(st -> st);
        StatsBoard reloaded = new StatsBoard(saved, null);
        check("stats sidebar: off is remembered after a restart", !reloaded.shown(a));
        check("stats sidebar: /stats again turns it back on", reloaded.toggle(a) && reloaded.shown(a)
                && reloaded.locked(st -> st.off.isEmpty()));
        StatsBoard.State hand = new StatsBoard.State();
        hand.off.add("not a uuid");
        check("stats sidebar: a bad line in the file is skipped", new StatsBoard(hand, null).shown(a));
    }

    private static void marketBook() {
        int[] o0 = MarketBook.origin(0), o1 = MarketBook.origin(1), o64 = MarketBook.origin(64);
        check("market: plots on a chunk grid with a chunk of void between",
                o0[0] == 0 && o0[2] == 0 && o1[0] == 32 && o1[2] == 0 && o64[0] == 0 && o64[2] == 32
                        && o1[0] % 16 == 0 && o64[2] % 16 == 0);
        check("market: the slot under a column, none in the gaps",
                MarketBook.slotAt(5, 5) == 0 && MarketBook.slotAt(33, 15) == 1 && MarketBook.slotAt(16, 5) == -1
                        && MarketBook.slotAt(5, 20) == -1 && MarketBook.slotAt(3, 40) == 64 && MarketBook.slotAt(-1, 3) == -1);
        check("market: building space is the plot's columns, floor up, 32 tall",
                MarketBook.inBuildSpace(1, 32, 64, 0) && MarketBook.inBuildSpace(1, 47, 95, 15)
                        && !MarketBook.inBuildSpace(1, 47, 96, 15) && !MarketBook.inBuildSpace(1, 48, 70, 0)
                        && !MarketBook.inBuildSpace(1, 40, 63, 4) && !MarketBook.inBuildSpace(0, 40, 70, 4));
        check("market: the exit lodestone and button, nothing else",
                MarketBook.isExit(40, 65, 15) && MarketBook.isExit(40, 66, 15) && !MarketBook.isExit(40, 67, 15)
                        && !MarketBook.isExit(41, 65, 15));
        MarketBook.SignAsk ask = MarketBook.readSign("[Shop]", "25", "16");
        check("market: a sign reads price and count", ask != null && ask.priceMarks() == 25 * 64 && ask.count() == 16);
        check("market: half Sovereigns, a blank count is 1",
                MarketBook.readSign("shop", "2.5", "").priceMarks() == 160 && MarketBook.readSign("shop", "1", null).count() == 1);
        check("market: not a shop sign without the word", MarketBook.readSign("hello", "25", "1") == null);
        check("market: a bad price or count is refused",
                MarketBook.readSign("[shop]", "free", "1").priceMarks() == -1
                        && MarketBook.readSign("[shop]", "0", "1").priceMarks() == -1
                        && MarketBook.readSign("[shop]", "5", "65").priceMarks() == -1
                        && MarketBook.readSign("[shop]", "5", "-2").priceMarks() == -1
                        && MarketBook.readSign("[shop]", "1.234", "1").priceMarks() == -1);
        check("market: a bad price says fix line 2, a bad amount says fix line 3",
                MarketBook.BAD_PRICE.equals(MarketBook.readSign("[SHOP]", "free", "").problem())
                        && MarketBook.BAD_PRICE.equals(MarketBook.readSign("[shop]", "", "").problem())
                        && MarketBook.BAD_AMOUNT.equals(MarketBook.readSign("[shop]", "5", "100").problem())
                        && MarketBook.readSign("[shop]", "5", "").problem() == null);
        check("market: the help sign fits a sign and is not a shop sign",
                java.util.Arrays.stream(MarketBook.HELP_SIGN).allMatch(x -> x.length() <= 15)
                        && MarketBook.readSign(MarketBook.HELP_SIGN[0], MarketBook.HELP_SIGN[1], MarketBook.HELP_SIGN[2]) == null);
        check("market: help text has no dashes", MarketBook.HELP.stream().noneMatch(x -> x.contains("--") || x.contains("\u2014")));
        String[] lines = MarketBook.signLines("Enchanted Golden Apple", 16, 25 * 64, "Bob");
        check("market: sign lines fit a sign (" + String.join("|", lines) + ")",
                lines[1].length() <= 15 && lines[2].equals("16 for 25") && lines[3].equals("Bob"));

        int[] dirty = {0};
        MarketBook book = new MarketBook(new MarketBook.State(), () -> dirty[0]++);
        java.util.UUID a = java.util.UUID.randomUUID(), b = java.util.UUID.randomUUID();
        MarketBook.Plot pa = book.grant(a, "Ann");
        MarketBook.Plot pb = book.grant(b, "Bob");
        check("market: the steps show once per player", book.firstHelp(a) && !book.firstHelp(a) && book.firstHelp(b));
        check("market: plots go to the first free slots, one each",
                pa.slot == 0 && pb.slot == 1 && book.grant(a, "Ann") == null && book.plotByName("bob") == pb);
        MarketBook.Shop cheap = shop(b, "Bob", "Oak Log", 64, 640, 100, 33);
        MarketBook.Shop dear = shop(a, "Ann", "Oak Log", 64, 6400, 200, 1);
        MarketBook.Shop out = shop(a, "Ann", "Apple", 1, 64, 0, 2);
        MarketBook.Shop dia = shop(b, "Bob", "Diamond", 1, 640, 5, 34);
        book.addShop(cheap);
        book.addShop(dear);
        book.addShop(out);
        book.addShop(dia);
        java.util.List<MarketBook.Shop> all = book.listing("");
        check("market: in stock first, by name, cheapest first",
                all.get(0) == dia && all.get(1) == cheap && all.get(2) == dear && all.get(3) == out);
        check("market: search by item name, any case", book.listing("oak").size() == 2 && book.listing("APP").size() == 1);
        check("market: one shop per sign", book.shopAt(33, 70, 2) == cheap && book.removeShop(33, 70, 2)
                && book.shopAt(33, 70, 2) == null && !book.removeShop(33, 70, 2));
        book.rename(b, "Bobby");
        check("market: a new name follows the owner", pb.ownerName.equals("Bobby") && dia.ownerName.equals("Bobby"));
        MarketBook.Back back = new MarketBook.Back();
        back.dimension = "minecraft:overworld";
        back.x = 10;
        book.rememberBack(a, back);
        MarketBook again = new MarketBook(book.locked(st -> st), null);
        check("market: the way back survives a restart and is used once",
                again.hasBack(a) && again.takeBack(a).x == 10 && again.takeBack(a) == null);
    }

    private static MarketBook.Shop shop(java.util.UUID owner, String name, String item, int count, long price,
                                        int stock, int x) {
        MarketBook.Shop s = new MarketBook.Shop();
        s.owner = owner.toString();
        s.ownerName = name;
        s.itemName = item;
        s.item = "{}";
        s.count = count;
        s.priceMarks = price;
        s.stock = stock;
        s.x = x;
        s.y = 70;
        s.z = 2;
        return s;
    }

    private static void votes() {
        try {
            java.security.KeyPair keys = VoteProtocol.newKeys();
            javax.crypto.Cipher rsa = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(javax.crypto.Cipher.ENCRYPT_MODE, keys.getPublic());
            byte[] block = rsa.doFinal("VOTE\nminecraft-server-list.com\nBob\n1.2.3.4\n1764400000\n"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            VoteProtocol.Vote v1 = VoteProtocol.parseV1(block, VoteProtocol.privateKey(VoteProtocol.encode(keys.getPrivate())));
            check("votifier v1: a sample block decrypts to its vote", block.length == VoteProtocol.V1_BLOCK
                    && v1.service().equals("minecraft-server-list.com") && v1.username().equals("Bob")
                    && v1.address().equals("1.2.3.4"));
            java.security.KeyPair other = VoteProtocol.newKeys();
            boolean wrongKey = false;
            try {
                VoteProtocol.parseV1(block, other.getPrivate());
            } catch (Exception e) {
                wrongKey = true;
            }
            check("votifier v1: a block for another key is refused", wrongKey);
            String pubText = VoteProtocol.encode(keys.getPublic());
            String pem = "-----BEGIN PRIVATE KEY-----" + (char) 10 + VoteProtocol.encode(keys.getPrivate()).replaceAll("(.{64})", "$1" + (char) 10)
                    + (char) 10 + "-----END PRIVATE KEY-----" + (char) 10;
            check("votifier keys: a classic key pair loads, PEM wrapped too, and is known as a pair",
                    VoteProtocol.pair(VoteProtocol.publicKey(pubText), VoteProtocol.privateKey(pem))
                            && !VoteProtocol.pair(other.getPublic(), keys.getPrivate()));
            check("votifier: the greeting carries the challenge, and the v2 magic is 0x733A",
                    VoteProtocol.greeting("abc").equals("VOTIFIER 2 abc\n") && VoteProtocol.isV2(0x733A) && !VoteProtocol.isV2(0x1234));

            String payload = "{\"serviceName\":\"TopG\",\"username\":\".Ann\",\"address\":\"5.6.7.8\","
                    + "\"timestamp\":1764400000000,\"challenge\":\"c0ffee\"}";
            String sig = java.util.Base64.getEncoder().encodeToString(VoteProtocol.hmac("secret", payload));
            String msg = "{\"payload\":\"" + VoteProtocol.escape(payload) + "\",\"signature\":\"" + sig + "\"}";
            VoteProtocol.Vote v2 = VoteProtocol.parseV2(msg, Map.of("default", "secret"), "c0ffee");
            check("votifier v2: a signed sample reads, the default token signs it", v2.service().equals("TopG")
                    && v2.username().equals(".Ann") && v2.timestamp().equals("1764400000000"));
            check("votifier v2: a service's own token wins over default",
                    VoteProtocol.parseV2(msg, Map.of("TopG", "secret", "default", "nope"), "c0ffee").username().equals(".Ann"));
            String[] refusals = {"badtoken", "badchallenge", "tampered"};
            int refused = 0;
            for (String r : refusals) {
                try {
                    switch (r) {
                        case "badtoken" -> VoteProtocol.parseV2(msg, Map.of("default", "other"), "c0ffee");
                        case "badchallenge" -> VoteProtocol.parseV2(msg, Map.of("default", "secret"), "beef");
                        default -> VoteProtocol.parseV2(msg.replace("Ann", "Eve"), Map.of("default", "secret"), "c0ffee");
                    }
                } catch (Exception e) {
                    refused++;
                }
            }
            check("votifier v2: a wrong token, a wrong challenge or a changed payload is refused", refused == 3);
            check("votifier: the flat JSON reader takes escapes and refuses nesting",
                    VoteProtocol.flatJson("{\"a\":\"x\\\"y\\u0041\",\"n\":12,\"z\":null}").get("a").equals("x\"yA")
                            && "12".equals(VoteProtocol.flatJson("{\"n\": 12}").get("n")) && threw(() -> VoteProtocol.flatJson("{\"a\":{}}")));
            // Review H2: the default token never speaks for a site with a token of its own, in any case.
            boolean stolen = false;
            try {
                VoteProtocol.parseV2(msg, Map.of("topg", "own", "default", "secret"), "c0ffee");
            } catch (Exception e) {
                stolen = true;
            }
            check("votifier v2: a site with its own token refuses one signed with default", stolen
                    && "own".equals(VoteProtocol.token(Map.of("TOPG", "own", "default", "d"), "TopG"))
                    && "d".equals(VoteProtocol.token(Map.of("other", "o", "default", "d"), "TopG")));
            check("votifier: packet text is made safe for the log", VoteProtocol.printable("Bo" + (char) 10 + "b" + (char) 27 + "[31m")
                    .equals("Bob[31m") && VoteProtocol.printable("x".repeat(100)).length() == 67);
            voteListener(keys);
        } catch (Exception e) {
            check("votifier: no exception in the protocol tests (" + e + ")", false);
        }

        VoteBook book = new VoteBook(null, () -> { });
        long t = 1_764_400_000_000L;
        check("votes: the first vote a site counts, again inside 24 hours does not",
                book.count("Bob", "MSL", t) && !book.count("Bob", "MSL", t + VoteBook.DAY_MS - 1)
                        && book.count("Bob", "Other", t + 1));
        check("votes: 24 hours on it counts again, and the wait is told", book.waitLeft("Bob", "MSL", t + 1000)
                == VoteBook.DAY_MS - 1000 && book.count("Bob", "MSL", t + VoteBook.DAY_MS) && !book.votedToday("Ann", "MSL", t)
                && !book.votedAll("Bob", List.of("MSL", "Other"), t + VoteBook.DAY_MS + 2)
                && book.votedAll("Bob", List.of("MSL"), t + VoteBook.DAY_MS + 2));
        // Review M3: Java "Bob" and Bedrock ".bob" are two players.
        java.util.Set<String> accounts = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        accounts.addAll(List.of("Bob", ".bob", ".Cid"));
        check("votes: a plain name is the Java account when there is one, the dot is kept, and a dotless Bedrock "
                        + "name finds its account only when no Java one has it",
                VoteBook.account("bob", accounts::contains).equals("bob") && VoteBook.account(".bob", accounts::contains).equals(".bob")
                        && VoteBook.account("cid", accounts::contains).equals(".cid")
                        && VoteBook.account("Dan", accounts::contains).equals("Dan")
                        && !VoteBook.nameKey(".bob").equals(VoteBook.nameKey("bob")));
        VoteBook moves = new VoteBook(null, () -> { });
        UUID cid = UUID.randomUUID();
        moves.count(VoteBook.nameKey("cid"), "MSL", t);
        moves.owe(VoteBook.nameKey("cid"), 2);
        moves.count(VoteBook.uuidKey(cid), "MSL", t - 5);
        moves.owe(VoteBook.uuidKey(cid), 1);
        moves.adopt(VoteBook.nameKey("cid"), VoteBook.uuidKey(cid));
        check("votes: a name record moves to the UUID at login, the later vote kept, keys added",
                moves.waitLeft(VoteBook.uuidKey(cid), "MSL", t) == VoteBook.DAY_MS && moves.owed(VoteBook.uuidKey(cid)) == 3
                        && !moves.knows(VoteBook.nameKey("cid")));
        check("votes: owed keys come in stacks of 64", VoteBook.stacks(130).equals(List.of(64, 64, 2))
                && VoteBook.stacks(0).isEmpty() && VoteBook.stacks(64).equals(List.of(64)));
        check("votes: the saved state is written under the lock", book.locked(st -> st.lastVote.containsKey("Bob")));
        VoteBook days = new VoteBook(null, () -> { });
        long noon = 20_000L * VoteBook.DAY_MS + VoteBook.DAY_MS / 2;
        days.count("Eve", "A", noon);
        check("votes: the all sites bonus waits for every site that day", !days.bonusDue("Eve", List.of("A", "B"), noon)
                && days.doneToday("Eve", List.of("A", "B"), noon) == 1);
        days.count("Eve", "B", noon + 1000);
        check("votes: the all sites bonus pays once a UTC day", days.bonusDue("Eve", List.of("A", "B"), noon + 1000)
                && !days.bonusDue("Eve", List.of("A", "B"), noon + 2000));
        check("votes: no bonus with one site", days.count("Fay", "A", noon) && !days.bonusDue("Fay", List.of("A"), noon));
        check("votes: yesterday's votes do not count toward today", days.doneToday("Eve", List.of("A", "B"),
                noon + VoteBook.DAY_MS) == 0);
        book.owe("name:cam", 1);
        book.owe("name:cam", 1);
        check("votes: keys owed while offline add up and are paid once", book.owed("name:cam") == 2
                && book.takeOwed("name:cam") == 2 && book.takeOwed("name:cam") == 0);
        VoteBook.State saved = new VoteBook.State();
        saved.owed.put("Dee", 3);
        saved.crates = null;
        VoteBook back = new VoteBook(saved, () -> { });
        check("votes: the offline queue survives a restart", back.takeOwed("Dee") == 3 && back.crates().isEmpty());
        List<VoteBook.Prize> table = List.of(new VoteBook.Prize(3, 10, 0, null, 1, "a"),
                new VoteBook.Prize(1, 0, 5, null, 1, "b"), new VoteBook.Prize(0, 999, 0, null, 1, "never"));
        java.util.Random dice = new java.util.Random(7);
        int a = 0;
        int never = 0;
        for (int i = 0; i < 4000; i++) {
            VoteBook.Prize p = VoteBook.pick(table, dice);
            if (p.name().equals("a")) a++;
            if (p.name().equals("never")) never++;
        }
        check("votes: the crate picks by weight, and a weight of 0 never", never == 0 && a > 2800 && a < 3200
                && VoteBook.pick(List.of(), dice) == null);
    }

    /** Review H1: the Votifier socket on 127.0.0.1, port 0, with real connections. */
    private static void voteListener(java.security.KeyPair keys) throws Exception {
        java.util.List<VoteProtocol.Vote> got = new java.util.concurrent.CopyOnWriteArrayList<>();
        VoteListener l = new VoteListener("127.0.0.1", 0, keys.getPrivate(), Map.of(), got::add, line -> { });
        l.start();
        try {
            // A v1 vote end to end.
            try (java.net.Socket c = new java.net.Socket("127.0.0.1", l.port)) {
                c.setSoTimeout(3000);
                readLine(c);
                javax.crypto.Cipher rsa = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
                rsa.init(javax.crypto.Cipher.ENCRYPT_MODE, keys.getPublic());
                c.getOutputStream().write(rsa.doFinal(("VOTE" + (char) 10 + "MCSL" + (char) 10 + "Bob" + (char) 10
                        + "1.2.3.4" + (char) 10 + "1" + (char) 10).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                c.getOutputStream().flush();
                long until = System.currentTimeMillis() + 3000;
                while (got.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(20);
            }
            check("vote listener: a v1 vote arrives", got.size() == 1 && got.get(0).username().equals("Bob"));

            // A slow sender, one byte a second, is cut at the one deadline for the whole exchange.
            long start = System.currentTimeMillis();
            boolean cut;
            try (java.net.Socket slow = new java.net.Socket("127.0.0.1", l.port)) {
                slow.setSoTimeout(12000);
                readLine(slow);
                Thread drip = new Thread(() -> {
                    try {
                        for (int i = 0; i < 12; i++) {
                            slow.getOutputStream().write(1);
                            slow.getOutputStream().flush();
                            Thread.sleep(1000);
                        }
                    } catch (Exception closed) {
                        // the server closed it
                    }
                });
                drip.setDaemon(true);
                drip.start();
                int r;
                try {
                    r = slow.getInputStream().read();
                } catch (java.io.IOException reset) {
                    r = -1;
                }
                cut = r == -1;
            }
            long took = System.currentTimeMillis() - start;
            check("vote listener: a slow sender is closed by the 2 second deadline from accept, not held per read ("
                    + took + " ms)", cut && took >= VoteListener.DEADLINE_MS - 500 && took < VoteListener.DEADLINE_MS + 2500);

            // Review M: idle connections do not starve the next one; each has its own worker.
            java.util.List<java.net.Socket> sitting = new java.util.ArrayList<>();
            try {
                for (int i = 0; i < 3; i++) sitting.add(new java.net.Socket("127.0.0.1", l.port));
                Thread.sleep(100);
                long asked = System.currentTimeMillis();
                try (java.net.Socket next = new java.net.Socket("127.0.0.1", l.port)) {
                    next.setSoTimeout(1500);
                    String hello = readLine(next);
                    check("vote listener: three idle connections do not hold up a fourth",
                            hello.startsWith("VOTIFIER 2 ") && System.currentTimeMillis() - asked < 500);
                }
            } finally {
                for (java.net.Socket s : sitting) s.close();
            }
            long settle = System.currentTimeMillis() + 3000;
            while (l.openFrom(java.net.InetAddress.getByName("127.0.0.1")) > 0 && System.currentTimeMillis() < settle) {
                Thread.sleep(50);
            }

            // From one address, at most 4 at once: the 5th is closed without a greeting.
            java.util.List<java.net.Socket> idle = new java.util.ArrayList<>();
            int before = l.refused.get();
            try {
                for (int i = 0; i < VoteListener.MAX_PER_IP; i++) {
                    java.net.Socket s = new java.net.Socket("127.0.0.1", l.port);
                    idle.add(s);
                }
                Thread.sleep(200);
                java.net.Socket extra = new java.net.Socket("127.0.0.1", l.port);
                extra.setSoTimeout(2000);
                int first;
                try {
                    first = extra.getInputStream().read();
                } catch (java.io.IOException reset) {
                    first = -1;
                }
                extra.close();
                check("vote listener: a fifth connection from one address is refused at once",
                        first == -1 && l.refused.get() > before);
            } finally {
                for (java.net.Socket s : idle) s.close();
            }
            long waited = System.currentTimeMillis() + 3000;
            while (l.openFrom(java.net.InetAddress.getByName("127.0.0.1")) > 0 && System.currentTimeMillis() < waited) {
                Thread.sleep(50);
            }
            check("vote listener: the per address count goes back to 0", l.openFrom(java.net.InetAddress.getByName("127.0.0.1")) == 0);
            got.clear();
            try (java.net.Socket c = new java.net.Socket("127.0.0.1", l.port)) {
                c.setSoTimeout(3000);
                check("vote listener: answers again once those close", readLine(c).startsWith("VOTIFIER 2 "));
            }
        } finally {
            l.close();
        }
    }

    private static String readLine(java.net.Socket c) throws java.io.IOException {
        StringBuilder b = new StringBuilder();
        int ch;
        while ((ch = c.getInputStream().read()) >= 0 && ch != 10) b.append((char) ch);
        return b.toString();
    }

    private static boolean threw(Runnable r) {
        try {
            r.run();
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static void lifetimeValor() {
        PlayerBook book = new PlayerBook();
        LifetimeValor life = new LifetimeValor(book);
        CharterCurrency eco = new CharterCurrency(AccountStore.inMemory());
        Currency valor = CurrencyRegistry.VALOR;
        Currency coin = CurrencyRegistry.defaults().coin();
        java.util.List<Long> heard = new java.util.ArrayList<>();
        life.onChange((id, total) -> heard.add(total));
        eco.onDeposit((id, c, a) -> { if ("valor".equals(c.id())) life.earned(id, a); });
        UUID kri = UUID.randomUUID();
        eco.deposit(kri, valor, 100);
        eco.deposit(kri, coin, 6400);
        check("lifetime valor: a Valor deposit counts, coin does not", life.of(kri) == 100 && heard.equals(List.of(100L)));
        eco.charge(kri, java.util.Map.of(valor, 40L));
        eco.refund(kri, java.util.Map.of(valor, 40L));
        eco.withdraw(kri, valor, 30);
        eco.set(kri, valor, 500);
        check("lifetime valor: spending, a refund, a removal and a set do not change it", life.of(kri) == 100);
        eco.deposit(kri, valor, 25);
        check("lifetime valor: the next earning adds on", life.of(kri) == 125 && heard.equals(List.of(100L, 125L)));
        UUID bob = UUID.randomUUID();
        UUID ann = UUID.randomUUID();
        LifetimeValor.Backfill b = new LifetimeValor.Backfill();
        b.add(java.util.Map.of("type", "valor_earn", "player", bob.toString(), "currency", "valor", "amount", 300L));
        b.add(java.util.Map.of("type", "admin_balance", "player", bob.toString(), "currency", "valor", "op", "add", "amount", 50L));
        b.add(java.util.Map.of("type", "admin_balance", "player", bob.toString(), "currency", "valor", "op", "remove", "amount", 999L));
        b.add(java.util.Map.of("type", "admin_balance", "player", bob.toString(), "currency", "coin", "op", "add", "amount", 999L));
        b.add(java.util.Map.of("type", "shop_purchase", "player", ann.toString(), "currency", "valor", "amount", 40L,
                "price", java.util.Map.of("valor", 40L)));
        b.add(java.util.Map.of("type", "valor_pledge", "player", ann.toString(), "currency", "valor", "amount", 60L,
                "via", "command"));
        // A shop pledge has its shop_purchase line too: counted once, there.
        b.add(java.util.Map.of("type", "shop_purchase", "player", ann.toString(), "currency", "valor", "amount", 100L,
                "price", java.util.Map.of("valor", 100L)));
        b.add(java.util.Map.of("type", "valor_pledge", "player", ann.toString(), "currency", "valor", "amount", 100L,
                "via", "shop"));
        b.add(java.util.Map.of("type", "shop_refund", "player", ann.toString(), "price", java.util.Map.of("valor", 40L)));
        java.util.Map<UUID, Long> seeds = b.seeds(java.util.Map.of(bob, 100L, ann, 20L));
        check("lifetime valor backfill: earnings and admin adds of Valor, or balance plus spending, whichever is more",
                seeds.get(bob) == 350L && seeds.get(ann) == 220L && b.lines == 9);
        UUID cam = UUID.randomUUID();
        check("lifetime valor backfill: a pass that did not read cleanly raises but stays open",
                life.seed(java.util.Map.of(cam, 10L), false) == 1 && life.of(cam) == 10 && !life.seeded());
        check("lifetime valor backfill: seeds raise, once", life.seed(java.util.Map.of(kri, 50L, bob, 350L)) == 1
                && life.of(kri) == 125 && life.of(bob) == 350 && life.seeded()
                && life.seed(java.util.Map.of(bob, 9000L)) == 0 && life.of(bob) == 350);
        check("lifetime valor: kept in the player's record", book.locked(f -> f.players.get(bob.toString()).lifetimeValor) == 350L);
    }

    private static void happyHour() {
        int[] dirty = {0};
        Rounds r = new Rounds(null, Rounds.Settings.defaults(), () -> dirty[0]++);
        Rounds.HappyHour h = r.settings().happyHour();
        check("happy hour: the master's mix by default", h.mix().equals(List.of("miner", "scholar", "harvest"))
                && h.windows().equals(List.of(new Rounds.Window(18, 23))) && h.minPlayers() == 1 && h.maxPlayers() == 5
                && h.quietMinutes() == 10 && r.settings().kind("happy").minutes() == 30);
        java.time.LocalDateTime seven = java.time.LocalDateTime.of(2026, 11, 18, 19, 0);
        check("happy hour: not before 10 quiet minutes", r.autoHappy(seven, 3, 599) == null && !r.running("happy"));
        Rounds.Result started = r.autoHappy(seven, 3, 1);
        check("happy hour: starts after 10 minutes with 1 to 5 online", started != null && started.started()
                && r.left("happy") == 1800 && Rounds.SERVER.equals(r.running().get("happy").buyer));
        check("happy hour: the mix is on, the rest is not", r.active("miner") && r.active("scholar")
                && r.active("harvest") && !r.active("looter") && !r.running("miner"));
        r.tick(1000);
        Rounds.Result covered = r.start("scholar", "Kri");
        check("happy hour: a round in the mix is refused while it runs, with Happy Hour's time left",
                covered.status() == Rounds.Status.COVERED && covered.secondsLeft() == 800 && !r.running("scholar")
                        && r.activeLeft("scholar") == 800);
        check("happy hour: a round not in the mix still buys", r.start("looter", "Kri").started());
        r.tick(800);
        check("happy hour: ends with its time", !r.running("happy") && !r.active("miner") && !r.active("scholar"));
        check("happy hour: the same round buys once it ends", r.start("scholar", "Kri").started()
                && r.activeLeft("scholar") == 1800);
        check("happy hour: once a night", r.autoHappy(seven.plusHours(1), 3, 600) == null
                && r.autoHappy(seven.plusHours(1), 3, 600) == null);
        Rounds next = new Rounds(null, Rounds.Settings.defaults(), () -> { });
        java.time.LocalDateTime noon = java.time.LocalDateTime.of(2026, 11, 18, 12, 0);
        check("happy hour: not outside 18 to 23 UTC", next.autoHappy(noon, 3, 600) == null
                && next.autoHappy(seven.withHour(23), 3, 600) == null);
        check("happy hour: not with nobody or more than 5 online", next.autoHappy(seven, 0, 600) == null
                && next.autoHappy(seven, 6, 600) == null);
        next.autoHappy(seven, 3, 300);
        next.autoHappy(seven, 6, 1);
        check("happy hour: a busy moment restarts the quiet minutes", next.autoHappy(seven, 3, 300) == null
                && next.autoHappy(seven, 3, 300) != null);
        Rounds.State saved = new Rounds.State();
        saved.happyNight = "2026-11-18";
        Rounds back = new Rounds(saved, Rounds.Settings.defaults(), () -> { });
        check("happy hour: a restart keeps tonight's run", back.autoHappy(seven, 3, 600) == null
                && back.autoHappy(seven.plusDays(1), 3, 600) != null);
        Rounds.HappyHour late = new Rounds.HappyHour(List.of("lantern", "happy", "nope"), 22, 2, 1, 5, 10);
        check("happy hour: a window past midnight is the night it opened, and only real rounds mix",
                late.mix().equals(List.of("lantern"))
                        && "2026-11-17".equals(String.valueOf(late.night(java.time.LocalDateTime.of(2026, 11, 18, 1, 0))))
                        && "2026-11-18".equals(String.valueOf(late.night(java.time.LocalDateTime.of(2026, 11, 18, 22, 0))))
                        && late.night(java.time.LocalDateTime.of(2026, 11, 18, 2, 0)) == null);
        Rounds off = new Rounds(null, new Rounds.Settings(List.of(new Rounds.Kind("happy", "Happy Hour", "", 30, false)),
                List.of()), () -> { });
        check("happy hour: switched off never starts", off.autoHappy(seven, 3, 600) == null);
        twoHappyHours();
    }

    private static void twoHappyHours() {
        Rounds.HappyHour two = new Rounds.HappyHour(List.of("miner"),
                List.of(new Rounds.Window(16, 20), new Rounds.Window(0, 4)), 1, 5, 10);
        Rounds.Settings d = Rounds.Settings.defaults();
        Rounds.Settings s = new Rounds.Settings(d.kinds(), d.dungeonDimensions(), d.lootingBonus(), d.fortuneBonus(), two);
        Rounds r = new Rounds(null, s, () -> { });
        java.time.LocalDateTime five = java.time.LocalDateTime.of(2026, 11, 20, 17, 0);
        check("two happy hours: the first window fires", r.autoHappy(five, 3, 600) != null && r.running("happy"));
        r.tick(1800);
        check("two happy hours: the first window only once a night",
                r.autoHappy(five.plusHours(1), 3, 600) == null && !r.running("happy"));
        java.time.LocalDateTime one = java.time.LocalDateTime.of(2026, 11, 21, 1, 0);
        check("two happy hours: the second window fires the same day on its own night",
                r.autoHappy(one, 3, 600) != null && r.running("happy"));
        r.tick(1800);
        check("two happy hours: the second once too", r.autoHappy(one.plusHours(1), 3, 600) == null);
        check("two happy hours: next day the first fires again", r.autoHappy(five.plusDays(1), 3, 600) != null);
        check("two happy hours: not between windows",
                new Rounds(null, s, () -> { }).autoHappy(five.withHour(12), 3, 600) == null);

        Rounds.HappyHour overlap = new Rounds.HappyHour(List.of("miner"),
                List.of(new Rounds.Window(18, 23), new Rounds.Window(20, 2), new Rounds.Window(18, 23)), 1, 5, 0);
        check("two happy hours: a repeated window counts once, and a shared hour is named",
                overlap.windows().size() == 2 && overlap.overlaps().equals(List.of("18-23 and 20-2")));
        Rounds o = new Rounds(null, new Rounds.Settings(d.kinds(), d.dungeonDimensions(), d.lootingBonus(),
                d.fortuneBonus(), overlap), () -> { });
        java.time.LocalDateTime nine = java.time.LocalDateTime.of(2026, 11, 20, 21, 0);
        check("two happy hours: overlapping windows never run at once",
                o.autoHappy(nine, 3, 60) != null && o.autoHappy(nine, 3, 60) == null && o.left("happy") == 1800);
        o.tick(1800);
        check("two happy hours: the overlapping one may follow after", o.autoHappy(nine.plusMinutes(30), 3, 60) != null);

        Rounds.State old = new Rounds.State();
        old.happyNight = "2026-11-20";
        old.happyNights = null;
        Rounds up = new Rounds(old, s, () -> { });
        check("two happy hours: an old saved night counts for the first window only",
                up.autoHappy(five, 3, 600) == null && up.autoHappy(one, 3, 600) != null);
    }

    private static void serverRounds() {
        int[] dirty = {0};
        Rounds r = new Rounds(null, Rounds.Settings.defaults(), () -> dirty[0]++);
        check("rounds: the nine owner rounds and Happy Hour are in the defaults", Rounds.KEYS.size() == 10
                && Rounds.KEYS.stream().allMatch(k -> r.settings().kind(k) != null));
        check("rounds: +1 Looting and +1 Fortune by default, one value each",
                r.settings().lootingBonus() == 1 && r.settings().fortuneBonus() == 1
                        && "+1 Looting".equals(r.settings().kind("looter").effect())
                        && "+1 Fortune".equals(r.settings().kind("prospector").effect())
                        && r.settings().kind("looter").minutes() == 30 && r.settings().kind("prospector").minutes() == 30);
        check("rounds: the fun names are on at launch", "Rock and Stone!".equals(r.settings().kind("miner").name())
                && "Haste".equals(r.settings().kind("miner").effect()));
        check("rounds: the Feast runs 10 minutes, the others 30", r.settings().kind("feast").minutes() == 10
                && r.settings().kind("lantern").minutes() == 30);
        Rounds.Result first = r.start("miner", "Kri");
        check("rounds: a purchase starts a round with all its time", first.started() && first.secondsLeft() == 1800
                && dirty[0] == 1);
        Rounds.Result again = r.start("miner", "Bob");
        check("rounds: the same round cannot be bought while it runs, and the refusal says how long is left",
                again.status() == Rounds.Status.RUNNING && again.secondsLeft() == 1800);
        check("rounds: the refusal keeps the first buyer", "Kri".equals(r.running().get("miner").buyer));
        check("rounds: a different round runs side by side", r.start("lantern", "Bob").started()
                && r.running().size() == 2);
        check("rounds: Rise and Shine leaves the morning alone", Rounds.heldDay(1000) == 1000
                && Rounds.heldDay(6000) == 6000 && Rounds.heldDay(24000L * 5 + 3000) == 24000L * 5 + 3000);
        check("rounds: Rise and Shine holds the sun at noon of the same day", Rounds.heldDay(6020) == 6000
                && Rounds.heldDay(11999) == 6000 && Rounds.heldDay(24000L * 7 + 13000) == 24000L * 7 + 6000);
        check("rounds: Rise and Shine says all day", "Clear skies, all day".equals(r.settings().kind("skies").effect()));
        check("rounds: an unknown round is refused", r.start("traveller", "Bob").status() == Rounds.Status.UNKNOWN);
        r.tick(600);
        check("rounds: the clock counts down", r.left("miner") == 1200 && "20 min".equals(Rounds.clock(r.left("miner"))));
        check("rounds: the clock rounds up and shows seconds at the end", "2 min".equals(Rounds.clock(61))
                && "1 min".equals(Rounds.clock(60)) && "59 s".equals(Rounds.clock(59)));
        List<String> ended = r.tick(1200);
        check("rounds: both end when their time is up", ended.size() == 2 && r.running().isEmpty());
        check("rounds: once over it can be bought again", r.start("miner", "Bob").started());

        // Restart: the saved state resumes with the time it had left.
        Rounds.State saved = new Rounds.State();
        Rounds.Running run = new Rounds.Running();
        run.buyer = "Kri";
        run.secondsLeft = 400;
        run.secondsTotal = 1800;
        saved.running.put("scholar", run);
        Rounds.Running broken = new Rounds.Running();
        broken.secondsLeft = 500;
        saved.running.put("fireworks", broken);
        Rounds back = new Rounds(saved, Rounds.Settings.defaults(), () -> { });
        check("rounds: a restart resumes a running round with its time left", back.left("scholar") == 400);
        check("rounds: a saved round that is not one of the seven is dropped", !back.running().containsKey("fireworks"));
        check("rounds: a resumed round still blocks a second purchase",
                back.start("scholar", "Bob").status() == Rounds.Status.RUNNING);

        Rounds off = new Rounds(null, new Rounds.Settings(List.of(new Rounds.Kind("miner", "Rock and Stone!", "Haste",
                30, false)), List.of()), () -> { });
        check("rounds: a round switched off is refused", off.start("miner", "Kri").status() == Rounds.Status.OFF);
        check("rounds: the dungeon dimension is the Wild Dungeons void", r.dungeon("pocketdungeons:void")
                && !r.dungeon("minecraft:overworld") && !r.dungeon(null));
        check("rounds: staff stop ends a round", r.stop("miner") && !r.running("miner") && !r.stop("miner"));
    }

    private static void spawnBuyer() {
        section("Spawn turn-ins");
        String p = "00000000-0000-0000-0000-0000000000aa";
        List<SpawnBuyer.Item> two = List.of(new SpawnBuyer.Item("iron", "minecraft:iron_ingot", "Iron ingots", 100),
                new SpawnBuyer.Item("coal", "minecraft:coal", "Coal", 40),
                new SpawnBuyer.Item("wheat", "minecraft:wheat", "Wheat", 20, 2));
        SpawnBuyer b = new SpawnBuyer(null, new SpawnBuyer.Settings(4, false, two), () -> { });
        check("4 turn-ins a day to start, and 8 stacks of wheat (2 a turn-in)",
                b.left(p, "iron", 10) == 4 && b.left(p, "wheat", 10) == 8);
        b.take(p, "wheat", 10);
        b.take(p, "wheat", 10);
        check("two wheat stacks use one turn-in", b.left(p, "iron", 10) == 3 && b.left(p, "wheat", 10) == 6);
        b.take(p, "wheat", 10);
        check("one more wheat leaves half a turn-in: whole numbers only, 2 iron or 5 wheat",
                b.left(p, "iron", 10) == 2 && b.left(p, "wheat", 10) == 5);
        b.take(p, "iron", 10);
        b.take(p, "coal", 10);
        check("three wheat, an iron and a coal leave half a turn-in: one wheat, no iron",
                b.left(p, "iron", 10) == 0 && b.left(p, "wheat", 10) == 1 && !b.take(p, "iron", 10));
        check("the last wheat is taken and the day is full", b.take(p, "wheat", 10) && !b.take(p, "wheat", 10));
        check("sold counts each item's stacks today", b.sold(p, "wheat", 10) == 4 && b.sold(p, "iron", 10) == 1);
        check("a new day starts fresh", b.left(p, "iron", 11) == 4);
        check("and the sold counts start at 0", b.sold(p, "wheat", 11) == 0);
        check("an item's daily limit is perDay turn-ins of it", b.limit("wheat") == 8 && b.limit("iron") == 4);
        b.configure(new SpawnBuyer.Settings(4, true, two));
        b.take(p, "iron", 11);
        check("perItem counts each item on its own", b.left(p, "iron", 11) == 3 && b.left(p, "coal", 11) == 4
                && b.left(p, "wheat", 11) == 8);
        b.undo(p, "iron", 11);
        check("a sale that failed to pay gives its turn-in back", b.left(p, "iron", 11) == 4);
        List<SpawnBuyer.Item> items = SpawnBuyer.Settings.defaults().items();
        SpawnBuyer shipped = new SpawnBuyer(null, SpawnBuyer.Settings.defaults(), () -> { });
        boolean prices = items.size() == 6 && items.get(0).sovereigns() == 1600 && items.get(1).sovereigns() == 100
                && items.get(2).sovereigns() == 50 && items.get(3).sovereigns() == 40 && items.get(4).sovereigns() == 20
                && items.get(5).sovereigns() == 20;
        check("the shipped list: diamonds 1600, iron 100, copper 50, coal 40 (16 a day), wheat and pumpkins 20 "
                + "(32 a day), 4 turn-ins a day in all", prices && shipped.limit("diamonds") == 4
                && shipped.limit("coal") == 16 && shipped.limit("wheat") == 32 && shipped.limit("pumpkins") == 32
                && SpawnBuyer.Settings.defaults().perDay() == 4 && !SpawnBuyer.Settings.defaults().perItem());
    }

    private static void kingdomOrders() {
        section("Kingdom Orders");
        long day = Orders.DAY_MS;
        long now = 100 * day;
        Orders.Settings on = new Orders.Settings(true, 7, 3, 3, 12, 50, 100, 150, 0.5, 14, true, true,
                List.of("crop", "deed"));
        List<Orders.PoolEntry> pool = List.of(
                new Orders.PoolEntry("wheat", "crop", Orders.ITEM, "minecraft:wheat", null, 16, 20, 0, "Wheat", 1),
                new Orders.PoolEntry("crates", "deed", Orders.OUTPOST_SUPPLY, null, null, 1, 25, 0, "Crates", 1),
                new Orders.PoolEntry("bricks", "deed", Orders.PLACE, "minecraft:stone_bricks", null, 64, 25, 0,
                        "Bricks", 1));
        Orders o = new Orders(null, on, pool, () -> { });
        o.roll(Orders.weekOf(java.time.Instant.ofEpochMilli(now), java.time.ZoneOffset.UTC, java.time.DayOfWeek.MONDAY));

        check("the week starts on Monday in the zone",
                Orders.weekOf(java.time.Instant.parse("2026-11-16T00:30:00Z"), java.time.ZoneOffset.UTC,
                        java.time.DayOfWeek.MONDAY) == java.time.LocalDate.parse("2026-11-16").toEpochDay()
                        && Orders.weekOf(java.time.Instant.parse("2026-11-15T23:59:00Z"), java.time.ZoneOffset.UTC,
                        java.time.DayOfWeek.MONDAY) == java.time.LocalDate.parse("2026-11-09").toEpochDay());

        String a = "00000000-0000-0000-0000-00000000000a";
        String b = "00000000-0000-0000-0000-00000000000b";
        o.see(a, "org:az", now - 10 * day, null);
        o.see(a, "org:az", now, null);
        o.see(b, "org:az", now - day, null);
        check("a member counts only after 3 days in the kingdom", o.activeMembers("org:az", now) == 1);
        o.see("00000000-0000-0000-0000-00000000000c", "org:az", now - 20 * day, null);
        check("and only when seen in the last 7 days", o.activeMembers("org:az", now) == 1);
        check("a small kingdom is sized for 3, a big one for 12", o.shares(1) == 3 && o.shares(40) == 12);

        Orders.Board board = o.board("org:az", now, k -> false).orElseThrow();
        check("one order a slot", board.orders.size() == 2);
        Orders.Order wheat = board.orders.get(0);
        check("wheat asks 16 a member for 3 shares: 48", wheat.need == 48 && wheat.shares == 3);
        check("no outpost, so the deed is not a crate order", !Orders.OUTPOST_SUPPLY.equals(board.orders.get(1).kind));
        check("the same board is drawn again for the same kingdom and week",
                o.board("org:az", now, k -> false).orElseThrow() == board);

        String c = "00000000-0000-0000-0000-00000000000c";
        Orders.Given g = o.give("org:az", 0, a, 10);
        check("part of a turn-in counts and pays nothing yet", g.status() == Orders.Status.OK && g.taken() == 10
                && g.valor() == 0 && !g.filled() && g.left() == 6);
        Orders.Given g2 = o.give("org:az", 0, a, 64);
        check("the rest of the turn-in is all it takes, and completing it pays the share",
                g2.taken() == 6 && g2.filled() && g2.valor() == 20 && g2.renown() == 0 && g2.left() == 0);
        check("once a player's turn-in is done the order takes nothing more from them",
                o.give("org:az", 0, a, 5).status() == Orders.Status.FILLED);
        Orders.Given gb = o.give("org:az", 0, b, 16);
        check("another member has their own turn-in on the same order", gb.filled() && gb.valor() == 20);
        check("there is no kingdom-wide amount: a third member can still do it",
                o.give("org:az", 0, c, 16).filled());
        check("the season point is sent once for an order any member has done",
                o.markEffort("org:az", 0) && !o.markEffort("org:az", 0) && o.filledCount("org:az") == 1);
        check("an order no member has done sends no season point", !o.markEffort("org:az", 1));
        check("a board opened on Saturday 14 November belongs to the week that resets Monday 16 November",
                Orders.weekOf(java.time.Instant.parse("2026-11-14T20:00:00Z"), java.time.ZoneOffset.UTC,
                        java.time.DayOfWeek.MONDAY) + 7 == java.time.LocalDate.parse("2026-11-16").toEpochDay());

        o.give("org:az", 1, a, 10);
        check("taking a placed block back lowers the player's own count", o.takeBack("org:az", 1, a, 4)
                && Orders.broughtBy(o.peek("org:az").orElseThrow().orders.get(1), a) == 6);
        Orders.Given bricks = o.give("org:az", 1, a, 58);
        check("64 bricks complete the turn-in and pay 25 Valor", bricks.filled() && bricks.valor() == 25);
        check("a completed turn-in is never taken back", !o.takeBack("org:az", 1, a, 1));
        check("kingdom points are the completed turn-ins, 2 for every 5 Valor: 3 wheat at 8 and 1 bricks at 10",
                o.pointsThisWeek("org:az") == 34);
        check("no Renown is owed before the reset", o.renownDue().isEmpty());
        long thisWeek = o.week();
        o.roll(thisWeek + 7);
        check("the reset turns the week's points into Renown owed, 1 a point",
                o.renownDue().getOrDefault("org:az", 0L) == 34 && o.pointsThisWeek("org:az") == 0);
        o.paid("org:az");
        check("paid Renown is owed no more", o.renownDue().isEmpty());
        o.roll(thisWeek + 14);
        check("a week with no board owes nothing", o.renownDue().isEmpty());

        Orders ten = new Orders(null, new Orders.Settings(true, 7, 0, 3, 12, 0, 0, 150, 1.0, 14, true, true,
                Orders.Settings.defaults().slots()), Orders.defaultPool(), () -> { });
        ten.roll(1);
        Orders.Board tenBoard = ten.board("org:ten", now, k -> false).orElseThrow();
        for (int i = 0; i < tenBoard.orders.size(); i++) {
            Orders.Order x = ten.peek("org:ten").orElseThrow().orders.get(i);
            for (int m = 0; m < 10; m++) {
                ten.give("org:ten", i, String.format("00000000-0000-0000-0000-0000000001%02d", m), x.perMember);
            }
        }
        long perMember = 0;
        for (Orders.Order x : ten.peek("org:ten").orElseThrow().orders) perMember += Orders.pointsOf(x);
        check("10 members doing all six turn-ins earn the kingdom 10 times one member's Renown, 4 or 8 an order",
                ten.pointsThisWeek("org:ten") == 10 * perMember && perMember >= 24 && perMember <= 48);
        long tenWeek = ten.pointsThisWeek("org:ten");
        ten.roll(8);
        check("and the points pay as much Renown: what the board shows is what is paid",
                ten.renownDue().getOrDefault("org:ten", 0L) == tenWeek);

        // A week saved by the old build (kingdom-wide orders): what each player brought carries over as their own.
        Orders.State saved = new Orders.State();
        saved.week = 50;
        saved.rule = 2;
        Orders.Board oldBoard = new Orders.Board();
        oldBoard.kingdom = "org:old";
        oldBoard.week = 50;
        Orders.Order heal = new Orders.Order();
        heal.key = "healing";
        heal.slot = "craft";
        heal.kind = Orders.ITEM;
        heal.target = "minecraft:potion";
        heal.perMember = 2;
        heal.share = 25;
        heal.need = 6;
        heal.have = 5;
        heal.by.put(a, 5L);
        heal.settled.put(a, 62L);
        Orders.Order carrots = new Orders.Order();
        carrots.key = "carrots";
        carrots.slot = "crop";
        carrots.kind = Orders.ITEM;
        carrots.target = "minecraft:carrot";
        carrots.perMember = 16;
        carrots.share = 20;
        carrots.need = 48;
        carrots.have = 4;
        carrots.by.put(b, 4L);
        carrots.settled.put(b, 5L);
        oldBoard.orders.add(heal);
        oldBoard.orders.add(carrots);
        saved.boards.put("org:old", oldBoard);
        Orders carried = new Orders(saved, on, pool, () -> { });
        check("an old week's progress counts per player: 5 of 2 potions is done (10 for its 25 Valor), carrots not",
                carried.pointsThisWeek("org:old") == 10);
        Orders.Given rest = carried.give("org:old", 1, b, 12);
        check("finishing an old partial turn-in pays the share less what was paid before: 20 less 5 is 15",
                rest.filled() && rest.taken() == 12 && rest.valor() == 15);
        check("a player already done on an old order cannot bring more",
                carried.give("org:old", 0, a, 1).status() == Orders.Status.FILLED);
        check("and the old week then counts both turn-ins: 10 plus 8", carried.pointsThisWeek("org:old") == 18);
        Orders.State saved2 = new Orders.State();
        saved2.week = 50;
        saved2.rule = 2;
        Orders.Board b2 = new Orders.Board();
        b2.kingdom = "org:old2";
        b2.week = 50;
        Orders.Order wheatOld = new Orders.Order();
        wheatOld.key = "wheat";
        wheatOld.slot = "crop";
        wheatOld.perMember = 16;
        wheatOld.share = 20;
        wheatOld.by.put(a, 16L);
        b2.orders.add(wheatOld);
        saved2.boards.put("org:old2", b2);
        Orders keyed = new Orders(saved2, on, List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM, "minecraft:wheat",
                null, 16, 10, 0, "Wheat", 1, 4)), () -> { });
        check("an old order takes its points from the pool entry with its key (live orders.json), not its old Valor",
                keyed.pointsThisWeek("org:old2") == 4);

        // Review A2: a week written before per-player orders keeps the old rule's points for what was brought.
        Orders.State oldWeek = new Orders.State();
        oldWeek.week = 60;
        Orders.Board fae = new Orders.Board();
        fae.kingdom = "org:fae";
        fae.week = 60;
        Orders.Order w48 = new Orders.Order();
        w48.key = "wheat";
        w48.slot = "crop";
        w48.kind = Orders.ITEM;
        w48.target = "minecraft:wheat";
        w48.perMember = 16;
        w48.share = 20;
        w48.have = 48;
        w48.by.put(a, 48L);
        Orders.Order iron5 = new Orders.Order();
        iron5.key = "iron";
        iron5.slot = "ore";
        iron5.kind = Orders.ITEM;
        iron5.target = "minecraft:iron_ingot";
        iron5.perMember = 8;
        iron5.share = 25;
        iron5.have = 5;
        iron5.by.put(b, 5L);
        fae.orders.add(w48);
        fae.orders.add(iron5);
        oldWeek.boards.put("org:fae", fae);
        Orders conv = new Orders(oldWeek, on, pool, () -> { });
        check("the switch keeps the old figure: 48 wheat was 12 (8 turn-in, 4 banked), 5 of 8 iron keeps its 5",
                conv.pointsThisWeek("org:fae") == 17 && oldWeek.rule == 2);
        check("an order saved with no points keeps none in the file (a rollback finds it as it was)",
                w48.points == -1 && Orders.pointsOf(w48) == 8);
        check("a partial old hand-in is not counted twice: 5 iron banks nothing, finishing it counts the 10 once",
                conv.give("org:fae", 1, b, 3).filled() && conv.pointsThisWeek("org:fae") == 22);
        Orders again = new Orders(oldWeek, on, pool, () -> { });
        check("the conversion runs once", again.pointsThisWeek("org:fae") == 22);
        again.keepOldWeekPoints(false);
        check("keepOldWeekPoints false stops counting the old figure: two turn-ins, 8 and 10",
                again.pointsThisWeek("org:fae") == 18);
        again.keepOldWeekPoints(true);
        check("and turning it on again counts it again", again.pointsThisWeek("org:fae") == 22);
        again.keepOldWeekPoints(false);
        again.redraw("org:fae", now, k -> false);
        again.keepOldWeekPoints(true);
        check("a redraw keeps the old figure, the switch and the order that left (iron still counts 10)",
                again.pointsThisWeek("org:fae") == 22);

        // Review A5: a redraw carries progress and paid Valor by key; nothing is lost and nothing is redone.
        Orders rd = new Orders(null, on, pool, () -> { });
        rd.roll(3);
        rd.board("org:rd", now, k -> false).orElseThrow();
        rd.give("org:rd", 0, a, 16);
        long rdBefore = rd.pointsThisWeek("org:rd");
        rd.redraw("org:rd", now, k -> false);
        check("a redraw keeps the kingdom's points and owes nothing early", rd.pointsThisWeek("org:rd") == rdBefore
                && rdBefore == 8 && rd.renownDue().isEmpty());
        check("and the player cannot do the order again", rd.give("org:rd", 0, a, 16).status() == Orders.Status.FILLED);
        long rdWeek = rd.week();
        rd.roll(rdWeek + 7);
        check("a redraw followed straight by the reset still pays the board", rd.renownDue().getOrDefault("org:rd", 0L) == 8);

        // Review 2, item 5: a key that leaves and comes back keeps its progress and its paid Valor.
        List<Orders.PoolEntry> noWheat = List.of(pool.get(1), pool.get(2));
        Orders mint = new Orders(null, on, pool, () -> { });
        mint.roll(4);
        mint.board("org:m", now, k -> false).orElseThrow();
        mint.give("org:m", 0, a, 16);
        mint.give("org:m", 0, b, 10);
        mint.configure(on, noWheat);
        mint.redraw("org:m", now, k -> false);
        check("an order taken off the board still counts its turn-ins", mint.pointsThisWeek("org:m") == 8);
        mint.configure(on, pool);
        mint.redraw("org:m", now, k -> false);
        check("the order back on the board is still done for the player, who is not paid again",
                mint.give("org:m", 0, a, 16).status() == Orders.Status.FILLED && mint.pointsThisWeek("org:m") == 8);
        mint.configure(on, List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM, "minecraft:wheat", null, 8, 20, 0,
                "Wheat", 1), pool.get(1), pool.get(2)));
        mint.redraw("org:m", now, k -> false);
        Orders.Given rest8 = mint.give("org:m", 0, b, 5);
        check("a smaller turn-in never marks a part-way player done unpaid: 10 of 16 becomes 7 of 8, one more pays",
                rest8.taken() == 1 && rest8.filled() && rest8.valor() == 20);

        // Review 2, item 7: placing and breaking the same blocks earns once, on one order or on two.
        Orders pl = new Orders(null, on, pool, () -> { });
        check("new blocks earn", pl.placeCredit("org:p", a, "minecraft:stone_bricks")
                && pl.placeCredit("org:p", a, "minecraft:stone_bricks"));
        pl.breakDebit("org:p", a, "minecraft:stone_bricks");
        pl.breakDebit("org:p", a, "minecraft:stone_bricks");
        check("the same blocks placed again earn nothing", !pl.placeCredit("org:p", a, "minecraft:stone_bricks")
                && !pl.placeCredit("org:p", a, "minecraft:stone_bricks"));
        check("a third block earns", pl.placeCredit("org:p", a, "minecraft:stone_bricks"));
        Orders floor = new Orders(null, on, pool, () -> { });
        floor.placeCredit("org:f", a, "minecraft:stone_bricks");
        for (int i = 0; i < 100; i++) floor.breakDebit("org:f", a, "minecraft:stone_bricks");
        floor.placeCredit("org:f", a, "minecraft:stone_bricks");
        check("clearing old blocks never locks a builder out: the count stops at 0",
                floor.placeCredit("org:f", a, "minecraft:stone_bricks"));

        // Review 3: the figure a player is shown is what the reset pays, on a board from an old-format file, and a
        // player part way through at the switch keeps their fraction until they finish, counted once.
        Orders.State shown = new Orders.State();
        shown.week = 80;
        Orders.Board sb = new Orders.Board();
        sb.kingdom = "org:show";
        sb.week = 80;
        Orders.Order carrots8 = new Orders.Order();
        carrots8.key = "wheat";
        carrots8.slot = "crop";
        carrots8.kind = Orders.ITEM;
        carrots8.target = "minecraft:wheat";
        carrots8.perMember = 16;
        carrots8.share = 20;
        carrots8.have = 24;
        carrots8.by.put(a, 16L);
        carrots8.by.put(b, 8L);
        sb.orders.add(carrots8);
        shown.boards.put("org:show", sb);
        List<Orders.PoolEntry> fourPool = List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM, "minecraft:wheat",
                null, 16, 10, 0, "Wheat", 1, 4));
        Orders sh = new Orders(shown, on, fourPool, () -> { });
        long seen = Orders.points(sh.peek("org:show").orElseThrow());
        check("the shown figure uses the pool's points: a done turn-in 4 and a half one's old 2", seen == 6);
        check("the copy players read has the same points as the board paid", Orders.pointsOf(
                sh.peek("org:show").orElseThrow().orders.get(0)) == 4);
        sh.give("org:show", 0, b, 8);
        check("finishing the half turn-in counts it once: 4 and 4, the old 2 inside it",
                sh.pointsThisWeek("org:show") == 8 && Orders.points(sh.peek("org:show").orElseThrow()) == 8);
        sh.roll(87);
        check("and the reset pays exactly what was shown", sh.renownDue().getOrDefault("org:show", 0L) == seen + 2);

        // Review A6: two orders on the same item both stay reachable.
        Orders.State twin = new Orders.State();
        twin.week = 70;
        twin.rule = 2;
        Orders.Board tb = new Orders.Board();
        tb.kingdom = "org:twin";
        tb.week = 70;
        for (String key : List.of("build_bricks", "deed_bricks")) {
            Orders.Order o2 = new Orders.Order();
            o2.key = key;
            o2.slot = "build";
            o2.kind = Orders.ITEM;
            o2.target = "minecraft:stone_bricks";
            o2.perMember = 1;
            o2.share = 10;
            tb.orders.add(o2);
        }
        twin.boards.put("org:twin", tb);
        Orders tw = new Orders(twin, on, pool, () -> { });
        java.util.function.Predicate<Orders.Order> twinMatch = o3 -> "minecraft:stone_bricks".equals(o3.target);
        tw.give("org:twin", tw.find("org:twin", a, twinMatch), a, 1);
        check("after the first, find gives the second order on the same item", tw.find("org:twin", a, twinMatch) == 1);
        tw.give("org:twin", 1, a, 1);
        check("with both done, find gives the first, which answers done", tw.find("org:twin", a, twinMatch) == 0);

        Orders outpost = new Orders(null, on, pool, () -> { });
        outpost.roll(5);
        Orders.Board held = outpost.board("org:big", now, k -> true).orElseThrow();
        check("a kingdom holding an outpost draws the crate order, 1 a member",
                Orders.OUTPOST_SUPPLY.equals(held.orders.get(1).kind) && held.orders.get(1).need == 3);
        Orders.Settings bigCrates = new Orders.Settings(true, 7, 0, 20, 30, 50, 100, 150, 0.5, 14, true, true,
                List.of("deed"));
        Orders crates = new Orders(null, bigCrates, pool, () -> { });
        crates.roll(5);
        check("crate orders never ask more than 14",
                crates.board("org:big", now, k -> true).orElseThrow().orders.get(0).need == 14);

        Orders capped = new Orders(null, new Orders.Settings(true, 7, 0, 12, 12, 50, 100, 150, 1.0, 14, true,
                true, List.of("crop", "food")), List.of(new Orders.PoolEntry("w", "crop", Orders.ITEM, "minecraft:wheat",
                null, 1, 100, 0, "W", 1), new Orders.PoolEntry("b", "food", Orders.ITEM, "minecraft:bread",
                null, 1, 100, 0, "B", 1)), () -> { });
        capped.roll(1);
        capped.board("org:k", now, k -> false).orElseThrow();
        Orders.Given first = capped.give("org:k", 0, a, 12);
        check("a turn-in takes only its own amount, and pays its share", first.filled() && first.taken() == 1
                && first.valor() == 100);
        Orders.Given big = capped.give("org:k", 1, a, 1);
        check("Valor stops at 150 a week, and says it was capped", big.valor() == 50 && big.valorCapped());
        capped.roll(2);
        check("a new week clears the board and the weekly Valor",
                capped.valorThisWeek(a) == 0 && capped.peek("org:k").isEmpty());

        Orders off = new Orders(null, Orders.Settings.defaults(), Orders.defaultPool(), () -> { });
        off.roll(1);
        check("orders ship switched off", !Orders.Settings.defaults().enabled()
                && off.board("org:k", now, k -> false).isEmpty()
                && off.give("org:k", 0, a, 1).status() == Orders.Status.OFF);
        check("no gold, ever: the loader refuses gold and golden items",
                Orders.refusal(new Orders.PoolEntry("g", "ore", Orders.ITEM, "minecraft:gold_ingot", null, 1, 1, 0, "G", 1)) != null
                        && Orders.refusal(new Orders.PoolEntry("c", "food", Orders.ITEM, "minecraft:golden_carrot", null, 1, 1, 0, "C", 1)) != null
                        && Orders.refusal(new Orders.PoolEntry("m", "crop", Orders.ITEM, "minecraft:glistering_melon_slice", null, 1, 1, 0, "M", 1)) != null);
        boolean poolClean = true;
        for (Orders.PoolEntry e : Orders.defaultPool()) poolClean &= Orders.refusal(e) == null;
        check("the shipped pool passes its own rules", poolClean);
        boolean light = true;
        boolean placing = false;
        for (Orders.PoolEntry e : Orders.defaultPool()) {
            if (Orders.ITEM.equals(e.kind())) {
                light &= "build".equals(e.slot()) ? e.perMember() == 64 : e.perMember() >= 2 && e.perMember() <= 16;
            }
            placing |= Orders.PLACE.equals(e.kind());
        }
        check("item asks stay light: 16 a member at most, a stack of building blocks", light);
        check("the shipped pool asks for no placing (owner, 2026-11-13)", !placing);
        Orders full = new Orders(null, new Orders.Settings(true, 7, 0, 3, 12, 50, 100, 150, 0.5, 14, true, true,
                Orders.Settings.defaults().slots()), Orders.defaultPool(), () -> { });
        full.roll(9);
        Orders.Board six = full.board("org:k", now, k -> false).orElseThrow();
        check("the shipped slots draw six orders", six.orders.size() == 6);
        java.util.Set<String> hard = java.util.Set.of("lapis", "healing", "swiftness", "bookshelves", "dungeon_clears",
                "supply_crates");
        boolean tiers = true;
        for (Orders.PoolEntry e : Orders.defaultPool()) {
            boolean h = hard.contains(e.key());
            tiers &= e.share() == (h ? 20 : 10) && e.points() == (h ? 8 : 4);
        }
        check("the shipped pool has two tiers (owner, 2026-11-13): easy 10 Valor and 4 Renown, hard 20 and 8", tiers);
        check("points left out follow the Valor: 10 gives 4, 20 gives 8",
                Orders.defaultPoints(10) == 4 && Orders.defaultPoints(20) == 8);
        check("the shipped settings have no half limit", Orders.Settings.defaults().maxShareOfOrder() == 1.0);
    }

    private static void analytics() {
        section("Analytics");
        UUID who = UUID.fromString("00000000-0000-0000-0000-00000000000a");

        // The line shape.
        String line = Analytics.Event.of(Analytics.SHOP_PURCHASE).player(who, "Al \"Q\"")
                .currency("coin").amount(640).balanceAfter(1000).put("item", "gold_ingot")
                .put("quantity", 1).put("price", java.util.Map.of("coin", 640L)).toJson(1234L, "kingdom:red");
        check("an event line starts with ts, type, player, name and kingdom",
                line.startsWith("{\"ts\":1234,\"type\":\"shop_purchase\",\"player\":\"" + who
                        + "\",\"name\":\"Al \\\"Q\\\"\",\"kingdom\":\"kingdom:red\","));
        check("an event line carries currency, amount, balanceAfter and its own fields",
                line.contains("\"currency\":\"coin\",\"amount\":640,\"balanceAfter\":1000,\"item\":\"gold_ingot\"")
                        && line.contains("\"price\":{\"coin\":640}") && line.endsWith("}"));
        check("an event line is one line", !line.contains("\n"));
        String tax = Analytics.Event.of(Analytics.STRIKE).player(who, "Al").kingdom(null).amount(5)
                .toJson(1L, "kingdom:ignored");
        check("a kingdom the event names wins over the looked up one, even none",
                tax.contains("\"kingdom\":null") && !tax.contains("ignored"));
        check("control characters are escaped",
                Analytics.json(java.util.Map.of("k", "a\tb\u0001")).equals("{\"k\":\"a\\tb\\u0001\"}"));
        check("the day's event file is named by date",
                Analytics.eventFile(java.time.LocalDate.of(2026, 11, 4)).equals("events-2026-11-04.jsonl"));

        // Concentration.
        Analytics.Concentration even = Analytics.concentration(List.of(10L, 10L, 10L, 10L));
        check("equal balances have a Gini of 0 and the top hold everything",
                even.gini() == 0 && even.topShare() == 1.0 && even.accounts() == 4 && even.total() == 40);
        check("a Gini of 1 and 3 is 0.25", Analytics.concentration(List.of(3L, 1L)).gini() == 0.25);
        Analytics.Concentration none = Analytics.concentration(List.of(0L, 0L));
        check("no coin anywhere is all zeros", none.accounts() == 0 && none.gini() == 0 && none.topShare() == 0);
        List<Long> twelve = new ArrayList<>();
        for (int i = 0; i < 11; i++) twelve.add(10L);
        twelve.add(1000L);
        Analytics.Concentration c12 = Analytics.concentration(twelve);
        check("the top ten of twelve hold 1090 of 1110", c12.topMarks() == 1090 && c12.topShare() == 0.982);
        check("one large holder among small ones pushes the Gini up", c12.gini() > 0.8 && c12.gini() < 1);

        List<Analytics.Holding> holdings = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            holdings.add(new Analytics.Holding(new UUID(0, i), "p" + (char) ('a' + i), i == 3 ? 0 : 100 + (i % 3)));
        }
        List<Analytics.Holding> top = Analytics.top(holdings);
        check("the top list has ten, largest first, no empty accounts",
                top.size() == 10 && top.get(0).marks() == 102 && top.get(9).marks() == 100
                        && top.stream().noneMatch(h -> h.marks() == 0));
        check("ties in the top list go by name", top.get(0).name().equals("pc") && top.get(1).name().equals("pf"));

        // The day's flows.
        Analytics.DayFlows flows = new Analytics.DayFlows();
        flows.add(ev("type", "shop_purchase", "currency", "coin", "amount", 640L, "item", "gold_ingot",
                "quantity", 1L, "price", ev("coin", 640L)));
        flows.add(ev("type", "shop_purchase", "currency", "coin", "amount", 640L, "item", "gold_ingot",
                "quantity", 1L, "price", ev("coin", 640L)));
        flows.add(ev("type", "shop_purchase", "currency", "compound", "item", "helm", "quantity", 1L,
                "price", ev("coin", 100L, "valor", 50L)));
        flows.add(ev("type", "charter_charge", "currency", "coin", "amount", 2048L));
        flows.add(ev("type", "charter_credit", "currency", "coin", "amount", 256L));
        flows.add(ev("type", "admin_balance", "currency", "coin", "amount", 10L, "delta", -30L));
        flows.add(ev("type", "admin_balance", "currency", "coin", "amount", 500L, "delta", 500L));
        flows.add(ev("type", "admin_balance", "currency", "valor", "amount", 9L, "delta", 9L));
        flows.add(ev("type", "treasury_admin", "currency", "coin", "amount", 70L, "delta", -70L));
        flows.add(ev("type", "deposit", "currency", "coin", "amount", 999L));
        flows.add(ev("type", "pay", "currency", "coin", "amount", 999L));
        flows.add(ev("type", "pay", "currency", "coin", "amount", 640L, "struckLastHour", 5120L));
        flows.add(ev("type", "pay", "currency", "valor", "amount", 7L, "struckLastHour", 5120L));
        check("a coin pay after a strike is counted once, with what it paid",
                flows.strikeThenPays == 1 && flows.strikeThenPayMarks == 640);
        check("the snapshot carries the strike then pay count",
                String.valueOf(Analytics.snapshot(new Analytics.SnapshotInput(0, java.time.LocalDate.of(2026, 11, 11), "rollover",
                        0, 0, 0, 0, java.util.List.of(), 0, 0, 0, 0, java.util.Map.of(), java.util.List.of()), flows))
                        .contains("\"strikeThenPay\":{\"pays\":1,\"marks\":640}"));
        StrikeWatch watch = new StrikeWatch();
        java.util.UUID striker = new java.util.UUID(0, 77);
        watch.struck(striker, 1_000, 3200);
        watch.struck(striker, 1_000 + 30 * 60_000L, 1920);
        check("strikes in the last hour add up", watch.struckWithin(striker, 1_000 + 40 * 60_000L) == 5120);
        check("a strike an hour old no longer counts", watch.struckWithin(striker, 1_000 + 60 * 60_000L) == 1920);
        check("someone who never struck reads 0", watch.struckWithin(new java.util.UUID(0, 78), 5_000) == 0);
        check("a player whose strikes aged out is forgotten",
                watch.struckWithin(striker, 1_000 + 120 * 60_000L) == 0 && watch.tracked() == 0);
        watch.struck(striker, 0, 0);
        check("a zero strike is not watched", watch.tracked() == 0);
        Analytics.DayFlows.Sales ingots = flows.shop.get("gold_ingot");
        check("shop sales count purchases, items and revenue per listing",
                ingots != null && ingots.purchases == 2 && ingots.items == 2 && ingots.revenue.get("coin") == 1280);
        check("a compound price counts in each of its currencies",
                flows.shop.get("helm").revenue.get("coin") == 100 && flows.shop.get("helm").revenue.get("valor") == 50);
        check("coin spent in the shop, charged by Charter or removed by an admin is destroyed",
                flows.destroyed.get("shop") == 1380 && flows.destroyed.get("charter") == 2048
                        && flows.destroyed.get("admin") == 100);
        check("coin credited by Charter or added by an admin is created; Valor is not coin",
                flows.created.get("charter") == 256 && flows.created.get("admin") == 500);
        check("deposits and payments only move coin", flows.events == 13 && flows.created.size() == 2);

        // The snapshot line.
        java.time.LocalDate day = java.time.LocalDate.of(2026, 11, 3);
        Analytics.SnapshotInput input = new Analytics.SnapshotInput(99L, day, "rollover", 64_000, 12_800, 2_208, 3,
                List.of(new Analytics.Holding(who, "Al", 64_000)), 3_200, 640, 128, 700,
                java.util.Map.of("dungeon", 230L), List.of(new Analytics.KingdomRow("kingdom:red", "Red", 12_800, 640, 5)));
        String snap = Analytics.snapshot(input, flows);
        check("a snapshot names its day and why it was taken",
                snap.startsWith("{\"ts\":99,\"day\":\"2026-11-03\",\"reason\":\"rollover\""));
        check("a snapshot says offline carried coin is not counted",
                snap.contains("\"carriedOnline\":2208") && snap.contains("offline players") && snap.contains("\"counted\":79008"));
        check("a snapshot adds the Mint to what the events created and its lost tax to what they destroyed",
                snap.contains("\"created\":3956") && snap.contains("\"mint\":3200")
                        && snap.contains("\"destroyed\":3656") && snap.contains("\"mintTax\":128"));
        check("a snapshot lists the top balances, concentration, Valor, kingdoms and shop",
                snap.contains("\"accounts\":1") && snap.contains("\"top\":[{\"player\":\"" + who + "\",\"name\":\"Al\",\"marks\":64000}]")
                        && snap.contains("\"topShare\":1") && snap.contains("\"earned\":230")
                        && snap.contains("\"id\":\"kingdom:red\",\"name\":\"Red\",\"treasury\":12800")
                        && snap.contains("\"gold_ingot\":{\"purchases\":2,\"items\":2,\"revenue\":{\"coin\":1280}}"));
        check("a day with no event lines still snapshots", Analytics.snapshot(input, new Analytics.DayFlows())
                .contains("\"created\":3200"));

        // Sovereigns.
        check("Marks read as Sovereigns",
                Analytics.sovereigns(64).equals("1") && Analytics.sovereigns(79_008).equals("1,234.5")
                        && Analytics.sovereigns(96).equals("1.5") && Analytics.sovereigns(1).equals("0.01")
                        && Analytics.sovereigns(127).equals("1.98") && Analytics.sovereigns(0).equals("0")
                        && Analytics.sovereigns(640).equals("10"));
    }

    // ---- player text names coin in Sovereigns only ----------------------------

    /**
     * Every coin amount a player reads is in Gold Sovereigns (owner, 2026-11-04). This reads
     * the fabric sources and fails on any string a player could see that names Marks or
     * Crowns. Server log lines (transactions.log, LOG) keep Marks: they are the unit in code
     * and files. Config defaults that name the base unit are data, not text.
     */
    private static void playerTextInSovereigns() {
        section("Player text in Sovereigns");
        java.nio.file.Path root = null;
        for (String candidate : List.of("../fabric/src/main/java", "fabric/src/main/java",
                "chartercurrency/fabric/src/main/java")) {
            java.nio.file.Path p = java.nio.file.Path.of(candidate);
            if (java.nio.file.Files.isDirectory(p)) {
                root = p;
                break;
            }
        }
        check("the fabric sources are found for the scan", root != null);
        if (root == null) return;
        java.util.regex.Pattern unit = java.util.regex.Pattern.compile("\\b(Marks?|Crowns?)\\b");
        List<String> found = new ArrayList<>();
        int scanned = 0;
        try (var files = java.nio.file.Files.walk(root)) {
            for (java.nio.file.Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String name = file.getFileName().toString();
                if (name.equals("CurrencyConfig.java")) continue; // the base unit's default name in currencies.json
                scanned++;
                String code = java.nio.file.Files.readString(file);
                for (String statement : statements(code)) {
                    if (statement.contains("LOG.") || statement.contains("log.tx(") || statement.contains("log.admin(")) continue;
                    // The owner's honour "Crown of the Realm" (2026-11-11) is a title, not the Iron Crown coin.
                    if (statement.contains("honour(\"honour_crown\"")) continue;
                    for (String literal : literals(statement)) {
                        if (unit.matcher(literal).find()) found.add(name + ": \"" + literal + "\"");
                    }
                }
            }
        } catch (java.io.IOException e) {
            found.add("could not read the sources: " + e);
        }
        check("the scan read the sources (" + scanned + " files)", scanned > 20);
        check("no player text names Marks or Crowns" + (found.isEmpty() ? "" : ": " + found), found.isEmpty());
        // The scan itself must catch what it is for.
        check("the scan catches a player line that names Marks",
                literals(statements("x.send(\"You paid 5 Marks.\");").get(0)).stream().anyMatch(l -> unit.matcher(l).find()));
        check("the scan skips comments", statements("// 5 Marks\n/* 2 Crowns */ int a = 1;").stream()
                .flatMap(s -> literals(s).stream()).noneMatch(l -> unit.matcher(l).find()));
    }

    // ---- the casino ---------------------------------------------------------

    private static void casino() {
        section("Casino chips");
        Currency coin = CurrencyRegistry.COIN;
        Currency chips = CurrencyRegistry.CHIPS;
        Currency play = CurrencyRegistry.PLAY_CHIPS;
        EconomyService e = new CharterCurrency(AccountStore.inMemory());
        UUID p = UUID.fromString("00000000-0000-0000-0000-00000000ca51");
        UUID q = UUID.fromString("00000000-0000-0000-0000-00000000ca52");

        check("a chip costs one Sovereign", Casino.MARKS_PER_CHIP == 64 && Casino.marksFor(10) == 640);
        check("no chips for nothing or less", Casino.marksFor(0) == -1 && Casino.marksFor(-5) == -1);
        check("an overflowing buy is refused", Casino.marksFor(Long.MAX_VALUE) == -1);
        check("chips cannot be paid or withdrawn", !chips.payable() && !chips.withdrawable()
                && !play.payable() && !play.withdrawable());
        check("chips rank, play chips do not", CurrencyRegistry.ranked(chips) && !CurrencyRegistry.ranked(play)
                && CurrencyRegistry.ranked(coin));
        check("chips show only once held", !CurrencyRegistry.shownAtZero(chips) && CurrencyRegistry.shownAtZero(coin));
        CurrencyRegistry twice = CurrencyRegistry.defaults();
        twice.registerCasino();
        check("registering the casino twice is harmless", twice.all().size() == 4);

        e.deposit(p, coin, 64 * 30);
        check("buying 10 chips takes 10 Sovereigns", Casino.buy(e, coin, p, 10).ok()
                && e.getBalance(p, coin) == 64 * 20 && e.getBalance(p, chips) == 10);
        check("a buy the bank cannot cover changes nothing",
                Casino.buy(e, coin, p, 21).status() == TxStatus.INSUFFICIENT_FUNDS
                        && e.getBalance(p, coin) == 64 * 20 && e.getBalance(p, chips) == 10);
        check("cashing 4 chips pays 4 Sovereigns", Casino.cash(e, coin, p, 4).ok()
                && e.getBalance(p, coin) == 64 * 24 && e.getBalance(p, chips) == 6);
        check("cashing more chips than held changes nothing",
                !Casino.cash(e, coin, p, 7).ok() && e.getBalance(p, chips) == 6 && e.getBalance(p, coin) == 64 * 24);
        check("chips cannot be transferred",
                e.transfer(p, q, chips, 1).status() == TxStatus.NOT_PAYABLE && e.getBalance(p, chips) == 6);

        Casino.Bet bet = Casino.stake(e, p, 5);
        check("a bet with no play chips comes from chips", bet != null && !bet.play()
                && e.getBalance(p, chips) == 1);
        check("a lost chip bet pays nothing", Casino.split(bet, 0).total() == 0);
        check("a won chip bet pays the whole return in chips", Casino.settle(e, p, bet, 10)
                && e.getBalance(p, chips) == 11);
        check("a bet bigger than both balances is refused", Casino.stake(e, p, 12) == null
                && e.getBalance(p, chips) == 11);

        e.deposit(p, play, 20);
        Casino.Bet free = Casino.stake(e, p, 10);
        check("a bet comes from play chips first", free != null && free.play()
                && e.getBalance(p, play) == 10 && e.getBalance(p, chips) == 11);
        Casino.Payout win = Casino.split(free, 25);
        check("a won play bet is spent and the whole return comes in chips (owner: just currency that can only bet)",
                win.playBack() == 0 && win.chips() == 25);
        check("a push on play chips comes back as chips", Casino.split(free, 10).playBack() == 0
                && Casino.split(free, 10).chips() == 10);
        check("settling the play win pays chips only", Casino.settle(e, p, free, 25)
                && e.getBalance(p, play) == 10 && e.getBalance(p, chips) == 36);
        check("a refund gives play chips back as play chips", Casino.refund(e, p, free)
                && e.getBalance(p, play) == 20 && e.getBalance(p, chips) == 36);
        check("play chips can never be cashed", !Casino.cash(e, coin, q, 1).ok()
                && e.getBalance(q, coin) == 0);
        Casino.Bet mixed = Casino.stake(e, p, 21);
        check("a bet play chips cannot cover whole comes whole from chips", mixed != null && !mixed.play()
                && e.getBalance(p, play) == 20 && e.getBalance(p, chips) == 15);
    }

    /** The code cut at semicolons, with comments removed and string literals kept whole. */
    private static List<String> statements(String code) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int i = 0;
        while (i < code.length()) {
            char c = code.charAt(i);
            if (c == '/' && i + 1 < code.length() && code.charAt(i + 1) == '/') {
                while (i < code.length() && code.charAt(i) != '\n') i++;
            } else if (c == '/' && i + 1 < code.length() && code.charAt(i + 1) == '*') {
                int end = code.indexOf("*/", i + 2);
                i = end < 0 ? code.length() : end + 2;
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                if (c == '"' && code.startsWith("\"\"\"", i)) {
                    int end = code.indexOf("\"\"\"", i + 3);
                    j = end < 0 ? code.length() : end + 3;
                } else {
                    while (j < code.length() && code.charAt(j) != c) {
                        if (code.charAt(j) == '\\') j++;
                        j++;
                    }
                    j = Math.min(code.length(), j + 1);
                }
                cur.append(code, i, j);
                i = j;
            } else if (c == ';') {
                out.add(cur.toString());
                cur.setLength(0);
                i++;
            } else {
                cur.append(c);
                i++;
            }
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    /** The double quoted string literals in one statement. */
    private static List<String> literals(String statement) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < statement.length()) {
            char c = statement.charAt(i);
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < statement.length() && statement.charAt(j) != c) {
                    if (statement.charAt(j) == '\\') j++;
                    j++;
                }
                if (c == '"') out.add(statement.substring(i + 1, Math.min(j, statement.length())));
                i = j + 1;
            } else {
                i++;
            }
        }
        return out;
    }

    // ---- typed amounts are whole Sovereigns ------------------------------------

    /** The body of one method, from its signature to the next member. */
    private static String method(String code, String signature) {
        int start = code.indexOf(signature);
        if (start < 0) return "";
        int next = code.length();
        for (String marker : List.of("\n    private ", "\n    static ", "\n    /**", "\n    public ")) {
            int at = code.indexOf(marker, start + signature.length());
            if (at >= 0) next = Math.min(next, at);
        }
        return code.substring(start, next);
    }

    private static void typedAmounts() {
        section("Typed amounts");
        Denomination copper = COIN.denominations().stream().filter(d -> d.id().equals("copper")).findFirst().orElseThrow();
        Denomination iron = COIN.denominations().stream().filter(d -> d.id().equals("iron")).findFirst().orElseThrow();
        Denomination gold = COIN.denominations().stream().filter(d -> d.id().equals("gold")).findFirst().orElseThrow();
        check("a bare number is whole Sovereigns", CoinInput.marks(5, COIN, null) == 320);
        check("one Sovereign is 64 Marks", CoinInput.marks(1, COIN, null) == 64);
        check("a coin word still names its coin: 3 marks, 3 crowns, 3 sovereigns",
                CoinInput.marks(3, COIN, copper) == 3 && CoinInput.marks(3, COIN, iron) == 24
                        && CoinInput.marks(3, COIN, gold) == 192);
        check("the word coin names the currency and reads as a bare number",
                REGISTRY.resolveWord("coin").orElseThrow().denomination() == null
                        && CoinInput.marks(5, COIN, REGISTRY.resolveWord("coin").orElseThrow().denomination()) == 320);
        check("an amount too large for Marks is refused, not wrapped", CoinInput.marks(Long.MAX_VALUE / 2, COIN, null) == -1);
        check("a currency with no coins counts in its own unit", CoinInput.marks(7, VALOR, null) == 7);

        java.nio.file.Path root = null;
        for (String candidate : List.of("../fabric/src/main/java/chartercurrency", "fabric/src/main/java/chartercurrency",
                "chartercurrency/fabric/src/main/java/chartercurrency")) {
            if (java.nio.file.Files.isDirectory(java.nio.file.Path.of(candidate))) {
                root = java.nio.file.Path.of(candidate);
                break;
            }
        }
        check("the command sources are found", root != null);
        if (root == null) return;
        try {
            String economy = java.nio.file.Files.readString(root.resolve("EconomyCommands.java"));
            String treasury = java.nio.file.Files.readString(root.resolve("TreasuryCommands.java"));
            String admin = java.nio.file.Files.readString(root.resolve("AdminCommands.java"));
            String kingdomAdmin = java.nio.file.Files.readString(root.resolve("KingdomAdminCommands.java"));
            String bare = "CoinInput.marks(parsed.getAsLong(), coin, null)";
            check("/bank <n> reads n as Sovereigns", method(economy, "private int deposit(").contains(bare));
            check("/withdraw <n> reads n as Sovereigns", method(economy, "private int withdraw(").contains(bare));
            check("/pay <player> <n> reads n as Sovereigns, a coin word as its coin",
                    method(economy, "private int pay(").contains("CoinInput.marks(parsed.getAsLong(), coin, per)"));
            check("/treasury deposit <n> reads n as Sovereigns",
                    method(treasury, "private int deposit(").contains("CoinInput.marks(parsed.getAsLong(), coin, null)"));
            check("/treasury withdraw <n> reads n as Sovereigns", method(treasury, "private int withdraw(").contains(bare));
            check("the player commands name their argument sovereigns, so tab completion says so",
                    economy.split("Commands.argument\\(\"sovereigns\"", -1).length - 1 == 3
                            && treasury.split("Commands.argument\\(\"sovereigns\"", -1).length - 1 == 2
                            && !economy.contains("Commands.argument(\"amount\"") && !treasury.contains("Commands.argument(\"amount\""));
            // Owner, 2026-11-07: the operator commands read coin as players type it too; a script that means Marks names them.
            check("the operator balance commands read a bare number as Sovereigns",
                    method(admin, "private int apply(").contains("CoinInput.marks(amount, currency, named)"));
            check("the operator treasury commands read a bare number as Sovereigns",
                    method(kingdomAdmin, "private long typedMarks(").contains("CoinInput.marks(count, coin, named)")
                            && method(kingdomAdmin, "private int treasuryAdjust(").contains("typedMarks(")
                            && method(kingdomAdmin, "private int treasuryMove(").contains("typedMarks("));
            check("the fine takes whole Sovereigns",
                    method(kingdomAdmin, "private int fine(").contains("CoinInput.marks(LongArgumentType.getLong(ctx, \"sovereigns\"), coin, null)"));
        } catch (java.io.IOException e) {
            check("the command sources are readable: " + e, false);
        }
    }

    // ---- command listings -------------------------------------------------------

    private static ShopEntry listing(String command, long valor, int perDay, int perWeek) {
        return ShopEntry.command("title", Map.of(VALOR, valor), "Titles", true,
                new ShopEntry.Details(command, "Shows a title.", null, null, perDay, perWeek));
    }

    private static void commandListings() {
        section("Command listings");
        List<String> roots = ShopCommand.DEFAULT_ROOTS;

        check("an lp template passes", ShopCommand.problem("lp user %uuid% meta setsuffix 10 \" Delver\"", roots).isEmpty());
        check("a leading slash is forgiven", ShopCommand.problem("/fortune admin ticket give %player%", roots).isEmpty());
        check("a two word root passes", ShopCommand.problem("charter admin faction title x", roots).isEmpty());
        check("the shop plot listing passes, plain /market does not", ShopCommand.problem("market admin grant %player%", roots).isEmpty()
                && ShopCommand.problem("market leave", roots).isPresent());
        check("a semicolon is refused", ShopCommand.problem("lp user %uuid% info; op %player%", roots).isPresent());
        check("a line break is refused", ShopCommand.problem("lp user %uuid% info\nop x", roots).isPresent());
        check("a carriage return is refused", ShopCommand.problem("give %uuid% dirt\rop x", roots).isPresent());
        check("a command outside the list is refused", ShopCommand.problem("op %player%", roots).isPresent());
        check("a root matches whole words, not a prefix", ShopCommand.problem("giveaway %player%", roots).isPresent());
        check("half of a two word root is refused", ShopCommand.problem("charter faction disband x", roots).isPresent());
        check("a root hidden behind execute is refused", ShopCommand.problem("execute run lp user x", roots).isPresent());
        check("a selector is refused", ShopCommand.problem("give @a minecraft:diamond 64", roots).isPresent());
        check("an unknown placeholder is refused", ShopCommand.problem("give %plaeyr% minecraft:dirt", roots).isPresent());
        check("a blank template is refused", ShopCommand.problem("  ", roots).isPresent());
        check("an empty allow list refuses everything", ShopCommand.problem("give %uuid% minecraft:dirt", List.of()).isPresent());
        check("an operator's own root is honoured", ShopCommand.problem("say hello", List.of("say")).isEmpty());

        check("a template expands",
                ShopCommand.expand("/give %player% minecraft:dirt", "Alex", ALEX).orElseThrow().equals("give Alex minecraft:dirt"));
        check("a Floodgate name expands",
                ShopCommand.expand("lp user %player% info", ".StarlessTuna", ALEX).orElseThrow().equals("lp user .StarlessTuna info"));
        check("the uuid expands", ShopCommand.expand("lp user %uuid% info", "x y", ALEX).orElseThrow().contains(ALEX.toString()));
        check("a name with a space never reaches a command", ShopCommand.expand("give %player% dirt", "a b", ALEX).isEmpty());
        check("a name with a quote never reaches a command", ShopCommand.expand("give %player% dirt", "a\"b", ALEX).isEmpty());

        ShopEntry commandOnly = listing("give %uuid% minecraft:dirt", 20, 0, 0);
        check("a command listing with no item is valid", commandOnly.isValid() && !commandOnly.hasItem() && commandOnly.hasCommand());
        check("a listing with neither is not", !new ShopEntry("x", null, 1, Map.of(VALOR, 5L), "X", true).isValid());
        check("a plain entry has no details",
                ShopEntry.of("ice", "minecraft:ice", 64, COIN, 640, "X").details() == ShopEntry.Details.NONE);
        check("every rebuild keeps the details",
                commandOnly.withPrice(Map.of(VALOR, 9L)).withKey("y").withCategory("Z").withQuantity(1).withEnabled(false)
                        .withComponents(null).details().equals(commandOnly.details()));

        ShopCatalog restocked = ShopStarter.catalog();
        restocked.put(ShopEntry.command("sand", Map.of(VALOR, 5L), "Mine", true,
                new ShopEntry.Details("give %uuid% minecraft:sand", null, null, null, 0, 0)));
        ShopStarter.restock(restocked);
        check("restock leaves a command listing under a starter key alone",
                restocked.find("sand").orElseThrow().hasCommand());

        boolean examplesSafe = true;
        for (ShopEntry example : ShopStarter.rewardExamples().all()) {
            examplesSafe &= example.isValid() && !example.enabled() && example.hasCommand() && !example.hasItem()
                    && ShopCommand.problem(example.details().command(), roots).isEmpty()
                    && example.details().hasDescription()
                    && example.price().keySet().equals(java.util.Set.of(VALOR))
                    && !example.details().command().contains("gold");
        }
        check("every reward example is disabled, Valor priced, described and passes the allow list", examplesSafe);
        check("the ticket example is the one the brief set", ShopStarter.rewardExamples().find("fortune_ticket").orElseThrow()
                .price().get(VALOR) == 20);
        check("the ticket example runs the ticket command", ShopStarter.rewardExamples().find("fortune_ticket").orElseThrow()
                .details().command().equals("fortune admin ticket give %player%"));
        List<ShopEntry> titles = ShopStarter.rewardExamples().inCategoryAll(ShopStarter.TITLES);
        check("six titles from 40 to 300 Valor", titles.size() == 6
                && titles.stream().mapToLong(t -> t.price().get(VALOR)).min().orElseThrow() == 40
                && titles.stream().mapToLong(t -> t.price().get(VALOR)).max().orElseThrow() == 300);
        check("every title is a LuckPerms suffix through a plain command, by uuid",
                titles.stream().allMatch(t -> t.details().command().startsWith("lp user %uuid% meta setsuffix 10 \" ")));
        ShopCatalog withExamples = ShopStarter.catalog();
        int added = ShopStarter.addRewardExamples(withExamples);
        check("examples are added disabled, so nothing new is for sale",
                added == ShopStarter.rewardExamples().size() && withExamples.available().size() == 105);
        check("adding them twice changes nothing", ShopStarter.addRewardExamples(withExamples) == 0);
        check("a restock does not bring them in", ShopStarter.restock(ShopStarter.catalog()).added() == 0);

        EconomyService e = fresh();
        e.set(ALEX, VALOR, 100);
        List<String> ran = new ArrayList<>();
        Shop.CommandRunner works = c -> {
            ran.add(c);
            return true;
        };
        Shop.Delivery noItem = (item, qty) -> {
            throw new AssertionError("A command listing tried to deliver an item");
        };
        Shop.PurchaseResult bought = Shop.buy(e, ALEX, "Alex", commandOnly, 0, noItem, works, null, 100);
        check("charge, then command", bought.ok() && e.getBalance(ALEX, VALOR) == 80
                && ran.equals(List.of("give " + ALEX + " minecraft:dirt")));
        check("no runner means not for sale and not charged",
                Shop.buy(e, ALEX, commandOnly, 0, noItem).status() == Shop.PurchaseStatus.UNAVAILABLE
                        && e.getBalance(ALEX, VALOR) == 80);

        Shop.PurchaseResult failed = Shop.buy(e, ALEX, "Alex", commandOnly, 0, noItem, c -> false, null, 100);
        check("a command that fails refunds in full",
                failed.status() == Shop.PurchaseStatus.COMMAND_FAILED && e.getBalance(ALEX, VALOR) == 80);
        Shop.PurchaseResult threw = Shop.buy(e, ALEX, "Alex", commandOnly, 0, noItem, c -> {
            throw new IllegalStateException("boom");
        }, null, 100);
        check("a command that throws refunds in full, and does not reach the player",
                threw.status() == Shop.PurchaseStatus.COMMAND_FAILED && e.getBalance(ALEX, VALOR) == 80);
        boolean[] during = new boolean[1];
        Shop.buy(e, ALEX, "Alex", commandOnly, 0, noItem, c -> {
            during[0] = e.getBalance(ALEX, VALOR) == 60;
            return false;
        }, null, 100);
        check("the charge lands before the command runs", during[0]);

        check("a poor player runs nothing", Shop.buy(e, JAMIE, "Jamie", commandOnly, 0, noItem, c -> {
            throw new AssertionError("ran for a player who could not pay");
        }, null, 100).status() == Shop.PurchaseStatus.INSUFFICIENT_FUNDS);
        ShopEntry named = listing("give %player% minecraft:dirt", 20, 0, 0);
        check("an unsafe name is refused before the charge",
                Shop.buy(e, ALEX, "a b", named, 0, noItem, works, null, 100).status() == Shop.PurchaseStatus.UNAVAILABLE
                        && e.getBalance(ALEX, VALOR) == 80);

        ShopEntry both = new ShopEntry("both", "minecraft:ice", 4, Map.of(VALOR, 5L), "X", true, null,
                new ShopEntry.Details("give %uuid% minecraft:dirt", null, null, null, 0, 0));
        List<String> order = new ArrayList<>();
        Shop.buy(e, ALEX, "Alex", both, 64, (item, qty) -> order.add("item"), c -> order.add("command"), null, 100);
        check("a listing with both runs the command, then hands over the item",
                order.equals(List.of("command", "item")) && e.getBalance(ALEX, VALOR) == 75);
        order.clear();
        Shop.PurchaseResult refused = Shop.buy(e, ALEX, "Alex", both, 64, (item, qty) -> order.add("item"), c -> false, null, 100);
        check("a failed command hands over no item",
                refused.status() == Shop.PurchaseStatus.COMMAND_FAILED && order.isEmpty() && e.getBalance(ALEX, VALOR) == 75);
        check("a listing with both still needs the space",
                Shop.buy(e, ALEX, "Alex", both, 3, (item, qty) -> true, works, null, 100).status()
                        == Shop.PurchaseStatus.INSUFFICIENT_SPACE && e.getBalance(ALEX, VALOR) == 75);

        // Permission gates: a skin a player has is not sold twice, and a look is for its race.
        ShopEntry skin = ShopEntry.command("skin", Map.of(VALOR, 10L), "Skins", true,
                new ShopEntry.Details("lp user %uuid% permission set skin.dusk", "For Merfolk.", null, null, 1, 0,
                        "skin:dusk", "race:azurius"));
        check("a gated listing keeps its gates through a rebuild", skin.withPrice(Map.of(VALOR, 9L)).details().equals(skin.details()));
        e.set(ALEX, VALOR, 100);
        List<String> skinRuns = new ArrayList<>();
        Shop.CommandRunner setsNode = c -> skinRuns.add(c);
        Shop.PurchaseResult ownedAlready = Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, null, 100,
                node -> node.equals("skin:dusk") || node.equals("race:azurius"));
        check("a node given by hand counts as owned: nothing charged, nothing run",
                ownedAlready.status() == Shop.PurchaseStatus.ALREADY_OWNED && e.getBalance(ALEX, VALOR) == 100 && skinRuns.isEmpty());
        Shop.PurchaseResult wrongRace = Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, null, 100, node -> false);
        check("the wrong race is refused, nothing charged",
                wrongRace.status() == Shop.PurchaseStatus.NOT_FOR_YOU && e.getBalance(ALEX, VALOR) == 100 && skinRuns.isEmpty());
        check("the right race without the skin buys it",
                Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, null, 100, node -> node.equals("race:azurius")).ok()
                        && e.getBalance(ALEX, VALOR) == 90 && skinRuns.size() == 1);
        check("a listing with gates and nobody to ask is refused, never sold unchecked",
                Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, null, 100).status() == Shop.PurchaseStatus.UNAVAILABLE
                        && e.getBalance(ALEX, VALOR) == 90);
        ShopLimits skinLimits = new ShopLimits(new PlayerBook());
        check("the first of two quick clicks buys",
                Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, skinLimits, 100, node -> node.equals("race:azurius")).ok());
        check("the second, before the node lands, is stopped by the day limit",
                Shop.buy(e, ALEX, "Alex", skin, 0, noItem, setsNode, skinLimits, 100, node -> node.equals("race:azurius")).status()
                        == Shop.PurchaseStatus.LIMIT_REACHED && e.getBalance(ALEX, VALOR) == 80);

        // Limits. Day 18,995 was a Monday, 2022-01-03.
        PlayerBook book = new PlayerBook();
        ShopLimits limits = new ShopLimits(book);
        check("a week starts on a Monday", ShopLimits.week(18_995) == ShopLimits.week(19_001)
                && ShopLimits.week(18_994) + 1 == ShopLimits.week(18_995) && ShopLimits.week(19_002) == ShopLimits.week(18_995) + 1);
        check("that is a real Monday", java.time.LocalDate.ofEpochDay(18_995).getDayOfWeek() == java.time.DayOfWeek.MONDAY);
        ShopEntry daily = listing("give %uuid% minecraft:dirt", 1, 1, 3);
        e.set(ALEX, VALOR, 100);
        long day = 18_995;
        check("no limit never runs out", limits.left(ALEX, listing("give %uuid% x", 1, 0, 0), day) == Integer.MAX_VALUE);
        check("the first of the day goes through",
                Shop.buy(e, ALEX, "Alex", daily, 0, noItem, works, limits, day).ok());
        Shop.PurchaseResult second = Shop.buy(e, ALEX, "Alex", daily, 0, noItem, works, limits, day);
        check("the second is refused and not charged",
                second.status() == Shop.PurchaseStatus.LIMIT_REACHED && e.getBalance(ALEX, VALOR) == 99);
        check("another player has their own count", limits.left(STEVE, daily, day) == 1);
        check("a new day opens it", limits.left(ALEX, daily, day + 1) == 1);
        Shop.buy(e, ALEX, "Alex", daily, 0, noItem, c -> false, limits, day + 1);
        check("a refund does not use a limit up", limits.left(ALEX, daily, day + 1) == 1);
        Shop.buy(e, ALEX, "Alex", daily, 0, noItem, works, limits, day + 1);
        Shop.buy(e, ALEX, "Alex", daily, 0, noItem, works, limits, day + 2);
        check("the weekly limit holds across days", limits.left(ALEX, daily, day + 3) == 0
                && Shop.buy(e, ALEX, "Alex", daily, 0, noItem, works, limits, day + 3).status() == Shop.PurchaseStatus.LIMIT_REACHED);
        check("a new week opens it", limits.left(ALEX, daily, day + 7) == 1);
        ShopEntry itemLimited = new ShopEntry("rare", "minecraft:elytra", 1, Map.of(VALOR, 1L), "X", true, null,
                new ShopEntry.Details(null, "One a week.", null, null, 0, 1));
        check("an item listing may be limited too", Shop.buy(e, ALEX, "Alex", itemLimited, 1, (i, q) -> true, null, limits, day).ok()
                && Shop.buy(e, ALEX, "Alex", itemLimited, 1, (i, q) -> true, null, limits, day).status()
                        == Shop.PurchaseStatus.LIMIT_REACHED);
    }

    // ---- pledges -----------------------------------------------------------------

    private static void pledges() {
        section("Valor pledges");
        long[] now = {100L * 86_400_000L};
        long[] cap = {500};
        EconomyService e = fresh();
        PlayerBook book = new PlayerBook();
        Treasury treasury = new Treasury(new Treasury.State(), () -> { }, () -> now[0]);
        Pledge pledge = new Pledge(book, e, treasury, VALOR, () -> now[0], () -> cap[0], () -> 7);
        long day = 18_995; // a Monday

        e.set(ALEX, VALOR, 1_000);
        Pledge.Result early = pledge.pledge(ALEX, "Alex", "red", 10, day);
        check("a new member waits out probation, and their Valor stays",
                early.status() == Pledge.Status.PROBATION && early.probationDaysLeft() == 7 && e.getBalance(ALEX, VALOR) == 1_000);
        now[0] += 3 * 86_400_000L;
        check("the wait counts down", pledge.pledge(ALEX, "Alex", "red", 10, day).probationDaysLeft() == 4);
        now[0] += 4 * 86_400_000L;

        Pledge.Result ok = pledge.pledge(ALEX, "Alex", "red", 200, day);
        check("one Valor is one Renown", ok.ok() && e.getBalance(ALEX, VALOR) == 800 && treasury.renown("red") == 200);
        check("the room left is reported", ok.roomLeft() == 300);
        check("a pledge is not earned Renown", treasury.renownLifetime("red") == 0);
        Treasury.Entry line = treasury.ledger("red", "renown").get(0);
        check("a pledge has its own ledger line",
                line.kind.equals("pledge") && line.delta == 200 && line.balanceAfter == 200 && line.actor.equals("Alex"));

        Pledge.Result over = pledge.pledge(ALEX, "Alex", "red", 301, day);
        check("past the cap is refused whole, not clipped",
                over.status() == Pledge.Status.WEEK_FULL && over.roomLeft() == 300
                        && e.getBalance(ALEX, VALOR) == 800 && treasury.renown("red") == 200);
        check("exactly the room goes through", pledge.pledge(ALEX, "Alex", "red", 300, day).ok()
                && treasury.renown("red") == 500);
        pledge.check(STEVE, "red", 1, day);
        book.locked(f -> f.players.get(STEVE.toString())).kingdomSince = 0;
        check("the cap is per kingdom, not per player",
                pledge.check(STEVE, "red", 1, day).status() == Pledge.Status.WEEK_FULL);

        book.locked(f -> f.players.get(ALEX.toString())).kingdom = "blue";
        book.locked(f -> f.players.get(ALEX.toString())).kingdomSince = 0;
        check("another kingdom has its own cap", pledge.pledge(ALEX, "Alex", "blue", 100, day).ok()
                && treasury.renown("blue") == 100);
        check("a kingdom's cap does not fill on earned Renown",
                treasury.creditRenown("blue", 450, "earn", "Alex", "dungeon") && pledge.roomLeft("blue", day) == 400);
        check("earned Renown still counts as earned", treasury.renownLifetime("blue") == 450);

        check("the next Monday opens it again", pledge.roomLeft("red", day + 6) == 0 && pledge.roomLeft("red", day + 7) == 500);

        e.set(STEVE, VALOR, 5);
        book.locked(f -> f.players.get(STEVE.toString())).kingdomSince = 0;
        check("a pledge past the balance is refused",
                pledge.pledge(STEVE, "Steve", "red", 6, day + 7).status() == Pledge.Status.NOT_ENOUGH_VALOR
                        && e.getBalance(STEVE, VALOR) == 5);
        check("no kingdom, no pledge", pledge.pledge(STEVE, "Steve", null, 1, day + 7).status() == Pledge.Status.NO_KINGDOM);
        check("a blank kingdom is none", pledge.pledge(STEVE, "Steve", " ", 1, day + 7).status() == Pledge.Status.NO_KINGDOM);
        check("nothing goes to the Commons", treasury.renown(Treasury.COMMONS) == 0);
        check("zero is refused", pledge.pledge(STEVE, "Steve", "red", 0, day + 7).status() == Pledge.Status.BAD_AMOUNT);

        // What a shop listing runs: the listing has already charged.
        long before = e.getBalance(STEVE, VALOR);
        check("a credit takes no Valor", pledge.credit(STEVE, "Steve", "red", 100, day + 7).ok()
                && e.getBalance(STEVE, VALOR) == before && treasury.renown("red") == 600);
        check("a credit is capped the same", pledge.credit(STEVE, "Steve", "red", 401, day + 7).status() == Pledge.Status.WEEK_FULL);
        ShopEntry listed = ShopEntry.command("pledge_100", Map.of(VALOR, 100L), "Kingdom", true,
                new ShopEntry.Details("valor admin pledge %uuid% 100", null, null, null, 0, 0));
        e.set(STEVE, VALOR, 150);
        Shop.PurchaseResult bought = Shop.buy(e, STEVE, "Steve", listed, 0, (i, q) -> true,
                c -> pledge.credit(STEVE, "Steve", "red", 100, day + 7).ok(), null, day + 7);
        check("a listing pays once, not twice", bought.ok() && e.getBalance(STEVE, VALOR) == 50 && treasury.renown("red") == 700);
        for (int i = 0; i < 3; i++) pledge.credit(STEVE, "Steve", "red", 100, day + 7);
        e.set(STEVE, VALOR, 150);
        Shop.PurchaseResult full = Shop.buy(e, STEVE, "Steve", listed, 0, (i, q) -> true,
                c -> pledge.credit(STEVE, "Steve", "red", 100, day + 7).ok(), null, day + 7);
        check("a listing past the cap refunds in full",
                full.status() == Shop.PurchaseStatus.COMMAND_FAILED && e.getBalance(STEVE, VALOR) == 150);

        ShopEntry inCoin = listed.withPrice(Map.of(COIN, 6_400L));
        check("a pledge listing priced in coin is not a listing: coin never buys Renown", listed.isValid() && !inCoin.isValid());
        check("nor is one that adds coin to the Valor",
                !listed.withPrice(Map.of(VALOR, 1L, COIN, 64L)).isValid());
        check("and it is never charged", Shop.buy(e, STEVE, "Steve", inCoin, 0, (i, q) -> true, c -> true, null, day + 7).status()
                == Shop.PurchaseStatus.UNAVAILABLE);
        check("another command may still cost coin", ShopEntry.command("x", Map.of(COIN, 64L), "X", true,
                new ShopEntry.Details("give %player% minecraft:dirt", null, null, null, 0, 0)).isValid());

        cap[0] = 0;
        check("a cap of 0 closes pledging", pledge.pledge(STEVE, "Steve", "red", 1, day + 14).status() == Pledge.Status.CLOSED);
        cap[0] = 500;

        book.locked(f -> f.players.get(STEVE.toString())).kingdomSince = 0;
        book.locked(f -> f.players.get(STEVE.toString())).kingdom = "blue";
        check("changing kingdom restarts probation",
                pledge.pledge(STEVE, "Steve", "red", 1, day + 14).status() == Pledge.Status.PROBATION);
    }

    private static void section(String name) {
        System.out.println();
        System.out.println("== " + name);
    }

    private static void check(String what, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  ok   " + what);
        } else {
            failures.add(what);
            System.out.println("  FAIL " + what);
        }
    }
}
