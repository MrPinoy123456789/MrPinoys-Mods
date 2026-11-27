package charter.mc;

import charter.config.Knobs;
import charter.gov.Vote;
import charter.grant.Holder;
import charter.grant.Power;
import charter.id.ChunkKey;
import charter.land.Claim;
import charter.mc.store.CharterStore;
import charter.mc.store.Persistence;
import charter.mc.store.Repairs;
import charter.mc.store.StateCodec;
import charter.mc.store.StoreEvents;
import charter.state.CharterState;
import charter.treasury.Currency;
import charter.treasury.actions.Withdraw;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static charter.mc.FabricSuite.check;

/** Test H, plain half: the store round trip, the .bak fallback, and each repair case. */
final class StoreTest {

    private StoreTest() {
    }

    static void run() throws Exception {
        Persistence.register();
        everyRecordRoundTrips();
        corruptStateFallsBackToBak();
        noReadableSaveRefusesToStart();
        unknownBlocksSurvive();
        newerFormatIsRefused();
        repairDropsGrantWhoseSourceIsGone();
        repairMovesOrphanedOrgToTop();
        repairOrphansClaimWhoseCoreIsGone();
        repairClosesVotesItCannotRun();
        repairDropsSiegeRecordsOfGoneSites();
        liveRepairRevokesBrokenGrant();
        repairDropsStaleJoinRequests();
        seatsRoundTripAndOldSavesRead();
        raiderWavesRoundTripAndOldSavesRead();
        aSaveFromBeforeProtectedKeepsLoads();
        theOldItemTreasuryStaysStoredButUnread();
        theGuildRoundTripsAndOldSavesRead();
        bountiesRoundTripAndOldSavesRead();
        guestsRoundTripAndOldSavesRead();
        theRaidsRoundTripAndOldSavesRead();
        theSeasonRoundTripsAndOldSavesRead();
        theTagPickRoundTripsAndOldSavesRead();
    }

    /** A Neutral's [Mercenary] pick reads back; a save from before the pick, or a Neutral who never picked, shows Neutral. */
    static void theTagPickRoundTripsAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        f.state.player(f.alice).showMercenary = false;
        Path dir = Files.createTempDirectory("charter-tag-pick");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("tag pick: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        check("tag pick: the Mercenary pick reads back", back.player(f.bob).showMercenary);
        check("tag pick: no pick stays Neutral", !back.player(f.alice).showMercenary);
        JsonObject saved = read(dir);
        boolean written = false;
        for (JsonElement e : saved.getAsJsonObject("players").getAsJsonArray("players")) {
            if (e.getAsJsonObject().has("showMercenary")) written = true;
        }
        check("tag pick: it is written", written);
        CharterStore.Loaded old = edited(f, root -> {
            for (JsonElement e : root.getAsJsonObject("players").getAsJsonArray("players")) e.getAsJsonObject().remove("showMercenary");
        });
        check("tag pick: an old save shows Neutral", !old.state().player(f.bob).showMercenary);
    }

    static CharterStore store(Path dir) {
        return new CharterStore(dir, Persistence.codec(Persistence.json()), s -> { }, s -> { });
    }

    static void everyRecordRoundTrips() throws Exception {
        FullState f = FullState.build();
        Path dir = Files.createTempDirectory("charter-store");
        store(dir).save(f.state, f.clock.now());
        CharterStore.Loaded loaded = new CharterStore(dir, Persistence.codec(Persistence.json()), s -> System.out.println("INFO " + s), s -> System.out.println("WARN " + s)).load(f.knobs, f.clock.now());
        CharterState back = loaded.state();

        check("store: a written state loads from state.json", loaded.source() == CharterStore.Source.STATE);
        check("store: nothing needed repair on a clean round trip", loaded.repairs().count() == 0);
        List<String> diff = DeepCompare.diff(f.state, back);
        check("store: every field of every record reads back the same" + (diff.isEmpty() ? "" : ": " + diff.subList(0, Math.min(5, diff.size()))),
                diff.isEmpty());

        check("store: break aways read back", back.pendingSecession(f.guard).isPresent() && back.groupLeaving(f.oakvale).orElseThrow().members().size() == 2);
        check("store: an open join request reads back", back.joinRequest(f.oakvale, f.eve).isPresent());
        check("store: an execution wait and builder time read back",
                back.player(f.dan).executedUntil == f.state.player(f.dan).executedUntil
                        && back.player(f.dan).builderUntil == f.state.player(f.dan).builderUntil
                        && back.player(f.dan).builderUntil > 0);

        // Spot checks on what matters most, so a broken comparator cannot hide a loss.
        Vote pending = back.votes().stream().filter(Vote::open).filter(v -> v.kind == Vote.Kind.MOTION).findFirst().orElseThrow();
        check("store: a pending motion keeps its action", pending.motion.equals(new Withdraw(f.oakvale, 5, f.bob)));
        check("store: a settled vote keeps its ballots and result",
                back.votes().stream().anyMatch(v -> v.state() == Vote.State.FAILED && v.ballots().size() == 2));
        check("store: treasury balances read back", back.org(f.oakvale).orElseThrow().ledger.balance(Currency.DIAMOND) == 50);
        check("store: a derived grant keeps its parent", FullState.derivedCount(back) == 1);
        check("store: a revoked grant stays revoked", FullState.first(back, Power.CLAIM).revoked());
        check("store: the sub organization keeps its parent", f.ironhold.equals(back.org(f.guard).orElseThrow().parent()));
        Claim contested = back.claim(f.contested.id).orElseThrow();
        check("store: a contested claim keeps its grace", contested.contested() && contested.contestedUntil() == 9_999_999L);
        check("store: the claim chunk index is rebuilt", back.claimAt(new ChunkKey(FullState.OW, 2, 0)).isPresent());
        check("store: the siege clock reads back", back.siegeClock.now() == 123_456);
        check("store: granary debts read back", back.siege.stores.get(f.keep.id).eatDebt == 0.4
                && back.siege.stores.get(f.keep.id).spoilDebts.get("minecraft:bread") == 0.25);
        check("store: new ids never repeat a saved one", back.ids.peek() == f.state.ids.peek());
        check("store: the core order counter reads back", back.nextCoreOrder() == f.state.nextCoreOrder());
        check("store: a backup is kept", Files.list(dir.resolve("backups")).count() == 1);

        // The comparator itself must see a one-field change deep in the graph.
        back.siege.keep(f.keep.id).warned = 1;
        check("store: the field comparison notices a changed field", !DeepCompare.diff(f.state, back).isEmpty());
    }

