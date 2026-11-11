package foundry.gametest;

import foundry.mc.Goggles;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Safety Goggles (2026-11-11): worn in the helmet slot by anyone, they point at lava; race looks sit on them. */
public final class GogglesGameTest {
    private static ItemStack goggles() {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(Goggles.ID)));
    }

    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        return p;
    }

    /** The goggles go in the helmet slot and are drawn with their own equipment asset. */
    @GameTest(maxTicks = 20)
    public void theGogglesAreAHelmet(GameTestHelper helper) {
        var eq = goggles().get(DataComponents.EQUIPPABLE);
        helper.assertTrue(eq != null && eq.slot() == EquipmentSlot.HEAD, "the goggles do not go in the helmet slot");
        helper.assertTrue(eq.assetId().isPresent() && eq.assetId().get().identifier().toString().equals(Goggles.ASSET),
                "the goggles are not drawn with their own asset: " + eq.assetId());
        helper.succeed();
    }

    /** Worn, they find lava 5 blocks off; lava right beside the wearer is left out; not worn, nothing. */
    @GameTest(maxTicks = 20)
    public void theGogglesPointAtLava(GameTestHelper helper) {
        var p = player(helper, 1.5, 1.5);
        var lava = new BlockPos(6, 2, 1);
        helper.setBlock(lava, Blocks.LAVA);
        helper.assertFalse(Goggles.wears(p), "a bare head wears the goggles");
        p.setItemSlot(EquipmentSlot.HEAD, goggles());
        helper.assertTrue(Goggles.wears(p), "the goggles are not worn");
        var found = Goggles.look(p);
        helper.assertTrue(helper.absolutePos(lava).equals(found), "the goggles did not find the lava: " + found);
        helper.setBlock(lava, Blocks.AIR);
        helper.setBlock(new BlockPos(2, 2, 1), Blocks.LAVA);   // one block from the wearer
        helper.assertTrue(Goggles.look(p) == null, "lava right beside the wearer was pointed at");
        helper.setBlock(new BlockPos(2, 2, 1), Blocks.AIR);
        helper.succeed();
    }

    /** A race look that sits on a helmet sits on the goggles: the look on the goggles' own shell. */
    @GameTest(maxTicks = 20)
    public void raceLooksSitOnTheGoggles(GameTestHelper helper) {
        var circlet = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:antler_circlet")));
        var shown = foundry.mc.HeadVisual.combine(goggles(), circlet);
        helper.assertTrue(shown != null && String.valueOf(shown.get(DataComponents.ITEM_MODEL)).equals("kingdoms:antler_circlet_on_safety_goggles"),
                "the antlers do not sit on the goggles: " + (shown == null ? null : shown.get(DataComponents.ITEM_MODEL)));
        helper.assertTrue(foundry.mc.HeadVisual.isMarked(shown), "the served copy is not marked");
        // a race skin sits on the goggles too (the Shel'dorian's Harvest Moon hat, and every older skin)
        for (String skin : new String[] {"sheldorian_hat_harvest", "antler_circlet_autumn", "dwarf_beard_frost", "merfolk_fins_dusk", "goblin_ears_redcap"}) {
            var look = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:" + skin)));
            var on = foundry.mc.HeadVisual.combine(goggles(), look);
            helper.assertTrue(on != null && String.valueOf(on.get(DataComponents.ITEM_MODEL)).equals("kingdoms:" + skin + "_on_safety_goggles"),
                    skin + " does not sit on the goggles");
        }
        helper.succeed();
    }
}
