package foundry.gametest;

import foundry.mc.MechanicHost;
import foundry.mc.StoneAlly;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Axe of Dwarven Lords (owner, 2026-11-17; plan section 9): admin only, any race, 11 at 1.0, never wears, kept on
 * death. Hurl throws it and it flies back; Call the Stone, only while Hurl recharges, raises a stone ally that fights
 * mobs and never a player, drops nothing, one at a time, and goes at its time, past its leash and on logout. While held:
 * no poison, night vision below ground, one more heart, and a non Dwarf grows the beard.
 */
public final class LordsAxeGameTest {
    static final String ID = "kingdoms:axe_of_dwarven_lords";

    @SuppressWarnings("removal")
    static ServerPlayer player(GameTestHelper helper, double x, double z, String... races) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        for (String race : races) TestPerms.grant(p, race);
        return p;
    }

    static ItemStack axe() {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(ID)));
    }

    private static Mob still(GameTestHelper helper, net.minecraft.world.entity.EntityType<? extends Mob> type, double x, double z) {
        Mob m = (Mob) helper.spawn(type, new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    /** It is had only from staff: no recipe makes it; any race may use it; it never wears and stays on death. */
    @GameTest(maxTicks = 20)
    public void itIsAnAdminItemForAnyone(GameTestHelper helper) {
        var set = foundry.mc.FoundryMod.loaded();
        var def = set.items().get(foundry.core.Ident.parse(ID));
        helper.assertTrue(def != null && !def.locked() && def.keepOnDeath(), "the axe is any race and kept on death");
        helper.assertTrue(set.recipes().values().stream().noneMatch(r -> r.result().toString().equals(ID)), "a recipe makes the axe");
        var stack = axe();
        helper.assertFalse(stack.isDamageableItem(), "the axe wears");
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(InteractionHand.MAIN_HAND, stack);
        RaceArmsGameTest.ready(human);
        helper.assertTrue(Math.abs(human.getAttributeValue(Attributes.ATTACK_DAMAGE) - 11) < 1e-6, "11 a hit");
        helper.assertTrue(Math.abs(human.getAttributeValue(Attributes.MAX_HEALTH) - 22) < 1e-6,
                "one more heart while held: " + human.getAttributeValue(Attributes.MAX_HEALTH));
        helper.succeed();
    }

    /** Hurl hits for 10 and flies back for 3; Call the Stone answers only while Hurl recharges. */
    @GameTest(maxTicks = 20)
    public void hurlThenCallTheStone(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        human.setItemInHand(InteractionHand.MAIN_HAND, axe());
        Mob golem = still(helper, EntityTypes.IRON_GOLEM, 1.5, 5.5);
        try {
            helper.assertFalse(MechanicHost.fireNamed("Call the Stone", human), "the call answered with Hurl ready");
            helper.assertTrue(MechanicHost.fireNamed("Hurl", human), "Hurl throws");
            float before = golem.getHealth();
            MechanicHost.strike("lords_out", human, golem);
            helper.assertTrue(Math.abs(before - golem.getHealth() - 10f) < 0.01f, "the throw hits for 10, took " + (before - golem.getHealth()));
            golem.damageCooldownTime = 0;
            before = golem.getHealth();
            MechanicHost.strike("lords_back", human, golem);
            helper.assertTrue(Math.abs(before - golem.getHealth() - 3f) < 0.01f, "the return hits for 3");
            helper.assertTrue(MechanicHost.fireNamed("Call the Stone", human), "the call answers while Hurl recharges");
            var ally = StoneAlly.of(human.getUUID());
            helper.assertTrue(ally != null && ally.isAlive() && ally.entityTags().contains(StoneAlly.TAG)
                    && ally.getCustomName().getString().contains(human.getName().getString()), "a named stone ally stands up");
        } finally {
            StoneAlly.dismiss(human.getUUID());
        }
        helper.succeed();
    }

    /** The ally never hurts a player, a Shel'dorian included, and drops its target if it ever picks one; it hurts mobs. */
    @GameTest(maxTicks = 20)
    public void theAllyNeverHurtsAPlayer(GameTestHelper helper) {
        var owner = player(helper, 1.5, 1.5, "race:azrak");
        var other = player(helper, 3.5, 1.5, "race:aurelia");
        Mob zombie = still(helper, EntityTypes.ZOMBIE, 5.5, 1.5);
        var level = helper.getLevel();
        var ally = StoneAlly.call(owner, 200, 32);
        try {
            helper.assertFalse(other.hurtServer(level, level.damageSources().mobAttack(ally), 6f), "the ally hurt a player");
            helper.assertFalse(owner.hurtServer(level, level.damageSources().mobAttack(ally), 6f), "the ally hurt its bearer");
            helper.assertTrue(zombie.hurtServer(level, level.damageSources().mobAttack(ally), 6f), "the ally cannot hurt a mob");
            ally.setTarget(other);
            helper.runAfterDelay(1, () -> {
                helper.assertFalse(ally.getTarget() instanceof net.minecraft.world.entity.player.Player, "the ally kept a player as its target");
                StoneAlly.dismiss(owner.getUUID());
                helper.succeed();
            });
        } catch (RuntimeException e) {
            StoneAlly.dismiss(owner.getUUID());
            throw e;
        }
    }

    /** One at a time; it goes at its time, past its leash and when its bearer leaves; a killing blow leaves no drop. */
    @GameTest(maxTicks = 60)
    public void theAllyGoesAndDropsNothing(GameTestHelper helper) {
        var owner = player(helper, 1.5, 1.5, "race:azrak");
        var level = helper.getLevel();
        var first = StoneAlly.call(owner, 400, 32);
        var second = StoneAlly.call(owner, 400, 32);
        helper.assertTrue(first.isRemoved() && !second.isRemoved(), "a second call keeps two allies");
        // a killing blow crumbles it: no iron, no poppy
        second.hurtServer(level, level.damageSources().genericKill(), 1000f);
        helper.assertTrue(second.isRemoved(), "a killing blow left the ally standing");
        var short_ = StoneAlly.call(owner, 10, 32);
        var leashed = new net.minecraft.world.entity.animal.golem.IronGolem[1];
        helper.runAfterDelay(14, () -> {
            helper.assertTrue(short_.isRemoved(), "the ally outstayed its time");
            leashed[0] = StoneAlly.call(owner, 400, 32);
            var far = owner.position().add(40, 0, 0);
            owner.snapTo(far.x, far.y, far.z, 0f, 0f);
        });
        helper.runAfterDelay(18, () -> {
            helper.assertTrue(leashed[0].isRemoved(), "the ally stayed past its 32 block leash");
            owner.snapTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)).x, helper.absoluteVec(new Vec3(1.5, 2, 1.5)).y,
                    helper.absoluteVec(new Vec3(1.5, 2, 1.5)).z, 0f, 0f);
            var left = StoneAlly.call(owner, 400, 32);
            StoneAlly.dismiss(owner.getUUID());
            helper.assertTrue(left.isRemoved(), "the ally stayed when its bearer left");
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(48));
            helper.assertTrue(drops.isEmpty(), "the ally dropped " + drops);
            helper.succeed();
        });
    }

    /**
     * Main hand only (owner, 2026-11-18): from the off hand the Knuckles' Guard, Hurl and Call the Stone do nothing, and
     * the right click passes, so the other hand's use still works. From the main hand they work.
     */
    @GameTest(maxTicks = 20)
    public void thePowersFireFromTheMainHandOnly(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = player(helper, 1.5, 1.5, "race:aurelia");
        var knuckles = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:rune_knuckles")));
        p.setItemInHand(InteractionHand.OFF_HAND, knuckles);
        var r = knuckles.getItem().use(level, p, InteractionHand.OFF_HAND);
        helper.assertFalse(r.consumesAction() || p.isUsingItem(), "the off hand Knuckles took the use: " + r);
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        p.setItemInHand(InteractionHand.MAIN_HAND, knuckles);
        helper.assertTrue(MechanicHost.fireNamed("Guard", p), "the off hand right click spent the Guard's recharge");

        var q = player(helper, 3.5, 1.5, "race:aurelia");
        var lords = axe();
        q.setItemInHand(InteractionHand.OFF_HAND, lords);
        for (int i = 0; i < 2; i++) {
            var used = lords.getItem().use(level, q, InteractionHand.OFF_HAND);
            helper.assertFalse(used.consumesAction(), "the off hand axe took the use: " + used);
        }
        helper.assertValueEqual(foundry.mc.Bolts.liveFor(q.getUUID()), 0, "the off hand axe was hurled");
        helper.assertTrue(StoneAlly.of(q.getUUID()) == null, "the off hand axe called the stone");
        q.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        q.setItemInHand(InteractionHand.MAIN_HAND, lords);
        helper.assertTrue(MechanicHost.fireNamed("Hurl", q), "Hurl from the main hand");
        helper.assertTrue(MechanicHost.fireNamed("Call the Stone", q), "Call the Stone from the main hand");
        StoneAlly.dismiss(q.getUUID());
        helper.succeed();
    }

    /**
     * Through a portal a mob is rebuilt as a new entity with the same uuid and tags (owner, 2026-11-18, review fix 2). The
     * copy crumbles as it loads, the bearer has no ally, and the recharge still holds a new call back.
     */
    @GameTest(maxTicks = 20)
    public void theAllyCrumblesWhenItChangesWorld(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = player(helper, 1.5, 1.5, "race:azrak");
        owner.setItemInHand(InteractionHand.MAIN_HAND, axe());
        helper.assertTrue(MechanicHost.fireNamed("Hurl", owner), "Hurl throws");
        helper.assertTrue(MechanicHost.fireNamed("Call the Stone", owner), "the call answers");
        var ally = StoneAlly.of(owner.getUUID());
        helper.assertTrue(ally != null, "an ally stands up");
        // what a portal does: a new golem from the old one's data, the old one removed, the new one added
        var copy = net.minecraft.world.entity.EntityTypes.IRON_GOLEM.create(level, net.minecraft.world.entity.EntitySpawnReason.DIMENSION_TRAVEL);
        copy.restoreFrom(ally);
        copy.snapTo(ally.getX(), ally.getY(), ally.getZ(), 0f, 0f);
        ally.remove(net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION);
        level.addDuringTeleport(copy);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(copy.isRemoved(), "the copy through the portal still stands");
            helper.assertTrue(StoneAlly.of(owner.getUUID()) == null, "the bearer still has an ally");
            helper.assertFalse(MechanicHost.fireNamed("Call the Stone", owner), "a new ally was called before the recharge");
            helper.succeed();
        });
    }

    /** While held: poison clears; night vision only below ground; a non Dwarf shows the beard, a Dwarf has their own. */
    @GameTest(maxTicks = 40)
    public void theBlessingsAndTheBeard(GameTestHelper helper) {
        var human = player(helper, 1.5, 1.5, "race:aurelia");
        var plain = player(helper, 5.5, 1.5, "race:aurelia");
        human.setItemInHand(InteractionHand.MAIN_HAND, axe());
        human.addEffect(new MobEffectInstance(MobEffects.POISON, 200));
        MechanicHost.held(human);
        helper.assertFalse(human.hasEffect(MobEffects.POISON), "poison stays on the bearer");
        // night vision follows the underground condition (the test arena's own ceiling may count as ground above)
        helper.assertValueEqual(human.hasEffect(MobEffects.NIGHT_VISION), MechanicHost.underground(human), "night vision only below ground");
        // a roof 6 blocks up: below ground now
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) helper.setBlock(new BlockPos(x, 9, z), Blocks.STONE);
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(MechanicHost.underground(human), "6 blocks of stone overhead is not below ground");
            MechanicHost.held(human);
            helper.assertTrue(human.hasEffect(MobEffects.NIGHT_VISION), "no night vision below ground");
            foundry.mc.WornDisplays.refresh(human);
            foundry.mc.WornDisplays.refresh(plain);
            helper.assertTrue(foundry.mc.WornDisplays.itemsShownFor(human.getUUID()).contains("kingdoms:dwarf_beard"),
                    "a Human holding the axe has no beard: " + foundry.mc.WornDisplays.itemsShownFor(human.getUUID()));
            helper.assertFalse(foundry.mc.WornDisplays.itemsShownFor(plain.getUUID()).contains("kingdoms:dwarf_beard"),
                    "a Human not holding it has a beard");
            human.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            foundry.mc.WornDisplays.refresh(human);
            helper.assertFalse(foundry.mc.WornDisplays.itemsShownFor(human.getUUID()).contains("kingdoms:dwarf_beard"),
                    "the beard stayed after putting the axe away");
            helper.succeed();
        });
    }
}
