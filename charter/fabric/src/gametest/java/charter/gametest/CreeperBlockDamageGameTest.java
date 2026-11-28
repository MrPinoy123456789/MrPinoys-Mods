package charter.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

/**
 * Owner, 2026-11-27: "Creepers still explode and hurt players but break no blocks, anywhere". With
 * {@code creeperBlockDamage} off a creeper's blast on open ground leaves the dirt beside it and still hurts a cow; on,
 * the same blast breaks the dirt, so the check really ran. All in one tick: the knob is global.
 */
public final class CreeperBlockDamageGameTest {

    /** Lights the creeper and ticks it until it blows, as the server would over its 30 tick fuse. */
    private static void blow(Creeper creeper) {
        creeper.ignite();
        for (int t = 0; t < 60 && !creeper.isRemoved(); t++) creeper.tick();
    }

    @GameTest(maxTicks = 100)
    public void creepersBreakNoBlocksButStillHurt(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.creeperBlockDamage;
        Cow cow = null;
        try {
            // Open ground west of the border, so no claim filters the blast.
            BlockPos quiet = kit.pos(-20, 0);
            BlockPos loud = kit.pos(-8, 0);
            for (BlockPos at : new BlockPos[] {quiet, loud}) {
                kit.level.setBlockAndUpdate(at.east(), Blocks.DIRT.defaultBlockState());
                kit.level.waitForEntities(new ChunkPos(at.getX() >> 4, at.getZ() >> 4), 0);
            }
            cow = EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND);
            cow.snapTo(quiet.west(2).getX() + 0.5, kit.y, quiet.getZ() + 0.5, 0, 0);
            kit.level.addFreshEntity(cow);
            float health = cow.getHealth();

            kit.rt.knobs.creeperBlockDamage = false;
            Creeper first = EntityTypes.CREEPER.create(kit.level, EntitySpawnReason.COMMAND);
            first.snapTo(quiet.getX() + 0.5, kit.y, quiet.getZ() + 0.5, 0, 0);
            kit.level.addFreshEntity(first);
            blow(first);
            helper.assertTrue(first.isRemoved(), "The creeper did not blow");
            helper.assertTrue(kit.level.getBlockState(quiet.east()).is(Blocks.DIRT), "A creeper broke a block with creeperBlockDamage off");
            helper.assertTrue(cow.isRemoved() || cow.getHealth() < health, "The creeper's blast did not hurt the cow");

            kit.rt.knobs.creeperBlockDamage = true;
            Creeper second = EntityTypes.CREEPER.create(kit.level, EntitySpawnReason.COMMAND);
            second.snapTo(loud.getX() + 0.5, kit.y, loud.getZ() + 0.5, 0, 0);
            kit.level.addFreshEntity(second);
            blow(second);
            helper.assertTrue(!kit.level.getBlockState(loud.east()).is(Blocks.DIRT), "With creeperBlockDamage on the blast broke nothing, so the check proves nothing");
            helper.succeed();
        } finally {
            kit.rt.knobs.creeperBlockDamage = was;
            if (cow != null) cow.discard();
            kit.close();
        }
    }
}