    static void corruptStateFallsBackToBak() throws Exception {
        FullState f = FullState.build();
        Path dir = Files.createTempDirectory("charter-store");
        CharterStore store = store(dir);
        store.save(f.state, f.clock.now());
        f.state.org(f.oakvale).orElseThrow().ledger.add(Currency.DIAMOND, 1000);
        store.save(f.state, f.clock.now());
        Files.writeString(store.stateFile(), "{ \"formatVersion\": 1, \"orgs\": [ oops");

        CharterStore.Loaded loaded = store(dir).load(f.knobs, f.clock.now());
        check("store: an unreadable state.json falls back to .bak", loaded.source() == CharterStore.Source.BAK);
        check("store: the .bak is the snapshot before the last write",
                loaded.state().org(f.oakvale).orElseThrow().ledger.balance(Currency.DIAMOND) == 50);
        try (Stream<Path> files = Files.list(dir)) {
            check("store: the unreadable file is kept as state.json.broken-<time>",
                    files.anyMatch(p -> p.getFileName().toString().startsWith("state.json.broken-")));
        }
    }

    static void noReadableSaveRefusesToStart() throws Exception {
        FullState f = FullState.build();
        Path dir = Files.createTempDirectory("charter-store");
        CharterStore store = store(dir);
        store.save(f.state, f.clock.now());
        store.save(f.state, f.clock.now());
        Files.writeString(store.stateFile(), "not json");
        Files.writeString(store.bakFile(), "not json either");
        CharterStore.Loaded loaded = store(dir).load(f.knobs, f.clock.now());
        check("store: with state.json and .bak broken, the newest backup loads", loaded.source() == CharterStore.Source.BACKUP);

        try (Stream<Path> backups = Files.list(store.backupDir())) {
            for (Path p : backups.toList()) Files.writeString(p, "[]");
        }
        boolean refused = false;
        try {
            store(dir).load(f.knobs, f.clock.now());
        } catch (CharterStore.Unreadable e) {
            refused = true;
        }
        check("store: with every save unreadable the load refuses rather than start empty", refused);
        check("store: a world with no save at all starts fresh",
                store(Files.createTempDirectory("charter-store")).load(f.knobs, 0).source() == CharterStore.Source.FRESH);
    }

    static void unknownBlocksSurvive() throws Exception {
        FullState f = FullState.build();
        Path dir = Files.createTempDirectory("charter-store");
        store(dir).save(f.state, f.clock.now());
        JsonObject root = read(dir);
        JsonObject future = new JsonObject();
        future.addProperty("keptBy", "a later milestone");
        root.add("some_future_block", future);
        write(dir, root);
        CharterStore again = store(dir);
        CharterStore.Loaded loaded = again.load(f.knobs, f.clock.now());
        again.save(loaded.state(), f.clock.now());
        check("store: a block no feature claims is written back unchanged",
                read(dir).getAsJsonObject("some_future_block").get("keptBy").getAsString().equals("a later milestone"));
    }

    static void newerFormatIsRefused() {
        StateCodec codec = Persistence.codec(Persistence.json());
        JsonObject root = codec.write(new CharterState());
        root.addProperty("formatVersion", StateCodec.FORMAT_VERSION + 1);
        boolean refused = false;
        try {
            codec.read(root, new Knobs(), new Repairs(0));
        } catch (RuntimeException e) {
            refused = e.getMessage().contains("newer");
        }
        check("store: a file from a newer format is refused, not half read", refused);
    }

    // ---- repair on load ----

    /** Saves a full state, lets the test edit the JSON, and loads it again. */
    static CharterStore.Loaded edited(FullState f, Consumer<JsonObject> edit) throws Exception {
        Path dir = Files.createTempDirectory("charter-repair");
        store(dir).save(f.state, f.clock.now());
        JsonObject root = read(dir);
        edit.accept(root);
        write(dir, root);
        return store(dir).load(f.knobs, f.clock.now());
    }

    static boolean noted(CharterStore.Loaded loaded, String kind) {
        return loaded.repairs().found().stream().anyMatch(e -> e instanceof StoreEvents.Repaired r && r.kind().equals(kind));
    }

    static void repairDropsGrantWhoseSourceIsGone() throws Exception {
        FullState f = FullState.build();
        String rootSpend = f.state.grants().stream().filter(g -> g.power == Power.SPEND && g.subject.equals(f.oakvale) && g.isRoot()
                        && f.state.grants().stream().anyMatch(c -> g.id.equals(c.parent)))
                .findFirst().orElseThrow().id.value().toString();
        long before = f.state.grants().size();
        CharterStore.Loaded loaded = edited(f, root -> removeWhere(root.getAsJsonObject("grants").getAsJsonArray("grants"),
                g -> g.get("id").getAsString().equals(rootSpend)));
        check("repair: a grant whose parent is gone is dropped with it", loaded.state().grants().size() == before - 2
                && FullState.derivedCount(loaded.state()) == 0);
        check("repair: the dropped grant is noted", noted(loaded, "grant_dropped"));
        check("repair: grants that still stand are kept", loaded.state().grants().stream().anyMatch(g -> g.power == Power.CLAIM));
    }

