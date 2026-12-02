package foundry.mc;

import foundry.core.Ident;
import foundry.core.Problem;
import foundry.core.ContentSet;
import foundry.core.mechanics.MechanicDef;
import foundry.core.mechanics.MechanicRunner;
import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Carries out validated mechanic steps. {@code target "self"} (the default) is the acting player;
 * {@code target "hit"} is the entity an on_hit_entity mechanic struck, and is null for every other trigger.
 * Server thread only.
 */
public final class MechanicHost implements MechanicRunner.Host {
    private static final MechanicRunner RUNNER = new MechanicRunner();

    /** Moves this player's item ability recharges on after a pause (FoundryCooldowns.shift); works while they are offline. */
    public static void shiftCooldowns(java.util.UUID player, long from, long ticks) {
        RUNNER.shift(player.toString(), from, ticks);
    }

    /**
     * Decides whether an entity holds a permission node (an Identifier such as {@code race:fairy}). It asks the Fabric
     * permission API, which a permissions mod or Charter feeds, and falls back to vanilla's permission set. A test may
     * replace it; Foundry never names a node itself.
     */
    public static java.util.function.BiPredicate<LivingEntity, Identifier> permissionCheck = (entity, node) -> {
        if (!(entity instanceof ServerPlayer p)) return false;
        if (((net.fabricmc.fabric.api.permission.v1.PermissionContextOwner) p).checkPermission(node, false)) return true;
        return p.permissions().hasPermission(net.minecraft.server.permissions.Permission.Atom.create(node));
    };

    /**
     * The kingdom a player belongs to (Charter membership), for same_kingdom. Read from Charter's public
     * charter.api.CharterKingdoms by reflection, so Foundry builds and runs without Charter; empty without it, and then a
     * same_kingdom step reaches the caster alone. A test may replace it.
     */
    public static java.util.function.Function<ServerPlayer, java.util.Optional<String>> kingdomOf = MechanicHost::charterKingdom;

    private static java.lang.reflect.Method charterKingdomOf;
    private static boolean charterMissing;

    @SuppressWarnings("unchecked")
    private static java.util.Optional<String> charterKingdom(ServerPlayer p) {
        if (charterMissing) return java.util.Optional.empty();
        try {
            if (charterKingdomOf == null) {
                charterKingdomOf = Class.forName("charter.api.CharterKingdoms").getMethod("kingdomOf", java.util.UUID.class);
            }
            return (java.util.Optional<String>) charterKingdomOf.invoke(null, p.getUUID());
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            charterMissing = true;
            FoundryMod.LOG.warn("Foundry: Charter's kingdom list is not here ({}); a war drum cheers its drummer only.", e.toString());
            return java.util.Optional.empty();
        } catch (ReflectiveOperationException | RuntimeException e) {
            FoundryMod.LOG.warn("Foundry: could not read Charter's kingdoms ({}).", e.toString());
            return java.util.Optional.empty();
        }
    }

    private final ServerPlayer player;
    private final LivingEntity hit;
    /** Where an on_bolt_hit bolt landed (the entity struck, or the block or the end of its flight), or null. */
    private Vec3 impact;
    private final String contentId;
    /** The mechanic being run and its index in the item's list (a parry remembers which recharge to give back). */
    private MechanicDef current;
    private int index = -1;
    /** How charged a released hold was, 0 to 1; 1 for everything that is not a part charge. */
    private double charge = 1;
    /**
     * What this run has hurt: every living thing a damage or chain step actually harmed (land protection or a parry
     * can refuse a hit), and the target of the melee blow that raised an on_hit_entity. ignite and an only_hurt effect
     * reach these and nothing else, so a power never burns or poisons what it could not harm.
     */
    private final java.util.Set<LivingEntity> hurt = new java.util.HashSet<>();
    /** The hit that raised this run was a melee blow (an on_hit_entity always; an on_block or on_parry when told so). */
    private boolean meleeHit;
    /** A consume_item found nothing to take: the rest of this mechanic's actions are skipped. */
    private boolean halted;
    /** The mark names that bloomed in this run (the bloomed condition). */
    private final java.util.Set<String> bloomed = new java.util.HashSet<>();

    private MechanicHost(ServerPlayer player, LivingEntity hit, String contentId) {
        this.player = player;
        this.hit = hit;
        this.contentId = contentId;
    }

    static boolean fire(Trigger trigger, String contentId, List<MechanicDef> mechanics, ServerPlayer player,
            LivingEntity hit) {
        return fire(trigger, "", contentId, mechanics, player, hit);
    }

    /**
     * A right click: as {@link #fire(Trigger, String, List, ServerPlayer, LivingEntity)}, but a power with a parry runs
     * only on a fresh press, never from a held click repeating (see Charging.press).
     */
    static boolean fire(Trigger trigger, String contentId, List<MechanicDef> mechanics, ServerPlayer player,
            LivingEntity hit, boolean fresh) {
        if (fresh) return fire(trigger, "", contentId, mechanics, player, hit);
        List<MechanicDef> kept = new ArrayList<>();
        for (MechanicDef m : mechanics) {
            // a parry, and a trident's pull (a held throw must not pull the moment the trident hits)
            boolean parries = m.actions().stream().anyMatch(a -> a.type().equals("parry") || a.type().equals("pull"));
            // keep the indexes (cooldowns are keyed by them): a power left out becomes one this trigger never runs
            kept.add(parries ? new MechanicDef(Trigger.WHILE_WORN, m.conditions(), m.actions(), m.cooldownTicks(),
                    m.probability(), m.name(), m.tag(), m.chargeTicks(), m.minChargeTicks()) : m);
        }
        return fire(trigger, "", contentId, kept, player, hit);
    }

    /** Fires every mechanic of {@code trigger} (for on_bolt_hit, only those with {@code tag}). True when one ran. */
    static boolean fire(Trigger trigger, String tag, String contentId, List<MechanicDef> mechanics, ServerPlayer player,
            LivingEntity hit) {
        return fire(trigger, tag, contentId, mechanics, player, hit, null);
    }

    /**
     * A bolt landing: as above, with the spot it landed for target "impact". {@code hit} is null when it burst on a
     * block or at the end of its flight; steps aimed at the hit entity are then skipped.
     */
    static boolean fire(Trigger trigger, String tag, String contentId, List<MechanicDef> mechanics, ServerPlayer player,
            LivingEntity hit, Vec3 impact) {
        return fire(trigger, tag, contentId, mechanics, player, hit, impact, trigger == Trigger.ON_HIT_ENTITY);
    }

