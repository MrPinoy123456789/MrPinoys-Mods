package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;

/**
 * Bow, crossbow and spear enchantments made to work on a melee weapon that takes them by id (its {@code enchantments}
 * list), since vanilla only reads them on an arrow or a spear's jab (owner, 2026-11-11: "Add piercing and punch and lunge
 * as an enchant for Thornglaive", "Add lunge to the tide breaker"):
 * <ul>
 *   <li>Punch: each hit, and Briar Ward's thorns back, knocks the target {@value #PUNCH_PER_LEVEL} further a level (the
 *       Arquebus's Punch on a shot).</li>
 *   <li>Piercing: armour blocks {@value #PIERCE_PER_LEVEL} less of the weapon's hits a level (40% at IV), the way the Quake
 *       Maul's built-in pierce works (ArmourPierce).</li>
 *   <li>Lunge: a left click throws the wielder forward as a spear's jab does: 0.458 blocks a tick a level, along the
 *       ground, costing 4 exhaustion a level; not riding, gliding or in water, and not under 7 food unless creative. At
 *       most once per attack cooldown, so it cannot be spammed.</li>
 * </ul>
 */
public final class MeleeEnchants {
    public static final String PUNCH = "minecraft:punch";
    public static final String PIERCING = "minecraft:piercing";
    public static final String LUNGE = "minecraft:lunge";
    public static final double PUNCH_PER_LEVEL = 0.4;
    public static final float PIERCE_PER_LEVEL = 0.10f;
    public static final double LUNGE_PER_LEVEL = 0.458;
    /** The melee weapons Punch and Piercing work on (Lunge works on any weapon that takes it by id). */
    static final Set<String> MELEE = Set.of("kingdoms:thornglaive");

    private static final Map<UUID, Long> LUNGE_READY = new HashMap<>();

    private MeleeEnchants() {}

    /** The level of an enchantment the held Foundry weapon takes by id; 0 for anything else. */
    public static int level(ItemStack stack, String enchantment, net.minecraft.core.RegistryAccess registries) {
        if (!(stack.getItem() instanceof FoundryItem f) || f.def() == null || !f.def().takes(enchantment)) return 0;
        var key = ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(enchantment));
        return registries.lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, stack)).orElse(0);
    }

    private static boolean melee(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && MELEE.contains(f.contentId());
    }

    /** Punch on a blow that landed: the target goes further. Public for tests. */
    public static void punch(ServerPlayer attacker, ItemStack weapon, LivingEntity target) {
        if (!melee(weapon) || Pve.apart(attacker, target)) return;
        int lvl = level(weapon, PUNCH, attacker.registryAccess());
        if (lvl > 0 && target.isAlive()) Effects.knock(attacker, target, PUNCH_PER_LEVEL * lvl, 0.1);
    }

    /** How much less armour blocks this weapon's hits for its Piercing (0 without it). */
    public static float pierce(net.minecraft.server.level.ServerLevel level, ItemStack weapon) {
        if (!melee(weapon)) return 0f;
        return PIERCE_PER_LEVEL * level(weapon, PIERCING, level.registryAccess());
    }

    /** A left click: Lunge throws the wielder forward. Answers whether it did. Public for tests. */
    public static boolean lunge(ServerPlayer player, long now) {
        ItemStack held = player.getMainHandItem();
        int lvl = level(held, LUNGE, player.registryAccess());
        if (lvl <= 0) return false;
        return push(player, now, lvl);
    }

    /**
     * The Thornglaive's own lunge (owner, 2026-11-20: "Sprint and swing: lunge forward", then "Built-in, no book"): a full
     * strength swing while sprinting, at a mob or at the air, throws the wielder forward as Lunge I does, with Lunge's
     * hunger, food and water rules and its wait. It no longer takes a Lunge book.
     */
    static final Set<String> SPRINT_LUNGE = Set.of("kingdoms:thornglaive");
    /** A swing at least this full counts (about what a crit or a sweep needs). */
    static final float FULL_SWING = 0.9f;
    /** Each glaive holder's swing meter and sprint at the end of the last tick: a swing at the air resets the meter first. */
    private static final Map<UUID, float[]> BEFORE = new HashMap<>();

    private static boolean sprintLunges(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && SPRINT_LUNGE.contains(f.contentId());
    }

    /** Notes the swing meter and sprint of a glaive holder, after this tick's swings were looked at. */
    static void remember(ServerPlayer player) {
        if (sprintLunges(player.getMainHandItem())) {
            BEFORE.put(player.getUUID(), new float[] {player.getAttackStrengthScale(0.5f), player.isSprinting() ? 1f : 0f});
        } else {
            BEFORE.remove(player.getUUID());
        }
    }

    /**
     * A swing with the glaive: {@code hit} for a blow at a mob (read now, before the blow resets the meter), else a
     * swing at the air (read from the end of the last tick). True when it lunged. Public for tests.
     */
    public static boolean sprintLunge(ServerPlayer player, long now, boolean hit) {
        if (!sprintLunges(player.getMainHandItem())) return false;
        float scale;
        boolean sprinting;
        if (hit) {
            scale = player.getAttackStrengthScale(0.5f);
            sprinting = player.isSprinting();
        } else {
            float[] was = BEFORE.get(player.getUUID());
            if (was == null) return false;
            scale = was[0];
            sprinting = was[1] > 0;
        }
        if (!sprinting || scale < FULL_SWING) return false;
        return push(player, now, 1);
    }

    /** For tests: notes the meter and sprint now, as the end of a tick would. */
    public static void rememberForTest(ServerPlayer player) {
        remember(player);
    }

    /** Throws the player forward along the ground at {@code lvl} levels of Lunge, if Lunge's rules allow. */
    private static boolean push(ServerPlayer player, long now, int lvl) {
        // the Juggernaut fights on foot (review S1, 2026-11-21): no lunge, the swing itself lands as usual
        if (Juggernaut.grounded(player)) return false;
        if (player.isPassenger() || player.isFallFlying() || player.isInWater() || player.isSpectator()) return false;
        boolean creative = player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.CREATIVE;
        if (!creative && player.getFoodData().getFoodLevel() < 7) return false;
        if (now < LUNGE_READY.getOrDefault(player.getUUID(), Long.MIN_VALUE)) return false;
        LUNGE_READY.put(player.getUUID(), now + Math.max(4, (long) Math.ceil(player.getCurrentItemAttackStrengthDelay())));
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-6) return false;
        Vec3 push = flat.normalize().scale(LUNGE_PER_LEVEL * lvl);
        player.setDeltaMovement(player.getDeltaMovement().add(push));
        player.syncVelocity = true;
        player.causeFoodExhaustion(4f * lvl);
        var sound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace("item.spear.lunge_1"));
        if (sound != null) player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 1.0f, 1.0f);
        return true;
    }

    /** For tests: lets the next left click lunge at once. */
    public static void readyForTest(ServerPlayer player) {
        LUNGE_READY.remove(player.getUUID());
    }

    static void clear() {
        LUNGE_READY.clear();
        BEFORE.clear();
    }
}
