package charter.mc.land;

import charter.org.Guests.Right;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.MangrovePropaguleBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.PumpkinBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TorchflowerCropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * Which of a guest's four rights an act on a kingdom's land needs (charter.org.Guests.Right). Only the guest check in
 * {@link Protection} reads the answer; a member's or a stranger's act is judged as before.
 *
 * <p>When an act is not clearly one of the four, the answer is the strictest that fits: {@link Right#BUILDING} for
 * anything that changes a block, so a guest who may only open doors cannot tune a repeater or edit a sign.
 */
public final class GuestActs {

    /** Blocks a Visitor may use: the spawn's default allowlist (SpawnRuleSet.spawnAllowedUse), fixed here. */
    private static final Set<Block> STATIONS = Set.of(Blocks.LEVER, Blocks.BELL, Blocks.CRAFTING_TABLE, Blocks.ENCHANTING_TABLE,
            Blocks.ENDER_CHEST, Blocks.STONECUTTER, Blocks.SMITHING_TABLE, Blocks.LOOM, Blocks.CARTOGRAPHY_TABLE, Blocks.GRINDSTONE);

    private GuestActs() {
    }

    /** Doors, trapdoors, gates, buttons, levers and the crafting stations. */
    public static boolean isDoorOrSwitch(BlockState state) {
        return state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.BUTTONS) || STATIONS.contains(state.getBlock());
    }

    /** A block that holds items: a chest, a barrel, a furnace, a hopper, a shulker box, a decorated pot. */
    public static boolean holdsItems(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof Container;
    }

    /** A crop or a plant a farm grows: planted, harvested and broken by a Farmhand. */
    public static boolean isFarmPlant(BlockState state) {
        Block b = state.getBlock();
        return state.is(BlockTags.CROPS) || b instanceof CropBlock || b instanceof StemBlock || b instanceof AttachedStemBlock
                || b instanceof CocoaBlock || b instanceof NetherWartBlock || b instanceof SweetBerryBushBlock || b instanceof SugarCaneBlock
                || b instanceof CactusBlock || b instanceof BambooStalkBlock || b instanceof BambooSaplingBlock || b instanceof PitcherCropBlock
                || b instanceof TorchflowerCropBlock || b instanceof SaplingBlock || b instanceof MangrovePropaguleBlock
                || b instanceof PumpkinBlock || b == Blocks.MELON || b instanceof CaveVines;
    }

    /** A block a Farmhand works by using it: farmland, a crop, a berry bush, glow berries, a composter, a hive. */
    private static boolean worksTheFarm(BlockState state) {
        Block b = state.getBlock();
        return isFarmPlant(state) || b instanceof FarmlandBlock || b instanceof ComposterBlock || b instanceof BeehiveBlock;
    }

    /** Items whose use on a block is farming: hoes and bone meal. */
    private static boolean farmTool(ItemStack stack) {
        return stack.is(ItemTags.HOES) || stack.getItem() instanceof BoneMealItem;
    }

    /**
     * A right-click on a block. With a sneak and something in hand the item acts, not the block: a block is placed,
     * a hoe tills. Otherwise the block acts: a door opens, a chest opens, berries are picked. A placed block is judged
     * again where it lands ({@link #toPlace}).
     */
    public static Right toUse(Player player, Level level, BlockPos pos, ItemStack stack) {
        BlockState state = level.getBlockState(pos);
        boolean itemActs = !stack.isEmpty() && player.isSecondaryUseActive();
        if (!itemActs) {
            if (isDoorOrSwitch(state)) return Right.DOORS;
            if (holdsItems(level, pos)) return Right.CONTAINERS;
            if (worksTheFarm(state)) return Right.FARMING;
        }
        if (farmTool(stack)) return Right.FARMING;
        if (stack.getItem() instanceof BlockItem block) return toPlace(block.getBlock().defaultBlockState());
        return Right.BUILDING;
    }

    /** Breaking a block (or starting to): a crop is farming; anything else is building. */
    public static Right toBreak(BlockState state) {
        return isFarmPlant(state) ? Right.FARMING : Right.BUILDING;
    }

    /** Placing a block: seeds, saplings and crops are farming; anything else is building. */
    public static Right toPlace(BlockState placed) {
        return isFarmPlant(placed) ? Right.FARMING : Right.BUILDING;
    }

    /**
     * A right-click on an entity: an animal is farming (feed, breed, shear, milk), a chest boat or cart is a container,
     * a plain boat or cart is a door (riding it). Villagers, frames, armour stands and the rest stay with building.
     */
    public static Right toUseEntity(Entity entity) {
        if (entity instanceof Animal) return Right.FARMING;
        if (entity instanceof ContainerEntity) return Right.CONTAINERS;
        if (entity instanceof AbstractBoat || entity instanceof Minecart) return Right.DOORS;
        return Right.BUILDING;
    }

    /** Hurting an entity: an animal is farming; anything else (a cart, a frame, a villager) is building. */
    public static Right toHurt(Entity entity) {
        return entity instanceof Animal ? Right.FARMING : Right.BUILDING;
    }
}
