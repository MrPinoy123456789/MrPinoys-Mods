package foundry.mc;

import foundry.core.NetherMobRules;
import foundry.core.NetherMobRules.Rule;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.cubemob.AbstractCubeMob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;

/**
 * Our nether mobs on the server (rules in {@link NetherMobRules}). Event driven only:
 *
 * <ul>
 *   <li><b>On load, once.</b> When a mob of a listed type loads, its rule is found from its type and its Incendium
 *   structure tag, or (for the few biome rules) the biome at its feet; it is given its name, size, stats, gear and
 *   effect, and tagged {@link NetherMobRules#STAMPED} so no later load looks at it again. Every other mob costs one set
 *   lookup.</li>
 *   <li><b>Sludgers.</b> A magma cube that loads in the Toxic Heap becomes a slime of the same size at the end of that
 *   tick, while fewer than {@link NetherMobRules#SLUDGER_CAP} are loaded (a count kept as they load and unload, never a
 *   recount). A Sludger's hit poisons what it hurt, in the damage event.</li>
 *   <li><b>Flue Keepers</b> get their ray goal again each time they load (goals are not saved).</li>
 *   <li><b>Drops.</b> When a player kills a stamped mob, its rule's extra drops roll once.</li>
 * </ul>
 */
public final class NetherMobs {
    private static final Set<UUID> SLUDGERS = new HashSet<>();
    private static final List<AbstractCubeMob> TO_CONVERT = new ArrayList<>();
    /** The cap, changeable by a test. */
    public static int sludgerCap = NetherMobRules.SLUDGER_CAP;

