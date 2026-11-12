package charter.gametest;

import charter.contract.ContractEvents;
import charter.contract.Justice;
import charter.contract.Term;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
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
     * Mercenaries carry no bounties, so the prisoner here is a citizen the Lord takes with a sneaking hit.
     */
    @GameTest(maxTicks = 100)
    public void aDeliveryPaysTheBountyOnceAndNothingAfterPaysAgain(GameTestHelper helper) {
        Rig r = new Rig(helper, false);
        var rt = r.rt;
        boolean enabled = rt.knobs.bountyEnabled;
        int known = rt.knobs.bountyMinKnownHours;
        rt.knobs.bountyEnabled = true;
        rt.knobs.bountyMinKnownHours = 0;
        ServerPlayer citizen = r.citizen();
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
            r.lord.setShiftKeyDown(true);
            boolean landed = ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(citizen, r.kit.level.damageSources().playerAttack(r.lord), 1.0F);
            r.lord.setShiftKeyDown(false);
            helper.assertTrue(!landed && Capture.carried(citizen), "The Lord's sneaking hit did not take the citizen: " + Capture.whyNot(r.lord, citizen));
            helper.assertTrue(port.wallet(l) == 0, "The capture paid before the cell: " + port.wallet(l));
            r.stand(citizen, r.corner.offset(1, 0, 1));
            Capture.left(citizen);
            helper.assertTrue(Jail.holding(c).isPresent(), "The citizen was not jailed");
            helper.assertTrue(port.wallet(l) == 640, "The delivery did not pay the captor the 10 Sovereigns: " + port.wallet(l));
            helper.assertTrue(rt.state.bounties.on(c).isEmpty(), "The bounty is still up after the delivery paid it");

            // A death in the cell at a player's hand: nothing more.
            citizen.resetLastActionTime();
            citizen.hurtServer(r.kit.level, r.kit.level.damageSources().playerAttack(poster), 1000.0F);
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
            r.close();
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