    static void repairMovesOrphanedOrgToTop() throws Exception {
        FullState f = FullState.build();
        String ironhold = f.ironhold.value().toString();
        CharterStore.Loaded loaded = edited(f, root -> removeWhere(root.getAsJsonObject("orgs").getAsJsonArray("orgs"),
                o -> o.get("id").getAsString().equals(ironhold)));
        check("repair: an organization whose parent is gone moves to the top level",
                loaded.state().org(f.guard).orElseThrow().isTopLevel());
        check("repair: the move is noted", noted(loaded, "org_reparented"));
        check("repair: records of the gone organization are dropped, not crashed on",
                loaded.state().core(f.camp.id).isEmpty() && noted(loaded, "core_dropped") && noted(loaded, "office_dropped"));
    }

    static void repairOrphansClaimWhoseCoreIsGone() throws Exception {
        FullState f = FullState.build();
        String keep = f.keep.id.value().toString();
        CharterStore.Loaded loaded = edited(f, root -> removeWhere(root.getAsJsonObject("land").getAsJsonArray("cores"),
                c -> c.get("id").getAsString().equals(keep)));
        CharterState s = loaded.state();
        check("repair: a fixed chunk of a gone core is dropped", s.claimAt(f.keep.center).isEmpty() && noted(loaded, "claim_dropped"));
        Claim farm = s.claimAt(new ChunkKey(FullState.OW, 2, 0)).orElseThrow();
        check("repair: land of a gone core enters the orphan grace", farm.contested() && farm.core() == null
                && farm.contestedUntil() > s.siegeClock.now());
        check("repair: the orphaned claim is noted and the rules record the contest",
                noted(loaded, "claim_orphaned") && loaded.repairs().found().stream().anyMatch(e -> e instanceof charter.land.LandEvents.Contested));
        check("repair: siege records of the gone keep go with it", !s.siege.stores.containsKey(f.keep.id)
                && noted(loaded, "store_dropped"));
    }

    static void repairClosesVotesItCannotRun() throws Exception {
        FullState f = FullState.build();
        CharterStore.Loaded loaded = edited(f, root -> {
            for (JsonElement v : root.getAsJsonObject("votes").getAsJsonArray("votes")) {
                JsonObject vote = v.getAsJsonObject();
                if (vote.has("motion") && vote.get("state").getAsString().equals("OPEN")) {
                    vote.getAsJsonObject("motion").addProperty("type", "m99.unheard_of");
                }
            }
        });
        check("repair: an open vote whose motion this jar cannot read is closed as failed",
                loaded.state().votes().stream().noneMatch(v -> v.open() && v.kind == Vote.Kind.MOTION)
                        && loaded.state().votes().stream().anyMatch(v -> "motion unknown".equals(v.result())));
        check("repair: the closed vote is noted", noted(loaded, "vote_closed"));

        FullState g = FullState.build();
        g.state.setStatus(g.ironhold, charter.org.OrgStatus.DISSOLVED);
        CharterStore.Loaded gone = edited(g, root -> { });
        check("repair: an open election of a dissolved organization is closed",
                gone.state().votes().stream().filter(v -> v.org.equals(g.ironhold)).noneMatch(Vote::open) && noted(gone, "vote_closed"));
    }

    static void repairDropsSiegeRecordsOfGoneSites() throws Exception {
        FullState f = FullState.build();
        String camp = f.camp.id.value().toString();
        CharterStore.Loaded loaded = edited(f, root -> {
            removeWhere(root.getAsJsonObject("land").getAsJsonArray("cores"), c -> c.get("id").getAsString().equals(camp));
            removeWhere(root.getAsJsonObject("land").getAsJsonArray("claims"), c -> c.get("chunk").getAsJsonObject().get("x").getAsInt() == 6);
        });
        CharterState s = loaded.state();
        check("repair: the camp store and site of a gone camp are dropped",
                !s.siege.stores.containsKey(f.camp.id) && noted(loaded, "store_dropped"));
        check("repair: the keep's own siege records are kept", s.siege.stores.containsKey(f.keep.id));
    }

    static void liveRepairRevokesBrokenGrant() {
        FullState f = FullState.build();
        Repairs repairs = new Repairs(f.clock.now());
        charter.mc.store.Repair.run(f.state, f.knobs, repairs);
        check("repair: a sound live state needs nothing", repairs.count() == 0);
        f.state.setParent(f.guard, null);
        f.state.org(f.guard).orElseThrow().setParent(new charter.id.OrgId(new java.util.UUID(9, 9)));
        Repairs again = new Repairs(f.clock.now());
        charter.mc.store.Repair.run(f.state, f.knobs, again);
        check("repair: on the live state a missing parent moves the organization to the top",
                f.state.org(f.guard).orElseThrow().isTopLevel() && again.count() == 1);
    }

