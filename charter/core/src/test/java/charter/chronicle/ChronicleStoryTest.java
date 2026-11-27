package charter.chronicle;

import charter.contract.Basis;
import charter.contract.ContractEvents;
import charter.contract.Party;
import charter.contract.Term;
import charter.history.History;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.ContractId;
import charter.id.CoreId;
import charter.id.OfficeId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.CoreKind;
import charter.land.LandEvents;
import charter.org.GuestEvents;
import charter.org.Guests;
import charter.org.RankEvents;
import charter.siege.SiegeEvents;
import charter.time.Durations;
import charter.treasury.Currency;

import java.lang.reflect.RecordComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import charter.guild.GuildEvents;

import static charter.Check.check;
import static charter.Check.eq;

/** M13: the default voice for land, siege and contract events, one golden sentence each. */
public final class ChronicleStoryTest {

    private static final OrgId ASHFALL = new OrgId(new UUID(0, 1));
    private static final OrgId EASTERN = new OrgId(new UUID(0, 2));
    private static final OrgId RIVERSIDE = new OrgId(new UUID(0, 3));
    private static final PlayerId KRIS = new PlayerId(new UUID(1, 1));
    private static final PlayerId GIL = new PlayerId(new UUID(1, 2));
    private static final CoreId KEEP = new CoreId(new UUID(5, 1));
    private static final CoreId CAMP = new CoreId(new UUID(5, 2));
    private static final CoreId OTHER = new CoreId(new UUID(5, 3));
    private static final ContractId CONTRACT = new ContractId(new UUID(6, 1));
    private static final ChunkKey CHUNK = new ChunkKey("minecraft:overworld", 12, -4);

    private static final long AT = Durations.days(91) + Durations.hours(5);
    private static final String IN = "On day 1, the second week of Eclipse, ";

    private static final NameLookup NAMES = new NameLookup() {
        @Override public String org(OrgId id) { return id.equals(ASHFALL) ? "Ashfall" : id.equals(EASTERN) ? "the Eastern Guard" : id.equals(RIVERSIDE) ? "Riverside" : "an unknown organization"; }
        @Override public String player(PlayerId id) { return id.equals(KRIS) ? "Kris" : id.equals(GIL) ? "Gil" : "someone"; }
        @Override public String office(OfficeId id) { return "an unknown office"; }
        @Override public String core(CoreId id) { return id.equals(KEEP) ? "the keep of Ashfall" : id.equals(CAMP) ? "the outpost of the Eastern Guard" : "the keep of Riverside"; }
    };

    private static final Map<String, HistoryEvent> EVENTS = new LinkedHashMap<>();
    private static final Map<String, String> EXPECTED = new LinkedHashMap<>();

    private ChronicleStoryTest() {
    }

    public static void run() {
        goldenSentences();
        everyNewEventIsCovered();
        holesNameRealFields();
        noDashesAnywhere();
        quietEventsStayOutOfTheBooks();
    }

    private static ChronicleRenderer renderer() {
        return new ChronicleRenderer(DefaultTemplates.get(), new Calendar(0, Durations.DAY), NAMES, false);
    }

    private static void golden(HistoryEvent event, String sentence) {
        String key = TemplateSet.keyOf(event.getClass());
        EVENTS.put(key, event);
        EXPECTED.put(key, sentence);
    }

    private static String told(HistoryEvent event) {
        return renderer().render(new History.Entry(event, "test", false)).orElse("(hidden)");
    }

