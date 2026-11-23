package foundry.gametest;

import foundry.mc.MechanicHost;
import foundry.mc.PierceGuard;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Runesteel shrugs off armour piercing (owner, 2026-11-18: "Also make runesteel resistant against piercing/breaching/etc"):
 * 0.1 a worn piece, 0.4 for a full set, read from the items' gear. Each source is measured against a wearer of the same
 * number of netherite pieces (the same armour and toughness), so the only difference is the share shrugged off.
 */
public final class PierceGuardGameTest {
    private static final List<String> PIECES = List.of("helmet", "chestplate", "leggings", "boots");
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String held, String... races) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (held != null) p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(held)));
        for (String race : races) TestPerms.grant(p, race);
        return p;
    }

    /** A wearer of the first {@code n} pieces of a set ("runesteel" or "netherite"). */
    private static ServerPlayer wearer(GameTestHelper helper, double x, double z, String set, int n) {
        var p = player(helper, x, z, null);
        for (int i = 0; i < n; i++) {
            String id = set.equals("runesteel") ? "kingdoms:runesteel_" + PIECES.get(i) : "minecraft:netherite_" + PIECES.get(i);
            p.setItemSlot(SLOTS[i], new ItemStack(item(id)));
        }
        RaceArmsGameTest.ready(p);
        return p;
    }

    /** What a power did to one target. */
    private interface Power {
        void hit(ServerPlayer target);
    }

    private static final float[] LAST = new float[2];

    /** The loss on a netherite wearer minus the loss on a Runesteel wearer of n pieces each. */
    private static float saved(GameTestHelper helper, int n, double x, Power power) {
        var nether = wearer(helper, x, 5.5, "netherite", n);
        var rune = wearer(helper, x + 1.0, 5.5, "runesteel", n);
        float a = nether.getHealth(), b = rune.getHealth();
        power.hit(nether);
        power.hit(rune);
        LAST[0] = a - nether.getHealth();
        LAST[1] = b - rune.getHealth();
        return LAST[0] - LAST[1];
    }

    private static void blow(ServerPlayer attacker, ServerPlayer target) {
        foundry.mc.Combo.attacking(attacker, 1f);
        target.damageCooldownTime = 0;
        var stack = attacker.getMainHandItem();
        stack.getItem().hurtEnemy(stack, target, attacker);
    }

    private static void wet(ServerPlayer p) {
        try {
            var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            f.setAccessible(true);
            f.setBoolean(p, true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The share is read from the worn pieces: 0, 0.1, 0.4; pieces in the hands count for nothing. */
    @GameTest(maxTicks = 20)
    public void theShareIsReadFromTheWornPieces(GameTestHelper helper) {
        for (int n : new int[] {0, 1, 4}) {
            var p = wearer(helper, 1.5 + n, 1.5, "runesteel", n);
            helper.assertTrue(Math.abs(PierceGuard.of(p) - 0.1 * n) < 1e-9, n + " pieces give " + PierceGuard.of(p));
        }
        var def = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:runesteel_chestplate"));
        helper.assertTrue(Math.abs(def.gear().pierceResistance() - 0.1) < 1e-9, "the share is not 0.1 a piece in the item's gear");
        var holder = player(helper, 6.5, 1.5, "kingdoms:runesteel_helmet");
        holder.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("kingdoms:runesteel_chestplate")));
        helper.assertTrue(PierceGuard.of(holder) == 0, "pieces held in the hands shrug off piercing");
        helper.succeed();
    }

    /**
     * Every Foundry source that gets round armour, against 1 and 4 pieces: the Guardbreaker's 1.5, the wet Tide Trident's
     * 3, the War Pick's 2 on hit, and the Arquebus's through half (5 of 10). The Oathblade's third hit counts armour since
     * 2026-11-20 (owner: "have none of it ignore armour"), so it is no longer here.
     */
    @GameTest(maxTicks = 40)
    public void foundryPiercingIsShruggedOff(GameTestHelper helper) {
        var gb = player(helper, 1.5, 1.5, "kingdoms:guardbreaker");
        var tide = player(helper, 2.5, 1.5, "kingdoms:azurius_trident_3", "race:azurius");
        wet(tide);
        var pick = player(helper, 4.5, 1.5, "kingdoms:azrak_pick_1", "race:azrak");
        var gun = player(helper, 5.5, 1.5, "kingdoms:arquebus", "race:aurelia");
        record Case(String name, float through, Power power) {}
        var cases = List.of(
                new Case("the Guardbreaker", 1.5f, t -> blow(gb, t)),
                new Case("the wet Tide Trident", 3f, t -> blow(tide, t)),
                new Case("the War Pick", 2f, t -> blow(pick, t)),
                new Case("the Arquebus's through half", 5f, t -> {
                    t.damageCooldownTime = 0;
                    MechanicHost.strike("shot", gun, t);
                }));
        double x = 1.5;
        for (var c : cases) {
            for (int n : new int[] {1, 4}) {
                float saved = saved(helper, n, x, c.power());
                float want = (float) (c.through() * 0.1 * n);
                helper.assertTrue(Math.abs(saved - want) < 0.02f, c.name() + " against " + n + " pieces: saved " + saved + ", want " + want + " (netherite lost " + LAST[0] + ", Runesteel " + LAST[1] + ")");
                x += 2.5;
            }
        }
        helper.succeed();
    }

    /** Breach IV on a mace and the Quake Maul's own piercing: a full set gives back 40% of the armour they take. */
    @GameTest(maxTicks = 20)
    public void breachIsShruggedOff(GameTestHelper helper) {
        var level = helper.getLevel();
        var mace = new ItemStack(Items.MACE);
        mace.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BREACH), 4);
        var maul = new ItemStack(item("kingdoms:quake_maul"));
        var attacker = player(helper, 1.5, 1.5, null);
        var source = level.damageSources().playerAttack(attacker);
        for (int n : new int[] {0, 1, 4}) {
            var nether = wearer(helper, 2.5 + n, 3.5, "netherite", n);
            var rune = wearer(helper, 2.5 + n, 5.5, "runesteel", n);
            float bn = EnchantmentHelper.modifyArmorEffectiveness(level, mace, nether, source, 1f);
            float br = EnchantmentHelper.modifyArmorEffectiveness(level, mace, rune, source, 1f);
            helper.assertTrue(Math.abs(bn - 0.4f) < 1e-4, "Breach IV leaves netherite 0.4 of its armour, got " + bn);
            helper.assertTrue(Math.abs(br - (0.4f + 0.6f * 0.1f * n)) < 1e-4, "Breach IV against " + n + " Runesteel pieces: " + br);
            float mn = EnchantmentHelper.modifyArmorEffectiveness(level, maul, nether, source, 1f);
            float mr = EnchantmentHelper.modifyArmorEffectiveness(level, maul, rune, source, 1f);
            helper.assertTrue(Math.abs(mr - (mn + (1 - mn) * 0.1f * n)) < 1e-4, "the Quake Maul against " + n + " pieces: " + mn + " to " + mr);
        }
        helper.succeed();
    }

    /**
     * No breach swapping (owner, 2026-11-23: "breach only"): a swing whose attributes are still a sword's, with a Breach
     * mace swapped into the hand that tick, takes the target's armour in full; a real mace swing still breaches.
     */
    @GameTest(maxTicks = 20)
    public void aBreachSwapGetsNoBreach(GameTestHelper helper) {
        var level = helper.getLevel();
        var mace = new ItemStack(Items.MACE);
        mace.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BREACH), 4);
        var attacker = helper.makeMockServerPlayerInLevel();
        var target = wearer(helper, 3.5, 3.5, "netherite", 4);
        var last = ((foundry.mixin.LastEquipment) attacker).foundry$lastEquipment();
        attacker.setItemInHand(InteractionHand.MAIN_HAND, mace);
        // mid swap: the sword's attributes are in force, the Breach mace is in hand
        last.put(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        float swapped = EnchantmentHelper.modifyArmorEffectiveness(level, attacker.getMainHandItem(), target,
                level.damageSources().playerAttack(attacker), 1f);
        helper.assertTrue(Math.abs(swapped - 1f) < 1e-4, "a breach swap still cut armour: " + swapped);
        // the mace really in force: Breach IV leaves netherite 0.4 of its armour
        last.put(EquipmentSlot.MAINHAND, mace.copy());
        float real = EnchantmentHelper.modifyArmorEffectiveness(level, attacker.getMainHandItem(), target,
                level.damageSources().playerAttack(attacker), 1f);
        helper.assertTrue(Math.abs(real - 0.4f) < 1e-4, "a real Breach mace hit stopped breaching: " + real);
        helper.succeed();
    }

    /** On a full set, Crack's 15% becomes 9% and Fairy Fire's half becomes 30%. */
    @GameTest(maxTicks = 20)
    public void crackAndFairyFireTakeLess(GameTestHelper helper) {
        var rune = wearer(helper, 1.5, 1.5, "runesteel", 4);
        var nether = wearer(helper, 3.5, 1.5, "netherite", 4);
        double armour = rune.getAttributeValue(Attributes.ARMOR);
        helper.assertTrue(Math.abs(armour - 20) < 1e-6, "a full set has 20 armour: " + armour);
        for (int i = 0; i < 3; i++) {
            foundry.mc.Crack.add(rune, 0.05, 3, 80);
            foundry.mc.Crack.add(nether, 0.05, 3, 80);
        }
        helper.assertTrue(Math.abs(rune.getAttributeValue(Attributes.ARMOR) - 20 * 0.91) < 1e-6, "Crack on Runesteel: " + rune.getAttributeValue(Attributes.ARMOR));
        helper.assertTrue(Math.abs(nether.getAttributeValue(Attributes.ARMOR) - 20 * 0.85) < 1e-6, "Crack on netherite: " + nether.getAttributeValue(Attributes.ARMOR));
        var fae = wearer(helper, 5.5, 1.5, "runesteel", 4);
        foundry.mc.FairyFire.light(fae, 40, 0.5, 0xF59AC4);
        helper.assertTrue(Math.abs(fae.getAttributeValue(Attributes.ARMOR) - 20 * 0.7) < 1e-6, "Fairy Fire on Runesteel: " + fae.getAttributeValue(Attributes.ARMOR));
        helper.succeed();
    }
}
