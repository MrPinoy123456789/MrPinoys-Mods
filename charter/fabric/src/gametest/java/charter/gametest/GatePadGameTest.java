package charter.gametest;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.gates.GatesEvents;
import charter.gates.RecordGatesWon;
import charter.history.History;
import charter.mc.Text;
import charter.mc.pad.PadBook;
import charter.mc.pad.Pads;
import charter.org.Organization;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The Five Gates' pads. Pocket Dungeons is not on this server, so a stand-in {@code /dungeon admin arena} writes down what
 * it was asked: that the right console line is sent to the right player is all a gate does.
 */
public final class GatePadGameTest {

    private static final String PADS = "charter-gametest:pads_alone";
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<>());
    private static boolean registered;
    private static final int HOLD = 3 * 20;

    private static void standIn(LandKit kit) {
        if (registered) return;
        registered = true;
        kit.server.getCommands().getDispatcher().register(Commands.literal("dungeon")
                .then(Commands.literal("admin").then(Commands.literal("arena")
                        .then(Commands.argument("line", StringArgumentType.greedyString()).executes(ctx -> {
                            ASKED.add(StringArgumentType.getString(ctx, "line"));
                            return 1;
                        })))));
    }

    /** A gate pad of this kind inside the kit's keep. */
    private static PadBook.Spot pad(GameTestHelper helper, LandKit kit, PadBook.Kind kind, int dx) {
        PadBook.Spot spot = Pads.spot(kit.level, kit.pos(dx, 0).below());
        helper.assertTrue(Pads.add(spot, kind), "The gate pad was not made");
        return spot;
    }

    private static void standOn(LandKit kit, ServerPlayer player, int dx) {
        BlockPos block = kit.pos(dx, 0).below();
        player.teleportTo(block.getX() + 0.5, block.getY() + 1, block.getZ() + 0.5);
    }

    private static boolean asked(String line) {
        return ASKED.contains(line);
    }

    /** Runs the check after the delay, and tidies up whatever it finds. */
    private static void after(GameTestHelper helper, LandKit kit, int delay, PadBook.Spot spot, ServerPlayer player, Runnable check) {
        helper.runAfterDelay(delay, () -> {
            try {
                check.run();
            } finally {
                Pads.remove(spot);
                Pads.forget(player.getUUID());
                kit.close();
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200, environment = PADS)
    public void aMemberWhoHoldsStillOnTheirKingdomsGateIsSentToTheirSide(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        standIn(kit);
        ServerPlayer lord = kit.faction("Gate");
        kit.keep(lord);
        Organization org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
        PadBook.Spot spot = pad(helper, kit, PadBook.Kind.GATE, 20);
        String line = "enlist " + lord.getStringUUID() + " " + org.name();
        helper.runAfterDelay(2, () -> standOn(kit, lord, 20));
        helper.runAfterDelay(HOLD / 2, () -> {
            helper.assertTrue(Pads.fired(lord) == 1, "The gate did not start: " + Pads.fired(lord));
            helper.assertTrue(!asked(line), "The gate did not wait");
        });
        after(helper, kit, HOLD + 15, spot, lord, () ->
                helper.assertTrue(asked(line), "Pocket Dungeons was never asked to enlist them: " + ASKED));
    }

    @GameTest(maxTicks = 200, environment = PADS)
    public void aPlayerWhoStepsOffAGateStaysWhereTheyAre(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        standIn(kit);
        ServerPlayer lord = kit.faction("GateOff");
        kit.keep(lord);
        PadBook.Spot spot = pad(helper, kit, PadBook.Kind.GATE, 24);
        helper.runAfterDelay(2, () -> standOn(kit, lord, 24));
        helper.runAfterDelay(HOLD / 2, () -> standOn(kit, lord, 28));
        after(helper, kit, HOLD + 15, spot, lord, () -> {
            for (String line : ASKED) {
                helper.assertTrue(!line.contains(lord.getStringUUID()), "They were sent after stepping off: " + line);
            }
        });
    }

    @GameTest(maxTicks = 200, environment = PADS)
    public void anotherKingdomsGateRefusesAMember(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        standIn(kit);
        ServerPlayer lord = kit.faction("GateHome");
        kit.keep(lord);
        ServerPlayer rival = kit.faction("GateAway");
        PadBook.Spot spot = pad(helper, kit, PadBook.Kind.GATE, 32);
        helper.runAfterDelay(2, () -> standOn(kit, rival, 32));
        after(helper, kit, 10, spot, rival, () ->
                helper.assertTrue(Text.get("gate.not_yours").equals(Pads.answer(rival)), "The gate said: " + Pads.answer(rival)));
    }

    @GameTest(maxTicks = 200, environment = PADS)
    public void theHubsGateSignsOnSomeoneWithNoKingdomAndWatchTakesAnyone(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        standIn(kit);
        ServerPlayer lord = kit.faction("Hub");
        kit.keep(lord);
        Organization org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
        org.adminKingdom = true;
        ServerPlayer sword = kit.outsider();
        ServerPlayer watcher = kit.outsider();
        PadBook.Spot gate = pad(helper, kit, PadBook.Kind.GATE, 36);
        PadBook.Spot watch = pad(helper, kit, PadBook.Kind.WATCH, 40);
        helper.runAfterDelay(2, () -> {
            standOn(kit, sword, 36);
            standOn(kit, watcher, 40);
        });
        helper.runAfterDelay(HOLD + 15, () -> {
            try {
                helper.assertTrue(asked("signon " + sword.getStringUUID()), "The sword did not sign on: " + ASKED);
                helper.assertTrue(asked("watch " + watcher.getStringUUID()), "The watcher was not sent up: " + ASKED);
            } finally {
                org.adminKingdom = false;
                Pads.remove(gate);
                Pads.remove(watch);
                Pads.forget(sword.getUUID());
                Pads.forget(watcher.getUUID());
                kit.close();
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200, environment = PADS)
    public void theAdminKingdomMayNotFight(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        standIn(kit);
        ServerPlayer lord = kit.faction("Staff");
        kit.keep(lord);
        Organization org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
        org.adminKingdom = true;
        PadBook.Spot spot = pad(helper, kit, PadBook.Kind.GATE, 44);
        helper.runAfterDelay(2, () -> standOn(kit, lord, 44));
        after(helper, kit, 10, spot, lord, () -> {
            org.adminKingdom = false;
            helper.assertTrue(Text.get("gate.staff").equals(Pads.answer(lord)), "The gate said: " + Pads.answer(lord));
        });
    }

    @GameTest(maxTicks = 100, environment = PADS)
    public void aWinIsWrittenAsTheRulesOwnSoTheFeedTellsIt(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer lord = kit.faction("Winners");
        Organization org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
        Outcome refused = kit.rt.engine.run(new Actor.Admin("gametest"), new RecordGatesWon(org.id, 1));
        helper.assertTrue(refused instanceof Outcome.Refused, "An operator's hand must not write it: the feed would hide it");
        kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack(),
                "charter admin gates-won 1 " + org.name());
        boolean told = false;
        for (History.Entry entry : kit.rt.state.history.entries()) {
            if (entry.event() instanceof GatesEvents.Won won && won.kingdom().equals(org.id)) {
                helper.assertTrue(!entry.admin(), "The win was marked admin");
                helper.assertTrue(won.left().equals("1 life"), "One life, not lives: " + won.left());
                told = true;
            }
        }
        kit.close();
        helper.assertTrue(told, "The win never reached the Chronicle");
        helper.succeed();
    }
}