    private NetherMobs() {}

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> loaded(entity, level));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> SLUDGERS.remove(entity.getUUID()));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (taken > 0 && source.getEntity() instanceof Mob mob && mob.entityTags().contains(NetherMobRules.SLUDGER)
                    && !entity.entityTags().contains(NetherMobRules.SLUDGER)) {
                sludge(entity);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof Mob mob && source.getEntity() instanceof ServerPlayer && mob.level() instanceof ServerLevel level) {
                Rule r = ruleOf(mob);
                if (r != null) drops(level, mob, r);
            }
        });
    }

    private static void loaded(Entity entity, ServerLevel level) {
        if (!(entity instanceof Mob mob)) return;
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if (!NetherMobRules.TYPES.contains(type)) return;
        if (mob.entityTags().contains(NetherMobRules.STAMPED)) {
            revive(mob);
            return;
        }
        String biome = null;
        boolean fortress = false;
        if (NetherMobRules.BIOME_TYPES.contains(type)) {
            biome = biomeAt(level, mob.blockPosition());
            if (NetherMobRules.INFERNAL_DUNES.equals(biome) && type.equals("minecraft:blaze")) fortress = inFortress(level, mob.blockPosition());
        }
        examine(mob, biome, fortress);
    }

    /**
     * Finds and applies the rule for a mob that has not been stamped yet; {@code biome} may be null. True when a rule
     * applied (a magma cube's conversion is queued for the end of the tick). Public so a test can drive it.
     */
    public static boolean examine(Mob mob, String biome, boolean inFortress) {
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        Rule r = NetherMobRules.match(type, mob.entityTags(), biome, inFortress);
        if (r == null) return false;
        if (r.kind() == NetherMobRules.Kind.SLUDGE_CONVERT) {
            if (!(mob instanceof AbstractCubeMob cube) || !NetherMobRules.roomForSludger(SLUDGERS.size() + TO_CONVERT.size(), sludgerCap)) {
                return false;
            }
            TO_CONVERT.add(cube);
            return true;
        }
        stamp(mob, r);
        return true;
    }

    /** Gives a mob its rule: name, stats, gear, effect, tags, and any behaviour. */
    static void stamp(Mob mob, Rule r) {
        mob.addTag(NetherMobRules.STAMPED);
        mob.addTag("foundry.rule." + NetherMobRules.RULES.indexOf(r));
        mob.setCustomName(Component.literal(r.name()));
        mob.setCustomNameVisible(false);
        if (r.scale() > 0) base(mob, Attributes.SCALE, r.scale());
        if (r.armor() > 0) base(mob, Attributes.ARMOR, r.armor());
        if (r.speed() > 0) base(mob, Attributes.MOVEMENT_SPEED, r.speed());
        if (r.follow() > 0) base(mob, Attributes.FOLLOW_RANGE, r.follow());
        if (r.health() > 0) {
            base(mob, Attributes.MAX_HEALTH, r.health());
            mob.setHealth(mob.getMaxHealth());
        }
        for (var g : r.gear()) {
            if (g.chance() < 1 && mob.getRandom().nextDouble() >= g.chance()) continue;
            ItemStack stack = stack(mob, g.item());
            if (stack == null) continue;
            EquipmentSlot slot = EquipmentSlot.valueOf(NetherMobRules.SLOTS.get(g.slot()));
            mob.setItemSlot(slot, stack);
            mob.setDropChance(slot, g.dropChance());
        }
        if (!r.effect().isEmpty()) {
            BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(r.effect())).ifPresent(e ->
                    mob.addEffect(new MobEffectInstance(e, MobEffectInstance.INFINITE_DURATION, 0, false, false)));
        }
        if (r.kind() == NetherMobRules.Kind.SLUDGER) mob.addTag(NetherMobRules.SLUDGER);
        if (r.kind() == NetherMobRules.Kind.FLUE_KEEPER) mob.addTag(NetherMobRules.FLUE_KEEPER);
        mob.setPersistenceRequired();
        revive(mob);
    }

    /** What a stamped mob needs again on every load: the Flue Keeper's ray and the Sludger count. */
    private static void revive(Mob mob) {
        if (mob.entityTags().contains(NetherMobRules.FLUE_KEEPER)) {
            var goals = ((foundry.mixin.MobGoals) mob).foundry$goals();
            if (goals.getAvailableGoals().stream().noneMatch(w -> w.getGoal() instanceof FlueRayGoal)) goals.addGoal(3, new FlueRayGoal(mob));
        }
        if (mob.entityTags().contains(NetherMobRules.SLUDGER)) SLUDGERS.add(mob.getUUID());
    }

    /** Turns the queued magma cubes into Sludgers: a slime of the same size where each stood. */
    static void tick(MinecraftServer server) {
        if (TO_CONVERT.isEmpty()) return;
        var due = new ArrayList<>(TO_CONVERT);
        TO_CONVERT.clear();
        for (AbstractCubeMob cube : due) {
            if (cube.isRemoved() || !cube.isAlive() || !(cube.level() instanceof ServerLevel level)) continue;
            var slime = EntityTypes.SLIME.create(level, EntitySpawnReason.CONVERSION);
            if (slime == null) continue;
            slime.setSize(cube.getSize(), true);
            slime.snapTo(cube.getX(), cube.getY(), cube.getZ(), cube.getYRot(), cube.getXRot());
            Rule r = NetherMobRules.RULES.stream().filter(x -> x.kind() == NetherMobRules.Kind.SLUDGER).findFirst().orElseThrow();
            stamp(slime, r);
            cube.discard();
            level.addFreshEntity(slime);
        }
    }

    /** The Sludger's touch: whatever it hurts (a player, a golem) is poisoned; the undead shrug it off, as ever. */
    static void sludge(net.minecraft.world.entity.LivingEntity victim) {
        victim.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.POISON, NetherMobRules.SLUDGE_POISON_TICKS,
                NetherMobRules.SLUDGE_POISON_LEVEL));
    }

    private static void drops(ServerLevel level, Mob mob, Rule r) {
        for (var d : r.drops()) {
            if (mob.getRandom().nextDouble() >= d.chance()) continue;
            ItemStack stack = stack(mob, d.item());
            if (stack != null) level.addFreshEntity(new ItemEntity(level, mob.getX(), mob.getY() + 0.5, mob.getZ(), stack));
        }
    }

    /** True for our Sandspark (Incendium's desert blaze), which Incendium's Torch of Lunacy blinds. */
    static boolean isSandspark(net.minecraft.world.entity.Entity e) {
        if (!(e instanceof Mob mob)) return false;
        Rule r = ruleOf(mob);
        return r != null && r.name().equals("Sandspark");
    }

    /** The rule a stamped mob was given, or null. */
    static Rule ruleOf(Mob mob) {
        for (String t : mob.entityTags()) {
            if (!t.startsWith("foundry.rule.")) continue;
            try {
                int i = Integer.parseInt(t.substring("foundry.rule.".length()));
                return i >= 0 && i < NetherMobRules.RULES.size() ? NetherMobRules.RULES.get(i) : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** Sludgers loaded now (for tests). */
    public static int sludgers() {
        return SLUDGERS.size();
    }

    /** A gear or drop stack: an {@code incendium:} id is one of Incendium's item loot tables, rolled as Incendium makes it. */
    private static ItemStack stack(Mob mob, String id) {
        if (id.startsWith("incendium:")) {
            return mob.level() instanceof ServerLevel level ? IncendiumLoot.roll(level, id, mob) : null;
        }
        Item item = item(id);
        return item == null ? null : new ItemStack(item);
    }

    private static Item item(String id) {
        if (id.startsWith("minecraft:")) {
            var it = BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
            return it == net.minecraft.world.item.Items.AIR ? null : it;
        }
        return FoundryItems.get(foundry.core.Ident.parse(id));
    }

    private static void base(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double value) {
        var a = mob.getAttribute(attribute);
        if (a != null) a.setBaseValue(value);
    }

    private static String biomeAt(ServerLevel level, BlockPos pos) {
        Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>> key = level.getBiome(pos).unwrapKey();
        return key.map(k -> k.identifier().toString()).orElse(null);
    }

    private static boolean inFortress(ServerLevel level, BlockPos pos) {
        return level.structureManager().getStructureWithPieceAt(pos, h -> h.is(BuiltinStructures.FORTRESS)).isValid();
    }

    static void clear() {
        SLUDGERS.clear();
        TO_CONVERT.clear();
    }
}
