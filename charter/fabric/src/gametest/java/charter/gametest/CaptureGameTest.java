package charter.gametest;

import charter.contract.ContractEvents;
import charter.contract.Justice;
import charter.contract.Term;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import java.util.List;
import charter.mc.cmd.Teleports;
import charter.mc.combat.Capture;
import charter.mc.justice.CellBook;
import charter.mc.justice.Cells;
import charter.mc.justice.Jail;
import charter.time.Durations;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Capture (owner picks 2026-11-11): a kill that could end in a cell downs the player; time running out is the death; a
 * sneaking hit takes them prisoner, in adventure mode, with no teleports; two seconds in one of the kingdom's cells
 * jails them; a cell outside the keep holds while it is whole and a broken wall lets them walk free; logging out while
 * downed is the death, while carried is the cell, and a captor who leaves frees the prisoner. The rule is turned on for
 * each test's own players only ({@link Capture#scope}), never for the whole server.
 */
public final class CaptureGameTest {

    private static final class Rig implements AutoCloseable {
        final GameTestHelper helper;
        final LandKit kit;
        final CharterRuntime rt = CharterServer.runtime();
        final ServerPlayer lord;
        final ServerPlayer merc;
        final OrgId org;
        final CellBook.Cell cell;
        /** The inside corner of the cell's room, south west, and its spawn. */
        final BlockPos corner;

        Rig(GameTestHelper helper, boolean fugitive) {
            this.helper = helper;
            this.kit = new LandKit(helper);
            this.lord = kit.faction("Hunter");
            kit.keep(lord);
            this.org = rt.state.root(kit.orgOf(lord));
            this.merc = kit.outsider();
            PlayerId m = new PlayerId(merc.getUUID());
            var record = rt.state.player(m);
            record.race = org;
            if (fugitive) {
                record.fugitiveOf = org;
                record.fugitiveUntil = rt.clock.now() + Durations.days(3);
            }
            loaded(lord);
            loaded(merc);
            Capture.scope(lord.getUUID(), merc.getUUID());
            Jail.forgetAll();
            // A 3 by 2 by 3 stone room on the open ground west of the keep.
            this.corner = kit.pos(-16, -2);
            for (int x = -1; x <= 3; x++) {
                for (int y = -1; y <= 2; y++) {
                    for (int z = -1; z <= 3; z++) {
                        boolean inside = x >= 0 && x < 3 && y >= 0 && y < 2 && z >= 0 && z < 3;
                        kit.level.setBlockAndUpdate(corner.offset(x, y, z), inside ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState());
                    }
                }
            }
            var keep = rt.state.coresOf(org).getFirst();
            String name = "Pit" + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
            Cells.Done done = Cells.markAt(kit.level, keep, corner.offset(1, 0, 1), name, true);
            helper.assertTrue(done.ok(), "The outside cell was not marked: " + done.text());
            this.cell = Cells.book().get(keep.id, name);
            helper.assertTrue(cell != null && cell.outside, "The cell is not an outside cell");
            stand(lord, kit.pos(-11, 0));
            stand(merc, kit.pos(-9, 0));
        }

        /** A mock player takes no damage until its client says it has loaded. */
        static void loaded(ServerPlayer p) {
            p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            p.resetLastActionTime();
        }

        /** A new member of the Lord's kingdom. */
        ServerPlayer citizen() {
            ServerPlayer other = kit.outsider();
            PlayerId id = new PlayerId(other.getUUID());
            rt.state.touch(id, "Citizen" + Integer.toHexString(other.getUUID().hashCode()), rt.clock.now());
            PlayerId lordId = new PlayerId(lord.getUUID());
            OrgId own = kit.orgOf(lord);
            helper.assertTrue(rt.engine.run(new charter.engine.Actor.Player(lordId), new charter.org.actions.InviteMember(own, id)).done(), "Invite refused");
            helper.assertTrue(rt.engine.run(new charter.engine.Actor.Player(id), new charter.org.actions.AcceptInvite(id, own)).done(), "Accept refused");
            loaded(other);
            Capture.scope(other.getUUID());
            return other;
        }

        void stand(ServerPlayer p, BlockPos at) {
            p.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        }

        void hitToKill() {
            merc.hurtServer(kit.level, kit.level.damageSources().playerAttack(lord), 1000.0F);
        }

        boolean sneakHit() {
            lord.setShiftKeyDown(true);
            try {
                return ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(merc, kit.level.damageSources().playerAttack(lord), 1.0F);
            } finally {
                lord.setShiftKeyDown(false);
            }
        }

