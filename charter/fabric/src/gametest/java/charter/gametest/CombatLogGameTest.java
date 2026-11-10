package charter.gametest;

import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Teleports;
import charter.mc.combat.CombatLog;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;

/**
 * Combat logging (owner, 2026-11-10): a hit between players tags both and blocks teleports; a tagged logout leaves a
 * body; a killed body drops the items and the player dies on the next login; a body left alone gives everything back;
 * where a death keeps the items, the body drops nothing. Gametests cannot disconnect a mock player cleanly, so the body
 * is left through {@link CombatLog#spawnBody} and the login through {@link CombatLog#takeBodyBack} and {@link CombatLog#settle}.
 */
public final class CombatLogGameTest {

    /** A survival player on the kit's neutral ground, as the land tests make their outsiders. */
    private static ServerPlayer fighter(GameTestHelper helper, LandKit kit, int dx) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(kit.border - 6 - dx, kit.y, kit.zc);
        return player;
    }

    private static int diamondsNear(ServerLevel level, ServerPlayer near) {
        int n = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(near.blockPosition()).inflate(4))) {
            if (e.getItem().is(Items.DIAMOND)) n += e.getItem().getCount();
        }
        return n;
    }

    private static int diamonds(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (p.getInventory().getItem(i).is(Items.DIAMOND)) n += p.getInventory().getItem(i).getCount();
        }
        return n;
    }

    @GameTest(maxTicks = 100)
    public void aHitTagsBothAndBlocksTeleports(GameTestHelper helper) {
        var knobs = CharterServer.runtime().knobs;
        int was = knobs.combatTagSeconds;
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer a = fighter(helper, kit, 0);
            ServerPlayer b = fighter(helper, kit, 2);
            knobs.combatTagSeconds = 0;
            CombatLog.tag(a);
            helper.assertTrue(!CombatLog.tagged(a), "A tag was set with combat logging off");

            knobs.combatTagSeconds = 15;
            net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.invoker()
                    .afterDamage(a, kit.level.damageSources().playerAttack(b), 1.0F, 1.0F, false);
            helper.assertTrue(CombatLog.tagged(a) && CombatLog.tagged(b), "A hit between players did not tag both");
            helper.assertTrue(CombatLog.secondsLeft(a) == 15, "The tag is not 15 seconds: " + CombatLog.secondsLeft(a));
            helper.assertTrue(Text.get("teleport.in_combat").equals(Teleports.start(a, Teleports.Kind.HOME)),
                    "A tagged player was not refused /home");
            CombatLog.untag(a);
            CombatLog.untag(b);
            helper.assertTrue(!Text.get("teleport.in_combat").equals(Teleports.start(a, Teleports.Kind.HOME)),
                    "An untagged player was still refused as in combat");
            helper.succeed();
        } finally {
            knobs.combatTagSeconds = was;
        }
    }

    @GameTest(maxTicks = 100)
    public void aKilledBodyDropsTheItemsAndThePlayerDiesOnLogin(GameTestHelper helper) {
        var knobs = CharterServer.runtime().knobs;
        int was = knobs.combatTagSeconds;
        knobs.combatTagSeconds = 15;
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer logger = fighter(helper, kit, 0);
            ServerPlayer killer = fighter(helper, kit, 2);
            logger.getInventory().add(new ItemStack(Items.DIAMOND, 7));
            Mannequin body = CombatLog.spawnBody(logger, false);
            helper.assertTrue(body != null && CombatLog.isBody(body) && CombatLog.bodyOf(logger.getUUID()) == body, "No body was left");
            helper.assertTrue(!body.isRemoved() && body.isAlive(), "The body was removed as it entered the world");
            helper.assertTrue(body.blockPosition().equals(logger.blockPosition()), "The body is not where the player stood: " + body.blockPosition());
            helper.assertTrue(net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.invoker()
                    .allowDamage(body, kit.level.damageSources().playerAttack(killer), 4.0F), "A rule refused a hit on the body");
            helper.assertTrue(diamonds(logger) == 7, "Leaving a body took the player's own items");

            body.hurtServer(kit.level, kit.level.damageSources().playerAttack(killer), 1000.0F);
            helper.assertTrue(!body.isAlive(), "The body did not die");
            helper.assertTrue(diamondsNear(kit.level, logger) == 7, "The body did not drop the 7 diamonds: " + diamondsNear(kit.level, logger));
            CombatLog.Debt debt = CombatLog.debtOf(logger.getUUID());
            helper.assertTrue(debt != null && debt.dropped() && killer.getUUID().toString().equals(debt.killer()),
                    "The death is not owed, or not to the killer: " + debt);

            helper.assertTrue(CombatLog.settle(logger), "The login did not settle the death");
            helper.assertTrue(!logger.isAlive(), "The player is alive after their body was killed");
            helper.assertTrue(diamonds(logger) == 0, "The player kept the diamonds their body dropped");
            helper.assertTrue(CombatLog.debtOf(logger.getUUID()) == null, "The death is still owed after the login");
            for (ItemEntity e : kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(logger.blockPosition()).inflate(4))) e.discard();
            helper.succeed();
        } finally {
            knobs.combatTagSeconds = was;
        }
    }

    @GameTest(maxTicks = 100)
    public void aBodyLeftAloneGivesItAllBackAndKeepsItsHealth(GameTestHelper helper) {
        var knobs = CharterServer.runtime().knobs;
        int was = knobs.combatTagSeconds;
        knobs.combatTagSeconds = 15;
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer logger = fighter(helper, kit, 0);
            ServerPlayer hitter = fighter(helper, kit, 2);
            logger.getInventory().add(new ItemStack(Items.DIAMOND, 3));
            Mannequin body = CombatLog.spawnBody(logger, false);
            var src = kit.level.damageSources().playerAttack(hitter);
            boolean allowed = net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(body, src, 4.0F);
            boolean landed = body.hurtServer(kit.level, src, 4.0F);
            float left = body.getHealth();
            helper.assertTrue(left < 20.0F && body.isAlive(), "The test's hit did not land on the body: health " + left + ", hurt " + landed
                    + ", allowed " + allowed + ", max " + body.getMaxHealth() + ", armour " + body.getArmorValue()
                    + ", absorption " + body.getAbsorptionAmount() + ", invulnerable " + body.isInvulnerable());

            helper.assertTrue(CombatLog.takeBodyBack(logger), "Logging back in did not take the body's place");
            helper.assertTrue(body.isRemoved(), "The body is still standing after the player came back");
            helper.assertTrue(Math.abs(logger.getHealth() - left) < 0.01F, "The player did not take the body's health: " + logger.getHealth());
            helper.assertTrue(diamonds(logger) == 3, "The player lost items to a body nobody killed");
            helper.assertTrue(CombatLog.tagged(logger), "Coming back early did not start the tag again");
            helper.assertTrue(CombatLog.debtOf(logger.getUUID()) == null, "A body nobody killed left a death owed");
            CombatLog.untag(logger);
            CombatLog.untag(hitter);
            helper.succeed();
        } finally {
            knobs.combatTagSeconds = was;
        }
    }

    @GameTest(maxTicks = 100)
    public void whereADeathKeepsTheItemsTheBodyDropsNothing(GameTestHelper helper) {
        var knobs = CharterServer.runtime().knobs;
        int was = knobs.combatTagSeconds;
        knobs.combatTagSeconds = 15;
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer logger = fighter(helper, kit, 0);
            ServerPlayer killer = fighter(helper, kit, 2);
            logger.getInventory().add(new ItemStack(Items.DIAMOND, 5));
            // As spawn, a keep inventory race or the game rule would say; the shared world's rule is not touched.
            Mannequin body = CombatLog.spawnBody(logger, true);
            body.hurtServer(kit.level, kit.level.damageSources().playerAttack(killer), 1000.0F);
            helper.assertTrue(diamondsNear(kit.level, logger) == 0, "A body on keep inventory ground dropped items");
            CombatLog.Debt debt = CombatLog.debtOf(logger.getUUID());
            helper.assertTrue(debt != null && !debt.dropped(), "The death was not owed, or was marked as dropped: " + debt);
            CombatLog.settle(logger);
            // Charter clears nothing here; the death itself keeps or drops them as the ground says (the test world drops).
            int kept = diamonds(logger) + diamondsNear(kit.level, logger);
            helper.assertTrue(kept == 5, "Keep inventory ground had items taken by the login death: " + kept + " of 5 left");
            for (ItemEntity e : kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(logger.blockPosition()).inflate(4))) e.discard();
            helper.succeed();
        } finally {
            knobs.combatTagSeconds = was;
        }
    }
}
