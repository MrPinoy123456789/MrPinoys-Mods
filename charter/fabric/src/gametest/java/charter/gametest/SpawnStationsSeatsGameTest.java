package charter.gametest;

import charter.id.ChunkKey;
import charter.mc.land.BuildAreas;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Owner, 2026-11-29: "in areas, people need 'builder' just to sit on cushions" and "in spawn, people can't use any of my
 * stations in spawn". Anyone uses a Foundry station and sits on a Decor stool in spawn and in a crew-only build area, as
 * with a door; nobody but the crew or an operator breaks either, and a sneak click with a block in hand is still refused.
 */
public final class SpawnStationsSeatsGameTest {

    private static BlockHitResult aim(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }

    private static InteractionResult verdict(LandKit kit, ServerPlayer p, BlockPos pos, ItemStack held, boolean sneak) {
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        p.setShiftKeyDown(sneak);
        try {
            return UseBlockCallback.EVENT.invoker().interact(p, kit.level, InteractionHand.MAIN_HAND, aim(pos));
        } finally {
            p.setShiftKeyDown(false);
        }
    }

    /** Uses the block through the real game path; true when the block's own use ran. */
    private static boolean used(LandKit kit, ServerPlayer p, BlockPos pos, java.util.concurrent.atomic.AtomicInteger counter) {
        int before = counter.get();
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.gameMode.useItemOn(p, kit.level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, aim(pos));
        return counter.get() > before;
    }

    private static void check(LandKit kit, ServerPlayer p, BlockPos station, BlockPos stool, String where, List<String> wrong) {
        kit.level.setBlockAndUpdate(station, FurnitureStubs.station.defaultBlockState());
        kit.level.setBlockAndUpdate(stool, FurnitureStubs.stool.defaultBlockState());
        if (!SpawnRules.inSpawn(kit.level, station) || !SpawnRules.inSpawn(kit.level, stool)) wrong.add(where + ": the test blocks are not protected land");
        if (verdict(kit, p, station, ItemStack.EMPTY, false) != InteractionResult.PASS) wrong.add(where + ": a station was refused");
        if (verdict(kit, p, stool, ItemStack.EMPTY, false) != InteractionResult.PASS) wrong.add(where + ": a stool was refused");
        if (verdict(kit, p, stool, new ItemStack(Items.COBBLESTONE), false) != InteractionResult.PASS) wrong.add(where + ": a stool was refused with a block in hand");
        if (!used(kit, p, station, foundry.mc.FurnitureBlock.USES)) wrong.add(where + ": the station's use did not run");
        if (!used(kit, p, stool, decor.StoolBlock.SITS)) wrong.add(where + ": nobody sat on the stool");
        if (verdict(kit, p, station, new ItemStack(Items.COBBLESTONE), true) != InteractionResult.FAIL) wrong.add(where + ": a sneak click with a block was let through");
        for (BlockPos pos : List.of(station, stool)) {
            if (AttackBlockCallback.EVENT.invoker().interact(p, kit.level, InteractionHand.MAIN_HAND, pos, Direction.UP) != InteractionResult.FAIL) {
                wrong.add(where + ": hitting " + pos + " was let through");
            }
            p.gameMode.destroyBlock(pos);
            if (kit.level.getBlockState(pos).isAir()) wrong.add(where + ": a non-builder broke " + pos);
        }
    }

    @GameTest(maxTicks = 100)
    public void anyoneUsesStationsAndSeatsInSpawnAndAreas(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        boolean bypassWas = kit.rt.knobs.adminKingdomBypass;
        BuildAreas.Area crew = null;
        ServerPlayer admin = null;
        try {
            admin = kit.faction("Spawn");
            kit.keep(admin);
            kit.rt.state.org(kit.orgOf(admin)).orElseThrow().adminKingdom = true;
            kit.rt.knobs.spawnRulesEnabled = true;
            kit.rt.knobs.adminKingdomBypass = false;
            crew = BuildAreas.create("Crew " + Long.toString(System.nanoTime() & 0xFFFFFF, 36));
            crew.whitelist = true;
            helper.assertTrue(BuildAreas.add(kit.rt, crew, new ChunkKey(Protection.dimension(kit.level), kit.pos(-8, 0).getX() >> 4,
                    kit.pos(-8, 0).getZ() >> 4)), "The build area was not made");
            SpawnRules.refresh();

            ServerPlayer visitor = kit.faction("Guest");
            visitor.teleportTo(kit.pos(-10, -2).getX() + 0.5, kit.y, kit.pos(-10, -2).getZ() + 0.5);
            List<String> wrong = new ArrayList<>();
            check(kit, visitor, kit.pos(-8, 2), kit.pos(-6, 2), "build area", wrong);
            visitor.teleportTo(kit.pos(4, -6).getX() + 0.5, kit.y, kit.pos(4, -6).getZ() + 0.5);
            check(kit, visitor, kit.pos(4, -4), kit.pos(6, -4), "spawn", wrong);
            helper.assertTrue(wrong.isEmpty(), "Stations and seats: " + wrong);

            // The crew still builds: one of them breaks the stool in the area.
            BlockPos stool = kit.pos(-6, 2);
            kit.level.setBlockAndUpdate(stool, FurnitureStubs.stool.defaultBlockState());
            BuildAreas.addBuilder(crew, visitor.getUUID(), visitor.getPlainTextName());
            visitor.gameMode.destroyBlock(stool);
            helper.assertTrue(kit.level.getBlockState(stool).isAir(), "The build crew could not break a stool");
            helper.succeed();
        } finally {
            if (crew != null) BuildAreas.delete(crew);
            BuildAreas.save(kit.server);
            if (admin != null) kit.rt.state.org(kit.orgOf(admin)).ifPresent(o -> o.adminKingdom = false);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            kit.rt.knobs.adminKingdomBypass = bypassWas;
            SpawnRules.refresh();
            kit.close();
        }
    }
}
