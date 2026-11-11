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
        helper.assertTrue(r.merc.isAlive() && Capture.downed(r.merc), "A fugitive's killing blow did not down them");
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
        helper.assertTrue(Capture.downed(r.merc), "Not downed");
        helper.assertTrue(!r.sneakHit(), "The grace after the down let a hit land");
        helper.assertTrue(Capture.downed(r.merc) && !Capture.carried(r.merc), "A hit in the grace did something");
        Capture.skipGrace(r.merc);
        r.sneakHit();
        helper.assertTrue(Capture.carried(r.merc) && !Capture.downed(r.merc), "A sneaking hit did not capture");
        helper.assertTrue(r.lord.getUUID().equals(Capture.captorOf(r.merc)), "The captor is not the one who hit");
        helper.assertTrue(r.merc.gameMode() == GameType.ADVENTURE, "The prisoner is not in adventure mode");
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
                helper.assertTrue(r.merc.gameMode() == GameType.ADVENTURE, "A prisoner in the cell left adventure mode");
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
    public void loggingOutDownedDiesAndACaptorWhoLeavesFreesThePrisoner(GameTestHelper helper) {
        try (Rig r = new Rig(helper, true)) {
            r.hitToKill();
            Capture.skipGrace(r.merc);
            r.sneakHit();
            helper.assertTrue(Capture.carried(r.merc), "Not captured");
            Capture.left(r.lord);
            helper.assertTrue(!Capture.carried(r.merc), "The prisoner is still held after the captor left");
            helper.assertTrue(r.merc.gameMode() == GameType.SURVIVAL, "A freed prisoner did not get survival back: " + r.merc.gameMode());
            helper.assertTrue(r.rt.state.history.has(ContractEvents.CaptureLost.class), "No line for the prisoner getting away");
            // Downed again, then gone: the death.
            r.merc.setHealth(20.0F);
            r.hitToKill();
            helper.assertTrue(Capture.downed(r.merc), "Not downed the second time");
            Capture.left(r.merc);
            helper.assertTrue(!r.merc.isAlive(), "Logging out while downed did not kill");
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
}