    /** As above; {@code melee} says whether the hit that raised it was a melee blow (the melee_hit condition). */
    static boolean fire(Trigger trigger, String tag, String contentId, List<MechanicDef> mechanics, ServerPlayer player,
            LivingEntity hit, Vec3 impact, boolean melee) {
        boolean any = false;
        MechanicHost host = new MechanicHost(player, hit, contentId);
        host.impact = impact;
        host.meleeHit = melee;
        // the blow that raised it already landed (hurtEnemy runs after the hit was taken)
        if (trigger == Trigger.ON_HIT_ENTITY && hit != null) host.hurt.add(hit);
        for (int i = 0; i < mechanics.size(); i++) {
            MechanicDef m = mechanics.get(i);
            if (m.trigger() != trigger) continue;
            if (m.charged()) continue; // fires on release, through fireCharged
            if (trigger == Trigger.ON_BOLT_HIT && !m.tag().equals(tag)) continue;
            host.current = m;
            host.index = i;
            host.halted = false;
            var outcome = RUNNER.fire(player.getStringUUID(), contentId, i, m, host);
            // a passive that rises when struck (on_hurt) is never on the ability line
            boolean shown = trigger != Trigger.ON_HURT;
            if (outcome == MechanicRunner.Outcome.RAN) {
                any = true;
                if (shown) AbilityBar.started(player, contentId, i, m);
            }
            // A press on recharge answers with the ability line (what is ready, and when the rest is back).
            if (outcome == MechanicRunner.Outcome.ON_COOLDOWN && !m.name().isEmpty() && shown) AbilityBar.poke(player);
            if (outcome == MechanicRunner.Outcome.RATE_LIMITED || outcome == MechanicRunner.Outcome.REENTERED) {
                FoundryMod.LOG.warn("Foundry: mechanic {} #{} refused ({}) for {}.", contentId, i, outcome,
                        player.getName().getString());
            }
        }
        return any;
    }

    /**
     * The index of the first charged on_use mechanic that may start now (conditions hold, off cooldown), or -1. The
     * hold-to-charge start calls this; nothing runs yet.
     */
    static int armedCharge(String contentId, List<MechanicDef> mechanics, ServerPlayer player) {
        MechanicHost host = new MechanicHost(player, null, contentId);
        for (int i = 0; i < mechanics.size(); i++) {
            MechanicDef m = mechanics.get(i);
            if (m.trigger() == Trigger.ON_USE && m.charged()
                    && RUNNER.ready(player.getStringUUID(), contentId, i, m, host)) {
                return i;
            }
        }
        return -1;
    }

    /** Runs the charged mechanic that was armed when the hold began, at full charge. True when it ran. */
    static boolean fireCharged(String contentId, List<MechanicDef> mechanics, int index, ServerPlayer player) {
        return fireCharged(contentId, mechanics, index, player, 1);
    }

    /** As above, at {@code charge} (0 to 1, see MechanicDef.chargeOf). */
    static boolean fireCharged(String contentId, List<MechanicDef> mechanics, int index, ServerPlayer player, double charge) {
        if (index < 0 || index >= mechanics.size()) return false;
        MechanicDef m = mechanics.get(index);
        MechanicHost host = new MechanicHost(player, null, contentId);
        host.current = m;
        host.index = index;
        host.charge = Math.max(0, Math.min(1, charge));
        var outcome = RUNNER.fire(player.getStringUUID(), contentId, index, m, host, false);
        if (outcome == MechanicRunner.Outcome.RAN) AbilityBar.started(player, contentId, index, m);
        return outcome == MechanicRunner.Outcome.RAN;
    }

    /**
     * A parry opened by mechanic {@code index} landed: gives back {@code ticks} of its recharge and runs the item's
     * on_parry mechanics against {@code attacker} (null when there is nobody to answer). True when one ran.
     */
    static boolean parried(String contentId, List<MechanicDef> mechanics, int index, long ticks, ServerPlayer player,
            LivingEntity attacker, boolean melee) {
        if (ticks > 0) {
            long now = player.level().getServer().getTickCount();
            long readyAt = RUNNER.refund(player.getStringUUID(), contentId, index, ticks, now);
            AbilityBar.refunded(player, contentId, index, readyAt);
        }
        return attacker != null && fire(Trigger.ON_PARRY, "", contentId, mechanics, player, attacker, null, melee);
    }

    /** Ticks until this player may use mechanic {@code index} of {@code contentId} again (0 when ready). */
    static long cooldownLeft(String contentId, int index, ServerPlayer player) {
        return RUNNER.cooldownLeft(player.getStringUUID(), contentId, index, player.level().getServer().getTickCount());
    }

    /** True while one of the item's charged right click abilities is recharging for this player. */
    static boolean chargeRecharging(String contentId, List<MechanicDef> mechanics, ServerPlayer player) {
        for (int i = 0; i < mechanics.size(); i++) {
            MechanicDef m = mechanics.get(i);
            if (m.trigger() == Trigger.ON_USE && m.charged() && cooldownLeft(contentId, i, player) > 0) return true;
        }
        return false;
    }

    @Override
    public long nowTick() {
        return player.level().getServer().getTickCount();
    }

