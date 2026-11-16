package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.book.FormValues;
import charter.mc.duel.Duels;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Owner, 2026-11-15: "The gates should be closed permanently and there should be text in the world telling them to right
 * click." A plain click takes a side as the sneaking one did, nothing in hand is placed on a gate, a gate found open is
 * shut on the next tick, and with duels off a click still opens nothing. In its own batch: the arena is shared.
 */
public final class DuelGateGameTest {

    private static final String BATCH = "charter-gametest:duel_gates";

    private static int[] at(BlockPos p, int dy) {
        return new int[] {p.getX(), p.getY() + dy, p.getZ()};
    }

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    private static boolean open(LandKit kit, BlockPos gate) {
        return kit.level.getBlockState(gate).getValue(BlockStateProperties.OPEN);
    }

    @GameTest(maxTicks = 100, environment = BATCH)
    public void theGatesStayShutAndAPlainClickTakesASide(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        var k = rt.knobs;
        int[] pitWas = k.duelPit, redGateWas = k.duelRedGate, redStartWas = k.duelRedStart, blueGateWas = k.duelBlueGate,
                blueStartWas = k.duelBlueStart;
        String dimWas = k.duelDimension;
        boolean onWas = k.duelsEnabled;
        BlockPos mid = kit.pos(0, 0);
        BlockPos lo = mid.offset(-6, 0, -6);
        BlockPos hi = mid.offset(6, 0, 6);
        k.duelPit = new int[] {lo.getX(), kit.y - 1, lo.getZ(), hi.getX(), kit.y + 20, hi.getZ()};
        k.duelRedGate = at(mid.offset(0, 0, -6), 1);
        k.duelRedStart = at(mid.offset(2, 0, -3), -1);
        k.duelBlueGate = at(mid.offset(0, 0, 6), 1);
        k.duelBlueStart = at(mid.offset(2, 0, 3), -1);
        k.duelDimension = charter.mc.land.Protection.dimension(kit.level);
        k.duelsEnabled = true;
        Duels.testClear();
        BlockPos redGate = new BlockPos(k.duelRedGate[0], k.duelRedGate[1], k.duelRedGate[2]);
        BlockPos blueGate = new BlockPos(k.duelBlueGate[0], k.duelBlueGate[1], k.duelBlueGate[2]);
        kit.level.setBlock(redGate, Blocks.OAK_FENCE_GATE.defaultBlockState(), 3);
        kit.level.setBlock(blueGate, Blocks.OAK_FENCE_GATE.defaultBlockState(), 3);
        ServerPlayer red = kit.faction("GateReds");
        ServerPlayer blue = kit.outsider();
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        ServerPlayer stranger = kit.outsider();
        for (ServerPlayer p : new ServerPlayer[] {red, blue, stranger}) loaded(p);
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        Runnable cleanup = () -> {
            Duels.testClear();
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            kit.close();
        };
        try {
            // The Java dialog's escaping comes off: "Won\'t" is "Won't" again (duel mwigz63j).
            helper.assertTrue("=5 | Won't attack \"them\" | 7".equals(FormValues.unescape("=5 | Won\\'t attack \\\"them\\\" | 7")),
                    "The form escaping was not undone: " + FormValues.unescape("=5 | Won\\'t attack \\\"them\\\" | 7"));

            // A plain click takes the side, and the gate stays shut. A block in hand is not placed on it.
            red.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
            InteractionResult took = Duels.testClickGate(red, Duels.Side.RED, false);
            helper.assertTrue(took == InteractionResult.SUCCESS && Duels.testSideAt(red) == Duels.Side.RED,
                    "A plain click did not take red: " + took);
            helper.assertTrue(!open(kit, redGate), "A plain click opened the red gate");
            helper.assertTrue(red.getMainHandItem().getCount() == 4 && kit.level.getBlockState(redGate.above()).isAir(),
                    "The block in hand was placed on the gate");
            // Again on your own gate: still red, still shut (it opens the screen).
            helper.assertTrue(Duels.testClickGate(red, Duels.Side.RED, false) == InteractionResult.SUCCESS
                    && Duels.testSideAt(red) == Duels.Side.RED && !open(kit, redGate), "A second plain click on red's own gate went wrong");
            // The sneaking click still works as before.
            helper.assertTrue(Duels.testClickGate(blue, Duels.Side.BLUE, true) == InteractionResult.SUCCESS
                    && Duels.testSideAt(blue) == Duels.Side.BLUE && !open(kit, blueGate), "A sneaking click did not take blue");
            // A third player's click on a taken gate takes nothing and opens nothing.
            Duels.testClickGate(stranger, Duels.Side.RED, false);
            helper.assertTrue(Duels.testSideAt(stranger) == null && !open(kit, redGate), "A stranger took or opened a taken gate");

            // Duels off: a click is still refused, and the gate stays shut.
            Duels.testClear();
            k.duelsEnabled = false;
            helper.assertTrue(Duels.testClickGate(stranger, Duels.Side.BLUE, false) == InteractionResult.FAIL && !open(kit, blueGate),
                    "With duels off a click opened the gate");
            k.duelsEnabled = true;

            // A gate found open (redstone, a command) is shut on the next tick.
            kit.level.setBlock(blueGate, kit.level.getBlockState(blueGate).setValue(BlockStateProperties.OPEN, true), 3);
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(!open(kit, blueGate), "An open gate was not shut");
            } finally {
                cleanup.run();
            }
            helper.succeed();
        });
    }
}