    static void goldenSentences() {
        // land
        golden(new LandEvents.NexusPlaced(AT, ASHFALL, KEEP, CHUNK), IN + "Ashfall raised a keep at 200, -56 and laid claim to the ground around it.");
        golden(new LandEvents.KeepMoved(AT, ASHFALL, KEEP, CHUNK, new ChunkKey("minecraft:overworld", 0, 0)), IN + "Ashfall moved its keep from 200, -56 to 8, 8.");
        golden(new LandEvents.KeepGrown(AT, ASHFALL, KEEP, 88), IN + "the keep of Ashfall grew by 88 chunks of its own ground.");
        golden(new LandEvents.KeepShrunk(AT, ASHFALL, KEEP, 88), IN + "the keep of Ashfall gave up 88 chunks at its edge.");
        golden(new LandEvents.NexusMoved(AT, ASHFALL, KEEP), IN + "the Nexus of Ashfall was moved by an operator.");
        golden(new LandEvents.CampPlanted(AT, EASTERN, CAMP, CHUNK), IN + "the Eastern Guard planted a war banner at 200, -56.");
        golden(new LandEvents.Claimed(AT, ASHFALL, CHUNK, KEEP), IN + "Ashfall claimed the land at 200, -56.");
        golden(new LandEvents.Unclaimed(AT, ASHFALL, CHUNK), IN + "Ashfall gave up the land at 200, -56.");
        golden(new LandEvents.LandTaken(AT, ASHFALL, EASTERN, CHUNK), IN + "the Eastern Guard took the land at 200, -56 from Ashfall.");
        golden(new LandEvents.CoreLost(AT, ASHFALL, KEEP, CoreKind.KEEP, CHUNK), IN + "Ashfall lost its keep at 200, -56.");
        golden(new LandEvents.Reassigned(AT, ASHFALL, KEEP, OTHER, 3), IN + "3 claims of Ashfall were tied to the keep of Riverside after the keep of Ashfall was lost.");
        golden(new LandEvents.Contested(AT, ASHFALL, 1, 0), IN + "1 claim of Ashfall lost their anchor and stood contested. Unless something took them up again, they would be lost.");
        golden(new LandEvents.Rescued(AT, ASHFALL, 2), IN + "2 claims of Ashfall were taken up again and held.");
        golden(new LandEvents.Lapsed(AT, ASHFALL, 4), IN + "4 claims of Ashfall were lost for good.");
        golden(new LandEvents.LecternMoved(AT, ASHFALL, KEEP), IN + "the keep lectern of Ashfall was moved by an operator.");
        // sieges
        golden(new SiegeEvents.CampActive(AT, 0, CAMP, EASTERN), IN + "the Eastern Guard finished raising an outpost.");
        golden(new SiegeEvents.WarDeclared(AT, 0, 1, ASHFALL, EASTERN, CAMP, 99),
                IN + "Ashfall declared war on the Eastern Guard and named the outpost of the Eastern Guard. Nothing may be done to it until the notice has run out.");
        golden(new SiegeEvents.WarOpened(AT, 0, 1, ASHFALL, EASTERN, CAMP),
                IN + "the notice was over: Ashfall may now try to take the outpost of the Eastern Guard, if they hold it with none of its people there.");
        golden(new SiegeEvents.OutpostCaptured(AT, 0, 1, ASHFALL, EASTERN, CAMP, CHUNK, 0, 8),
                IN + "Ashfall took the outpost of the Eastern Guard, banner and land.");
        // the Five Gates
        golden(new charter.gates.GatesEvents.Won(AT, ASHFALL, "2 lives"),
                IN + "Ashfall took the Gates with 2 lives to spare. Are you not entertained?");
        // the Mercenary Guild
        golden(new GuildEvents.ContractPosted(AT, 1, ASHFALL, EASTERN, KRIS, 128, 2, 64),
                IN + "Ashfall posted a contract at the Mercenary Guild: 2 Sovereigns for 2 sellswords against the Eastern Guard. Coin up front, loyalty extra.");
        golden(new GuildEvents.ContractAccepted(AT, 1, GIL, ASHFALL, EASTERN),
                IN + "Gil signed on with Ashfall against the Eastern Guard, for coin and a clear conscience, in that order.");
        golden(new GuildEvents.ContractPaid(AT, 1, GIL, ASHFALL, 64, "a kill"), IN + "Ashfall paid Gil 1 Sovereign for a kill.");
        golden(new GuildEvents.ContractHonoured(AT, 1, GIL, ASHFALL, 3),
                IN + "Gil did all that Ashfall paid for and now holds 3 Honour. A sellsword with a reputation!");
        golden(new GuildEvents.ContractForfeited(AT, 1, GIL, ASHFALL, 32),
                IN + "Gil joined Ashfall partway through a contract and forfeited the rest of the pay, 0.5 Sovereigns.");
        golden(new GuildEvents.ContractLeft(AT, 1, GIL, ASHFALL, EASTERN), IN + "Gil walked out on a contract for Ashfall and joined the Eastern Guard.");
        golden(new GuildEvents.ContractCancelled(AT, 1, ASHFALL, EASTERN), IN + "Ashfall took its contract against the Eastern Guard off the board.");
        golden(new GuildEvents.OutpostContractPosted(AT, 2, ASHFALL, KRIS, 128, 2, 64),
                IN + "Ashfall posted an outpost contract at the Mercenary Guild: 2 Sovereigns for 2 sellswords, paid by the flag.");
        golden(new GuildEvents.OutpostContractAccepted(AT, 2, GIL, ASHFALL), IN + "Gil signed on to take outposts for Ashfall. The flag never asks who paid.");
        golden(new GuildEvents.OutpostContractCancelled(AT, 2, ASHFALL), IN + "Ashfall took its outpost contract off the board.");
        golden(new GuildEvents.ContractRefunded(AT, 1, ASHFALL, 192, 0, "its term ran out"), IN + "3 Sovereigns of a contract went back to the treasury of Ashfall: its term ran out.");
        golden(new SiegeEvents.WarLapsed(AT, 0, 1, ASHFALL, EASTERN, CAMP),
                IN + "the war of Ashfall on the outpost of the Eastern Guard ran out and nothing was taken. They may not fight again for a while. Held the Line.");
        golden(new SiegeEvents.KeepRunningLow(AT, 0, KEEP, ASHFALL, 7),
                IN + "the granary of the keep of Ashfall was down to 7 days of food. Ashfall was told to feed it.");
        golden(new SiegeEvents.KeepLapsed(AT, 0, KEEP, ASHFALL, CHUNK),
                IN + "the granary of the keep of Ashfall ran dry and its claim lapsed. The land lay open again, though every block stood where it was.");
        golden(new SiegeEvents.FoodDeposited(AT, 0, KEEP, "cart:x", Map.of("minecraft:bread", 4), 12, true),
                IN + "food was carried into the keep of Ashfall.");
        // contracts
        golden(new ContractEvents.Arrested(AT, ASHFALL, GIL, KRIS), IN + "Kris of Ashfall arrested Gil on their land.");
        golden(new ContractEvents.CustodyLapsed(AT, ASHFALL, GIL), IN + "Ashfall let Gil go, for no sentence was passed.");
        golden(new ContractEvents.Captured(AT, ASHFALL, GIL, KRIS), IN + "Kris of Ashfall took Gil prisoner in the field.");
        golden(new ContractEvents.Delivered(AT, ASHFALL, GIL, KRIS, "Cell 1"), IN + "Kris of Ashfall locked Gil in Cell 1.");
        golden(new ContractEvents.CaptureLost(AT, ASHFALL, GIL, "time"), IN + "Gil got away from Ashfall before reaching a cell.");
        golden(new ContractEvents.FugitiveNamed(AT, ASHFALL, GIL, AT + 1), IN + "Ashfall named Gil a fugitive.");
        golden(new ContractEvents.FugitiveCleared(AT, ASHFALL, GIL), IN + "Ashfall stopped hunting Gil.");
        golden(new ContractEvents.Imposed(AT, CONTRACT, Basis.CUSTODY, Party.of(ASHFALL), Party.of(GIL),
                        List.of(new Term.Fine(4), new Term.Payment(Currency.DIAMOND, 1)), true, false, 1),
                IN + "Ashfall set 2 terms on Gil, by right of custody, though the terms were cut down to the limit.");
        golden(new ContractEvents.Fined(AT, CONTRACT, GIL, ASHFALL, 8, 1), IN + "Gil was fined 8 diamonds by Ashfall and paid 1.");
        golden(new ContractEvents.FinedMarks(AT, CONTRACT, GIL, ASHFALL, 8, 1), IN + "Gil was fined 0.12 Sovereigns by Ashfall and paid 0.01 Sovereigns.");
        golden(new ContractEvents.Bailed(AT, CONTRACT, GIL, EASTERN, ASHFALL, 32), IN + "the Eastern Guard paid 0.5 Sovereigns to Ashfall to bail Gil out.");
        golden(new ContractEvents.AdminExecuted(AT, GIL, Durations.hours(1), "treason"), IN + "Gil was executed.");
        golden(new ContractEvents.AdminPardoned(AT, GIL), IN + "Gil was pardoned.");
        golden(new ContractEvents.AdminBuilderSet(AT, GIL, 15), IN + "Gil was made a builder.");
        golden(new ContractEvents.Executed(AT, CONTRACT, ASHFALL, GIL, Durations.minutes(30), Durations.days(1)),
                IN + "Ashfall put Gil to death. They would wait 30 minutes to rise again, and were banished for 1 day.");
        golden(new ContractEvents.Escaped(AT, CONTRACT, GIL, ASHFALL), IN + "Gil escaped from the cells of Ashfall.");
        golden(new ContractEvents.Pardoned(AT, CONTRACT, GIL, ASHFALL), IN + "Ashfall pardoned Gil.");
        golden(new ContractEvents.Released(AT, CONTRACT, GIL, ASHFALL), IN + "Ashfall released Gil.");
        golden(new ContractEvents.PrisonersFreed(AT, KEEP, List.of(KRIS, GIL)), IN + "the prisoners of the keep of Ashfall walked free: Kris and Gil.");
        golden(new ContractEvents.Fulfilled(AT, CONTRACT, Basis.WAR_GOAL), IN + "a contract made by right of war goal ran its course.");
        golden(new ContractEvents.Resisted(AT, CONTRACT, Basis.OCCUPATION, "the prisoner walked out"),
                IN + "a contract imposed by right of occupation ended in resistance (the prisoner walked out). No mark was set on anyone.");
        golden(new ContractEvents.Breached(AT, CONTRACT, Party.of(RIVERSIDE)), IN + "Riverside broke their word, and was marked for it.");
        golden(new ContractEvents.Ended(AT, CONTRACT, Basis.OCCUPATION, "the keep was lost"), IN + "a contract made by right of occupation ended early: the keep was lost.");
        // ranks
        golden(new RankEvents.RankAdded(AT, ASHFALL, "r1", "Royal Commander"), IN + "Ashfall made a new rank: Royal Commander.");
        golden(new RankEvents.RankRenamed(AT, ASHFALL, "lord", "Lord", "Queen"), IN + "the rank of Lord in Ashfall was renamed Queen.");
        golden(new RankEvents.RankRemoved(AT, ASHFALL, "r2", "Peasant", List.of(GIL)), IN + "Ashfall did away with the rank of Peasant.");
        golden(new RankEvents.RankGiven(AT, ASHFALL, GIL, "r1", "Princess", "Commoner"), IN + "Gil was named Princess of Ashfall.");
        golden(new RankEvents.RankPowerGiven(AT, ASHFALL, "r1", "Royal Commander", charter.grant.Power.DECLARE_WAR, null),
                IN + "Ashfall gave the rank of Royal Commander the power to declare war.");
        golden(new RankEvents.RankPowerTaken(AT, ASHFALL, "r1", "Royal Commander", charter.grant.Power.DECLARE_WAR),
                IN + "Ashfall took from the rank of Royal Commander the power to declare war.");
        golden(new RankEvents.TitleTaken(AT, ASHFALL, GIL, "King", "Lord"), IN + "Gil, who was Lord of Ashfall, took the title of King.");
        golden(new RankEvents.TitleCleared(AT, ASHFALL, GIL, "King", "Lord"), IN + "Gil of Ashfall set aside the title of King and is Lord again.");
        // guests
        golden(new GuestEvents.GuestAdded(AT, ASHFALL, GIL, "trader", "Trader", Durations.DAY, null), IN + "Ashfall welcomed Gil as a Trader.");
        golden(new GuestEvents.GuestRemoved(AT, ASHFALL, GIL, "Trader"), IN + "Ashfall sent its guest Gil on their way.");
        golden(new GuestEvents.GuestExpired(AT, ASHFALL, GIL, "Trader"), IN + "the guest pass of Gil to Ashfall ran out.");
        golden(new GuestEvents.GuestRoleRenamed(AT, ASHFALL, "trader", "Trader", "Merchant"), IN + "the guest role of Trader in Ashfall was renamed Merchant.");
        golden(new GuestEvents.GuestRoleRightSet(AT, ASHFALL, "friend", "Friend", Guests.Right.BUILDING, false), IN + "Ashfall changed what its Friend guests may do.");

        for (Map.Entry<String, HistoryEvent> e : EVENTS.entrySet()) {
            eq("golden: " + e.getKey(), EXPECTED.get(e.getKey()), told(e.getValue()));
        }
        // the optional parts in their other state
        eq("golden: an outsider jailed", IN + "Ashfall set 1 term on Gil, by right of custody, and jailing a stranger was an act of war.",
                told(new ContractEvents.Imposed(AT, CONTRACT, Basis.CUSTODY, Party.of(ASHFALL), Party.of(GIL), List.of(new Term.Fine(4)), false, true, 1)));
        eq("golden: a player breaks their word", IN + "Gil broke their word, and was marked for it.",
                told(new ContractEvents.Breached(AT, CONTRACT, Party.of(GIL))));
    }

