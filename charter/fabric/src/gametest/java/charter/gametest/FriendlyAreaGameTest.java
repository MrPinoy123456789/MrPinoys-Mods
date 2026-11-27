package charter.gametest;

import charter.id.ChunkKey;
import charter.mc.Text;
import charter.mc.combat.CombatLog;
import charter.mc.land.BuildAreas;
import charter.mc.land.Crossings;
import charter.mc.land.FriendlyAreas;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.moderation.Freeze;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * Friendly PvP build areas (owner, 2026-11-26: "that way we could have bar fighting in the tavern"; "Every death is saved
 * by default (with the option to switch it off)"). Players fight there, and a death is a knock out: healed, frozen,
 * nothing lost. With the area's save all off only a death another player caused is saved. Outside, nothing changes.
 */
public final class FriendlyAreaGameTest {

    private static void stand(LandKit kit, ServerPlayer p, BlockPos at, double dx) {
        p.teleportTo(at.getX() + 0.5 + dx, kit.y, at.getZ() + 0.5);
        // A test player can't be hurt until its client says it has loaded.
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
    }

    /**
     * A lethal hit, past the damage cooldown the last hit left (no ticks pass between hits here). A heart short first, so
     * a hit that never landed shows as a player not at full health.
     */
    private static void kill(LandKit kit, ServerPlayer p, net.minecraft.world.damagesource.DamageSource source) {
        p.damageCooldownTime = 0;
        p.setHealth(p.getMaxHealth() - 2);
        p.hurtServer(kit.level, source, 1000f);
    }

    private static void release(LandKit kit, ServerPlayer p) {
        Freeze.endHoldForTest(p);
        Freeze.tend(kit.server);
    }

    @GameTest(maxTicks = 100)
    public void aFriendlyAreaSavesItsDeaths(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        var knobs = kit.rt.knobs;
        boolean spawnWas = knobs.spawnRulesEnabled;
        boolean captureWas = knobs.captureEnabled;
        int tagWas = knobs.combatTagSeconds;
        int downWas = knobs.friendlyDownSeconds;
        knobs.spawnRulesEnabled = true;
        knobs.captureEnabled = true;
        knobs.combatTagSeconds = 15;
        String name = "Tavern " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area area = null;
        ServerPlayer a = kit.outsider();
        ServerPlayer b = kit.outsider();
        ServerPlayer outside = kit.outsider();
        BlockPos inside = kit.pos(-8, 0);
        BlockPos pool = null;
        try {
            area = BuildAreas.create(name);
            helper.assertTrue(BuildAreas.add(kit.rt, area, new ChunkKey(Protection.dimension(kit.level), inside.getX() >> 4, inside.getZ() >> 4)),
                    "The area did not take its chunk");
            stand(kit, a, inside, -2);
            stand(kit, b, inside, 1);
            stand(kit, outside, kit.pos(-24, 0), 0);
            var damage = kit.level.damageSources();
            Zombie zombie = EntityTypes.ZOMBIE.create(kit.level, EntitySpawnReason.COMMAND);

            // Off by default, and an old file with no save all reads as saving every death.
            helper.assertTrue(!area.friendly && area.saveAll && FriendlyAreas.at(a) == null, "A new area was friendly");
            helper.assertTrue(new com.google.gson.Gson().fromJson("{\"name\":\"Old\"}", BuildAreas.Area.class).saveAll,
                    "An area saved before the switch does not save every death");
            helper.assertTrue(!b.hurtServer(kit.level, damage.playerAttack(a), 4f), "A player was hurt in a plain build area");

            // Staff switch it on by command; players can fight, and are told on the way in.
            kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack(),
                    "charter admin area friendly \"" + name + "\" on");
            helper.assertTrue(area.friendly && FriendlyAreas.at(a) == area, "The command did not turn Friendly PvP on");
            helper.assertTrue(SpawnRules.attackVerdict(a, b) == null, "A hit was refused in a friendly area");
            helper.assertTrue(b.hurtServer(kit.level, damage.playerAttack(a), 4f) && b.getHealth() < b.getMaxHealth(),
                    "A player was not hurt by another in a friendly area");
            b.setHealth(b.getMaxHealth());
            helper.assertTrue(Crossings.describe(kit.rt, a).equals(Text.get("entry.area_friendly", "name", name)),
                    "The entry line does not say Friendly PvP: " + Crossings.describe(kit.rt, a));
            helper.assertTrue(BuildAreas.row(area).endsWith(Text.get("area.row_friendly")), "The list does not say Friendly PvP: " + BuildAreas.row(area));
            // A kill there is never a down or a capture.
            helper.assertTrue("friendly".equals(charter.mc.combat.Capture.whyNot(a, b)),
                    "A friendly area kill could down: " + charter.mc.combat.Capture.whyNot(a, b));

            // A PvP kill: no death. Healed, frozen, kept everything, and no combat tag on either side.
            b.getInventory().add(new ItemStack(Items.DIAMOND, 3));
            kill(kit, b, damage.playerAttack(a));
            helper.assertTrue(b.isAlive() && !b.isDeadOrDying() && b.getHealth() == b.getMaxHealth(),
                    "A player died in a friendly area, or came back hurt: " + b.getHealth());
            helper.assertTrue(b.getInventory().countItem(Items.DIAMOND) == 3, "The knocked out player lost what they carried");
            helper.assertTrue(kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(inside).inflate(8)).isEmpty(), "Something dropped at the knock out");
            helper.assertTrue(Freeze.heldFor(b) && Freeze.frozen(b), "The knocked out player was not frozen");
            helper.assertTrue(!CombatLog.tagged(a) && !CombatLog.tagged(b), "A fight in a friendly area left a combat tag");
            // While frozen they cannot be hit, nor hit back.
            b.damageCooldownTime = 0;
            helper.assertTrue(!b.hurtServer(kit.level, damage.playerAttack(a), 2f), "A knocked out player was hit");
            helper.assertTrue(!a.hurtServer(kit.level, damage.playerAttack(b), 2f), "A knocked out player could hurt someone");
            release(kit, b);
            helper.assertTrue(!Freeze.heldFor(b) && !Freeze.frozen(b), "The knock out did not end on its clock");

            // Every death is saved by default: a mob, a fall, lava.
            helper.assertTrue(FriendlyAreas.saves(a, damage.mobAttack(zombie)) && FriendlyAreas.saves(a, damage.fall()),
                    "A mob or fall death would not be saved by default");
            kill(kit, a, damage.mobAttack(zombie));
            helper.assertTrue(a.isAlive() && a.getHealth() == a.getMaxHealth() && Freeze.heldFor(a), "A mob death in a friendly area was not saved");
            release(kit, a);
            kill(kit, a, damage.fall());
            helper.assertTrue(a.isAlive() && a.getHealth() == a.getMaxHealth() && Freeze.heldFor(a), "A fall death in a friendly area was not saved");
            release(kit, a);
            pool = a.blockPosition();
            kit.level.setBlockAndUpdate(pool, net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
            kill(kit, a, damage.lava());
            helper.assertTrue(a.isAlive() && a.getHealth() == a.getMaxHealth() && Freeze.heldFor(a)
                            && !kit.level.getFluidState(a.blockPosition()).is(net.minecraft.tags.FluidTags.LAVA),
                    "A player saved from lava was left in it: " + a.position());
            helper.assertTrue(FriendlyAreas.at(a) == area, "A player saved from lava was put out of the area: " + a.position());
            kit.level.setBlockAndUpdate(pool, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            pool = null;
            release(kit, a);
            stand(kit, a, inside, -2);

            // The hold is a knob: 0 lets them straight back up.
            knobs.friendlyDownSeconds = 0;
            kill(kit, a, damage.fall());
            helper.assertTrue(a.isAlive() && a.getHealth() == a.getMaxHealth() && !Freeze.heldFor(a), "A knock out froze with the hold at 0");
            knobs.friendlyDownSeconds = downWas;

            // Save all off: only a death another player caused is saved.
            kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack(),
                    "charter admin area saves \"" + name + "\" players");
            helper.assertTrue(!area.saveAll, "The command did not turn save all off");
            helper.assertTrue(!FriendlyAreas.saves(a, damage.fall()) && !FriendlyAreas.saves(a, damage.mobAttack(zombie))
                    && !FriendlyAreas.saves(a, damage.lava()), "A fall, mob or lava death was saved with save all off");
            helper.assertTrue(FriendlyAreas.saves(a, damage.playerAttack(b)), "A PvP death was not saved with save all off");
            // An execution waits in a friendly area either way, so a recent punch cannot save it.
            helper.assertTrue(FriendlyAreas.noDeath(a), "An execution would run in a friendly area with save all off");
            helper.assertTrue(Crossings.describe(kit.rt, a).equals(Text.get("entry.area_friendly_players", "name", name)),
                    "The entry line did not change with save all off: " + Crossings.describe(kit.rt, a));
            kill(kit, b, damage.playerAttack(a));
            helper.assertTrue(b.isAlive() && b.getHealth() == b.getMaxHealth() && Freeze.heldFor(b), "A PvP kill was not saved with save all off");
            release(kit, b);

            // A Pit fight or a cage duel dies by its own rules.
            b.addTag(charter.mc.duel.Duels.TAG);
            try {
                helper.assertTrue(!FriendlyAreas.saves(b, damage.playerAttack(a)), "A duel death was saved by the friendly area");
            } finally {
                b.removeTag(charter.mc.duel.Duels.TAG);
            }

            // Saved and read back.
            BuildAreas.save(kit.server);
            BuildAreas.load(kit.server);
            area = BuildAreas.named(name).orElse(null);
            helper.assertTrue(area != null && area.friendly && !area.saveAll, "Friendly PvP and save all were not read back from the file");
            area.saveAll = true;

            // Outside the area nothing changes: no save, no friendly rules.
            helper.assertTrue(FriendlyAreas.at(outside) == null && !FriendlyAreas.saves(outside, damage.fall())
                    && !FriendlyAreas.saves(outside, damage.playerAttack(a)) && !FriendlyAreas.noCombat(outside),
                    "A player outside the area is under its rules");

            // Off again: the area is as safe as spawn, and its deaths are plain deaths again.
            area.friendly = false;
            b.damageCooldownTime = 0;
            helper.assertTrue(!FriendlyAreas.saves(a, damage.fall()) && !b.hurtServer(kit.level, damage.playerAttack(a), 4f),
                    "The area kept its friendly rules after they went off");
            helper.succeed();
        } finally {
            if (pool != null) kit.level.setBlockAndUpdate(pool, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            for (ServerPlayer p : java.util.List.of(a, b, outside)) {
                CombatLog.untag(p);
                Freeze.endHoldForTest(p);
            }
            Freeze.tend(kit.server);
            if (area != null) BuildAreas.delete(area);
            BuildAreas.named(name).ifPresent(BuildAreas::delete);
            BuildAreas.save(kit.server);
            knobs.spawnRulesEnabled = spawnWas;
            knobs.captureEnabled = captureWas;
            knobs.combatTagSeconds = tagWas;
            knobs.friendlyDownSeconds = downWas;
            kit.close();
        }
    }
}
