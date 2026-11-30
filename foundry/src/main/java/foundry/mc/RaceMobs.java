package foundry.mc;

import foundry.core.RaceMobRules;
import foundry.core.RaceMobRules.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Hostile mobs of the races (table in {@link RaceMobRules}): a skeleton with a dwarf's beard, a small zombie with goblin
 * ears and a sack, a drowned with merfolk fins and a trident, a witch in a Shel'dorian hat. Event driven, no clock:
 *
 * <ul>
 *   <li><b>Wild.</b> A mob of a listed type the world spawned on its own (marked by foundry.mixin.NaturalSpawnMark) gets
 *   one roll when it first loads: 3 in 100 become the race mob for that place (dwarves deep and in the mountains, fae
 *   and fairies in forests, goblins on plains, badlands and deserts, Skarn on coasts and mountains, merfolk in water,
 *   Drakari in the Nether, any witch a Hexer). Never on kingdom land (Charter's public map), never a spawner, spawn egg,
 *   command or another mod's mob, nor one with a tag or name of its own (Incendium's structure mobs).</li>
 *   <li><b>Minions.</b> The Nether Warden calls them with {@link #spawn}.</li>
 *   <li><b>Looks.</b> The head look sits in the head slot; back looks (and a witch's hat) ride as displays
 *   ({@link MobRig}), put back each time the mob loads. Nothing it wears or holds ever drops.</li>
 *   <li><b>Weapons.</b> It holds its race's own Foundry weapon (owner 2026-11-30), tier 1 in the wild and tier 2 when
 *   the Nether Warden calls it, and its melee blow is that weapon's: the weapon's attack damage counts through its
 *   attribute modifiers. A weapon's abilities never fire for a mob (they are for a player's hand). The weapon is marked
 *   ({@link #MOB_WEAPON}) and never drops: every slot's drop chance is 0, the mob cannot pick up loot (so it never
 *   swaps the weapon for something else), and any marked weapon that reaches the ground by some other route is removed
 *   as it lands. A race mob from before this is armed when it next loads.</li>
 *   <li><b>Traits.</b> Set once when it is made (size, health, knockback, a lasting effect), and on its hits.</li>
 *   <li><b>Drops.</b> Its own vanilla drops; killed by a player (the killing blow, so a fall or lava farm earns nothing
 *   more), also its race crafting parts and, 5 in 100 (a Warden minion 10, with its parts rolled twice), its rare vanilla
 *   treasure ({@link RaceMobRules#roll}); and 1 in 20 a Soul Shard (never a Warden minion nor a Drakari Wight).</li>
 * </ul>
 *
 * Bedrock players see the plain base mob with its name: Geyser draws neither worn models on mobs nor displays.
 */
public final class RaceMobs {
    private RaceMobs() {}

    private static final String KIND_PREFIX = "foundry.race_mob.";
    /** Marks a race mob's weapon (in the stack's custom data), so it can never be taken from the world. */
    public static final String MOB_WEAPON = "foundry_race_mob_weapon";
    private static final Map<UUID, MobRig.Rig> RIGS = new HashMap<>();
    private static final Random RANDOM = new Random();
    /** The loot rolls (0 to 1). A test may replace it to force every drop. */
    public static java.util.function.DoubleSupplier lootRoll = RANDOM::nextDouble;
    /** The wild roll. A test may replace it to force or stop a swap. */
    public static java.util.function.DoubleSupplier wildRoll = RANDOM::nextDouble;
    /** Whether a kingdom holds the spot; Charter's public map. A test may replace it. */
    public static CinderWarden.LandCheck landCheck = (d, x1, z1, x2, z2) -> CinderWarden.landCheck.held(d, x1, z1, x2, z2);

    /** Marked weapons that reached the ground, removed at the end of the tick (not inside the load callback). */
    private static final java.util.List<net.minecraft.world.entity.Entity> STRAYS = new java.util.ArrayList<>();

    static void register() {
        RaceMobAbilities.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (STRAYS.isEmpty()) return;
            for (var e : STRAYS) if (!e.isRemoved()) e.discard();
            STRAYS.clear();
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // a race mob's weapon on the ground by any route: it is not the players' to take
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity drop && isMobWeapon(drop.getItem())) {
                // not inside the load callback itself: at the end of this tick
                STRAYS.add(drop);
                return;
            }
            if (!(entity instanceof Mob mob)) return;
            var tags = mob.entityTags();
            if (tags.contains(RaceMobRules.TAG)) {
                Kind kind = kindOf(mob);
                if (kind != null) {
                    rig(mob, kind);
                    RaceMobAbilities.install(mob, kind);
                    // a race mob from before the weapons (or one whose hand was emptied) is armed again
                    if (!isMobWeapon(mob.getMainHandItem())) arm(mob, kind);
                }
                return;
            }
            if (!tags.contains(RaceMobRules.NATURAL)) return;
            mob.removeTag(RaceMobRules.NATURAL);
            boolean own = !mob.entityTags().isEmpty() || mob.hasCustomName();
            // the roll first, so the land map is read for 3 in 100 spawns only
            if (own || wildRoll.getAsDouble() >= RaceMobRules.WILD_CHANCE) return;
            String type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
            var kind = RaceMobRules.forSpawn(type, themes(level, mob.blockPosition()));
            if (kind.isEmpty()) return;
            BlockPos p = mob.blockPosition();
            boolean held = landCheck.held(level.dimension().identifier().toString(), p.getX(), p.getZ(), p.getX(), p.getZ());
            if (!RaceMobRules.wildSwap(true, false, held, 0)) return;
            dress(mob, kind.get());
            rig(mob, kind.get());
            RaceMobAbilities.install(mob, kind.get());
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            var rig = RIGS.remove(entity.getUUID());
            if (rig != null) MobRig.detach(rig);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (taken <= 0 || !(source.getEntity() instanceof Mob attacker)) return;
            if (!attacker.entityTags().contains(RaceMobRules.TAG)) return;
            Kind kind = kindOf(attacker);
            if (kind != null) onHit(attacker, kind, entity);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof Mob mob) || !mob.entityTags().contains(RaceMobRules.TAG)) return;
            // a player's kill: its race parts and, rarely, its treasure
            if (source.getEntity() instanceof ServerPlayer && mob.level() instanceof ServerLevel lootLevel) {
                Kind looted = kindOf(mob);
                if (looted != null) {
                    for (var r : RaceMobRules.roll(looted, mob.entityTags().contains(NetherWarden.ADD_TAG), lootRoll)) {
                        ItemStack stack = make(lootLevel, r);
                        if (!stack.isEmpty()) mob.spawnAtLocation(lootLevel, stack);
                    }
                }
            }
            // the Warden's minions never drop a shard (owner 2026-11-27), so a long fight is not a key farm
            if (mob.entityTags().contains(NetherWarden.ADD_TAG)) return;
            // nor a Drakari Wight: fortress wither skeleton farms would make it a key engine (master's call 2026-11-28)
            Kind dead = kindOf(mob);
            if (dead != null && !dead.dropsShard()) return;
            if (!(source.getEntity() instanceof ServerPlayer)) return;
            if (!(mob.level() instanceof ServerLevel level)) return;
            if (RANDOM.nextDouble() < RaceMobRules.SHARD_CHANCE) {
                ItemStack shard = stack(foundry.core.NetherWardenPlan.SOUL_SHARD, 1);
                if (!shard.isEmpty()) mob.spawnAtLocation(level, shard);
            }
        });
    }

    /** The themes of a spawn spot (see {@link RaceMobRules#THEMES}). */
    public static Set<String> themes(ServerLevel level, BlockPos pos) {
        Set<String> out = new HashSet<>();
        var biome = level.getBiome(pos);
        if (biome.is(BiomeTags.IS_NETHER)) out.add("nether");
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE)) out.add("forest");
        if (biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(BiomeTags.IS_HILL)) out.add("mountain");
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN) || biome.is(BiomeTags.IS_RIVER)) out.add("water");
        if (biome.is(BiomeTags.IS_BEACH)) out.add("coast");
        if (biome.is(BiomeTags.IS_BADLANDS)) out.add("badlands");
        if (biome.is(BiomeTags.IS_SAVANNA)) out.add("plains");
        String name = biome.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        if (name.contains("plains") || name.equals("meadow")) out.add("plains");
        if (name.equals("desert")) out.add("desert");
        if (name.contains("swamp")) out.add("swamp");
        if (name.contains("stony_shore")) out.add("coast");
        if (!out.contains("nether") && pos.getY() < 0) out.add("deep");
        return out;
    }

    /**
     * Spawns a race mob of a kind at a spot, ready to fight, or null when the type will not make one. Extra tags go on
     * before it is added, so a load listener sees them (the Nether Warden's ownership tag).
     */
    public static Mob spawn(ServerLevel level, Kind kind, double x, double y, double z, String... tags) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(kind.base()));
        if (!(type.create(level, EntitySpawnReason.MOB_SUMMONED) instanceof Mob mob)) return null;
        mob.snapTo(x, y, z, RANDOM.nextFloat() * 360f, 0f);
        for (String t : tags) mob.addTag(t);
        dress(mob, kind);
        level.addFreshEntity(mob);
        return mob;
    }

    /** Turns a mob into a race mob of a kind: name, size, health, trait, looks and weapon, nothing of it droppable. */
    public static void dress(Mob mob, Kind kind) {
        mob.addTag(RaceMobRules.TAG);
        mob.addTag(KIND_PREFIX + kind.id());
        mob.setCustomName(Component.literal(kind.name()));
        mob.setCustomNameVisible(false);
        set(mob, Attributes.SCALE, kind.scale());
        if (kind.bonusHealth() > 0) {
            var a = mob.getAttribute(Attributes.MAX_HEALTH);
            if (a != null) {
                a.setBaseValue(a.getBaseValue() + kind.bonusHealth());
                mob.setHealth(mob.getMaxHealth());
            }
        }
        switch (kind.trait()) {
            case STURDY -> set(mob, Attributes.KNOCKBACK_RESISTANCE, RaceMobRules.STURDY_KNOCKBACK_RESIST);
            case HEAVY -> {
                add(mob, Attributes.ATTACK_DAMAGE, RaceMobRules.HEAVY_DAMAGE);
                set(mob, Attributes.ATTACK_KNOCKBACK, RaceMobRules.HEAVY_KNOCKBACK);
            }
            case GLIDE -> mob.addEffect(forever(MobEffects.SLOW_FALLING));
            case SWIM -> mob.addEffect(forever(MobEffects.DOLPHINS_GRACE));
            default -> {}
        }
        if (kind.head() != null && !(mob instanceof Witch)) {
            ItemStack look = stack(kind.head(), 1);
            if (!look.isEmpty()) mob.setItemSlot(EquipmentSlot.HEAD, HeadVisual.marked(look));
        }
        arm(mob, kind);
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
    }

    /**
     * Puts the kind's race weapon in the mob's hand, marked and never droppable, and stops the mob picking up loot (a mob
     * that picks up a better item swaps it into its hand). A Warden minion holds a tier better.
     */
    public static void arm(Mob mob, Kind kind) {
        mob.setCanPickUpLoot(false);
        String id = RaceMobRules.weaponFor(kind, mob.entityTags().contains(NetherWarden.ADD_TAG));
        if (id == null) return;
        ItemStack weapon = stack(id, 1);
        if (weapon.isEmpty()) return;
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, weapon,
                t -> t.putBoolean(MOB_WEAPON, true));
        mob.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        mob.setDropChance(EquipmentSlot.MAINHAND, 0f);
    }

    /** True for a race mob's weapon (marked when it was put in the mob's hand). */
    public static boolean isMobWeapon(ItemStack stack) {
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(MOB_WEAPON, false);
    }

    /** A trait on a race mob's hit (melee, or its arrow or trident). */
    static void onHit(Mob attacker, Kind kind, LivingEntity hit) {
        switch (kind.trait()) {
            case PULL -> {
                Vec3 toward = attacker.position().subtract(hit.position()).multiply(1, 0, 1);
                if (toward.lengthSqr() > 1e-4) {
                    toward = toward.normalize().scale(RaceMobRules.PULL_STRENGTH);
                    hit.push(toward.x, 0.1, toward.z);
                    if (hit instanceof ServerPlayer) hit.syncVelocity = true;
                }
            }
            case SLOW -> hit.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, RaceMobRules.SLOW_TICKS, 0), attacker);
            case IGNITE -> hit.igniteForSeconds(RaceMobRules.IGNITE_SECONDS);
            case HEX -> hit.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, RaceMobRules.HEX_TICKS, 0), attacker);
            default -> {}
        }
        if (RaceMobRules.abilityOf(kind) == RaceMobRules.Ability.VENOM) RaceMobAbilities.venom(attacker, hit);
    }

    /** The kind a race mob was made as, or null. */
    public static Kind kindOf(Mob mob) {
        for (String t : mob.entityTags()) {
            if (t.startsWith(KIND_PREFIX)) return RaceMobRules.byId(t.substring(KIND_PREFIX.length())).orElse(null);
        }
        return null;
    }

    /**
     * The displays a race mob wears: its back look 1.2 blocks up and a little back on a 32 pixel humanoid (as on a player),
     * and a witch's hat on its head (a witch draws nothing in the head slot).
     */
    private static void rig(Mob mob, Kind kind) {
        if (RIGS.containsKey(mob.getUUID())) return;
        List<MobRig.Piece> pieces = new ArrayList<>();
        if (kind.back() != null) {
            ItemStack back = stack(kind.back(), 1);
            float behind = kind.back().contains("wings") ? 5.8f : 2.4f;
            if (!back.isEmpty()) pieces.add(new MobRig.Piece(back, 0f, 20.5f, behind, false, 1.34f, false));
        }
        if (kind.head() != null && mob instanceof Witch) {
            ItemStack hat = stack(kind.head(), 1);
            if (!hat.isEmpty()) pieces.add(new MobRig.Piece(hat, 0f, 30f, 0f, true, 0.625f, false));
        }
        if (!pieces.isEmpty()) RIGS.put(mob.getUUID(), MobRig.attach(mob, 32f, pieces));
    }

    /** For tests: whether a mob has its displays drawn. */
    public static boolean rigged(Mob mob) {
        return RIGS.containsKey(mob.getUUID());
    }

    /** One rolled drop made as an item: plain, enchanted at the rare level, or one random Hexer potion. */
    static ItemStack make(ServerLevel level, RaceMobRules.Rolled r) {
        ItemStack stack = stack(r.item(), r.count());
        if (stack.isEmpty()) return stack;
        switch (r.make()) {
            // only what an enchanting table offers: never a treasure (Frost Walker) or a weapon only enchant (Wind Burst)
            case ENCHANTED -> stack = net.minecraft.world.item.enchantment.EnchantmentHelper.enchantItem(level.getRandom(), stack,
                    RaceMobRules.RARE_ENCHANT_LEVEL, level.registryAccess(), level.registryAccess()
                            .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                            .get(net.minecraft.tags.EnchantmentTags.IN_ENCHANTING_TABLE));
            case POTION -> {
                String id = RaceMobRules.HEXER_POTIONS.get(level.getRandom().nextInt(RaceMobRules.HEXER_POTIONS.size()));
                var potion = BuiltInRegistries.POTION.get(Identifier.parse(id));
                if (potion.isPresent()) {
                    stack = net.minecraft.world.item.alchemy.PotionContents.createItemStack(net.minecraft.world.item.Items.POTION, potion.get());
                }
            }
            default -> {}
        }
        return stack;
    }

    /** A Foundry item (or a vanilla one) by id, or empty when it is not loaded. */
    static ItemStack stack(String id, int count) {
        Item item = id.startsWith("minecraft:") ? BuiltInRegistries.ITEM.getValue(Identifier.parse(id))
                : FoundryItems.get(foundry.core.Ident.parse(id));
        return item == null ? ItemStack.EMPTY : new ItemStack(item, count);
    }

    static void clear() {
        for (var rig : RIGS.values()) MobRig.detach(rig);
        RIGS.clear();
        STRAYS.clear();
        RaceMobAbilities.clear();
    }

    private static MobEffectInstance forever(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
        return new MobEffectInstance(effect, MobEffectInstance.INFINITE_DURATION, 0, false, false);
    }

    private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double v) {
        var a = mob.getAttribute(attribute);
        if (a != null) a.setBaseValue(v);
    }

    private static void add(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double v) {
        var a = mob.getAttribute(attribute);
        if (a != null) a.setBaseValue(a.getBaseValue() + v);
    }
}
