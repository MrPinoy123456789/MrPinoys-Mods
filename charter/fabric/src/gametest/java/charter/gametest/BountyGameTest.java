package charter.gametest;

import charter.bounty.Bounties;
import charter.bounty.BountyEvents;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.bounty.BountyBoard;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.LodestoneTracker;

import java.util.Set;

/**
 * The bounty board on a real server: a post through {@code /bounty post}, a real death at a player's hand paid out of the
 * target's bank, the survival clock, and the Hunter's Compass. The shared clock is never moved: survival is given its time
 * through the rules' own pass.
 */
public final class BountyGameTest {

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    /** See GuildGameTest: a mock player cannot be hurt until its client says it has loaded. */
    private static void clientLoaded(ServerPlayer player) {
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
    }

    /** Three players the server knows, with banks, and the board open. */
    private static final class Stage implements AutoCloseable {
        final LandKit kit;
        final CharterRuntime rt;
        final GamePort port;
        final ServerPlayer poster;
        final ServerPlayer target;
        final ServerPlayer hunter;
        private final boolean enabled;
        private final int known;

        Stage(GameTestHelper helper) {
            kit = new LandKit(helper);
            rt = kit.rt;
            port = GamePort.of(rt);
            enabled = rt.knobs.bountyEnabled;
            known = rt.knobs.bountyMinKnownHours;
            rt.knobs.bountyEnabled = true;
            rt.knobs.bountyMinKnownHours = 0;
            poster = kit.outsider();
            target = kit.outsider();
            hunter = kit.outsider();
            for (ServerPlayer p : new ServerPlayer[] {poster, target, hunter}) {
                rt.state.touch(id(p), "", rt.clock.now());
                port.bank(id(p), 0);
            }
            port.bank(id(poster), 64L * 100);
            port.bank(id(target), 64L * 40);
        }

        void run(ServerPlayer player, String command) {
            kit.server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
        }

        @Override
        public void close() {
            rt.state.bounties.on(id(target)).ifPresent(b -> rt.engine.recordSystem(Bounties.cancel(rt.state, b, rt.clock.now())));
            rt.state.bounties.claimedAt.remove(id(target));
            rt.knobs.bountyEnabled = enabled;
            rt.knobs.bountyMinKnownHours = known;
            kit.close();
        }
    }

