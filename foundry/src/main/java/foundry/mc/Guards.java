package foundry.mc;

import foundry.core.ItemDef;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.phys.Vec3;

/**
 * The Fae Thorn Guard (owner, 2026-11-20: "thorn guard is just a "guard" state like holding up a shield, it also stack
 * with holding a shield"; for the Thornglaive, "swoop in and then proceed to using typical sword and shield Minecraft
 * combats, just with the augments to attacking and defending"). The item's guard field gives it vanilla's blocking
 * component, so on Java a held right click raises it and vanilla blocks with it. This class adds what vanilla does not
 * (the GuardBlocking mixin, after vanilla's own block):
 * <ul>
 *   <li>a shield in the off hand blocks too while the guard is held, on its own shield rules (in front, magic passes,
 *       an axe disables it);</li>
 *   <li>every melee blow taken while guarding pricks the attacker for the guard's prick, as magic credited to the
 *       guard, blunted by Hexward and Runesteel, never across the PvE line, blocked or not;</li>
 *   <li>Bedrock: a tap toggles the guard on, since Geyser cannot be counted on to hold a custom item up. It drops on a
 *       second tap, a swing, another item in hand, or after {@value #TOGGLE_TICKS} ticks; while up it blocks with the
 *       item's own rules here and slows the player (Slowness III).</li>
 * </ul>
 */
public final class Guards {
    static final int TOGGLE_TICKS = 200;
    /** A melee attacker further than this is not pricked (a reach blow is about 3 to 4.5). */
    static final double PRICK_REACH = 6;

    /** Bedrock players with the guard toggled up: which item, and the tick it drops. */
    private record Toggle(String contentId, long until) {}

    private static final Map<UUID, Toggle> TOGGLED = new HashMap<>();

    private Guards() {}

    private static ItemDef.Guard guardOf(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && f.def() != null ? f.def().guard() : null;
    }

    /** The guard this player holds up now (raised on Java, toggled on Bedrock), or null. */
    static ItemDef.Guard raised(ServerPlayer p) {
        if (p.isUsingItem() && p.isBlocking()) {
            ItemDef.Guard g = guardOf(p.getUseItem());
            if (g != null) return g;
        }
        return toggled(p) ? guardOf(p.getMainHandItem()) : null;
    }

    /** True while this (Bedrock) player has the guard toggled up. */
    public static boolean toggled(ServerPlayer p) {
        Toggle t = TOGGLED.get(p.getUUID());
        return t != null && p.level().getServer().getTickCount() < t.until()
                && p.getMainHandItem().getItem() instanceof FoundryItem f && t.contentId().equals(f.contentId());
    }

