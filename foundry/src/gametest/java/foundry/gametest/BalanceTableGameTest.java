package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * The balance table for the Quake Maul and the Arquebus (owner, 2026-11-13), measured, not summed: every blow lands on
 * three still targets, one in full Protection IV netherite, one in unenchanted iron and one bare, and what each took is
 * logged as a line starting "BALANCE". No maul blow and no shot one shots the netherite target.
 */
public final class BalanceTableGameTest {

    private static Mob target(GameTestHelper helper, double x, double z, String armour) {
        Mob t = RaceArmsGameTest.still(helper, EntityTypes.PIGLIN, x, 2, z);
        t.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        t.setHealth(100);
        Item[] set = switch (armour) {
            case "netherite" -> new Item[] {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
            case "iron" -> new Item[] {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};
            default -> null;
        };
        if (set != null) {
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) {
                ItemStack piece = new ItemStack(set[i]);
                if (armour.equals("netherite")) RaceArmsGameTest.enchant(helper, piece, Enchantments.PROTECTION, 4);
                t.setItemSlot(slots[i], piece);
            }
        }
        RaceArmsGameTest.ready(t);
        return t;
    }

    private static ServerPlayer holder(GameTestHelper helper, double x, String item, String race) {
        var p = RaceArmsGameTest.player(helper, x, 2, 1.5, null);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceArmsGameTest.item(item)));
        TestPerms.grant(p, race);
        foundry.mc.RaceTraitsRuntime.assignNode(p, race);
        return p;
    }

    private interface Blow {
        void land(ServerPlayer p, LivingEntity target);
    }

    private static float took(LivingEntity target, Runnable blow) {
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        blow.run();
        float did = before - target.getHealth();
        target.setHealth(100);
        return did;
    }

    /** One row: the blow against the netherite, iron and bare targets. */
    private static float[] row(GameTestHelper helper, ServerPlayer p, Mob[] targets, Blow blow) {
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            Mob t = targets[i];
            out[i] = took(t, () -> {
                RaceArmsGameTest.ready(p);
                blow.land(p, t);
            });
        }
        return out;
    }

    private static void log(String what, float[] hit, double per10) {
        foundry.mc.FoundryMod.LOG.info(String.format(java.util.Locale.ROOT,
                "BALANCE %-34s | netherite %5.2f (%3.0f) | iron %5.2f (%3.0f) | bare %5.2f (%3.0f)",
                what, hit[0], hit[0] * per10, hit[1], hit[1] * per10, hit[2], hit[2] * per10));
    }

    private static void enchant(GameTestHelper helper, ServerPlayer p, Object... levels) {
        for (int i = 0; i < levels.length; i += 2) {
            p.getMainHandItem().enchant(helper.getLevel().registryAccess().lookupOrThrow(
                    net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(
                    (net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment>) levels[i]), (Integer) levels[i + 1]);
        }
    }

    /** The Slam's blow as MechanicHost.shockwave lands it: a player attack of 10 plus Density, with the maul in hand. */
    private static void slam(GameTestHelper helper, ServerPlayer p, LivingEntity e) {
        var level = helper.getLevel();
        var source = level.damageSources().playerAttack(p);
        int density = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .get(Enchantments.DENSITY).map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, p.getMainHandItem())).orElse(0);
        float total = EnchantmentHelper.modifyDamage(level, p.getMainHandItem(), e, source, 10f + density);
        e.hurtServer(level, source, total);
    }

    @SuppressWarnings("unchecked")
    @GameTest(maxTicks = 40)
    public void theMaulAndTheGunMeasured(GameTestHelper helper) {
        Mob[] targets = {target(helper, 1.5, 5.5, "netherite"), target(helper, 3.5, 5.5, "iron"), target(helper, 5.5, 5.5, "bare")};
        // the maul: 8 swings and 0.7 of a Slam in 10 s
        String[][] maulCases = {{"plain"}, {"Breach IV"}, {"Density V"}, {"both"}};
        int x = 0;
        for (String[] c : maulCases) {
            var p = holder(helper, 0.5 + x++, "kingdoms:quake_maul", "race:azrak");
            if (c[0].equals("Breach IV") || c[0].equals("both")) enchant(helper, p, Enchantments.BREACH, 4);
            if (c[0].equals("Density V") || c[0].equals("both")) enchant(helper, p, Enchantments.DENSITY, 5);
            float[] swing = row(helper, p, targets, (pl, t) -> pl.attack(t));
            float[] slamHit = row(helper, p, targets, (pl, t) -> slam(helper, pl, t));
            float[] tenSeconds = new float[3];
            for (int i = 0; i < 3; i++) tenSeconds[i] = 8 * swing[i] + 0.71f * slamHit[i];
            log("Quake Maul " + c[0] + ", swing", swing, 8);
            log("Quake Maul " + c[0] + ", Slam", slamHit, 0.71);
            log("Quake Maul " + c[0] + ", 10 s total", tenSeconds, 1);
            helper.assertTrue(swing[0] < 20 && slamHit[0] < 20, "no maul blow one shots Prot IV netherite: " + swing[0] + ", " + slamHit[0]);
        }
        // the gun: one shot every 1.6 s, 6.25 in 10 s
        Object[][] gunCases = {{"plain", "shot"}, {"Power V", "shot"}, {"Power V, Breach IV", "shot"}, {"aimed, Power V, Breach IV", "aimed_shot"}};
        for (Object[] c : gunCases) {
            var p = holder(helper, 0.5 + x++, "kingdoms:arquebus", "race:aurelia");
            String name = (String) c[0];
            if (name.contains("Power")) enchant(helper, p, Enchantments.POWER, 5);
            if (name.contains("Breach")) enchant(helper, p, Enchantments.BREACH, 4);
            String tag = (String) c[1];
            float[] shot = row(helper, p, targets, (pl, t) -> foundry.mc.MechanicHost.strike(tag, pl, t));
            log("Arquebus " + name, shot, 6.25);
            helper.assertTrue(shot[0] < 20, "no shot one shots Prot IV netherite: " + shot[0]);
        }
        helper.succeed();
    }
}