    static void everyNewEventIsCovered() {
        TemplateSet defaults = DefaultTemplates.get();
        for (Class<?> events : new Class<?>[]{LandEvents.class, SiegeEvents.class, ContractEvents.class, RankEvents.class, GuildEvents.class, GuestEvents.class,
                charter.gates.GatesEvents.class}) {
            for (Class<?> type : events.getDeclaredClasses()) {
                if (!HistoryEvent.class.isAssignableFrom(type)) continue;
                String key = TemplateSet.keyOf(type);
                check("coverage: " + key + " has a default template", defaults.get(key).isPresent());
                // an event kept out of the books on purpose has an empty template and no sentence to test
                if (defaults.get(key).map(t -> t.text().isEmpty()).orElse(false)) continue;
                check("coverage: " + key + " has a golden test", EXPECTED.containsKey(key));
            }
        }
    }

    /** A hole that names no field would print "unknown" to players. */
    static void holesNameRealFields() {
        Pattern hole = Pattern.compile("\\{([A-Za-z_]+)[#?]?[^}]*}");
        for (Class<?> events : new Class<?>[]{LandEvents.class, SiegeEvents.class, ContractEvents.class, RankEvents.class, GuildEvents.class, GuestEvents.class,
                charter.gates.GatesEvents.class}) {
            for (Class<?> type : events.getDeclaredClasses()) {
                if (!type.isRecord()) continue;
                String key = TemplateSet.keyOf(type);
                Set<String> fields = new java.util.HashSet<>(Set.of("when", "actor", "type"));
                for (RecordComponent c : type.getRecordComponents()) fields.add(c.getName());
                Matcher m = hole.matcher(DefaultTemplates.get().get(key).orElseThrow().text());
                while (m.find()) check("holes: " + key + " names {" + m.group(1) + "}, which is not a field", fields.contains(m.group(1)));
            }
        }
    }

