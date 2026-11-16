package charter.gametest;

import charter.id.ChunkKey;
import charter.mc.Text;
import charter.mc.land.ClaimWand;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Owner, 2026-11-16: "a better UI for claiming plots. maybe a claiming wand". Green where the holder could claim, red
 * where not, yellow on the kingdom's own Expansions; a click claims, unclaims, or refuses with the reason, and never
 * unclaims a keep or cuts land off. Farms are Expansions now.
 */
public final class ClaimWandGameTest {

    private static void stand(LandKit kit, ServerPlayer p, BlockPos at) {
        p.teleportTo(at.getX() + 0.5, kit.y, at.getZ() + 0.5);
    }

    private static ChunkKey chunk(LandKit kit, BlockPos at) {
        return new ChunkKey(Protection.dimension(kit.level), at.getX() >> 4, at.getZ() >> 4);
    }

    private static ClaimWand.Look look(LandKit kit, ServerPlayer p) {
        return ClaimWand.look(kit.rt, p);
    }

    private static boolean click(ServerPlayer p) {
        ClaimWand.forget(p);
        return ClaimWand.click(p);
    }

    @GameTest(maxTicks = 100)
    public void theWandShowsClaimsAndUnclaimsWithoutCuttingLandOff(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        int freeWas = kit.rt.knobs.freeKeepClaims;
        boolean keepClaimsWas = kit.rt.knobs.keepClaims;
        kit.rt.knobs.freeKeepClaims = 3;
        kit.rt.knobs.keepClaims = false;
        try {
            ServerPlayer lord = kit.faction("Wand");
            kit.keep(lord);
            BlockPos a = kit.pos(-8, 0);
            BlockPos b = kit.pos(-24, 0);
            BlockPos keep = kit.pos(8, 0);

            // The item: free, one at a time, and a lost one is got again.
            helper.assertTrue(ClaimWand.give(lord).equals(Text.get("wand.given")), "The wand was not given");
            helper.assertTrue(ClaimWand.give(lord).equals(Text.get("wand.have")), "A second wand was given");

            // Green beside the land, with the claims count; red away from it and on the keep.
            stand(kit, lord, a);
            ClaimWand.Look green = look(kit, lord);
            helper.assertTrue(green.colour() == ClaimWand.Colour.GREEN && green.claims() && green.line().startsWith(Text.get("wand.claim_ok"))
                    && green.line().contains("of 3 claims"), "Beside the keep is not green: " + green);
            stand(kit, lord, b);
            ClaimWand.Look far = look(kit, lord);
            helper.assertTrue(far.colour() == ClaimWand.Colour.RED && far.line().startsWith(Text.get("wand.why.not_adjacent")),
                    "A chunk not beside the land is not red with its reason: " + far);
            stand(kit, lord, keep);
            ClaimWand.Look own = look(kit, lord);
            helper.assertTrue(own.colour() == ClaimWand.Colour.BLUE && own.line().equals(Text.get("wand.own_keep")), "The keep plot is not blue: " + own);
            helper.assertTrue(!click(lord) && kit.rt.state.claimAt(chunk(kit, keep)).isPresent(), "The wand gave up a keep chunk");

            // A refused claim changes nothing.
            stand(kit, lord, b);
            helper.assertTrue(!click(lord) && kit.rt.state.claimAt(chunk(kit, b)).isEmpty(), "A red click claimed");

            // Claim a, then b past it: a strip of two Expansions.
            stand(kit, lord, a);
            helper.assertTrue(click(lord) && kit.rt.state.claimAt(chunk(kit, a)).isPresent(), "A green click did not claim");
            ClaimWand.Look mine = look(kit, lord);
            helper.assertTrue(mine.colour() == ClaimWand.Colour.YELLOW && mine.unclaims() && mine.line().equals(Text.get("wand.unclaim_ok")),
                    "A claimed Expansion is not yellow: " + mine);
            stand(kit, lord, b);
            helper.assertTrue(click(lord) && kit.rt.state.claimAt(chunk(kit, b)).isPresent(), "The second claim did not take");

            // Unclaiming a would cut b off: refused, both kept.
            stand(kit, lord, a);
            ClaimWand.Look cut = look(kit, lord);
            helper.assertTrue(cut.colour() == ClaimWand.Colour.YELLOW && !cut.unclaims() && cut.line().equals(Text.get("wand.cuts_off")),
                    "A cutting unclaim is not refused: " + cut);
            helper.assertTrue(!click(lord) && kit.rt.state.claimAt(chunk(kit, a)).isPresent() && kit.rt.state.claimAt(chunk(kit, b)).isPresent(),
                    "The wand cut land off");

            // The far end unclaims, on a second click: the first only asks.
            stand(kit, lord, b);
            helper.assertTrue(!click(lord) && kit.rt.state.claimAt(chunk(kit, b)).isPresent(), "The first yellow click unclaimed without a confirm");
            ClaimWand.testConfirmExpired(lord);
            ClaimWand.testNextClick(lord);
            helper.assertTrue(!ClaimWand.click(lord) && kit.rt.state.claimAt(chunk(kit, b)).isPresent(), "A click after the confirm ran out unclaimed");
            ClaimWand.testNextClick(lord);
            helper.assertTrue(ClaimWand.click(lord) && kit.rt.state.claimAt(chunk(kit, b)).isEmpty(), "The confirming click did not unclaim");

            // Someone in no kingdom sees red with a reason.
            ServerPlayer stranger = kit.outsider();
            stand(kit, stranger, b);
            ClaimWand.Look none = look(kit, stranger);
            helper.assertTrue(none.colour() == ClaimWand.Colour.RED && none.line().equals(Text.get("wand.no_kingdom")), "No kingdom is not red: " + none);
            // Another kingdom's land is red with its reason.
            stand(kit, stranger, a);
            helper.assertTrue(look(kit, stranger).colour() == ClaimWand.Colour.RED, "Another kingdom's land is not red for a stranger");

            // The fill is a sparse grid of 64 dots for the holder alone.
            helper.assertTrue(ClaimWand.fill(lord, ClaimWand.Colour.GREEN) == ClaimWand.POINTS, "The fill is not 64 dots");

            // All claims used: the map's line says where more come from.
            String used = charter.mc.cmd.LandCommands.claimsLine(kit.rt, kit.rt.state.root(kit.orgOf(lord)));
            helper.assertTrue(used != null, "No claims line for the kingdom");
            kit.rt.knobs.freeKeepClaims = 1;
            helper.assertTrue(charter.mc.cmd.LandCommands.claimsLine(kit.rt, kit.rt.state.root(kit.orgOf(lord))).endsWith(Text.get("map.claims_buy")),
                    "The full claims line does not point at the shop");
            kit.rt.knobs.freeKeepClaims = 3;

            // A tap on a plain block answers with the wand and changes nothing there; a chest still opens.
            lord.setItemInHand(InteractionHand.MAIN_HAND, ClaimWand.create());
            BlockPos floor = new BlockPos(a.getX(), kit.y - 1, a.getZ());
            stand(kit, lord, a);
            ClaimWand.forget(lord);
            InteractionResult onStone = UseBlockCallback.EVENT.invoker().interact(lord, kit.level, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
            helper.assertTrue(onStone == InteractionResult.SUCCESS_SERVER && kit.level.getBlockState(floor).is(Blocks.STONE)
                    && ClaimWand.isWand(lord.getMainHandItem()), "A tap on a block did something to it: " + onStone);
            BlockPos chest = a.above();
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            ClaimWand.forget(lord);
            InteractionResult onChest = UseBlockCallback.EVENT.invoker().interact(lord, kit.level, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(chest), Direction.UP, chest, false));
            helper.assertTrue(onChest == InteractionResult.PASS,
                    "The wand stopped a chest working: " + onChest);
            kit.level.setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());

            // Farms are Expansions now.
            helper.assertTrue(Text.get("map.kind.outlying").contains("expansion") && !Text.get("map.kind.outlying").contains("farm")
                    && Text.get("map.legend").contains("o expansion") && !Text.get("map.legend").contains("farm"), "Farms were not renamed");
            helper.succeed();
        } finally {
            kit.rt.knobs.freeKeepClaims = freeWas;
            kit.rt.knobs.keepClaims = keepClaimsWas;
            kit.close();
        }
    }
}