    @GameTest(maxTicks = 200)
    public void aPostAndARealKillPayTheHunterFromTheTargetsBank(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            s.run(s.poster, "bounty post " + s.target.getUUID() + " 11");
            helper.assertTrue(rt.state.bounties.on(id(s.target)).isEmpty(), "A bounty above a quarter of the target's bank went up");
            s.run(s.poster, "bounty post " + s.target.getUUID() + " 10");
            var b = rt.state.bounties.on(id(s.target)).orElse(null);
            helper.assertTrue(b != null && b.marks == 640, "/bounty post did not put 10 Sovereigns up");
            helper.assertTrue(s.port.wallet(id(s.poster)) == 64L * 100 - 640 - 64, "The poster did not pay the bounty and the fee: " + s.port.wallet(id(s.poster)));
            helper.assertTrue(rt.state.history.has(BountyEvents.BountyPosted.class), "The post is not in the history");

            clientLoaded(s.target);
            s.target.resetLastActionTime();
            s.target.hurtServer(s.kit.level, s.kit.level.damageSources().playerAttack(s.hunter), 1000f);
            helper.assertTrue(s.port.wallet(id(s.hunter)) == 640, "The kill did not pay the hunter: " + s.port.wallet(id(s.hunter)));
            helper.assertTrue(s.port.wallet(id(s.target)) == 64L * 40 - 640, "The target's bank did not pay the claim: " + s.port.wallet(id(s.target)));
            helper.assertTrue(s.port.wallet(id(s.poster)) == 64L * 100 - 64, "The poster did not get the escrow back: " + s.port.wallet(id(s.poster)));
            helper.assertTrue(rt.state.bounties.on(id(s.target)).isEmpty(), "The bounty is still up after a claim");
            helper.assertTrue(Bounties.balanced(rt.state.bounties), "The ledger does not add up");
            s.target.setHealth(20f);

            s.run(s.poster, "bounty post " + s.target.getUUID() + " 1");
            helper.assertTrue(rt.state.bounties.on(id(s.target)).isEmpty(), "A bounty went up during the cooldown");
            helper.succeed();
        }
    }

    /**
     * Owner, 2026-11-13: a kingdom mate's kill claims nothing, even with friendly fire on so the kill lands. The bounty
     * stands, nobody pays, no claim cooldown starts, and a stranger can still collect it after.
     */
    @GameTest(maxTicks = 200)
    public void aKingdomMatesKillClaimsNothingAndTheBountyStands(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            ServerPlayer lord = s.kit.faction("BountyMates");
            var org = s.kit.orgOf(lord);
            for (ServerPlayer mate : new ServerPlayer[] {s.target, s.hunter}) {
                helper.assertTrue(rt.engine.run(new charter.engine.Actor.Admin("test"), new charter.org.actions.AddMember(org, id(mate))).done(),
                        "A mate did not join");
            }
            boolean fireWas = rt.knobs.kingdomFriendlyFire;
            rt.knobs.kingdomFriendlyFire = true;
            try {
                s.run(s.poster, "bounty post " + s.target.getUUID() + " 10");
                helper.assertTrue(rt.state.bounties.on(id(s.target)).isPresent(), "/bounty post did not post on a kingdom member");
                long targetBank = s.port.wallet(id(s.target));
                long posterBank = s.port.wallet(id(s.poster));

                clientLoaded(s.target);
                clientLoaded(s.hunter);
                s.target.resetLastActionTime();
                s.target.hurtServer(s.kit.level, s.kit.level.damageSources().playerAttack(s.hunter), 1000f);
                helper.assertTrue(!s.target.isAlive(), "With friendly fire on the mate's kill did not land");
                helper.assertTrue(s.port.wallet(id(s.hunter)) == 0, "A kingdom mate collected the bounty: " + s.port.wallet(id(s.hunter)));
                helper.assertTrue(s.port.wallet(id(s.target)) == targetBank && s.port.wallet(id(s.poster)) == posterBank,
                        "Coin moved on a mate's kill: target " + s.port.wallet(id(s.target)) + ", poster " + s.port.wallet(id(s.poster)));
                helper.assertTrue(rt.state.bounties.on(id(s.target)).isPresent(), "The bounty came down on a mate's kill");
                helper.assertTrue(!rt.state.bounties.claimedAt.containsKey(id(s.target)), "A mate's kill used up the claim");
                helper.assertTrue(Bounties.kill(rt.state, rt.knobs, rt.clock.now(), id(s.hunter), id(s.target)).isEmpty(),
                        "The rule paid a mate's claim");
                ServerPlayer stranger = s.kit.outsider();
                rt.state.touch(id(stranger), "", rt.clock.now());
                helper.assertTrue(!Bounties.kill(rt.state, rt.knobs, rt.clock.now(), id(stranger), id(s.target)).isEmpty(),
                        "After a mate's kill a stranger could not collect");
                helper.succeed();
            } finally {
                rt.knobs.kingdomFriendlyFire = fireWas;
            }
        }
    }

    @GameTest(maxTicks = 200)
    public void anActiveTargetOutlivesTheClockAndKeepsHalf(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            s.run(s.poster, "bounty post " + s.target.getUUID() + " 10");
            helper.assertTrue(rt.state.bounties.on(id(s.target)).isPresent(), "/bounty post did not post");
            s.target.resetLastActionTime();
            Set<PlayerId> active = BountyBoard.active(s.kit.server, rt);
            helper.assertTrue(active.contains(id(s.target)), "An online, active target outside spawn is not counted: "
                    + BountyBoard.inactive(s.kit.server.getPlayerList().getPlayer(s.target.getUUID()), rt));
            s.target.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            helper.assertTrue(!BountyBoard.active(s.kit.server, rt).contains(id(s.target)), "A spectator's time counts");
            s.target.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);

            long target = s.port.wallet(id(s.target));
            long poster = s.port.wallet(id(s.poster));
            rt.engine.recordSystem(Bounties.tick(rt.state, rt.knobs, rt.clock.now(), active, Durations.minutes(rt.knobs.bountySurviveMinutes)));
            helper.assertTrue(rt.state.bounties.on(id(s.target)).isEmpty(), "The target lived out the clock and the bounty is still up");
            helper.assertTrue(s.port.wallet(id(s.target)) == target + 320, "The survivor did not keep half: " + s.port.wallet(id(s.target)));
            helper.assertTrue(s.port.wallet(id(s.poster)) == poster + 320, "The poster did not get the other half");
            helper.assertTrue(rt.state.history.has(BountyEvents.BountySurvived.class), "Survival is not in the history");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theCompassPointsNearTheTargetAndSpinsOnceItIsOver(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            CharterRuntime rt = s.rt;
            s.run(s.hunter, "bounty track " + s.target.getUUID());
            helper.assertTrue(!hasCompass(s.hunter), "A compass was given with no bounty up");
            s.run(s.poster, "bounty post " + s.target.getUUID() + " 2");
            s.run(s.hunter, "bounty track " + s.target.getUUID());
            ItemStack compass = compass(s.hunter);
            helper.assertTrue(compass != null, "/bounty track gave no compass");
            helper.assertTrue(id(s.target).equals(BountyBoard.targetOf(compass)), "The compass does not name its target");
            LodestoneTracker tracker = compass.get(DataComponents.LODESTONE_TRACKER);
            helper.assertTrue(tracker != null && tracker.target().isPresent() && !tracker.tracked(), "The compass does not point anywhere");
            var pos = tracker.target().get().pos();
            int grid = rt.knobs.bountyCompassGridBlocks;
            helper.assertTrue(pos.getX() == Bounties.rough(s.target.getBlockX(), grid) && pos.getZ() == Bounties.rough(s.target.getBlockZ(), grid),
                    "The compass points at " + pos + ", not the middle of the target's square");

            rt.engine.recordSystem(Bounties.cancel(rt.state, rt.state.bounties.on(id(s.target)).orElseThrow(), rt.clock.now()));
            BountyBoard.compasses(s.kit.server);
            tracker = compass(s.hunter).get(DataComponents.LODESTONE_TRACKER);
            helper.assertTrue(tracker != null && tracker.target().isEmpty(), "The compass still points after the bounty came down");
            helper.succeed();
        }
    }

    private static boolean hasCompass(ServerPlayer player) {
        return compass(player) != null;
    }

    private static ItemStack compass(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (BountyBoard.isCompass(inv.getItem(i))) return inv.getItem(i);
        }
        return null;
    }
}
