package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Fairy enchantments (owner, 2026-11-20: "Elusive and hexward but no stoneskine, come up with a 3rd", then
 * "Glimmer, recipes as proposed"). Only Fairies craft the books (race:everdelle recipes); anyone may wear or use them.
 * None is in the enchanting table, villager trades or loot.
 * <ul>
 *   <li>Hexward (armour, max II): 5% less Foundry weapon magic per level, each piece, added to Runesteel's share and
 *       held at {@link #MAGIC_CAP} ({@link PierceGuard#magic}). Protection still applies after.</li>
 *   <li>Elusive (armour, max II): {@value #ELUSIVE_PER_LEVEL} chance per level, each piece, summed and rolled once per
 *       hit, to shrug off a debuff another living thing puts on the wearer: a harmful effect or Glowing (the
 *       ElusiveEffects mixin), and Foundry's Fairy Fire, Bleed, thorn marks, Crack and the bola's wing lock.</li>
 *   <li>Glimmer (pickaxe, max II): {@value #GLIMMER_PER_LEVEL} chance per level to double the plain drop of a block
 *       in {@code #foundry:glimmer} (redstone, lapis, glowstone, amethyst). Not diamonds or emeralds (a second Fortune),
 *       and not gold (gold farms are banned, and gold feeds the Mint). Its own roll beside Fortune; nothing with Silk
 *       Touch; and where a race bonus (a Fairy's Fairy Dust) already rolled on the block, Glimmer does not, so a Fairy
 *       never gets two extra rolls on one block.</li>
 * </ul>
 */
public final class FairyEnchants {
    public static final ResourceKey<Enchantment> HEXWARD = key("hexward");
    public static final ResourceKey<Enchantment> ELUSIVE = key("elusive");
    public static final ResourceKey<Enchantment> GLIMMER = key("glimmer");
    public static final double HEXWARD_PER_LEVEL = 0.05;
    /** Hexward and Runesteel together never take off more than this share of weapon magic. */
    public static final double MAGIC_CAP = 0.6;
    public static final double ELUSIVE_PER_LEVEL = 0.03;
    public static final double GLIMMER_PER_LEVEL = 0.15;
    public static final TagKey<Block> GLIMMER_BLOCKS = TagKey.create(Registries.BLOCK, Identifier.parse("foundry:glimmer"));

    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** The last Elusive roll for each wearer: one roll per source per tick, so one hit rolls once for all it puts on. */
    private record Roll(UUID source, long tick, boolean dodged) {}

    private static final Map<UUID, Roll> LAST = new HashMap<>();
    /** A test can fix the dice: null rolls for real. */
    private static Double fixedRoll;
    private static Double fixedGlimmer;
    /** Whether Glimmer rolled on each player's last glimmering block (for tests). */
    private static final Map<UUID, Boolean> GLIMMER_ROLLED = new HashMap<>();

    private FairyEnchants() {}

    private static ResourceKey<Enchantment> key(String name) {
        return ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse("foundry:" + name));
    }

    /** The level of an enchantment on a stack, 0 when it has none or the enchantment is not loaded. */
    public static int level(net.minecraft.world.level.Level level, ItemStack stack, ResourceKey<Enchantment> key) {
        if (stack.isEmpty()) return 0;
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, stack)).orElse(0);
    }

    /** The levels of an enchantment over the four worn armour pieces. */
    public static int armour(LivingEntity wearer, ResourceKey<Enchantment> key) {
        int total = 0;
        for (EquipmentSlot slot : ARMOUR) total += level(wearer.level(), wearer.getItemBySlot(slot), key);
        return total;
    }

    /** Hexward's share of weapon magic for this wearer, before the cap. */
    public static double hexward(LivingEntity wearer) {
        return armour(wearer, HEXWARD) * HEXWARD_PER_LEVEL;
    }

    /** The wearer's chance to shrug off a debuff, 0 to 0.24 with a full set at II. */
    public static double elusiveChance(LivingEntity wearer) {
        return armour(wearer, ELUSIVE) * ELUSIVE_PER_LEVEL;
    }

    /**
     * True when the wearer shrugs off a debuff {@code source} puts on them now ({@code what}, for the action bar). Only
     * another living thing's debuffs count; one roll per source per tick, so every debuff of one hit goes the same way.
     */
    public static boolean dodges(LivingEntity wearer, Entity source, Component what) {
        if (source == null || source == wearer || !(wearer.level() instanceof ServerLevel level)) return false;
        double chance = elusiveChance(wearer);
        if (chance <= 0) return false;
        long tick = level.getServer().getTickCount();
        Roll last = LAST.get(wearer.getUUID());
        if (last != null && last.tick() == tick && last.source().equals(source.getUUID())) return last.dodged();
        double roll = fixedRoll != null ? fixedRoll : wearer.getRandom().nextDouble();
        boolean dodged = roll < chance;
        LAST.put(wearer.getUUID(), new Roll(source.getUUID(), tick, dodged));
        if (dodged) {
            level.sendParticles(ParticleTypes.POOF, wearer.getX(), wearer.getY() + 1, wearer.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
            if (wearer instanceof ServerPlayer p) {
                p.sendSystemMessage(Component.literal("Shrugged off ").append(what.copy())
                        .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), true);
            }
        }
        return dodged;
    }

    /** Fixes Elusive's dice for a test (null to roll for real). */
    public static void fixRollForTest(Double roll) {
        fixedRoll = roll;
        LAST.clear();
    }

    /** Fixes Glimmer's dice for a test (null to roll for real). */
    public static void fixGlimmerForTest(Double roll) {
        fixedGlimmer = roll;
    }

    /** True when Glimmer rolled (won or lost) on this player's last glimmering block; null before any. */
    public static Boolean glimmerRolled(UUID player) {
        return GLIMMER_ROLLED.get(player);
    }

    /**
     * Glimmer, after a block broke: with chance {@value #GLIMMER_PER_LEVEL} per level the block's plain drop falls again.
     * {@code raceRolled} is true when a race bonus already rolled on this block (Fairy Dust), and then nothing happens.
     */
    static void glimmer(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state, BlockEntity blockEntity,
            ItemStack tool, ItemStack plainTool, boolean raceRolled) {
        if (!state.is(GLIMMER_BLOCKS)) return;
        int lvl = level(level, tool, GLIMMER);
        if (lvl <= 0) return;
        GLIMMER_ROLLED.put(player.getUUID(), !raceRolled);
        if (raceRolled) return;
        double roll = fixedGlimmer != null ? fixedGlimmer : player.getRandom().nextDouble();
        if (roll >= lvl * GLIMMER_PER_LEVEL) return;
        for (ItemStack drop : Block.getDrops(state, level, pos, blockEntity, player, plainTool)) {
            if (!drop.isEmpty()) Block.popResource(level, pos, drop);
        }
        level.sendParticles(ParticleTypes.WAX_OFF, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.02);
    }

    static void clear() {
        LAST.clear();
        GLIMMER_ROLLED.clear();
    }
}
