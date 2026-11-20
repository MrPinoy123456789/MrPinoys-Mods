package charter.gametest;

import charter.id.ChunkKey;
import charter.mc.Text;
import charter.mc.land.BuildAreas;
import charter.mc.land.Crossings;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.season.JuggernautWorld;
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

/**
 * Owner, 2026-11-19, for the war arena inside the build area "Arena": "A small Charter change so PvP is allowed, also
 * placing blocks is allowed (we can always roll griefing back anyways) have this toggleable in game". With an area's PvP
 * switch on, players in it fight as in the wild; everything else (mobs, blocks, the border) stays as in spawn, and a
 * Juggernaut round may start there.
 */
public final class AreaPvpGameTest {

    private static ChunkKey chunk(LandKit kit, BlockPos pos) {
        return new ChunkKey(Protection.dimension(kit.level), pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void stand(LandKit kit, ServerPlayer p, BlockPos at, double dx) {
        p.teleportTo(at.getX() + 0.5 + dx, kit.y, at.getZ() + 0.5);
        // A test player can't be hurt until its client says it has loaded.
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
    }

    @GameTest(maxTicks = 100)
    public void aBuildAreaWithPvpOnLetsPlayersFightThere(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        kit.rt.knobs.spawnRulesEnabled = true;
        String name = "Ring " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area area = null;
        try {
            ServerPlayer lord = kit.faction("Pvp");
            kit.keep(lord);
            BlockPos inside = kit.pos(-8, 0);
            BlockPos wild = kit.pos(-24, 0);
            area = BuildAreas.create(name);
            helper.assertTrue(BuildAreas.add(kit.rt, area, chunk(kit, inside)), "The area did not take its chunk");

            ServerPlayer a = kit.faction("PvpA");
            ServerPlayer b = kit.faction("PvpB");
            ServerPlayer c = kit.faction("PvpC");
            ServerPlayer outside = kit.faction("PvpD");
            stand(kit, a, inside, -2);
            stand(kit, b, inside, 0);
            stand(kit, c, inside, 2);
            stand(kit, outside, wild, 0);
            var damage = kit.level.damageSources();

            // Off by default: the area is as safe as spawn, and Juggernaut refuses it.
            helper.assertTrue(!area.pvp && !b.hurtServer(kit.level, damage.playerAttack(a), 4f), "PvP was on in a new area");
            helper.assertTrue(Text.get("juggernaut.admin.build_area").equals(JuggernautWorld.startRefusal(kit.rt, a, kit.level, inside)),
                    "Juggernaut started in an area with PvP off");

            // On: hits, bows and the fight's own falls land.
            area.pvp = true;
            helper.assertTrue(SpawnRules.attackVerdict(a, b) == null, "A hit was refused with PvP on");
            helper.assertTrue(b.hurtServer(kit.level, damage.playerAttack(a), 4f) && b.getHealth() < b.getMaxHealth(),
                    "A player was not hurt by another with PvP on");
            a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            helper.assertTrue(SpawnRules.useItemVerdict(a, InteractionHand.MAIN_HAND) == null, "A bow was refused with PvP on");
            a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertTrue(a.hurtServer(kit.level, damage.fall(), 6f), "A fall did not hurt with PvP on");

            // Someone outside still can't hit in, and mobs and blocks keep their rules.
            helper.assertTrue(!c.hurtServer(kit.level, damage.playerAttack(outside), 4f) && c.getHealth() == c.getMaxHealth(),
                    "A player outside hurt one inside");
            Cow cow = EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND);
            cow.snapTo(inside.getX() + 0.5, kit.y, inside.getZ() + 2.5);
            kit.level.addFreshEntity(cow);
            helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(c, kit.level, InteractionHand.MAIN_HAND, cow, null)
                    == InteractionResult.FAIL, "A cow could be hit with PvP on");
            cow.discard();
            helper.assertTrue(Protection.mayAct(c, kit.level, inside.above(2)), "Building stopped with PvP on");

            // Players are told, in the list and on the way in; Juggernaut may start here now.
            helper.assertTrue(Crossings.describe(kit.rt, c).equals(Text.get("entry.area_pvp", "name", name)),
                    "The entry line does not say PvP: " + Crossings.describe(kit.rt, c));
            helper.assertTrue(BuildAreas.row(area).endsWith(Text.get("area.row_pvp")), "The list does not say PvP: " + BuildAreas.row(area));
            helper.assertTrue(JuggernautWorld.startRefusal(kit.rt, a, kit.level, inside) == null, "Juggernaut refused an area with PvP on");

            // Gear is kept on death by default; the drops switch makes it fall as in the wild.
            helper.assertTrue(SpawnRules.keepsDeathLoot(c), "Gear was not kept in the area by default");
            area.drops = true;
            helper.assertTrue(!SpawnRules.keepsDeathLoot(c) && BuildAreas.row(area).endsWith(Text.get("area.row_drops")),
                    "Gear was kept with drops on");

            // Saved and read back.
            BuildAreas.save(kit.server);
            BuildAreas.load(kit.server);
            area = BuildAreas.named(name).orElse(null);
            helper.assertTrue(area != null && area.pvp && area.drops, "PvP and drops were not read back from the file");
            area.drops = false;

            // Off again: safe again.
            area.pvp = false;
            helper.assertTrue(!c.hurtServer(kit.level, damage.playerAttack(b), 4f) && c.getHealth() == c.getMaxHealth(),
                    "A player was hurt after PvP went off");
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