        boolean held() {
            return Jail.holding(new PlayerId(merc.getUUID())).map(c -> c.term(Term.Confinement.class) != null).orElse(false);
        }

        @Override
        public void close() {
            Capture.forget(lord, merc);
            Cells.book().remove(cell.keep, cell.name);
            Jail.forgetAll();
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void aKillThatCouldEndInACellDownsAndTheTimeRunningOutKills(GameTestHelper helper) {
        Rig r = new Rig(helper, true);
        r.hitToKill();
        helper.assertTrue(r.merc.isAlive() && Capture.downed(r.merc), "A fugitive's killing blow did not down them: " + Capture.whyNot(r.lord, r.merc));
        helper.assertTrue(r.merc.getHealth() <= 1.0F, "A downed player is not at half a heart: " + r.merc.getHealth());
        helper.assertTrue(r.merc.getVehicle() != null && r.merc.getVehicle() == Capture.seatOf(r.merc), "The downed player is not sat on the seat");
        helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(r.merc, r.kit.level.damageSources().inFire(), 2.0F),
                "Fire may still hurt a downed player");
        Capture.bleedNow(r.merc);
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(!r.merc.isAlive(), "The down ran out and the player lives");
                helper.assertTrue(!Capture.downed(r.merc), "The player is still downed after dying");
                helper.succeed();
            } finally {
                r.close();
            }
        });
    }

    @GameTest(maxTicks = 100)
    public void aKillNoCellCouldEndIsADeath(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false)) {
            r.hitToKill();
            helper.assertTrue(!r.merc.isAlive() && !Capture.downed(r.merc), "A mercenary nobody named a fugitive was downed, not killed");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aSneakingHitCapturesAndTwoSecondsInACellJails(GameTestHelper helper) {
        Rig r = new Rig(helper, true);
        r.hitToKill();
        helper.assertTrue(Capture.downed(r.merc), "Not downed: " + Capture.whyNot(r.lord, r.merc));
        helper.assertTrue(!r.sneakHit(), "The grace after the down let a hit land");
        helper.assertTrue(Capture.downed(r.merc) && !Capture.carried(r.merc), "A hit in the grace did something");
        Capture.skipGrace(r.merc);
        r.sneakHit();
        helper.assertTrue(Capture.carried(r.merc) && !Capture.downed(r.merc), "A sneaking hit did not capture");
        helper.assertTrue(r.lord.getUUID().equals(Capture.captorOf(r.merc)), "The captor is not the one who hit");
        helper.assertTrue(r.merc.gameMode.getGameModeForPlayer() == GameType.ADVENTURE, "The prisoner is not in adventure mode");
        helper.assertTrue(r.merc.getVehicle() == null, "The prisoner is still on the seat");
        helper.assertTrue(Text.get("teleport.captive").equals(Teleports.start(r.lord, Teleports.Kind.HOME)), "The captor may still go home");
        helper.assertTrue(Text.get("teleport.captive").equals(Teleports.start(r.merc, Teleports.Kind.HOME)), "The prisoner may still go home");
        helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(r.lord, r.kit.level.damageSources().playerAttack(r.merc), 3.0F),
                "The prisoner may still hit");
        helper.assertTrue(r.rt.state.history.has(ContractEvents.Captured.class), "No Chronicle line for the capture");
        r.stand(r.merc, r.corner.offset(1, 0, 1));
        r.stand(r.lord, r.corner.offset(5, 0, 1));
        helper.runAfterDelay(70, () -> {
            try {
                helper.assertTrue(r.held(), "Two seconds in the cell did not jail the prisoner");
                helper.assertTrue(!Capture.carried(r.merc), "The prisoner is still on the rope after the cell took them");
                helper.assertTrue(r.merc.gameMode.getGameModeForPlayer() == GameType.ADVENTURE, "A prisoner in the cell left adventure mode");
                helper.assertTrue(r.rt.state.history.has(ContractEvents.Delivered.class), "No Chronicle line for the delivery");
                helper.succeed();
            } finally {
                r.close();
            }
        });
    }

    @GameTest(maxTicks = 100)
    public void anOutsideCellHoldsWhileWholeAndABrokenWallFrees(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            PlayerId m = new PlayerId(r.merc.getUUID());
            r.hitToKill();
            Capture.skipGrace(r.merc);
            r.sneakHit();
            r.stand(r.merc, r.corner.offset(1, 0, 1));
            Capture.left(r.merc);
            helper.assertTrue(r.held(), "A carried prisoner who logged out was not jailed");
            Jail.enforce(r.merc);
            helper.assertTrue(Jail.inside(r.cell, r.merc), "The prisoner is not in the cell");
            // Into the west wall with the cell whole: a glitch, not an escape.
            r.stand(r.merc, r.corner.offset(-1, 0, 1));
            Jail.enforce(r.merc);
            helper.assertTrue(r.held() && Jail.inside(r.cell, r.merc), "Out of a whole outside cell was not put back");
            // Break the west wall and walk through it.
            r.kit.level.setBlockAndUpdate(r.corner.offset(-1, 0, 1), Blocks.AIR.defaultBlockState());
            r.kit.level.setBlockAndUpdate(r.corner.offset(-1, 1, 1), Blocks.AIR.defaultBlockState());
            helper.assertTrue(Cells.breached(r.kit.level, r.cell), "A broken wall does not count as a breach");
            r.stand(r.merc, r.corner.offset(-1, 0, 1));
            Jail.enforce(r.merc);
            helper.assertTrue(!r.held(), "Walking out through a broken wall was not an escape");
            helper.assertTrue(r.rt.state.history.of(ContractEvents.Escaped.class).stream().anyMatch(e -> e.prisoner().equals(m)), "No escape was recorded");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aCaptorWhoLeavesFreesThePrisoner(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            r.hitToKill();
            Capture.skipGrace(r.merc);
            r.sneakHit();
            helper.assertTrue(Capture.carried(r.merc), "Not captured: " + Capture.whyNot(r.lord, r.merc));
            Capture.left(r.lord);
            helper.assertTrue(!Capture.carried(r.merc), "The prisoner is still held after the captor left");
            helper.assertTrue(r.merc.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "A freed prisoner did not get survival back: " + r.merc.gameMode.getGameModeForPlayer());
            helper.assertTrue(r.rt.state.history.has(ContractEvents.CaptureLost.class), "No line for the prisoner getting away");
            helper.succeed();
        }
    }

    /**
     * Owner, 2026-11-14: "need a let them go action". The captor sneaks and right-clicks their prisoner (or types
     * /charter letgo): free at once where they stand, a line to each, no escape and no getaway line. Nobody else can.
     */
    @GameTest(maxTicks = 100)
    public void theCaptorLetsTheirPrisonerGoAndNobodyElseCan(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            ServerPlayer other = r.citizen();
            try {
                r.hitToKill();
                Capture.skipGrace(r.merc);
                r.sneakHit();
                helper.assertTrue(Capture.carried(r.merc), "Not captured: " + Capture.whyNot(r.lord, r.merc));
                PlayerId m = new PlayerId(r.merc.getUUID());
                int lost = r.rt.state.history.of(ContractEvents.CaptureLost.class).size();
                int escaped = r.rt.state.history.of(ContractEvents.Escaped.class).size();

                // Someone else, sneaking, right-clicking: nothing, and the typed command frees nobody of theirs.
                other.setShiftKeyDown(true);
                try {
                    var used = net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker()
                            .interact(other, r.kit.level, net.minecraft.world.InteractionHand.MAIN_HAND, r.merc, null);
                    helper.assertTrue(used != net.minecraft.world.InteractionResult.SUCCESS || Capture.carried(r.merc), "A stranger's click did something");
                } finally {
                    other.setShiftKeyDown(false);
                }
                helper.assertTrue(Capture.carried(r.merc), "A stranger let the prisoner go");
                helper.assertTrue(Capture.letGoAll(other) == 0 && Capture.carried(r.merc), "A stranger's /charter letgo freed the prisoner");
                // The captor not sneaking: nothing.
                helper.assertTrue(!Capture.letGoByHand(r.lord, r.merc) && Capture.carried(r.merc), "A plain click let go");

                // The captor, sneaking, right-clicking: free where they stand.
                net.minecraft.world.phys.Vec3 at = r.merc.position();
                r.lord.setShiftKeyDown(true);
                try {
                    var used = net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker()
                            .interact(r.lord, r.kit.level, net.minecraft.world.InteractionHand.MAIN_HAND, r.merc, null);
                    helper.assertTrue(used == net.minecraft.world.InteractionResult.SUCCESS, "The captor's click was not taken: " + used);
                } finally {
                    r.lord.setShiftKeyDown(false);
                }
                helper.assertTrue(!Capture.carried(r.merc) && !Capture.busy(r.merc), "The prisoner is still held after the let go");
                for (int i = 0; i < 40; i++) Capture.tickOnce(r.kit.server);
                helper.assertTrue(r.merc.position().distanceTo(at) < 0.5, "The freed player moved from where they were let go: " + r.merc.position() + " from " + at);
                helper.assertTrue(r.merc.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "The freed player did not get survival back");
                helper.assertTrue(!r.held() && !Jail.held(m), "The let go put them in custody or a cell");
                helper.assertTrue(Capture.lastLetGo.equals(List.of(
                        Text.get("capture.let_go", "player", r.merc.getName().getString()),
                        Text.get("capture.let_go_you", "player", r.lord.getName().getString()))), "The two lines were not said: " + Capture.lastLetGo);
                helper.assertTrue(r.rt.state.history.of(ContractEvents.Escaped.class).size() == escaped, "The let go counted as an escape");
                helper.assertTrue(r.rt.state.history.of(ContractEvents.CaptureLost.class).size() == lost, "The let go said they got away");
                helper.assertTrue(r.rt.state.contracts.breachMarks(charter.contract.Party.of(m)) == 0, "The let go marked the prisoner");
                helper.assertTrue(Capture.letGoAll(r.lord) == 0, "The command found someone still carried");
            } finally {
                Capture.forget(other);
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void loggingOutWhileDownedIsTheDeath(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            r.hitToKill();
            helper.assertTrue(Capture.downed(r.merc), "Not downed: " + Capture.whyNot(r.lord, r.merc));
            Capture.left(r.merc);
            helper.assertTrue(!r.merc.isAlive(), "Logging out while downed did not kill");
            helper.assertTrue(!Capture.downed(r.merc), "Still downed after the death");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aFugitiveIsOneAtATimeAndOnlyAMercenary(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false)) {
            var state = r.rt.state;
            long now = r.rt.clock.now();
            PlayerId m = new PlayerId(r.merc.getUUID());
            helper.assertTrue(Justice.fugitiveOf(state, m, now) == null, "A player nobody named is wanted");
            state.player(m).fugitiveOf = r.org;
            state.player(m).fugitiveUntil = now + 1000;
            helper.assertTrue(r.org.equals(Justice.fugitiveOf(state, m, now)), "The named fugitive is not wanted");
            helper.assertTrue(m.equals(Justice.fugitiveOfKingdom(state, r.org, now)), "The kingdom does not know its fugitive");
            helper.assertTrue(Justice.fugitiveOf(state, m, now + 1000) == null, "A naming outlived its time");
            helper.succeed();
        }
    }

    /**
     * Economy's checks: a delivery pays the bounty once, and nothing after pays it again. The death in the cell finds no
     * bounty, and the claim's cooldown keeps a new one from going up, so a release and a recapture inside it pay nothing.
     * Mercenaries carry no bounties and a kingdom mate's capture claims nothing (owner, 2026-11-13), so the prisoner here
     * is another kingdom's Lord, downed and taken on the war hour field.
     */
    @GameTest(maxTicks = 100)
    public void aDeliveryPaysTheBountyOnceAndNothingAfterPaysAgain(GameTestHelper helper) {
        Rig r = new Rig(helper, false);
        Field f = new Field(r);
        var rt = r.rt;
        boolean enabled = rt.knobs.bountyEnabled;
        int known = rt.knobs.bountyMinKnownHours;
        rt.knobs.bountyEnabled = true;
        rt.knobs.bountyMinKnownHours = 0;
        ServerPlayer citizen = enemy(r, "BountyBlues");
        rt.engine.recordSystem(charter.season.battle.Battles.start(rt.state, rt.knobs, rt.clock.now(), 30));
        PlayerId c = new PlayerId(citizen.getUUID());
        PlayerId l = new PlayerId(r.lord.getUUID());
        try {
            GamePort port = GamePort.of(rt);
            ServerPlayer poster = r.kit.outsider();
            Rig.loaded(poster);
            PlayerId p = new PlayerId(poster.getUUID());
            for (PlayerId who : new PlayerId[] {l, p}) {
                rt.state.touch(who, "", rt.clock.now());
                port.bank(who, 0);
            }
            port.bank(p, 64L * 100);
            port.bank(c, 64L * 40);
            r.kit.server.getCommands().performPrefixedCommand(poster.createCommandSourceStack(), "bounty post " + citizen.getUUID() + " 10");
            helper.assertTrue(rt.state.bounties.on(c).isPresent(), "The bounty did not go up");

            r.stand(citizen, r.kit.pos(-9, 1));
            citizen.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(r.lord), 1000.0F);
            helper.assertTrue(Capture.downed(citizen), "The Lord's killing blow did not down the enemy: " + Capture.whyNot(r.lord, citizen));
            Capture.skipGrace(citizen);
            boolean landed = sneakHit(r, citizen);
            helper.assertTrue(!landed && Capture.carried(citizen), "The Lord's sneaking hit did not take the enemy: " + Capture.whyNot(r.lord, citizen));
            helper.assertTrue(port.wallet(l) == 0, "The capture paid before the cell: " + port.wallet(l));
            r.stand(citizen, r.corner.offset(1, 0, 1));
            Capture.left(citizen);
            helper.assertTrue(Jail.holding(c).isPresent(), "The citizen was not jailed");
            helper.assertTrue(port.wallet(l) == 640, "The delivery did not pay the captor the 10 Sovereigns: " + port.wallet(l));
            helper.assertTrue(rt.state.bounties.on(c).isEmpty(), "The bounty is still up after the delivery paid it");

            // A death in the cell at a player's hand: nothing more.
            citizen.resetLastActionTime();
            // The down blow left a hurt cooldown: clear it and hit harder than that blow, or the hit is swallowed.
            citizen.setInvulnerableTime(0);
            citizen.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(poster), 5000.0F);
            helper.assertTrue(!citizen.isAlive(), "The prisoner did not die in the cell");
            helper.assertTrue(port.wallet(l) == 640 && port.wallet(p) == 64L * 100 - 64, "A death after the delivery paid again: captor "
                    + port.wallet(l) + ", poster " + port.wallet(p));
            // Inside the claim's cooldown no new bounty can go up, so a recapture has nothing to pay.
            r.kit.server.getCommands().performPrefixedCommand(poster.createCommandSourceStack(), "bounty post " + citizen.getUUID() + " 1");
            helper.assertTrue(rt.state.bounties.on(c).isEmpty(), "A bounty went up inside the claim's cooldown");
            helper.assertTrue(charter.bounty.Bounties.kill(rt.state, rt.knobs, rt.clock.now(), l, c).isEmpty(), "A second claim paid");
            helper.assertTrue(port.wallet(l) == 640, "The captor was paid twice: " + port.wallet(l));
            helper.succeed();
        } finally {
            rt.state.bounties.on(c).ifPresent(b -> rt.engine.recordSystem(charter.bounty.Bounties.cancel(rt.state, b, rt.clock.now())));
            rt.state.bounties.claimedAt.remove(c);
            rt.knobs.bountyEnabled = enabled;
            rt.knobs.bountyMinKnownHours = known;
            Capture.forget(citizen);
            f.book.battle.running = false;
            f.close();
            r.close();
        }
    }

    // ---- war fights (owner, 2026-11-13): a beef war and the war hour ----

    /** The field around the rig, two camps on it, and the season book put back by {@link #close}. */
    private static final class Field implements AutoCloseable {
        final CharterRuntime rt;
        final charter.season.SeasonBook book;
        final charter.season.SeasonBook.Battle was;
        final java.util.List<charter.season.SeasonBook.Beef> beefsWas;
        final OrgId drumWas;
        final long drumUntilWas;
        final int daysWas;

        Field(Rig r) {
            this.rt = r.rt;
            this.book = rt.state.season;
            this.was = book.battle;
            this.beefsWas = new java.util.ArrayList<>(book.beefs);
            this.drumWas = book.drumWinner;
            this.drumUntilWas = book.drumUntil;
            this.daysWas = rt.knobs.warMemberDays;
            rt.knobs.warMemberDays = 0;
            book.battle = new charter.season.SeasonBook.Battle();
            book.beefs.clear();
            BlockPos mid = r.kit.pos(-10, 0);
            charter.season.battle.Battles.setField(rt.state, charter.mc.land.Protection.dimension(r.kit.level), mid.getX(), mid.getZ(), 40);
            charter.season.battle.Battles.addCamp(rt.state, mid.getX() - 4, mid.getY(), mid.getZ());
            charter.season.battle.Battles.addCamp(rt.state, mid.getX() + 4, mid.getY(), mid.getZ());
        }

        @Override
        public void close() {
            book.battle = was;
            book.beefs.clear();
            book.beefs.addAll(beefsWas);
            book.drumWinner = drumWas;
            book.drumUntil = drumUntilWas;
            rt.knobs.warMemberDays = daysWas;
        }
    }

    /** A Lord of another kingdom, standing where the rig's mercenary stands and treated as if captures were on. */
    /** Build viewing: a killing blow inside a keep does nothing, so nobody is downed there; with it off the same blow downs. */
    @GameTest(maxTicks = 100)
    public void nobodyIsDownedInAKeepDuringBuildViewing(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            boolean spawnWas = r.rt.knobs.spawnRulesEnabled;
            r.rt.knobs.spawnRulesEnabled = true;
            r.stand(r.lord, r.kit.pos(8, 0));
            r.stand(r.merc, r.kit.pos(9, 0));
            charter.mc.land.Viewing.setOn(true);
            try {
                r.hitToKill();
                helper.assertTrue(r.merc.isAlive() && r.merc.getHealth() == r.merc.getMaxHealth() && !Capture.downed(r.merc),
                        "A killing blow in a keep hurt or downed during build viewing");
            } finally {
                charter.mc.land.Viewing.setOn(false);
                r.rt.knobs.spawnRulesEnabled = spawnWas;
            }
            r.hitToKill();
            helper.assertTrue(Capture.downed(r.merc), "With viewing off the blow did not down, so the test proves nothing: " + Capture.whyNot(r.lord, r.merc));
            helper.succeed();
        }
    }

    private static ServerPlayer enemy(Rig r, String label) {
        ServerPlayer enemy = r.kit.faction(label);
        Rig.loaded(enemy);
        Capture.scope(enemy.getUUID());
        r.stand(enemy, r.kit.pos(-9, 0));
        return enemy;
    }

    private static boolean sneakHit(Rig r, ServerPlayer victim) {
        r.lord.setShiftKeyDown(true);
        try {
            return ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(victim, r.kit.level.damageSources().playerAttack(r.lord), 1.0F);
        } finally {
            r.lord.setShiftKeyDown(false);
        }
    }

    /**
     * A downed beef fighter is still in the fight, so the other side's sneaking hit captures them; the capture puts them
     * out like a kill, and with their side empty the beef is called (it used to put them out at the down, and the
     * sneaking hit then said "Can't capture them").
     */
    @GameTest(maxTicks = 100)
    public void aDownedBeefFighterIsCapturedAndTheCaptureIsTheirOut(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false); Field f = new Field(r)) {
            ServerPlayer blue = enemy(r, "CapBlues");
            PlayerId b = new PlayerId(blue.getUUID());
            OrgId blues = r.rt.state.root(r.kit.orgOf(blue));
            try {
                charter.season.SeasonBook.Beef beef = new charter.season.SeasonBook.Beef();
                beef.id = 9100 + r.kit.rx;
                beef.attacker = r.org;
                beef.defender = blues;
                beef.stage = charter.season.battle.Beefs.FIGHT;
                beef.slotAt = r.rt.clock.now() - 1;
                beef.answerBy = beef.slotAt;
                beef.fighters.put(new PlayerId(r.lord.getUUID()), r.org);
                beef.fighters.put(b, blues);
                f.book.beefs.add(beef);

                blue.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(r.lord), 1000.0F);
                helper.assertTrue(blue.isAlive() && Capture.downed(blue), "A killing blow in the beef did not down: " + Capture.whyNot(r.lord, blue));
                helper.assertTrue(!beef.out.contains(b) && charter.season.battle.Beefs.FIGHT.equals(beef.stage),
                        "The down put the fighter out or settled the beef: " + beef.stage);
                Capture.skipGrace(blue);
                helper.assertTrue(!sneakHit(r, blue) && Capture.carried(blue), "The other side's sneaking hit did not capture the downed fighter: "
                        + Capture.whyNot(r.lord, blue));
                helper.assertTrue(beef.out.contains(b), "The capture did not put the fighter out");
                helper.assertTrue(charter.season.battle.Beefs.DONE.equals(beef.stage) && r.org.equals(beef.winner),
                        "With the defenders all out the attackers did not win: " + beef.stage + " " + beef.result);
                r.stand(blue, r.corner.offset(1, 0, 1));
                Capture.left(blue);
                helper.assertTrue(Jail.holding(b).isPresent(), "The beef prisoner was not jailed");
            } finally {
                Capture.forget(blue);
            }
            helper.succeed();
        }
    }

    /** On the war hour field a killing blow on another kingdom downs, a sneaking hit captures, and the capture scores the kill. */
    @GameTest(maxTicks = 100)
    public void aWarHourCaptureDownsCapturesAndScores(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false); Field f = new Field(r)) {
            ServerPlayer blue = enemy(r, "HourBlues");
            try {
                r.rt.engine.recordSystem(charter.season.battle.Battles.start(r.rt.state, r.rt.knobs, r.rt.clock.now(), 30));
                helper.assertTrue(charter.mc.season.battle.BattleWorld.onField(r.rt, r.lord) && charter.mc.season.battle.BattleWorld.onField(r.rt, blue),
                        "The two are not on the field");
                blue.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(r.lord), 1000.0F);
                helper.assertTrue(blue.isAlive() && Capture.downed(blue), "A killing blow in the war hour did not down: " + Capture.whyNot(r.lord, blue));
                Capture.skipGrace(blue);
                helper.assertTrue(!sneakHit(r, blue) && Capture.carried(blue), "The sneaking hit did not capture in the war hour: " + Capture.whyNot(r.lord, blue));
                helper.assertTrue(Capture.scoredAtCapture(blue), "The war hour capture did not score");
                helper.assertTrue(f.book.battle.kills.getOrDefault(r.org, 0) == 1, "The capture is not one kill for the captor's kingdom: " + f.book.battle.kills);
                // A scored war capture cannot be let go (it could be downed and scored again at once).
                Capture.letGo(r.lord, blue);
                helper.assertTrue(Capture.carried(blue), "A scored war capture was let go");
            } finally {
                f.book.battle.running = false;
                Capture.forget(blue);
            }
            helper.succeed();
        }
    }

    // ---- staff (owner, 2026-11-12): an admin kingdom captures anyone ----

    /** Makes the Lord's kingdom an admin kingdom for this test; close() puts it back. */
    private static final class Staff implements AutoCloseable {
        final charter.org.Organization org;
        final boolean was;

        Staff(Rig r) {
            this.org = r.rt.state.org(r.org).orElseThrow();
            this.was = org.adminKingdom;
            org.adminKingdom = true;
            charter.mc.land.SpawnRules.refresh();
        }

        @Override
        public void close() {
            org.adminKingdom = was;
            charter.mc.land.SpawnRules.refresh();
        }
    }

    /**
     * Live bug, 2026-11-13: a staff down in the wild lifted a Fairy about 700 blocks in 30 seconds. The down holds the
     * spot for the whole timer, a removed seat changes nothing, and getting up is on the spot. (On an admin kingdom's
     * land, which is spawn, a staff down is refused: that was the earlier kill that stayed a kill.)
     */
    @GameTest(maxTicks = 100)
    public void aStaffDownHoldsItsSpotInTheWild(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false); Staff s = new Staff(r)) {
            var scale = r.merc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
            try {
                scale.setBaseValue(0.7);
                net.minecraft.world.phys.Vec3 at = r.merc.position();
                r.hitToKill();
                helper.assertTrue(Capture.downed(r.merc), "A staff killing blow in the wild did not down: " + Capture.whyNot(r.lord, r.merc));
                for (int i = 0; i < 200; i++) Capture.tickOnce(r.kit.server);
                helper.assertTrue(r.merc.position().distanceTo(at) < 1.5, "The downed player moved: " + r.merc.position() + " from " + at);
                if (r.merc.getVehicle() != null) r.merc.getVehicle().discard();
                for (int i = 0; i < 60; i++) Capture.tickOnce(r.kit.server);
                helper.assertTrue(r.merc.position().distanceTo(at) < 1.5, "With the seat removed the downed player moved: " + r.merc.position());
                for (int i = 0; i < 2000 && Capture.downed(r.merc); i++) Capture.tickOnce(r.kit.server);
                helper.assertTrue(!Capture.downed(r.merc) && r.merc.isAlive(), "The staff down did not end with the player up");
                helper.assertTrue(r.merc.position().distanceTo(at) < 1.0, "Up away from the down spot: " + r.merc.position() + " from " + at);
            } finally {
                scale.setBaseValue(1.0);
            }
            helper.succeed();
        }
    }

    /**
     * Owner, 2026-11-13: an officer takes a member of their own kingdom with a lead, not a sneaking hit (too easy by
     * accident with friendly fire on). A sneaking hit is only a hit; a lead by a plain member takes nobody.
     */
    @GameTest(maxTicks = 100)
    public void anOfficerTakesAKingdomMateWithALeadNotASneakingHit(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false)) {
            ServerPlayer citizen = r.citizen();
            ServerPlayer plain = r.citizen();
            try {
                r.stand(citizen, r.kit.pos(-9, 1));
                r.lord.setShiftKeyDown(true);
                try {
                    ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(citizen, r.kit.level.damageSources().playerAttack(r.lord), 1.0F);
                } finally {
                    r.lord.setShiftKeyDown(false);
                }
                helper.assertTrue(!Capture.carried(citizen) && !Jail.held(new PlayerId(citizen.getUUID())), "A sneaking hit took a kingdom mate");

                plain.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEAD));
                net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker()
                        .interact(plain, r.kit.level, net.minecraft.world.InteractionHand.MAIN_HAND, citizen, null);
                helper.assertTrue(!Capture.carried(citizen), "A plain member's lead took a kingdom mate");

                r.lord.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEAD));
                net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker()
                        .interact(r.lord, r.kit.level, net.minecraft.world.InteractionHand.MAIN_HAND, citizen, null);
                helper.assertTrue(Capture.carried(citizen), "The officer's lead did not take the kingdom mate: " + Capture.whyNot(r.lord, citizen));
                helper.assertTrue(r.lord.getMainHandItem().is(net.minecraft.world.item.Items.LEAD), "The lead was used up");
            } finally {
                r.lord.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                Capture.forget(citizen, plain);
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void staffDownAnyoneAndASneakingHitJailsAtOnce(GameTestHelper helper) {
        try (Rig r = new Rig(helper, false)) {
            ServerPlayer citizen = r.citizen();
            try (Staff s = new Staff(r)) {
                helper.assertTrue(Capture.whyNot(r.lord, r.merc) == null, "Staff may not capture a mercenary nobody wants: " + Capture.whyNot(r.lord, r.merc));
                // Staff hold the operator pass, so another staff member is refused as an operator.
                String other = Capture.whyNot(r.lord, citizen);
                helper.assertTrue("op".equals(other) || "staff".equals(other), "Staff may capture other staff: " + other);
                r.hitToKill();
                helper.assertTrue(r.merc.isAlive() && Capture.downed(r.merc), "A staff killing blow did not down: " + Capture.whyNot(r.lord, r.merc));
                Capture.skipGrace(r.merc);
                helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(r.merc, r.kit.level.damageSources().playerAttack(r.lord), 5.0F),
                        "A staff plain hit landed on a staff down");
                ServerPlayer passer = r.kit.outsider();
                Rig.loaded(passer);
                helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(r.merc, r.kit.level.damageSources().playerAttack(passer), 5.0F),
                        "A passer by may hit a staff down");
                helper.assertTrue(r.merc.isAlive() && Capture.downed(r.merc), "A plain hit finished a staff down");
                r.sneakHit();
                helper.assertTrue(r.held() && !Capture.carried(r.merc) && !Capture.downed(r.merc), "A staff sneaking hit did not jail at once");
                helper.assertTrue(Jail.inside(r.cell, r.merc), "The prisoner was not put in the cell");
                var held = Jail.holding(new PlayerId(r.merc.getUUID())).orElseThrow().term(Term.Confinement.class);
                helper.assertTrue(held.durationMillis() == Durations.minutes(Math.max(r.rt.knobs.captureStaffSentenceMinutes, r.rt.knobs.confinementMinMinutes)),
                        "The staff sentence is not captureStaffSentenceMinutes: " + held.durationMillis());
                helper.assertTrue(r.rt.state.history.has(ContractEvents.Captured.class) && r.rt.state.history.has(ContractEvents.Delivered.class),
                        "No Chronicle lines for the staff capture");
                Capture.forget(passer);
            } finally {
                Capture.forget(citizen);
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aStaffDownNobodyJailsGetsUp(GameTestHelper helper) {
        Rig r = new Rig(helper, false);
        Staff s = new Staff(r);
        boolean waiting = false;
        try {
        Cells.book().remove(r.cell.keep, r.cell.name);
        r.hitToKill();
        helper.assertTrue(Capture.downed(r.merc), "A staff killing blow did not down: " + Capture.whyNot(r.lord, r.merc));
        Capture.skipGrace(r.merc);
        r.sneakHit();
        helper.assertTrue(r.merc.isAlive() && Capture.downed(r.merc) && !r.held(), "With no cell the staff down did not stay a down");
        Capture.left(r.merc);
        helper.assertTrue(r.merc.isAlive() && !Capture.downed(r.merc), "Logging out of a staff down with no cell was not getting up");
        r.merc.setInvulnerableTime(0);
        float before = r.merc.getHealth();
        // Bigger than the first blow, so the hurt cooldown after it does not swallow this one.
        boolean landed = r.merc.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(r.lord), 5000.0F);
        helper.assertTrue(Capture.downed(r.merc), "The second staff down did not happen: " + Capture.whyNot(r.lord, r.merc)
                + " landed " + landed + " health " + before + " to " + r.merc.getHealth() + " alive " + r.merc.isAlive());
        Capture.bleedNow(r.merc);
        waiting = true;
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(r.merc.isAlive() && !Capture.downed(r.merc), "A staff down ran out and was a death");
                helper.assertTrue(r.merc.getHealth() >= 6.0F, "A staff down got up at " + r.merc.getHealth());
                helper.succeed();
            } finally {
                s.close();
                r.close();
            }
        });
        } finally {
            if (!waiting) {
                s.close();
                r.close();
            }
        }
    }
}