    @Override
    public boolean holds(Step condition) {
        return switch (condition.type()) {
            case "has_permission" -> hasPermission(condition.intParam("level", 4),
                    "hit".equals(condition.param("target", "self")));
            case "is_sneaking" -> player.isShiftKeyDown() == Boolean.parseBoolean(condition.param("value", "true"));
            // in water or out in the rain: the Merfolk's weapon is stronger wet
            case "in_water" -> player.isInWaterOrRain() == Boolean.parseBoolean(condition.param("value", "true"));
            case "on_foot" -> {
                if (Juggernaut.grounded(player)) Juggernaut.tell(player, nowTick());
                yield Quickdraw.onFoot(player) == Boolean.parseBoolean(condition.param("value", "true"));
            }
            case "health_below" -> (player.getHealth() < condition.decimalParam("fraction", 0.5) * player.getMaxHealth())
                    == Boolean.parseBoolean(condition.param("value", "true"));
            case "hurt_within" -> foundry.core.mechanics.Combat.hurtWithin(HurtClock.last(player), nowTick(),
                    condition.intParam("ticks", 60)) == Boolean.parseBoolean(condition.param("value", "true"));
            case "melee_hit" -> meleeHit == Boolean.parseBoolean(condition.param("value", "true"));
            case "crashed" -> Tidewater.crashed(player) == Boolean.parseBoolean(condition.param("value", "true"));
            case "charging" -> ArmsRuntime.charging(player, contentId) == Boolean.parseBoolean(condition.param("value", "true"));
            case "gliding" -> player.isFallFlying() == Boolean.parseBoolean(condition.param("value", "true"));
            case "falling" -> (!player.isFallFlying() && !player.getAbilities().flying
                    && player.fallDistance >= condition.decimalParam("blocks", 2)) == Boolean.parseBoolean(condition.param("value", "true"));
            case "full_blow" -> Combo.fullNow(player) == Boolean.parseBoolean(condition.param("value", "true"));
            case "has_item" -> ArmsRuntime.hasItem(player, ArmsRuntime.itemOf(condition.param("item", "minecraft:air")),
                    condition.intParam("count", 1)) == Boolean.parseBoolean(condition.param("value", "true"));
            case "flag" -> ArmsRuntime.flag(player, contentId, condition.param("flag", ""))
                    == Boolean.parseBoolean(condition.param("value", "true"));
            case "bloomed" -> bloomed.contains(condition.param("name", "thorn"))
                    == Boolean.parseBoolean(condition.param("value", "true"));
            case "kin_nearby" -> kinNearby(condition.decimalParam("radius", 12))
                    == Boolean.parseBoolean(condition.param("value", "true"));
            case "combo" -> (Combo.count(player, contentId) == condition.intParam("count", 1))
                    == Boolean.parseBoolean(condition.param("value", "true"));
            case "pull_ready" -> TidePull.ready(player, contentId) == Boolean.parseBoolean(condition.param("value", "true"));
            case "recharging" -> recharging(condition.param("mechanic", "")) == Boolean.parseBoolean(condition.param("value", "true"));
            case "underground" -> underground(player) == Boolean.parseBoolean(condition.param("value", "true"));
            case "below_y" -> (player.getY() < condition.intParam("y", 40)) == Boolean.parseBoolean(condition.param("value", "true"));
            case "submerged" -> player.isUnderWater() == Boolean.parseBoolean(condition.param("value", "true"));
            case "in_water_body" -> player.isInWater() == Boolean.parseBoolean(condition.param("value", "true"));
            case "main_hand" -> BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString()
                    .equals(condition.param("item", "")) == Boolean.parseBoolean(condition.param("value", "true"));
            case "hidden" -> (player.isInvisible() || player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)
                    || DoubleJump.dashedWithin(player, condition.intParam("dash_ticks", 20))
                    || FairyFlight.flappedWithin(player, condition.intParam("dash_ticks", 20)))
                    == Boolean.parseBoolean(condition.param("value", "true"));
            default -> false;
        };
    }

    /** True when another living player of the acting player's kingdom stands within {@code r} blocks. */
    /** Whether this item's mechanic called {@code name} is on its recharge for this player. */
    private boolean recharging(String name) {
        var def = FoundryMod.loaded().items().get(foundry.core.Ident.parse(contentId));
        if (def == null) return false;
        var list = def.mechanics();
        for (int i = 0; i < list.size(); i++) {
            // the condition names it in lowercase with underscores ("hurl" for Hurl, "call_the_stone")
            String own = list.get(i).name();
            if (own != null && name.equals(own.toLowerCase(java.util.Locale.ROOT).replace(' ', '_'))) {
                return RUNNER.cooldownLeft(player.getStringUUID(), contentId, i, nowTick()) > 0;
            }
        }
        return false;
    }

    /** At least 4 blocks below the surface where the player stands. */
    public static boolean underground(ServerPlayer p) {
        int surface = p.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                p.getBlockX(), p.getBlockZ());
        return p.getBlockY() < surface - 4;
    }

    private boolean kinNearby(double r) {
        var mine = kingdomOf.apply(player);
        if (mine.isEmpty()) return false;
        for (ServerPlayer p : player.level().getEntitiesOfClass(ServerPlayer.class, player.getBoundingBox().inflate(r),
                p -> p != player && p.isAlive() && !p.isSpectator() && p.distanceToSqr(player) <= r * r)) {
            if (foundry.core.mechanics.Combat.sameKingdom(mine, kingdomOf.apply(p))) return true;
        }
        return false;
    }

    private boolean hasPermission(int level, boolean onHit) {
        if (level <= 0) return true;
        var who = onHit ? hit : player;
        return who instanceof ServerPlayer p && p.permissions().hasPermission(
                new net.minecraft.server.permissions.Permission.HasCommandLevel(
                        net.minecraft.server.permissions.PermissionLevel.byId(level)));
    }

    /**
     * True when {@code entity} passes the step's filters and {@code actor} may reach it: never across the PvE line
     * ({@link Pve#apart}).
     */
    public static boolean passesFilters(Step step, LivingEntity entity, net.minecraft.world.entity.Entity actor) {
        return passesFilters(step, entity) && !Pve.apart(actor, entity);
    }

    /** True when {@code entity} passes the step's require_permission and exclude_permission filters. */
    public static boolean passesFilters(Step step, LivingEntity entity) {
        String require = step.param("require_permission", "");
        String exclude = step.param("exclude_permission", "");
        if (!require.isEmpty() && !permissionCheck.test(entity, Identifier.parse(require))) return false;
        if (!exclude.isEmpty() && permissionCheck.test(entity, Identifier.parse(exclude))) return false;
        for (String kind : foundry.core.mechanics.MechanicTypes.excluded(step)) {
            if (spared(kind, entity)) return false;
        }
        return true;
    }

    /** True when the entity is one of the kind an {@code exclude} entry names (see MechanicTypes.EXCLUDES). */
    static boolean spared(String kind, LivingEntity entity) {
        return switch (kind) {
            case "villagers" -> entity instanceof net.minecraft.world.entity.npc.villager.AbstractVillager;
            case "tamed" -> entity instanceof net.minecraft.world.entity.OwnableEntity pet && pet.getOwnerReference() != null;
            case "passive" -> !(entity instanceof net.minecraft.world.entity.monster.Enemy) && !(entity instanceof Player);
            case "players" -> entity instanceof Player;
            default -> false;
        };
    }

    @Override
    public boolean roll(double probability) {
        return player.getRandom().nextDouble() < probability;
    }

    /**
     * For tests: runs the on_bolt_hit mechanics tagged {@code tag} of the Foundry item in the player's main hand, as if
     * its bolt had struck {@code hit}. False when the hand holds no Foundry item.
     */
    /** For tests: runs the while_held mechanics of the Foundry item in the player's main hand, as the once a second tick does. */
    public static boolean held(ServerPlayer player) {
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f) || f.def() == null) return false;
        return f.fire(Trigger.WHILE_HELD, player, null);
    }

    public static boolean strike(String tag, ServerPlayer player, LivingEntity hit) {
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f) || f.def() == null) return false;
        return fire(Trigger.ON_BOLT_HIT, tag, f.contentId(), f.def().mechanics(), player, hit, hit.position());
    }

    /** For tests: a bolt with {@code tag} from the held item burst on a block at {@code at}, striking nobody. */
    public static boolean burst(String tag, ServerPlayer player, Vec3 at) {
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f) || f.def() == null) return false;
        return fire(Trigger.ON_BOLT_HIT, tag, f.contentId(), f.def().mechanics(), player, null, at);
    }

    /** For tests: ticks until mechanic number {@code index} of the item in the player's main hand may run again. */
    public static long heldCooldownLeft(ServerPlayer player, int index) {
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f)) return 0;
        return cooldownLeft(f.contentId(), index, player);
    }

    /**
     * For tests: runs the mechanic called {@code name} of the Foundry item in the player's main hand, conditions and
     * recharge checked, at full charge (as a hold let go). False when it did not run or the player may not use the item.
     */
    public static boolean fireNamed(String name, ServerPlayer player) {
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f) || f.def() == null || !Gate.allowed(player, f.def())) return false;
        var list = f.def().mechanics();
        for (int i = 0; i < list.size(); i++) {
            if (!name.equals(list.get(i).name())) continue;
            MechanicHost host = new MechanicHost(player, null, f.contentId());
            host.current = list.get(i);
            host.index = i;
            boolean ran = RUNNER.fire(player.getStringUUID(), f.contentId(), i, list.get(i), host) == MechanicRunner.Outcome.RAN;
            if (ran) AbilityBar.started(player, f.contentId(), i, list.get(i));
            return ran;
        }
        return false;
    }

    /** Magic weapon enchantments (data/foundry/enchantment): bolt damage, left click cooldown, effect length. */
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> SPELLPOWER =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT, Identifier.parse("foundry:spellpower"));
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> QUICKCAST =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT, Identifier.parse("foundry:quickcast"));
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> POTENCY =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT, Identifier.parse("foundry:potency"));

    /** The level of an enchantment on the item this mechanic belongs to, if the player holds it in the main hand. */
    int level(net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key) {
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof FoundryItem f) || !contentId.equals(f.contentId())) return 0;
        var lookup = player.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        return lookup.get(key).map(h -> net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(h, held)).orElse(0);
    }

    /**
     * The level of a bow or crossbow enchantment the held gun takes by its own list (GunPowers), on a bolt's hit only:
     * Power, Punch and Flame act on shots, never on a melee blow or another power of the item.
     */
    private int gun(String enchantment) {
        if (current == null || current.trigger() != Trigger.ON_BOLT_HIT) return 0;
        return GunPowers.level(player, contentId, enchantment);
    }

    /** Quickcast: one tick off a left click mechanic's cooldown for each level. */
    @Override
    public int cooldownCut(MechanicDef m) {
        return m.trigger() == Trigger.ON_SWING ? level(QUICKCAST) : 0;
    }

    /** The steps that only show or sound, and so may still play on a player across the PvE line. */
    private static final java.util.Set<String> COSMETIC = java.util.Set.of("play_sound", "particle_shape", "spawn_particles", "sparkle");
    /** The steps that work on the entity struck whatever their target says, so the PvE line is checked against it. */
    private static final java.util.Set<String> ON_STRUCK = java.util.Set.of("combo", "crack_armour", "mark", "mark_pull", "bleed", "fairy_fire",
            "steal", "remove_effect", "shut_wings");

    /** The entity a step acts on: the hit entity for {@code target "hit"}, the acting player otherwise. */
    private LivingEntity targetOf(Step step) {
        return "hit".equals(step.param("target", "self")) && hit != null ? hit : player;
    }

    @Override
    public void perform(Step action) {
        if (halted) return;
        ServerLevel level = player.level();
        String aim = action.param("target", "self");
        // a bolt that burst on a block struck nobody: what was meant for the struck entity is skipped, not turned on the caster
        if ("hit".equals(aim) && hit == null && impact != null) return;
        if ("impact".equals(aim)) {
            if (impact != null) atImpact(level, action);
            return;
        }
        LivingEntity target = targetOf(action);
        // a PvE line (Pve): nothing reaches another player across it but a sound or particles
        if (target != player && Pve.apart(player, target) && !COSMETIC.contains(action.type())) return;
        // and the steps that act on the one struck whatever they aim at (a combo count, a mark, a theft)
        if (hit != null && ON_STRUCK.contains(action.type()) && Pve.apart(player, hit)) return;
        switch (action.type()) {
            case "play_sound" -> {
                var sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(action.param("sound", "")));
                if (sound != null) {
                    level.playSound(null, target.getX(), target.getY(), target.getZ(), sound, SoundSource.PLAYERS,
                            (float) action.decimalParam("volume", 1.0), (float) action.decimalParam("pitch", 1.0));
                }
            }
            case "apply_effect" -> BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(action.param("effect", "")))
                    .ifPresent(effect -> {
                        int ticks = action.intParam("duration", 100);
                        // Potency: what the weapon does to what it strikes lasts a quarter longer for each level
                        if ("hit".equals(action.param("target", "self")) && hit != null) ticks = ticks * (4 + level(POTENCY)) / 4;
                        var instance = new MobEffectInstance(effect, ticks, action.intParam("amplifier", 0));
                        boolean harmful = effect.value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL;
                        boolean onlyHurt = Boolean.parseBoolean(action.param("only_hurt", "false"));
                        int guard = action.intParam("root_guard", 0);
                        int rootTicks = ticks;
                        if ("area".equals(action.param("target", "self")) && Boolean.parseBoolean(action.param("mobs", "false"))) {
                            // every living thing around the entity struck (the caster when nothing was), never the caster
                            for (LivingEntity e : around(action)) {
                                if ((!onlyHurt || hurt.contains(e)) && (!harmful || mayAffect(e)) && RootGuard.allow(e, rootTicks, guard)) {
                                    e.addEffect(new MobEffectInstance(instance), player);
                                }
                            }
                        } else if ("area".equals(action.param("target", "self"))) {
                            double r = action.decimalParam("radius", 1);
                            boolean ownKingdom = Boolean.parseBoolean(action.param("same_kingdom", "false"));
                            var mine = ownKingdom ? kingdomOf.apply(player) : java.util.Optional.<String>empty();
                            // Players only, the caster included when the filters allow it.
                            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class,
                                    player.getBoundingBox().inflate(r), p -> p.isAlive() && p.distanceToSqr(player) <= r * r)) {
                                if (ownKingdom && p != player && !foundry.core.mechanics.Combat.sameKingdom(mine, kingdomOf.apply(p))) continue;
                                if (passesFilters(action, p) && (!onlyHurt || hurt.contains(p)) && (!harmful || mayAffect(p))
                                        && RootGuard.allow(p, rootTicks, guard)) {
                                    if (p == player) p.addEffect(new MobEffectInstance(instance));
                                    else p.addEffect(new MobEffectInstance(instance), player);
                                }
                            }
                        } else if ((!onlyHurt || hurt.contains(target)) && (!harmful || mayAffect(target))
                                && RootGuard.allow(target, rootTicks, guard)) {
                            if (target == player) target.addEffect(instance);
                            else target.addEffect(instance, player);
                            // invisibility from one of our weapons hides the whole player, gear and race looks too
                            if (effect.is(net.minecraft.world.effect.MobEffects.INVISIBILITY) && target instanceof ServerPlayer p) {
                                ArmourCloak.hide(p, ticks);
                            }
                        }
                    });
            case "damage" -> {
                // Spellpower: one more damage for each level on what the weapon strikes (magic weapons only take it)
                float amount = (float) action.decimalParam("amount", 1) + (hit != null ? level(SPELLPOWER) : 0);
                // a gun's Power (GunEnchants): a little more on a shot, and full damage further out
                int power = gun(foundry.core.GunEnchants.POWER);
                float powerDamage = (float) (foundry.core.GunEnchants.POWER_DAMAGE_PER_LEVEL * power);
                // a shot falls off: past far_from blocks from the caster it does far_amount
                if (action.params().containsKey("far_from") && target != player && target.distanceTo(player)
                        > action.decimalParam("far_from", 96) + foundry.core.GunEnchants.POWER_REACH_PER_LEVEL * power) {
                    amount = (float) action.decimalParam("far_amount", amount);
                }
                amount += powerDamage;
                if ("area".equals(action.param("target", "self"))) {
                    for (LivingEntity e : around(action)) harm(level, e, amount);
                    return;
                }
                // A hit that follows a melee swing lands inside the target's hit window, where vanilla only applies
                // the amount above the last hit. A bonus that must land in full asks to clear the window first.
                if (Boolean.parseBoolean(action.param("ignore_hit_delay", "false"))) target.damageCooldownTime = 0;
                boolean physical = Boolean.parseBoolean(action.param("physical", "false"));
                float through = physical ? (float) (amount * action.decimalParam("pierce", 0)) : 0f;
                // magic ignores armour; Runesteel shrugs off a share of it (PierceGuard)
                float landed = physical ? amount - through : PierceGuard.bluntMagic(target, amount - through);
                if (target.hurtServer(level, physical
                        ? level.damageSources().playerAttack(player) : level.damageSources().indirectMagic(player, player), landed)) {
                    hurt.add(target);
                    // armour piercing: the rest goes through armour, but only after the blow itself landed
                    if (through > 0 && target.isAlive()) {
                        target.damageCooldownTime = 0;
                        target.hurtServer(level, level.damageSources().indirectMagic(player, player), PierceGuard.blunt(target, through));
                    }
                    // a gun's Flame sets what the shot hurt alight; entities only, never a block
                    if (gun(foundry.core.GunEnchants.FLAME) > 0 && target.isAlive()) {
                        target.igniteForSeconds(foundry.core.GunEnchants.FLAME_SECONDS);
                    }
                }
            }
            case "knockback" -> {
                double strength = action.decimalParam("strength", 0.5), lift = action.decimalParam("lift", 0.2);
                // a gun's Punch knocks a shot's target further
                strength += foundry.core.GunEnchants.PUNCH_PER_LEVEL * gun(foundry.core.GunEnchants.PUNCH);
                List<LivingEntity> who = "area".equals(action.param("target", "self")) ? around(action)
                        : target == player ? List.of() : List.of(target);
                boolean yank = Boolean.parseBoolean(action.param("yank", "false"));
                boolean onlyHurtKnock = Boolean.parseBoolean(action.param("only_hurt", "false"));
                for (LivingEntity e : who) {
                    if (onlyHurtKnock && !hurt.contains(e)) continue;
                    // a push or a yank reaches a player only when the caster could hurt them now (spawn, a duel pit)
                    if (!mayAffect(e)) continue;
                    if (yank) Effects.yank(player, e, Effects.reeled(player, e, Math.abs(strength), action.decimalParam("reel", 0)), lift);
                    else Effects.knock(player, e, strength, lift);
                }
            }
            case "particle_shape" -> Effects.shape(level, player, "hit".equals(action.param("target", "self")) ? hit : null, action);
            case "spawn_particles" -> {
                var type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.parse(action.param("particle", "")));
                if (type instanceof net.minecraft.core.particles.SimpleParticleType simple) {
                    double spread = action.decimalParam("spread", 0.3);
                    level.sendParticles(simple, target.getX(), target.getY() + target.getBbHeight() / 2, target.getZ(),
                            action.intParam("count", 8), spread, spread, spread, action.decimalParam("speed", 0.02));
                }
            }
            case "send_message" -> {
                if (target instanceof ServerPlayer p) p.sendSystemMessage(Component.literal(action.param("message", "")), true);
            }
            case "ignite" -> {
                List<LivingEntity> who = "area".equals(aim) ? around(action) : target == player ? List.of() : List.of(target);
                ignite(who, action.intParam("seconds", 3));
            }
            case "chain" -> chain(level, action);
            case "heal" -> {
                if (player.isAlive()) player.heal((float) action.decimalParam("amount", 2));
            }
            case "pay_health" -> {
                // straight off the health bar, never below one: nothing to refuse, nothing that could kill
                float left = Math.max(1f, player.getHealth() - (float) action.decimalParam("amount", 2));
                if (player.isAlive() && left < player.getHealth()) player.setHealth(left);
            }
            case "launch_bolt" -> Bolts.launch(player, contentId, action);
            case "dash_strike" -> Quickdraw.strike(player, action, charge);
            case "parry" -> {
                if (current != null) Parry.open(player, contentId, index, current.cooldownTicks(), action);
            }
            case "crash" -> Tidewater.undertow(player, hit, action);
            case "lift" -> {
                Vec3 v = player.getDeltaMovement();
                double forward = action.decimalParam("forward", 0);
                Vec3 look = forward > 0 ? new Vec3(player.getLookAngle().x, 0, player.getLookAngle().z) : Vec3.ZERO;
                if (look.lengthSqr() > 1.0E-6) look = look.normalize().scale(forward);
                else look = Vec3.ZERO;
                player.setDeltaMovement(v.x + look.x, Math.max(0, v.y) + action.decimalParam("strength", 0.6), v.z + look.z);
                player.syncVelocity = true;
                player.resetFallDistance();
                FairyFlight.lifted(player);
            }
            case "refund_wingbeat" -> FairyFlight.refund(player, action.intParam("count", 1));
            case "goblin_eyes" -> GoblinEyes.want(player, action.intParam("radius", 8));
            case "set_cooldown" -> {
                // a bolt that burst on a block or fell short is a miss: the short recharge stands
                if (impact != null && hit == null) return;
                int mechanic = action.intParam("mechanic", 0);
                long readyAt = RUNNER.extend(player.getStringUUID(), contentId, mechanic, nowTick() + action.intParam("ticks", 20));
                AbilityBar.refunded(player, contentId, mechanic, readyAt);
            }
            case "shell_disc" -> SingingShell.swapDisc(player, contentId);
            case "bottle" -> Bottles.use(player);
            case "release_xp" -> XpBottles.release(player, contentId);
            case "shell_play" -> SingingShell.play(player, contentId);
            case "trinket" -> Trinkets.mark(player, action.param("kind", ""));
            case "sparkle" -> {
                if (hit instanceof ServerPlayer friend) Trinkets.sparkle(player, friend, action.intParam("seconds", 180) * 20);
            }
            case "whistle" -> Trinkets.whistle(player, action.decimalParam("radius", 32));
            // only on a blow that landed, and only on someone the slapper could push now (spawn, a duel pit)
            case "fish_slap" -> {
                if (target != player && hurt.contains(target) && mayAffect(target)) Trinkets.fishSlap(player, target);
            }
            case "wear" -> Charms.wear(player, contentId, action.intParam("amount", 1), action.intParam("every", 1));
            case "buff_food" -> FoodBuffs.feed(player, action.param("name", "food"), action.param("label", "Buff food"),
                    action.intParam("seconds", 600) * 20, action.decimalParam("hunger", 1), action.decimalParam("wear", 0),
                    action.decimalParam("health", 0));
            case "shut_wings" -> {
                if (hit instanceof ServerPlayer flyer && hurt.contains(hit) && flyer != player
                        && !FairyEnchants.dodges(flyer, player, net.minecraft.network.chat.Component.literal("the bola"))) {
                    Bola.shutWings(flyer, action.intParam("seconds", 5) * 20, action.intParam("immune", 8) * 20);
                }
            }
            case "consume_item" -> {
                if (!ArmsRuntime.consume(player, ArmsRuntime.itemOf(action.param("item", "minecraft:air")), action.intParam("count", 1))) {
                    halted = true;
                }
            }
            case "set_flag" -> ArmsRuntime.setFlag(player, contentId, action.param("flag", ""),
                    Boolean.parseBoolean(action.param("value", "true")));
            case "shockwave" -> shockwave(level, action);
            case "mark" -> {
                if (hit != null && hurt.contains(hit) && !FairyEnchants.dodges(hit, player, net.minecraft.network.chat.Component.literal("a thorn mark"))
                        && ArmsRuntime.mark(player, hit, action)) bloomed.add(action.param("name", "thorn"));
            }
            case "reveal" -> {
                player.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
                player.setInvisible(false);
            }
            case "thorns" -> ArmsRuntime.ward(player, action.intParam("window", 40), action.decimalParam("amount", 3));
            case "combo" -> {
                if (hit != null && hurt.contains(hit)) Combo.step(player, contentId, action.intParam("window", 30), action.intParam("steps", 3),
                        Boolean.parseBoolean(action.param("hold", "false")));
            }
            case "summon_steed" -> Steeds.summon(player);
            case "summon_ally" -> StoneAlly.call(player, action.intParam("seconds", 60) * 20, action.decimalParam("leash", 32));
            case "call_shoal" -> {
                if (ShoalConch.call(player, action.intParam("count", 6), action.decimalParam("radius", 16), action.intParam("seconds", 30) * 20) == 0) {
                    // no fish answered: the blow is free, and the rest of the run (the call) is skipped
                    int mechanic = action.intParam("mechanic", 0);
                    long readyAt = RUNNER.refund(player.getStringUUID(), contentId, mechanic, Long.MAX_VALUE / 4, nowTick());
                    AbilityBar.refunded(player, contentId, mechanic, readyAt);
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal("No fish answer."), true);
                    halted = true;
                }
            }
            case "crack_armour" -> {
                // only a full strength blow cracks (the Runesteel Warhammer)
                if (hit != null && hurt.contains(hit) && hit != player && Combo.fullNow(player)
                        && !FairyEnchants.dodges(hit, player, net.minecraft.network.chat.Component.literal("Crack"))) {
                    Crack.add(hit, action.decimalParam("share", 0.05), action.intParam("max_stacks", 3), action.intParam("ticks", 80));
                }
            }
            case "mark_pull" -> {
                if (hit != null && hurt.contains(hit) && hit != player) {
                    TidePull.mark(player, contentId, hit, action.intParam("window", 60), action.decimalParam("range", 20));
                }
            }
            case "pull" -> TidePull.pull(player, contentId, action.decimalParam("stop", 2));
            case "tether" -> {
                // only what the throw really hurt: a raised shield, a PvE race or spawn turns the hook away too
                if (hit != null && hurt.contains(hit) && hit != player && mayAffect(hit)) {
                    Tether.hook(player, hit, action.intParam("duration", 100), action.intParam("every", 10),
                            action.decimalParam("strength", 0.3), action.decimalParam("stop", 2.5), action.decimalParam("snap", 24));
                }
            }
            case "longship" -> Longships.place(player);
            case "coat_venom" -> Venoms.coat(player, contentId);
            case "bleed" -> {
                if (hit != null && hurt.contains(hit) && !FairyEnchants.dodges(hit, player, net.minecraft.network.chat.Component.literal("Bleed"))) {
                    Bleed.cut(player, hit, action.decimalParam("per_stack", 0.5), action.intParam("seconds", 4),
                            action.intParam("max_stacks", 3), colour(action, 0xB0101A));
                }
            }
            case "fairy_fire" -> {
                if (hit != null && hurt.contains(hit) && !FairyEnchants.dodges(hit, player, net.minecraft.network.chat.Component.literal("Fairy Fire"))) {
                    FairyFire.light(hit, action.intParam("ticks", 60), action.decimalParam("armour", 0.5), colour(action, 0xF59AC4));
                }
            }
            case "steal" -> {
                if (hit instanceof ServerPlayer victim && hurt.contains(hit) && victim != player) {
                    ArmsRuntime.steal(player, victim, action.intParam("cooldown", 100));
                }
            }
            case "hide_armour" -> ArmourCloak.hide(player, action.intParam("duration", 160));
            case "remove_effect" -> {
                // on the wielder (the Axe of Dwarven Lords clears poison while held)
                if ("self".equals(action.param("target", "hit"))) {
                    BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(action.param("effect", ""))).ifPresent(player::removeEffect);
                    return;
                }
                // only from what this power hurt, so land protection that refused the blow keeps the effect on
                if (hit == null || !hurt.contains(hit)) return;
                BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(action.param("effect", ""))).ifPresent(effect -> {
                    if (hit.removeEffect(effect) && hit.getAbsorptionAmount() > hit.getMaxAbsorption()) {
                        hit.setAbsorptionAmount(hit.getMaxAbsorption());
                    }
                });
            }
            case "give_item" -> {
                if (target instanceof Player p) {
                    var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(action.param("item", "")));
                    p.getInventory().placeItemBackInInventory(new ItemStack(item, action.intParam("count", 1)), net.minecraft.util.Prediction.SERVER_ONLY);
                } else {
                    FoundryMod.LOG.warn("Foundry: give_item skipped; the target is not a player.");
                }
            }
            default -> FoundryMod.LOG.warn("Foundry: no handler for action type {}; the registry and host are out of step.",
                    action.type());
        }
    }

    /**
     * Target "impact": the step acts around where the bolt landed. Effects, damage and knockback reach every living thing
     * within the radius of it (never the caster, narrowed by the filters); a sound or a shape plays at the spot.
     */
    private void atImpact(ServerLevel level, Step action) {
        switch (action.type()) {
            case "play_sound" -> {
                var sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(action.param("sound", "")));
                if (sound != null) {
                    level.playSound(null, impact.x, impact.y, impact.z, sound, SoundSource.PLAYERS,
                            (float) action.decimalParam("volume", 1.0), (float) action.decimalParam("pitch", 1.0));
                }
            }
            case "particle_shape" -> Effects.shapeAt(level, player, impact, 1, action);
            case "apply_effect" -> BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(action.param("effect", "")))
                    .ifPresent(effect -> {
                        // Potency stretches it, as on a struck target
                        int ticks = action.intParam("duration", 100) * (4 + level(POTENCY)) / 4;
                        boolean harmful = effect.value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL;
                        boolean onlyHurt = Boolean.parseBoolean(action.param("only_hurt", "false"));
                        int guard = action.intParam("root_guard", 0);
                        for (LivingEntity e : nearImpact(action)) {
                            if ((!onlyHurt || hurt.contains(e)) && (!harmful || mayAffect(e)) && RootGuard.allow(e, ticks, guard)) {
                                e.addEffect(new MobEffectInstance(effect, ticks, action.intParam("amplifier", 0)), player);
                            }
                        }
                    });
            case "damage" -> {
                float amount = (float) action.decimalParam("amount", 1) + level(SPELLPOWER);
                for (LivingEntity e : nearImpact(action)) harm(level, e, amount);
            }
            case "ignite" -> ignite(nearImpact(action), action.intParam("seconds", 3));
            case "knockback" -> {
                for (LivingEntity e : nearImpact(action)) {
                    if (!mayAffect(e)) continue;
                    Effects.knockFrom(impact, player, e, action.decimalParam("strength", 0.5), action.decimalParam("lift", 0.2));
                }
            }
            default -> { }
        }
    }

    /**
     * The Quake Maul's slam. Its damage is a physical blow from the wielder with the weapon in hand, so armour and Breach
     * judge it as they judge the melee hit, Smite and Bane add their vanilla bonus against their mobs, Density adds 1 a
     * level, and the weapon's after hit enchantments (Fire Aspect, Bane's slowness) follow each target it hurt. Wind
     * Burst throws the wielder up after it. With no sky above, the recharge is cut to deep_cooldown.
     */
    private void shockwave(ServerLevel level, Step action) {
        ItemStack weapon = player.getMainHandItem();
        var lookup = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        int density = lookup.get(net.minecraft.world.item.enchantment.Enchantments.DENSITY)
                .map(h -> net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(h, weapon)).orElse(0);
        boolean deep = ArmsRuntime.shockwave(player, action, e -> passesFilters(action, e, player), (e, amount) -> {
            var source = level.damageSources().playerAttack(player);
            float total = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(level, weapon, e, source, amount + density);
            e.damageCooldownTime = 0;
            if (!e.hurtServer(level, source, total)) return false;
            hurt.add(e);
            net.minecraft.world.item.enchantment.EnchantmentHelper.doPostAttackEffectsWithItemSource(level, e, source, weapon);
            return true;
        });
        Tidewater.windBurst(player);
        if (deep && current != null && action.params().containsKey("deep_cooldown")) {
            long cut = current.cooldownTicks() - action.intParam("deep_cooldown", current.cooldownTicks());
            if (cut > 0) {
                long readyAt = RUNNER.refund(player.getStringUUID(), contentId, index, cut, nowTick());
                AbilityBar.refunded(player, contentId, index, readyAt);
            }
        }
    }

    /** Magic damage credited to the caster; what it actually harmed is remembered for ignite and only_hurt. */
    /** An action's colour as RGB, or the fallback. */
    private static int colour(Step action, int fallback) {
        String c = action.param("colour", "");
        try {
            return c.startsWith("#") ? Integer.parseInt(c.substring(1), 16) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void harm(ServerLevel level, LivingEntity e, float amount) {
        if (e.hurtServer(level, level.damageSources().indirectMagic(player, player), PierceGuard.bluntMagic(e, amount))) hurt.add(e);
    }

    /**
     * A push, a pull or a harmful effect reaches a player only when the caster could hurt them now
     * ({@link foundry.api.FoundryProtection}: spawn, admin godmode, friendly fire, a duel pit). Not whether this run's own
     * hit landed: a player just hit is briefly immune to more damage, and a yank or a blast must still move them then.
     * Mobs and the caster are never asked.
     */
    private boolean mayAffect(LivingEntity e) {
        return foundry.api.FoundryProtection.mayAffect(player, e);
    }

    /** Sets alight what this run has hurt, among {@code who}. Entities only: no block is ever touched. */
    private void ignite(List<LivingEntity> who, int seconds) {
        for (LivingEntity e : who) {
            if (e != player && e.isAlive() && hurt.contains(e)) e.igniteForSeconds(seconds);
        }
    }

    /**
     * The chain action: from the entity struck, jump to the nearest living thing within radius that has not been struck
     * yet, up to jumps times. Each jump is magic damage credited to the caster, falloff times the one before, with a line
     * of dust between the two and a chance to set the new one alight. A refused hit still lets the chain go on through it.
     */
    private void chain(ServerLevel level, Step action) {
        if (hit == null) return;
        int jumps = action.intParam("jumps", 3);
        double r = action.decimalParam("radius", 5);
        double amount = action.decimalParam("amount", 4) + level(SPELLPOWER);
        double falloff = action.decimalParam("falloff", 0.8);
        int igniteSeconds = action.intParam("ignite_seconds", 0);
        double igniteChance = action.decimalParam("ignite_chance", 1);
        int colour = Integer.parseInt(action.param("colour", "#E8F4FF").substring(1), 16);
        var dust = new net.minecraft.core.particles.DustParticleOptions(colour, 0.8f);
        java.util.Set<LivingEntity> struck = new java.util.HashSet<>();
        struck.add(hit);
        LivingEntity from = hit;
        for (int i = 0; i < jumps; i++) {
            LivingEntity source = from;
            LivingEntity next = level.getEntitiesOfClass(LivingEntity.class, source.getBoundingBox().inflate(r),
                            e -> e != player && !struck.contains(e) && e.isAlive() && !e.isSpectator()
                                    && e.distanceToSqr(source) <= r * r && passesFilters(action, e, player))
                    .stream().min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(source))).orElse(null);
            if (next == null) return;
            struck.add(next);
            Effects.line(level, dust, source.getEyePosition().subtract(0, 0.3, 0), next.getEyePosition().subtract(0, 0.3, 0));
            harm(level, next, (float) amount);
            if (igniteSeconds > 0 && hurt.contains(next) && player.getRandom().nextDouble() < igniteChance) {
                next.igniteForSeconds(igniteSeconds);
            }
            amount *= falloff;
            from = next;
        }
    }

    /** Every living thing within the step's radius of the impact, measured to the nearest point of its body. */
    private List<LivingEntity> nearImpact(Step action) {
        double r = action.decimalParam("radius", 3);
        return player.level().getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(impact, impact).inflate(r),
                e -> e != player && e.isAlive() && !e.isSpectator()
                        && e.getBoundingBox().distanceToSqr(impact) <= r * r && passesFilters(action, e, player));
    }

    /**
     * The living things an area action reaches: within {@code radius} of the entity struck (or of the caster when
     * nothing was struck), never the caster, alive and not spectating, and passing the permission filters.
     */
    private List<LivingEntity> around(Step action) {
        double r = action.decimalParam("radius", 3);
        LivingEntity centre = hit != null ? hit : player;
        return player.level().getEntitiesOfClass(LivingEntity.class, centre.getBoundingBox().inflate(r),
                e -> e != player && e.isAlive() && !e.isSpectator() && e.distanceToSqr(centre) <= r * r && passesFilters(action, e, player));
    }

    /** Adds an error for every sound, effect or item id a mechanic names that Minecraft does not have. */
    static ContentSet checkReferences(ContentSet set) {
        List<Problem> problems = new ArrayList<>(set.problems());
        set.items().values().forEach(def -> {
            for (MechanicDef m : def.mechanics()) {
                for (Step a : m.actions()) {
                    switch (a.type()) {
                        case "play_sound" -> missing(problems, def.id(), "sound", a.param("sound", ""),
                                BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.parse(a.param("sound", ""))));
                        case "apply_effect", "remove_effect" -> missing(problems, def.id(), "effect", a.param("effect", ""),
                                BuiltInRegistries.MOB_EFFECT.containsKey(Identifier.parse(a.param("effect", ""))));
                        case "give_item" -> missing(problems, def.id(), "item", a.param("item", ""),
                                BuiltInRegistries.ITEM.containsKey(Identifier.parse(a.param("item", ""))));
                        case "spawn_particles" -> particle(problems, def.id(), a.param("particle", ""));
                        case "particle_shape" -> {
                            if (a.params().containsKey("particle")) particle(problems, def.id(), a.param("particle", ""));
                        }
                        case "launch_bolt" -> {
                            if (a.params().containsKey("particle")) particle(problems, def.id(), a.param("particle", ""));
                            if (a.params().containsKey("model")) {
                                missing(problems, def.id(), "item", a.param("model", ""),
                                        BuiltInRegistries.ITEM.containsKey(Identifier.parse(a.param("model", "")))
                                                || set.items().containsKey(foundry.core.Ident.parse(a.param("model", ""))));
                            }
                        }
                        default -> { }
                    }
                }
            }
        });
        java.util.Set<String> bad = new java.util.HashSet<>();
        problems.stream().skip(set.problems().size()).filter(Problem::blocking).forEach(p -> bad.add(p.content()));
        var kept = new java.util.LinkedHashMap<>(set.items());
        kept.keySet().removeIf(id -> bad.contains(id.toString()));
        var sources = new java.util.LinkedHashMap<>(set.sources());
        sources.keySet().removeIf(id -> bad.contains(id.toString()));
        var furniture = new java.util.LinkedHashMap<>(set.furniture());
        furniture.values().removeIf(f -> !kept.containsKey(f.placedBy()));
        return new ContentSet(java.util.Map.copyOf(kept), set.recipes(), List.copyOf(problems),
                java.util.Map.copyOf(sources), java.util.Map.copyOf(furniture));
    }

    private static void particle(List<Problem> problems, Ident id, String value) {
        var type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.parse(value));
        if (!(type instanceof net.minecraft.core.particles.SimpleParticleType)) {
            problems.add(Problem.error(id.toString(), "mechanics", "There is no plain particle called " + value + ".",
                    "Use a particle that needs no options, such as minecraft:end_rod, minecraft:happy_villager or minecraft:heart."));
        }
    }

    private static void missing(List<Problem> problems, Ident id, String what, String value, boolean exists) {
        if (!exists) {
            problems.add(Problem.error(id.toString(), "mechanics", "There is no " + what + " called " + value + ".",
                    "Check the spelling; use /give or the wiki for real ids."));
        }
    }
}
