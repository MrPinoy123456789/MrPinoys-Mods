package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.duel.Duels;
import charter.mc.duel.Fights;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Pit's fights (owner, 2026-11-26), told to Charter by scoreboard tags: in spawn land and between kingdom mates with
 * friendly fire off, a tagged pair hurts each other and nobody else gets through; an untagged pair stays blocked; a
 * tagged player counts as duelling for teleports and gates; effects from strangers are refused.
 */
public final class FightTagsGameTest {

    static void tag(ServerPlayer p, ServerPlayer opponent, boolean live) {
        p.addTag(Duels.TAG);
        p.addTag(Duels.TAG_VS + opponent.getUUID());
        if (live) {
            p.addTag(Fights.FIGHT);
            p.addTag(Fights.FIGHT_VS + opponent.getUUID());
        }
    }

    static void untag(ServerPlayer p) {
        for (String t : java.util.List.copyOf(p.entityTags())) {
            if (t.startsWith("charter.duel") || t.startsWith("charter.fight")) p.removeTag(t);
        }
    }

    @GameTest(maxTicks = 100, environment = "charter-gametest:fight_tags")
    public void aTaggedPairFightsThroughSpawnAndNobodyElseDoes(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        ServerPlayer staff = kit.faction("FightSpawn");
        kit.keep(staff);
        var spawnOrg = rt.state.org(rt.state.root(kit.orgOf(staff))).orElseThrow();
        boolean rulesWas = rt.knobs.spawnRulesEnabled;
        boolean fireWas = rt.knobs.kingdomFriendlyFire;
        BlockPos mid = kit.nexusPos();
        ServerPlayer red = kit.faction("FightReds");
        ServerPlayer blue = kit.outsider();
        ServerPlayer third = kit.outsider();
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        for (ServerPlayer p : new ServerPlayer[] {red, blue, third}) {
            p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            p.resetLastActionTime();
            p.teleportTo(mid.getX() + 1.5, kit.y, mid.getZ() + 0.5);
        }
        spawnOrg.adminKingdom = true;
        rt.knobs.spawnRulesEnabled = true;
        rt.knobs.kingdomFriendlyFire = false;
        charter.mc.land.SpawnRules.refresh();
        try {
            var damage = ServerLivingEntityEvents.ALLOW_DAMAGE.invoker();
            helper.assertTrue(charter.mc.land.SpawnRules.inSpawn(kit.level, mid.offset(1, 1, 0)), "The test spot is not spawn land");
            helper.assertFalse(damage.allowDamage(blue, kit.level.damageSources().playerAttack(red), 2f), "An untagged pair hurt each other in spawn");
            tag(red, blue, false);
            tag(blue, red, false);
            helper.assertFalse(damage.allowDamage(blue, kit.level.damageSources().playerAttack(red), 2f), "A pair in the count hurt each other");
            helper.assertTrue(Duels.inDuel(red) && Duels.inDuel(blue), "A tagged player did not count as duelling");
            helper.assertTrue(Fights.refusesEffect(blue, third), "A stranger's effect on a tagged fighter was let through");
            helper.assertFalse(Fights.refusesEffect(blue, red), "The opponent's effect was refused");
            helper.assertTrue(Fights.pullRefused(blue, third), "A stranger could reel a tagged fighter");
            tag(red, blue, true);
            tag(blue, red, true);
            helper.assertTrue(damage.allowDamage(blue, kit.level.damageSources().playerAttack(red), 2f), "A live tagged pair could not hurt each other in spawn");
            helper.assertTrue(Duels.armed(red), "A live fighter could not use a bow in spawn");
            helper.assertFalse(damage.allowDamage(blue, kit.level.damageSources().playerAttack(third), 2f), "A stranger hurt a fighter in spawn");
            // One sided tags are not a pair.
            untag(blue);
            helper.assertFalse(damage.allowDamage(blue, kit.level.damageSources().playerAttack(red), 2f), "A one sided tag let a hit through");
            helper.assertTrue(Fights.cannotFight(blue) == null, "A fit player was refused a fight");
            untag(red);
            helper.assertFalse(Duels.inDuel(red), "An untagged player still counted as duelling");
        } finally {
            untag(red);
            untag(blue);
            spawnOrg.adminKingdom = false;
            rt.knobs.spawnRulesEnabled = rulesWas;
            rt.knobs.kingdomFriendlyFire = fireWas;
            charter.mc.land.SpawnRules.refresh();
            kit.close();
        }
        helper.succeed();
    }
}
