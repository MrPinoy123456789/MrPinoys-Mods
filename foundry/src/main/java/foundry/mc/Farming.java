package foundry.mc;

import foundry.core.RaceTraits;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * A farming race's passives (the Shel'dorian, 2026-11-10), set by {@code farming} in race_traits.json
 * ({@link RaceTraits.Farming}). Green Thumb grows a nearby crop a stage now and then; Harvest Hands gives one more of a
 * ripe crop broken by hand. Herder (the AnimalBreeding mixin) and Hearty (the HeartyFood mixin) read the same traits.
 * None of it touches a fight. Server thread only.
 */
public final class Farming {
    /** What Green Thumb looks at: the vanilla crops tag (pitcher crops are two blocks tall, so they are left out). */
    static final List<Block> EXTRA_CROPS = List.of(Blocks.NETHER_WART, Blocks.COCOA, Blocks.SWEET_BERRY_BUSH);
    /** How many random spots one Green Thumb pulse looks at for a crop that can grow. */
    static final int TRIES = 16;
    /** A ripe crop's own item, for Harvest Hands (never the seeds). */
    static final Map<Block, Item> CROP_ITEM = Map.of(
            Blocks.WHEAT, Items.WHEAT,
            Blocks.CARROTS, Items.CARROT,
            Blocks.POTATOES, Items.POTATO,
            Blocks.BEETROOTS, Items.BEETROOT,
            Blocks.NETHER_WART, Items.NETHER_WART);

    private Farming() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Farming::tick);
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer p && level instanceof ServerLevel server) harvestBonus(server, p, pos, state, p.getMainHandItem());
        });
    }

    /** This player's farming passives, or null. */
    public static RaceTraits.Farming of(ServerPlayer player) {
        return RaceTraitsRuntime.of(player.getUUID()).farming();
    }

    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Farming f = of(player);
            if (f == null || f.growRadius() <= 0 || !player.isAlive() || player.isSpectator()) continue;
            if ((now + (player.getUUID().hashCode() & 0xff)) % f.growEvery() != 0) continue;
            greenThumb(player.level(), player.blockPosition(), f.growRadius(), player.getRandom());
        }
    }

    /**
     * Green Thumb: looks at up to {@link #TRIES} random spots within {@code radius} (2 up and down) and grows the first
     * crop that can grow by one stage. Returns where it grew, or null. Public for tests.
     */
    public static BlockPos greenThumb(ServerLevel level, BlockPos at, int radius, net.minecraft.util.RandomSource random) {
        for (int i = 0; i < TRIES; i++) {
            BlockPos pos = at.offset(random.nextInt(radius * 2 + 1) - radius, random.nextInt(5) - 2, random.nextInt(radius * 2 + 1) - radius);
            if (grow(level, pos)) return pos;
        }
        return null;
    }

    /** Grows the crop at {@code pos} one stage if it is one and is not ripe yet. */
    public static boolean grow(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!isCrop(state)) return false;
        IntegerProperty age = age(state);
        if (age == null) return false;
        int now = state.getValue(age);
        int max = age.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(now);
        if (now >= max) return false;
        level.setBlock(pos, state.setValue(age, now + 1), Block.UPDATE_CLIENTS);
        return true;
    }

    static boolean isCrop(BlockState state) {
        if (state.is(Blocks.PITCHER_CROP)) return false;
        return state.is(BlockTags.CROPS) || EXTRA_CROPS.contains(state.getBlock());
    }

    /** True for a crop at its last stage. */
    public static boolean ripe(BlockState state) {
        if (!isCrop(state)) return false;
        IntegerProperty age = age(state);
        if (age == null) return false;
        return state.getValue(age) >= age.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(0);
    }

    private static IntegerProperty age(BlockState state) {
        for (Property<?> p : state.getProperties()) {
            if (p instanceof IntegerProperty i && p.getName().equals("age")) return i;
        }
        return null;
    }

    /**
     * Harvest Hands: a ripe crop broken by a farming race with no Fortune on the tool gives one more of the crop now and
     * then (never seeds). Returns true when it did. Public for tests and the scythe.
     */
    public static boolean harvestBonus(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state, ItemStack tool) {
        RaceTraits.Farming f = of(player);
        if (f == null || f.harvestChance() <= 0 || player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.CREATIVE || !ripe(state)) return false;
        Item crop = CROP_ITEM.get(state.getBlock());
        if (crop == null) return false;
        int fortune = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.FORTUNE)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, tool)).orElse(0);
        if (fortune > 0) return false; // Fortune already boosts crops: the bigger of the two wins, and that is Fortune
        if (player.getRandom().nextDouble() >= f.harvestChance()) return false;
        Block.popResource(level, pos, new ItemStack(crop));
        return true;
    }

    /**
     * Herder: after a farming race breeds two animals (vanilla has set the parents' 5 minute wait and the baby's 20
     * minutes to grow up), each is cut by its share.
     */
    public static void herder(ServerPlayer breeder, net.minecraft.world.entity.animal.Animal parent,
            net.minecraft.world.entity.animal.Animal partner, net.minecraft.world.entity.AgeableMob baby) {
        RaceTraits.Farming f = of(breeder);
        if (f == null) return;
        if (f.breedShare() > 0) {
            for (var a : new net.minecraft.world.entity.animal.Animal[] {parent, partner}) {
                if (a.getAge() > 0) a.setAge((int) Math.round(a.getAge() * (1 - f.breedShare())));
            }
        }
        if (f.babyShare() > 0 && baby != null && baby.getAge() < 0) baby.setAge((int) Math.round(baby.getAge() * (1 - f.babyShare())));
    }

    /** The foods Hearty adds saturation to: made from crops, not meat and not golden apples. */
    static final List<Item> CROP_FOODS = List.of(Items.BREAD, Items.BAKED_POTATO, Items.POTATO, Items.CARROT, Items.GOLDEN_CARROT,
            Items.BEETROOT, Items.BEETROOT_SOUP, Items.PUMPKIN_PIE, Items.COOKIE, Items.MELON_SLICE, Items.SWEET_BERRIES);

    /** The extra saturation Hearty gives this player for eating {@code food} with {@code saturation}; 0 for none. */
    public static float heartyBonus(ServerPlayer player, ItemStack food, float saturation) {
        RaceTraits.Farming f = of(player);
        if (f == null || f.hearty() <= 0 || !CROP_FOODS.contains(food.getItem())) return 0;
        return (float) (saturation * f.hearty());
    }
}