    /** A request of a player who already belongs to a kingdom, or one that is too old, is dropped on load and by repair. */
    static void repairDropsStaleJoinRequests() {
        FullState f = FullState.build();
        charter.id.PlayerId member = f.state.members(f.guard).iterator().next().player();
        f.state.addJoinRequest(new charter.org.JoinRequest(f.guard, member, f.clock.now()));
        charter.id.PlayerId stranger = new charter.id.PlayerId(new java.util.UUID(7, 7));
        f.state.addJoinRequest(new charter.org.JoinRequest(f.guard, stranger, f.clock.now() - charter.time.Durations.days(f.knobs.joinRequestDays) - 60_000));
        charter.id.PlayerId fresh = new charter.id.PlayerId(new java.util.UUID(8, 8));
        f.state.addJoinRequest(new charter.org.JoinRequest(f.guard, fresh, f.clock.now()));
        Repairs repairs = new Repairs(f.clock.now());
        charter.mc.store.Repair.run(f.state, f.knobs, repairs);
        check("repair: a request of a member is dropped", f.state.joinRequest(f.guard, member).isEmpty());
        check("repair: an expired request is dropped", f.state.joinRequestOf(stranger).isEmpty());
        check("repair: a fresh request of a stranger stays", f.state.joinRequestOf(fresh).isPresent());
        check("repair: both drops are noted", repairs.count() == 2);
    }

    /** S1: a council and its seat vote survive a save; a state saved before seats reads as one seat, and a Commune gets its office. */
    static void seatsRoundTripAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        f.state.votes().stream().filter(v -> v.kind == Vote.Kind.ELECTION).findFirst().orElseThrow().restrict();
        f.state.org(f.guard).orElseThrow().npc = true;
        Path dir = Files.createTempDirectory("charter-seats");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        charter.gov.Office council = back.officeNamed(f.ironhold, "Lord").orElseThrow();
        check("seats: a council keeps its seats, its way of deciding and both holders",
                council.seats() == 3 && council.deciding() == charter.gov.Office.Deciding.TOGETHER && council.holders().size() == 2);
        check("seats: a vote among the seats keeps its office",
                back.votes().stream().anyMatch(v -> council.id.equals(v.seatsOf) && v.electorate.size() == 2));
        check("npc: the flag reads back, and an organization saved without it is not one",
                back.org(f.guard).orElseThrow().npc && !back.org(f.oakvale).orElseThrow().npc);
        check("seats: an election among a former council stays restricted", back.votes().stream().anyMatch(v -> v.kind == Vote.Kind.ELECTION && v.restricted()));
        check("seats: an organization keeps its decision makers", council.id.equals(back.org(f.ironhold).orElseThrow().governance.deciders));

