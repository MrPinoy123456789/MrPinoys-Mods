package charter.gametest;

import charter.id.ChunkKey;
import charter.land.LandReasons;
import charter.mc.Text;
import charter.mc.land.BuildAreas;
import charter.mc.land.Crossings;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.Optional;

/**
 * Owner, 2026-11-17: "Admin claim neutral chunks (not part of a kingdom) inside the claim there's no pvp ... The claimed
 * area (collection of claims) has spawn protection but allows anyone to build inside with an optional whitelist."
 * Building area: whitelist off, anyone builds. WAR GAMES: whitelist on, the build crew builds. No keep in the middle.
 */
public final class BuildAreaGameTest {

    private static ServerPlayer at(LandKit kit, BlockPos pos) {
        ServerPlayer p = kit.outsider();
        p.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
        return p;
    }

    private static ChunkKey chunk(LandKit kit, BlockPos pos) {
        return new ChunkKey(Protection.dimension(kit.level), pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean breaks(LandKit kit, ServerPlayer p, BlockPos pos) {
        kit.level.setBlockAndUpdate(pos, Blocks.COBBLESTONE.defaultBlockState());
        p.gameMode.destroyBlock(pos);
        return kit.level.getBlockState(pos).isAir();
    }

    @GameTest(maxTicks = 100)
    public void aBuildAreaIsSafeLikeSpawnButOpenToBuild(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        kit.rt.knobs.spawnRulesEnabled = true;
        String name = "Field " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area area = null;
        try {
            ServerPlayer lord = kit.faction("Area");
            kit.keep(lord);
            BlockPos inside = kit.pos(-8, 0);
            BlockPos block = kit.pos(-8, 2);
            BlockPos wild = kit.pos(-24, 0);
            ChunkKey here = chunk(kit, inside);

            // An area is plain chunks, no keep: it takes wild land, never a kingdom's.
            area = BuildAreas.create(name);
            helper.assertTrue(area != null && BuildAreas.create(name) == null, "The area was not made once");
            helper.assertTrue(BuildAreas.add(kit.rt, area, here), "A wild chunk was not added");
            helper.assertTrue(!BuildAreas.add(kit.rt, area, chunk(kit, kit.nexusPos())), "A keep chunk went into the area");
            helper.assertTrue(SpawnRules.inSpawn(kit.level, inside) && !SpawnRules.inSpawn(kit.level, wild), "The area is not protected land");

            // No kingdom claims it or puts a keep over it, though it is right beside the keep.
            var graph = new charter.land.LandGraph(kit.rt.state, kit.rt.knobs);
            helper.assertTrue(graph.claimProblem(kit.orgOf(lord), here, kit.rt.clock.now()).equals(Optional.of(LandReasons.BUILD_AREA)),
                    "A kingdom may claim a build area chunk");
            helper.assertTrue(graph.campProblem(here).equals(Optional.of(LandReasons.BUILD_AREA)), "An outpost may stand on a build area");

            // Open: anyone in a kingdom builds, this one's or another's: places and breaks.
            ServerPlayer drifter = kit.faction("AreaB");
            drifter.teleportTo(inside.getX() + 0.5, kit.y, inside.getZ() - 1.5);
            ServerPlayer other = kit.faction("AreaC");
            other.teleportTo(inside.getX() + 1.5, kit.y, inside.getZ() - 1.5);
            kit.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
            kit.placeOn(drifter, new ItemStack(Items.COBBLESTONE), block);
            helper.assertTrue(kit.level.getBlockState(block).is(Blocks.COBBLESTONE), "Anyone could not place a block in an open area");
            helper.assertTrue(Protection.mayAct(drifter, kit.level, block) && breaks(kit, drifter, block), "Anyone could not build in an open area");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_open", "name", name)),
                    "The entry line is not the area's: " + Crossings.describe(kit.rt, drifter));
            // A drifter (no kingdom, no race) only looks, here as anywhere.
            kit.rt.knobs.requireAffiliation = true;
            try {
                ServerPlayer newcomer = at(kit, kit.pos(-6, -2));
                helper.assertTrue(!Protection.mayAct(newcomer, kit.level, block) && !breaks(kit, newcomer, block), "A drifter built in an area");
            } finally {
                kit.rt.knobs.requireAffiliation = false;
            }

            // Every other spawn rule holds, for builders too: no PvP, no falls, no mob hitting, no bows.
            var damage = kit.level.damageSources();
            helper.assertTrue(!other.hurtServer(kit.level, damage.playerAttack(drifter), 4f) && other.getHealth() == other.getMaxHealth(),
                    "A player was hurt by another in the area");
            helper.assertTrue(!drifter.hurtServer(kit.level, damage.fall(), 6f), "A fall hurt a player in the area");
            Cow cow = EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND);
            cow.snapTo(inside.getX() + 0.5, inside.getY(), inside.getZ() + 2.5);
            kit.level.addFreshEntity(cow);
            helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(drifter, kit.level, InteractionHand.MAIN_HAND, cow, null)
                    == InteractionResult.FAIL, "A builder could hit a cow in the area");
            cow.discard();
            drifter.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            helper.assertTrue(SpawnRules.useItemVerdict(drifter, InteractionHand.MAIN_HAND) == InteractionResult.FAIL, "A builder could draw a bow in the area");
            drifter.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            // Whitelist on: only the crew builds; the line says so.
            area.whitelist = true;
            BuildAreas.addBuilder(area, other.getUUID(), other.getPlainTextName());
            helper.assertTrue(!Protection.mayAct(drifter, kit.level, block) && !breaks(kit, drifter, block), "Someone off the whitelist built");
            kit.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
            kit.placeOn(drifter, new ItemStack(Items.COBBLESTONE), block);
            helper.assertTrue(kit.level.getBlockState(block).isAir(), "Someone off the whitelist placed a block");
            helper.assertTrue(Protection.mayAct(other, kit.level, block) && breaks(kit, other, block), "The crew could not build");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_crew", "name", name)), "The crew line is wrong");
            helper.assertTrue(BuildAreas.removeBuilder(area, other.getUUID()) && !Protection.mayAct(other, kit.level, block), "A removed builder still builds");

            // Building off: look, don't touch.
            area.whitelist = false;
            area.build = false;
            helper.assertTrue(!Protection.mayAct(other, kit.level, block), "Someone built with building off");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_closed", "name", name)), "The closed line is wrong");
            area.build = true;

            // Saved and read back with its chunks and whitelist.
            BuildAreas.addBuilder(area, other.getUUID(), other.getPlainTextName());
            area.whitelist = true;
            BuildAreas.save(kit.server);
            BuildAreas.load(kit.server);
            area = BuildAreas.named(name).orElse(null);
            helper.assertTrue(area != null && area.whitelist && area.builders.containsKey(other.getUUID().toString())
                    && BuildAreas.at(here) == area, "The area was not read back from its file");

            // Out of the area, the chunk is wild again.
            helper.assertTrue(BuildAreas.remove(here) && !SpawnRules.inSpawn(kit.level, inside), "A removed chunk is still protected");
            helper.succeed();
        } finally {
            if (area != null) BuildAreas.delete(area);
            BuildAreas.named(name).ifPresent(BuildAreas::delete);
            BuildAreas.save(kit.server);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            kit.close();
        }
    }
}