    static void noDashesAnywhere() {
        for (Template t : DefaultTemplates.get().all().values()) {
            check("dashes: " + t.key() + " has no em dash", !t.text().contains("2014"));
            check("dashes: " + t.key() + " has no spaced double hyphen", !t.text().contains(" -- "));
            check("dashes: " + t.key() + " has no double hyphen", !t.text().contains("--"));
        }
        for (String line : EXPECTED.values()) {
            check("dashes: golden sentence has none: " + line, !line.contains("2014") && !line.contains("--"));
        }
    }

    static void quietEventsStayOutOfTheBooks() {
        ChronicleRenderer r = renderer();
        check("quiet: food carried in with no siege is not told",
                r.render(new History.Entry(new SiegeEvents.FoodDeposited(AT, 0, KEEP, "player:x", Map.of("minecraft:bread", 4), 12, false), "x", false)).isEmpty());
        check("quiet: moving a rank up or down is not told",
                r.render(new History.Entry(new RankEvents.RankMoved(AT, ASHFALL, "r1", "Knight", 3, 2), "x", false)).isEmpty());
        check("quiet: a player's own vault deposit is not told",
                r.render(new History.Entry(new ContractEvents.VaultDeposited(AT, KRIS, Currency.DIAMOND, 5), "x", false)).isEmpty());
        TemplateSet silenced = DefaultTemplates.get().overlay(new TemplateSet().put("LandEvents.Claimed", ""));
        check("quiet: a server silences an event by emptying its template",
                new ChronicleRenderer(silenced, new Calendar(0, Durations.DAY), NAMES, false)
                        .render(new History.Entry(new LandEvents.Claimed(AT, ASHFALL, CHUNK, KEEP), "x", false)).isEmpty());
    }
}