        String ironhold = f.ironhold.value().toString();
        String oakvale = f.oakvale.value().toString();
        CharterStore.Loaded old = edited(f, root -> {
            for (JsonElement e : root.getAsJsonObject("orgs").getAsJsonArray("orgs")) e.getAsJsonObject().getAsJsonObject("governance").remove("deciders");
            for (JsonElement e : root.getAsJsonObject("votes").getAsJsonArray("votes")) e.getAsJsonObject().remove("seatsOf");
            JsonArray offices = root.getAsJsonObject("offices").getAsJsonArray("offices");
            for (JsonElement e : offices) {
                JsonObject o = e.getAsJsonObject();
                if (!o.get("org").getAsString().equals(ironhold) || !o.get("name").getAsString().equals("Lord")) continue;
                JsonObject first = o.getAsJsonArray("holders").get(0).getAsJsonObject();
                o.add("holder", first.get("player"));
                o.add("heldSince", first.get("since"));
                o.remove("holders");
                o.remove("seats");
                o.remove("deciding");
            }
            removeWhere(offices, o -> o.get("org").getAsString().equals(oakvale) && o.get("name").getAsString().equals("Lord"));
        });
        charter.gov.Office lord = old.state().officeNamed(f.ironhold, "Lord").orElseThrow();
        check("seats: a saved holder and heldSince load as one seat", lord.seats() == 1 && lord.holders().size() == 1
                && lord.holders().get(0).player().equals(f.cara));
        check("seats: a pre seats Lordship gets its decision makers from Repair", lord.id.equals(old.state().org(f.ironhold).orElseThrow().governance.deciders)
                && noted(old, "deciders_set"));
        charter.gov.Office made = old.state().org(f.oakvale).orElseThrow().governance.deciders == null ? null
                : old.state().office(old.state().org(f.oakvale).orElseThrow().governance.deciders).orElse(null);
        check("seats: a pre seats Commune gets a decision office with no seats", made != null && made.seats() == 0 && made.vacant()
                && noted(old, "deciders_created"));
        check("seats: and the grants a Commune office carries", old.state().grants().stream().anyMatch(g -> g.subject.equals(f.oakvale)
                && g.recipient.equals(new Holder.OfOffice(made.id)) && !g.revoked()));
    }

    /** Protected keeps, N: a site's supply, raiders and snapshot survive a save; a save from before waves has none and loads. */
    static void raiderWavesRoundTripAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var site = new charter.npc.NpcBook.Site(7, charter.npc.NpcBook.Kind.STRONGHOLD, null, null, new ChunkKey(FullState.OW, 40, 41), 1, 5);
        f.state.npc.sites.add(site);
        f.state.npc.nextId = 8;
        var live = charter.npc.NpcScheduler.live(f.state.npc, site, f.knobs);
        live.supply = 17;
        live.hasHome = true;
        live.homeX = 648;
        live.homeY = 70;
        live.homeZ = 664;
        var raider = java.util.UUID.randomUUID();
        live.raiders.add(raider);
        live.snapshot = new charter.npc.NpcBook.Snapshot();
        live.snapshot.states.add("minecraft:grass_block");
        live.snapshot.blocks.add(new int[]{648, 69, 664, 0});
        Path dir = Files.createTempDirectory("charter-npc");
        store(dir).save(f.state, f.clock.now());
        var back = store(dir).load(f.knobs, f.clock.now()).state().npc.live.get(7L);
        check("npc: supply, home and raiders read back", back != null && back.supply == 17 && back.hasHome && back.homeX == 648
                && back.raiders.size() == 1 && back.raiders.get(0).equals(raider));
        check("npc: the snapshot reads back", back.snapshot != null && back.snapshot.states.equals(java.util.List.of("minecraft:grass_block"))
                && back.snapshot.blocks.size() == 1 && java.util.Arrays.equals(back.snapshot.blocks.get(0), new int[]{648, 69, 664, 0}));

        var crumble = new charter.npc.NpcBook.Crumble();
        crumble.dimension = FullState.OW;
        crumble.pending.add(new int[]{648, 69, 664});
        crumble.pending.add(new int[]{649, 72, 664});
        crumble.restore = live.snapshot;
        crumble.diamonds = 16;
        crumble.cobblestone = 128;
        f.state.npc.crumbles.add(crumble);
        store(dir).save(f.state, f.clock.now());
        var crumbling = store(dir).load(f.knobs, f.clock.now()).state().npc.crumbles;
        check("npc: a crumble in progress survives a restart with its layers, its ground and its loot",
                crumbling.size() == 1 && crumbling.get(0).pending.size() == 2 && crumbling.get(0).pending.get(1)[1] == 72
                        && crumbling.get(0).restore.blocks.size() == 1 && crumbling.get(0).diamonds == 16 && crumbling.get(0).cobblestone == 128);

        CharterStore.Loaded old = edited(f, root -> root.getAsJsonObject("npc").remove("live"));
        check("npc: a save from before waves keeps its site", old.state().npc.sites.size() == 1 && old.state().npc.live.isEmpty());
        var fresh = charter.npc.NpcScheduler.live(old.state().npc, old.state().npc.sites.get(0), f.knobs);
        check("npc: such a site gets its tier's supply and pool, a wave due now and no snapshot",
                fresh.supply == f.knobs.npcSupplyStronghold[1] && fresh.pool == f.knobs.npcPoolByTier[1] && fresh.nextWaveAt == 0 && fresh.snapshot == null);
    }

    /**
     * Protected keeps: a real save written by the old code (a pending fall, an occupation and its contract, notoriety,
     * waived protection, an outlying hold, a besieged keep site, CHOOSE_FALL grants) and a history file with the
     * fall events loads, the dead state is gone and the keep is back with its owner.
     */
    static void aSaveFromBeforeProtectedKeepsLoads() throws Exception {
        Path source = Path.of("src/test/resources/charter/old-protected-keeps");
        Path dir = Files.createTempDirectory("charter-old-save");
        Files.copy(source.resolve("state.json"), dir.resolve("state.json"));
        Files.copy(source.resolve("history.jsonl"), dir.resolve("history.jsonl"));
        FullState f = FullState.build();
        CharterStore.Loaded loaded = new CharterStore(dir, Persistence.codec(Persistence.json()), x -> System.out.println("INFO " + x), x -> System.out.println("WARN " + x)).load(f.knobs, f.clock.now());
        CharterState back = loaded.state();
        check("old save: it loads from the state file itself", loaded.source() == CharterStore.Source.STATE);
        check("old save: the keep is still there, with its owner", back.cores().stream().anyMatch(c -> c.isKeep() && c.owner.equals(f.oakvale)));
        check("old save: no live occupation contract is left",
                back.contracts.live().stream().noneMatch(c -> c.basis == charter.contract.Basis.OCCUPATION));
        check("old save: its grants load without the power that no longer exists",
                back.grants().stream().allMatch(g -> g.power != null));
        check("old save: the other siege state survives", !back.siege.stores.isEmpty());
        charter.history.History history = new charter.history.History();
        int skipped = new charter.mc.store.HistoryFile(dir, Persistence.json(), m -> { }).readInto(history);
        check("old save: the fall events are skipped, not fatal (" + skipped + ")", skipped == 4 && history.size() == 0);
    }

    /**
     * Treasuries moved to the payment port, but a save from before it holds item ledgers and per currency spend limits. They
     * must load, be left alone, save back exactly as they were, and never be read as Marks.
     */
    static void theOldItemTreasuryStaysStoredButUnread() throws Exception {
        Path source = Path.of("src/test/resources/charter/old-protected-keeps");
        Path dir = Files.createTempDirectory("charter-old-ledger");
        Files.copy(source.resolve("state.json"), dir.resolve("state.json"));
        Files.copy(source.resolve("history.jsonl"), dir.resolve("history.jsonl"));
        FullState f = FullState.build();
        CharterStore.Loaded loaded = store(dir).load(f.knobs, f.clock.now());
        CharterState back = loaded.state();
        // Ranks came later: each older kingdom's Lord is given the power to manage ranks, one note each, on top of the four.
        long rankNotes = loaded.repairs().found().stream()
                .filter(e -> e instanceof charter.mc.store.StoreEvents.Repaired r && r.kind().equals("lord_power_added")).count();
        check("old ledger: the repairs found are still the four it always had (" + (loaded.repairs().count() - rankNotes) + ")",
                loaded.repairs().count() - rankNotes == 4);
        check("old ledger: every Lord was given the power to manage ranks (" + rankNotes + ")", rankNotes > 0);

        charter.org.Organization oak = back.orgNamed("Oakvale").orElseThrow();
        check("old ledger: the diamonds and cobblestone load as they were",
                oak.ledger.balance(charter.treasury.Currency.DIAMOND) == 50 && oak.ledger.balance(charter.treasury.Currency.COBBLESTONE) == 500);
        check("old ledger: no payment port is reading them", back.payment instanceof charter.api.NoPayment
                && back.payment.balance(oak.id.toString()) == 0);
        var spend = back.grants().stream().filter(g -> g.power == Power.SPEND && !g.scope.spendLimitPerAction().isEmpty()).findFirst().orElseThrow();
        check("old ledger: a spend limit saved per currency keeps its map", spend.scope.spendLimitPerAction().get(charter.treasury.Currency.DIAMOND) == 32L
                && spend.scope.spendLimitPerAction().get(charter.treasury.Currency.COBBLESTONE) == 2048L);
        check("old ledger: and its diamond limit stands as the same spend in Marks, not as zero", spend.scope.limit() == 32L * 32L);

        Path again = Files.createTempDirectory("charter-old-ledger-again");
        store(again).save(back, f.clock.now());
        JsonObject saved = read(again);
        JsonObject oakSaved = null;
        for (var e : saved.getAsJsonObject("orgs").getAsJsonArray("orgs")) {
            if (e.getAsJsonObject().get("name").getAsString().equals("Oakvale")) oakSaved = e.getAsJsonObject();
        }
        check("old ledger: it is saved back untouched", oakSaved != null
                && oakSaved.getAsJsonObject("ledger").get("DIAMOND").getAsLong() == 50
                && oakSaved.getAsJsonObject("ledger").get("COBBLESTONE").getAsLong() == 500);
        boolean scopeKept = false;
        for (var g : saved.getAsJsonObject("grants").getAsJsonArray("grants")) {
            var scope = g.getAsJsonObject().getAsJsonObject("scope");
            if (scope.getAsJsonObject("spendLimitPerAction").has("DIAMOND")
                    && scope.getAsJsonObject("spendLimitPerAction").get("DIAMOND").getAsLong() == 32) scopeKept = true;
        }
        check("old ledger: the per currency limit is saved back too", scopeKept);
        CharterStore.Loaded twice = store(again).load(f.knobs, f.clock.now());
        check("old ledger: a second round trip changes nothing", DeepCompare.diff(back, twice.state()).isEmpty());
    }

    // ---- json helpers ----

    static JsonObject read(Path dir) throws Exception {
        return JsonParser.parseString(Files.readString(dir.resolve(CharterStore.STATE), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** The escrow survives a save field by field; a save from before the Guild reads as no contracts and no Honour. */
    static void theGuildRoundTripsAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var book = f.state.guild;
        var c = new charter.guild.HireContract();
        c.id = book.nextId++;
        c.postedBy = f.alice;
        c.kingdom = f.ironhold;
        c.target = f.oakvale;
        c.share = 64;
        c.slots = 2;
        c.total = 128;
        c.escrow = 100;
        c.paid = 28;
        c.postedAtSiege = 5;
        c.expiresAtSiege = 9_000;
        var a = new charter.guild.Assignment(f.bob, 6);
        a.paid = 28;
        a.owed = 4;
        a.owedFor = charter.guild.Guild.RESULT_KILL;
        a.held.put(7L, 1_000L);
        c.assignments.add(a);
        book.contracts.add(c);
        var outposts = new charter.guild.HireContract();
        outposts.id = book.nextId++;
        outposts.kind = charter.guild.HireContract.Kind.OUTPOST;
        outposts.kingdom = f.ironhold;
        outposts.share = 32;
        outposts.slots = 1;
        outposts.total = 32;
        outposts.escrow = 32;
        book.contracts.add(outposts);
        book.posted = 128 + 32;
        book.paidOut = 28;
        book.earned.put(f.bob, new charter.guild.GuildBook.DayEarned(20_000, 28));
        book.killCounted.put(f.cara, 77L);
        var record = f.state.player(f.bob);
        record.honour = 3;
        record.firstSeen = 11;
        record.mercSince = 12;
        record.formerKingdom = f.ironhold;

        Path dir = Files.createTempDirectory("charter-guild");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("guild: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        check("guild: the outpost kind reads back", back.guild.contracts.get(1).outposts() && back.guild.contracts.get(1).target == null && !back.guild.contracts.get(0).outposts());
        
        var again = back.guild.contract(c.id).orElseThrow();
        check("guild: escrow is held after a load", again.escrow == 100 && again.assignment(f.bob).orElseThrow().owed == 4);
        check("guild: the time held reads back", again.assignment(f.bob).orElseThrow().held.get(7L) == 1_000L);
        check("guild: Honour reads back", back.player(f.bob).honour == 3 && f.ironhold.equals(back.player(f.bob).formerKingdom));

        CharterStore.Loaded old = edited(f, root -> {
            root.remove("guild");
            for (JsonElement e : root.getAsJsonObject("players").getAsJsonArray("players")) {
                JsonObject o = e.getAsJsonObject();
                for (String key : java.util.List.of("honour", "firstSeen", "mercSince", "formerKingdom")) o.remove(key);
            }
        });
        check("guild: an old save has an empty book", old.state().guild.contracts.isEmpty() && old.state().guild.nextId == 1);
        check("guild: and everyone at no Honour", old.state().player(f.bob).honour == 0 && old.state().player(f.bob).mercSince == 0);
    }

    /** Open bounties, owed coin and the cooldowns survive a save; a save from before the board reads as an empty book. */
    static void bountiesRoundTripAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var book = f.state.bounties;
        var b = new charter.bounty.Bounty();
        b.id = book.nextId++;
        b.target = f.bob;
        b.poster = f.alice;
        b.marks = 640;
        b.fee = 64;
        b.postedAt = 1_000;
        b.activeMillis = 3_600_000;
        book.open.add(b);
        book.owed.add(new charter.bounty.BountyBook.Owed(f.cara, 99, charter.bounty.Bounties.KIND_HUNTER));
        book.claimedAt.put(f.cara, 55L);
        book.posted = 640;
        book.fees = 64;
        book.taken = 99;

        Path dir = Files.createTempDirectory("charter-bounty");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("bounty: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        var again = back.bounties.on(f.bob).orElseThrow();
        check("bounty: escrow and the clock read back", again.marks == 640 && again.activeMillis == 3_600_000 && again.poster.equals(f.alice));
        check("bounty: owed coin reads back", back.bounties.owed.size() == 1 && back.bounties.owed.get(0).marks == 99);
        check("bounty: the ledger still balances", charter.bounty.Bounties.balanced(back.bounties));

        CharterStore.Loaded old = edited(f, root -> root.remove("bounties"));
        check("bounty: an old save has an empty book", old.state().bounties.open.isEmpty() && old.state().bounties.nextId == 1);
    }

    static void guestsRoundTripAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var guests = f.state.guests;
        guests.edit(f.ironhold).put(charter.org.Guests.BUILDER, new charter.org.Guests.Role(charter.org.Guests.BUILDER, "Mason",
                java.util.EnumSet.of(charter.org.Guests.Right.BUILDING, charter.org.Guests.Right.CONTAINERS)));
        guests.put(new charter.org.Guests.Pass(f.ironhold, f.alice, charter.org.Guests.BUILDER, 10, 0));
        guests.put(new charter.org.Guests.Pass(f.oakvale, f.bob, charter.org.Guests.TRADER, 11, 99_999));

        Path dir = Files.createTempDirectory("charter-guests");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("guests: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        check("guests: the renamed role reads back", back.guests.role(f.ironhold, charter.org.Guests.BUILDER).map(r -> r.name().equals("Mason")
                && r.rights().contains(charter.org.Guests.Right.CONTAINERS) && !r.rights().contains(charter.org.Guests.Right.DOORS)).orElse(false));
        check("guests: a timed pass keeps its end", back.guests.pass(f.oakvale, f.bob).map(p -> p.until() == 99_999).orElse(false));
        check("guests: an untimed pass stays untimed", back.guests.pass(f.ironhold, f.alice).map(charter.org.Guests.Pass::untimed).orElse(false));

        CharterStore.Loaded old = edited(f, root -> root.remove("guests"));
        check("guests: an old save has no guests", old.state().guests.allPasses().isEmpty());
        check("guests: and the default roles", !old.state().guests.edited(f.ironhold)
                && old.state().guests.roles(f.ironhold).size() == 5);
    }

    /** A raid running at the save, its ledger, the shields, the cooldowns and a Writ owed all read back; an old save has none. */
    static void theRaidsRoundTripAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var book = f.state.raids;
        var raid = new charter.raid.Raid();
        raid.id = book.nextId++;
        raid.raider = f.bob;
        raid.kingdom = f.ironhold;
        raid.dimension = "minecraft:overworld";
        raid.startedAt = 100;
        raid.opensAt = 100;
        raid.endsAt = 900_100;
        raid.writ = 640;
        raid.taken.put("minecraft:cobblestone", 128L);
        raid.taken.put("minecraft:gold_nugget#gold", 5L);
        raid.stacks.put("minecraft:cobblestone", 64);
        raid.stacks.put("minecraft:gold_nugget#gold", 64);
        raid.coinMarks = 320;
        raid.power = 1;
        book.raids.add(raid);
        book.shield(f.oakvale, 5_000);
        book.strike(f.bob, f.oakvale, 50);
        book.owed.add(new charter.raid.RaidBook.Owed(f.cara, 640));

        Path dir = Files.createTempDirectory("charter-raids");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("raids: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        var again = back.raids.of(f.bob).orElseThrow();
        check("raids: the ledger reads back", again.taken.get("minecraft:gold_nugget#gold") == 5L && again.slots() == 3 && again.writ == 640);
        check("raids: shields and cooldowns read back", back.raids.shieldUntil(f.oakvale) == 5_000 && back.raids.lastStruck(f.bob, f.oakvale) == 50
                && back.raids.lastRaid.get(f.bob) == 50L);
        check("raids: a Writ owed reads back", back.raids.held() == 1_280);

        CharterStore.Loaded old = edited(f, root -> root.remove("raids"));
        check("raids: an old save has an empty book", old.state().raids.raids.isEmpty() && old.state().raids.nextId == 1
                && old.state().raids.shields.isEmpty());
    }

    /** A running season, its spots, a standing outpost mid turn with its snapshot, an assault, the day and the table read back. */
    static void theSeasonRoundTripsAndOldSavesRead() throws Exception {
        FullState f = FullState.build();
        var book = f.state.season;
        book.running = true;
        book.number = 2;
        book.startedAt = 10;
        book.endsAt = 99_000;
        book.nextCountAt = 5_000;
        book.wilds = f.oakvale;
        var spot = new charter.season.SeasonBook.Spot();
        spot.id = book.nextSpotId++;
        spot.chunk = new charter.id.ChunkKey("minecraft:overworld", 40, -3);
        spot.name = "Crow's Ford";
        book.spots.add(spot);
        var s = new charter.season.SeasonBook.Standing();
        s.spot = spot.id;
        s.holder = f.ironhold;
        s.holderSince = 20;
        s.awake = true;
        s.stamped = true;
        s.flagX = 648;
        s.flagY = 70;
        s.flagZ = -40;
        s.snapshot = new charter.npc.NpcBook.Snapshot();
        s.snapshot.states.add("minecraft:grass_block[snowy=false]");
        s.snapshot.blocks.add(new int[]{648, 69, -40, 0});
        s.turn = new charter.season.SeasonBook.Turn();
        s.turn.by = f.oakvale;
        s.turn.from = f.ironhold;
        s.turn.doneMillis = 1_000;
        s.turn.assault = 1;
        s.captures.add(new charter.season.SeasonBook.Capture(f.ironhold, null, 20));
        s.garrisonKilled = 5;
        book.standing.add(s);
        var a = new charter.season.SeasonBook.Assault();
        a.id = book.nextAssaultId++;
        a.spot = spot.id;
        a.attacker = f.oakvale;
        a.defender = f.ironhold;
        a.blower = f.bob;
        a.stakeMarks = 640;
        a.opened = true;
        a.early.add(f.cara);
        book.assaults.add(a);
        book.today.computeIfAbsent(f.ironhold, k -> new charter.season.SeasonBook.Day()).heldMillis = 3_600_000;
        book.entry(f.ironhold).points = 5;
        book.playerCaps.put(f.bob, 3);
        var alerts = new charter.season.SeasonBook.Alerts();
        alerts.on = true;
        alerts.quietFrom = 23;
        alerts.quietTo = 7;
        book.alerts.put(f.bob, alerts);
        book.champion = f.ironhold;
        book.championSeason = 2;
        book.champions.add(f.bob);
        book.bannerSpot = new charter.season.SeasonBook.BannerSpot("minecraft:overworld", 1, 70, -3);
        book.bannerShown = f.ironhold;
        charter.season.SeasonBook.CrownMace mace = new charter.season.SeasonBook.CrownMace();
        mace.season = 2;
        mace.kingdom = f.ironhold;
        mace.holder = f.bob;
        mace.mark = 4;
        mace.stashed = true;
        book.maces.add(mace);
        book.battle.dimension = "minecraft:overworld";
        book.battle.x = 500;
        book.battle.z = -200;
        book.battle.radius = 80;
        book.battle.camps.add(new charter.season.SeasonBook.Camp(450, 64, -200));
        book.battle.running = true;
        book.battle.number = 3;
        book.battle.kills.put(f.ironhold, 4);
        book.battle.fought.put(f.bob, f.ironhold);

        Path dir = Files.createTempDirectory("charter-season");
        store(dir).save(f.state, f.clock.now());
        CharterState back = store(dir).load(f.knobs, f.clock.now()).state();
        check("season: every field reads back", DeepCompare.diff(f.state, back).isEmpty());
        var again = back.season.standing.getFirst();
        check("season: the turn and the snapshot read back", again.turn != null && again.turn.by.equals(f.oakvale)
                && again.snapshot.blocks.get(0)[0] == 648 && again.captures.get(0).from() == null);
        check("season: the assault reads back", back.season.held() == 640 && back.season.assaults.getFirst().early.contains(f.cara));
        check("season: the champion and the banner spot read back", f.ironhold.equals(back.season.champion) && back.season.champions.contains(f.bob)
                && back.season.bannerSpot.equals(book.bannerSpot) && f.ironhold.equals(back.season.bannerShown));
        var maceBack = back.season.maces.getFirst();
        check("season: the Crown Mace reads back", maceBack.season == 2 && f.ironhold.equals(maceBack.kingdom) && f.bob.equals(maceBack.holder)
                && maceBack.mark == 4 && maceBack.stashed && !maceBack.retired);
        check("season: the war hour reads back", back.season.battle.running && back.season.battle.number == 3
                && back.season.battle.radius == 80 && back.season.battle.camps.getFirst().x() == 450
                && back.season.battle.kills.get(f.ironhold) == 4 && f.ironhold.equals(back.season.battle.fought.get(f.bob)));
        check("season: the ports are the host's, not the save's", back.season.inputs != null && back.season.rewards != null);

        CharterStore.Loaded old = edited(f, root -> root.remove("season"));
        check("season: an old save has no season", !old.state().season.running && old.state().season.spots.isEmpty());
        CharterStore.Loaded noMaces = edited(f, root -> root.getAsJsonObject("season").remove("maces"));
        check("season: a save from before the Crown Mace has none", noMaces.state().season.maces.isEmpty());
        CharterStore.Loaded noBattle = edited(f, root -> root.getAsJsonObject("season").remove("battle"));
        check("season: a save from before the war hour has none", !noBattle.state().season.battle.running
                && noBattle.state().season.battle.dimension == null);
        check("season: the garrison count reads back", back.season.standing.getFirst().garrisonKilled == 5);
        CharterStore.Loaded before = edited(f, root -> {
            for (var e : root.getAsJsonObject("season").getAsJsonArray("standing")) {
                // Midgard on the live server: a neutral outpost from a save that has no count.
                e.getAsJsonObject().remove("garrisonKilled");
                e.getAsJsonObject().remove("holder");
            }
        });
        var older = before.state().season.standing.getFirst();
        check("season: an outpost saved before the garrison count stands whole", older.holder == null
                && older.garrisonKilled == 0 && charter.season.Seasons.garrisonLeft(f.knobs, older) == f.knobs.seasonGarrisonTotal);
    }

    static void write(Path dir, JsonObject root) throws Exception {
        Files.writeString(dir.resolve(CharterStore.STATE), root.toString(), StandardCharsets.UTF_8);
    }

    static void removeWhere(JsonArray array, java.util.function.Predicate<JsonObject> test) {
        for (int i = array.size() - 1; i >= 0; i--) {
            if (test.test(array.get(i).getAsJsonObject())) array.remove(i);
        }
    }
}