    /** A Bedrock tap with a guard item: up, or down if it was up. Public for tests. */
    public static void toggle(ServerPlayer p, String contentId) {
        if (toggled(p)) {
            drop(p);
            return;
        }
        TOGGLED.put(p.getUUID(), new Toggle(contentId, p.level().getServer().getTickCount() + TOGGLE_TICKS));
        p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 2, true, false, false));
        p.sendSystemMessage(Component.literal("Guard up").withStyle(ChatFormatting.GREEN), true);
    }

    /** Drops a toggled guard (a second tap, a swing). */
    static void drop(ServerPlayer p) {
        if (TOGGLED.remove(p.getUUID()) == null) return;
        var slow = p.getEffect(MobEffects.SLOWNESS);
        if (slow != null && slow.getAmplifier() == 2 && slow.getDuration() <= 30) p.removeEffect(MobEffects.SLOWNESS);
        p.sendSystemMessage(Component.literal("Guard down").withStyle(ChatFormatting.GRAY), true);
    }

    static void tick(MinecraftServer server) {
        if (TOGGLED.isEmpty() || server.getTickCount() % 10 != 0) return;
        for (var it = TOGGLED.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                it.remove();
            } else if (!toggled(p) || !p.isAlive()) {
                it.remove();
                p.sendSystemMessage(Component.literal("Guard down").withStyle(ChatFormatting.GRAY), true);
            } else {
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 2, true, false, false));
            }
        }
    }

    /** The angle between where this player looks and where the hit came from, as vanilla works it out. */
    private static double angle(LivingEntity self, DamageSource source) {
        Vec3 from = source.getSourcePosition();
        if (from == null) return Math.PI;
        Vec3 view = Vec3.directionFromRotation(0f, self.getYHeadRot());
        Vec3 to = from.subtract(self.position());
        to = new Vec3(to.x, 0, to.z).normalize();
        return Math.acos(to.dot(view));
    }

    private static boolean blocks(BlocksAttacks b, DamageSource source) {
        if (b == null || b.bypassedBy().map(t -> t.contains(source.typeHolder())).orElse(false)) return false;
        return !(source.getDirectEntity() instanceof AbstractArrow arrow && arrow.getPierceLevel() > 0);
    }

    /** A melee blow from a living attacker (a player's or a mob's hit), not a shot or a spell. */
    private static LivingEntity meleeAttacker(DamageSource source) {
        if (source.is(DamageTypeTags.IS_PROJECTILE)) return null;
        if (!source.is(DamageTypes.PLAYER_ATTACK) && !source.is(DamageTypes.MOB_ATTACK) && !source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)) {
            return null;
        }
        return source.getDirectEntity() instanceof LivingEntity attacker && attacker == source.getEntity() ? attacker : null;
    }

    /**
     * After vanilla blocked {@code blocked} of {@code damage} (the GuardBlocking mixin): the Bedrock toggle's own block,
     * the off hand shield, and the prick. Returns the damage blocked in all.
     */
    public static float afterBlocking(LivingEntity self, ServerLevel level, DamageSource source, float damage, float blocked) {
        if (!(self instanceof ServerPlayer p) || damage <= 0) return blocked;
        ItemDef.Guard guard = raised(p);
        // an axe that just knocked the guard down ended its use, but this blow still met the raised guard
        if (guard == null && blocked > 0) guard = guardOf(p.getMainHandItem());
        if (guard == null) return blocked;
        LivingEntity melee = meleeAttacker(source);
        double angle = angle(p, source);
        // Bedrock's toggled guard: the item's own block, which vanilla did not run (the item is not raised)
        if (!p.isUsingItem() && toggled(p)) {
            ItemStack item = p.getMainHandItem();
            BlocksAttacks own = item.get(DataComponents.BLOCKS_ATTACKS);
            if (blocks(own, source)) {
                float r = own.resolveBlockedDamage(source, damage - blocked, angle);
                if (r > 0) {
                    blocked += r;
                    if (melee != null && melee.getSecondsToDisableBlocking() > 0 && own.disableCooldownScale() > 0) {
                        own.disable(level, p, melee.getSecondsToDisableBlocking(), item);
                        drop(p);
                    }
                }
            }
        }
        // magic passes vanilla's block as it does any shield's; a magic guard (the staff) cuts MAGIC and INDIRECT_MAGIC
        // here, raised or toggled, and nothing else that a shield lets through (review L2, 2026-11-21: fall, drowning)
        if (guard.magic() && (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) && damage - blocked > 0) {
            ItemStack held = p.isUsingItem() && p.isBlocking() ? p.getUseItem() : toggled(p) ? p.getMainHandItem() : ItemStack.EMPTY;
            BlocksAttacks own = guardOf(held) != null ? held.get(DataComponents.BLOCKS_ATTACKS) : null;
            if (own != null) blocked += own.resolveBlockedDamage(source, damage - blocked, angle);
        }
        // the off hand shield blocks too while the guard is held, on its own rules
        ItemStack shield = p.getOffhandItem();
        BlocksAttacks shieldBlock = shield.get(DataComponents.BLOCKS_ATTACKS);
        if (guardOf(shield) == null && blocks(shieldBlock, source) && !p.getCooldowns().isOnCooldown(shield) && damage - blocked > 0) {
            float r = shieldBlock.resolveBlockedDamage(source, damage - blocked, angle);
            if (r > 0) {
                shieldBlock.hurtBlockingItem(level, shield, p, InteractionHand.OFF_HAND, r);
                shieldBlock.onBlocked(level, p);
                blocked += r;
                if (melee != null && melee.getSecondsToDisableBlocking() > 0) {
                    shieldBlock.disable(level, p, melee.getSecondsToDisableBlocking(), shield);
                }
            }
        }
        // the prick, blocked or not
        if (melee != null && melee != p && guard.prick() > 0 && melee.isAlive() && melee.distanceTo(p) <= PRICK_REACH
                && !Pve.apart(p, melee)) {
            melee.hurtServer(level, level.damageSources().indirectMagic(p, p), PierceGuard.bluntMagic(melee, (float) guard.prick()));
        }
        return Math.min(damage, blocked);
    }

    static void clear() {
        TOGGLED.clear();
    }
}
