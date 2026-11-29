package charter.mc.land;

import charter.org.Guests.Right;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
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

    /**
     * Furniture another mod draws that a right click only uses (owner, 2026-11-29: "people need 'builder' just to sit on
     * cushions", "people can't use any of my stations in spawn"): any Foundry furniture piece or station (the Forge, the
     * Enchant Stripper, a bank strongbox) and a Decor bar stool. Known by class name, so Charter needs neither jar.
     * Breaking, placing and sneak clicks with an item stay with the usual rules.
     */
    public static boolean furnitureUse(BlockState state) {
        for (Class<?> c = state.getBlock().getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String name = c.getName();
            if (name.equals(FOUNDRY_FURNITURE) || name.equals(DECOR_STOOL)) return true;
        }
        return false;
    }

    private static final String FOUNDRY_FURNITURE = "foundry.mc.FurnitureBlock";
    private static final String DECOR_STOOL = "decor.StoolBlock";

    /** Doors, trapdoors, gates, buttons, levers and the crafting stations. */
    public static boolean isDoorOrSwitch(BlockState state) {
        return state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.BUTTONS) || STATIONS.contains(state.getBlock());
    }

    /**
     * A block that holds items: a chest, a barrel, a furnace, a hopper, a shulker box, a decorated pot, and anything else
     * whose block entity vanilla clears of contents (a lectern's book, a campfire's food). The decor mod's shelf holds
     * items but is neither, so any block entity in the {@code decor} namespace counts too.
     */
    public static boolean holdsItems(Level level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return false;
        if (be instanceof Clearable) return true;
        return decorHolder(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()));
    }

    /** A block entity type from the decor mod (its shelf holds items), known by name so Charter needs no decor jar. */
    public static boolean decorHolder(Identifier type) {
        return type != null && DECOR.equals(type.getNamespace());
    }

    private static final String DECOR = "decor";

    /**
     * Blocks that move items on their own, so a guest needs the right to chests to set one down: a hopper empties the
     * chest above it, a dropper or crafter fed by one spits items out, and a dispenser fires primed TNT.
     */
    public static boolean movesItems(BlockState placed) {
        return placed.is(Blocks.HOPPER) || placed.is(Blocks.DROPPER) || placed.is(Blocks.DISPENSER) || placed.is(Blocks.CRAFTER);
    }

    /**
     * Items that get items out of a kingdom without opening anything, so a guest needs the right to chests to use them:
     * TNT and a TNT cart (a blast breaks frames, stands and carts), an end crystal and a respawn anchor (blasts with no
     * player behind them), pistons (a pushed wall drops its item frames), and rails (a hopper cart drains a chest).
     */
    public static boolean raidsItems(ItemStack stack) {
        return stack.is(ItemTags.RAILS) || stack.is(Items.TNT) || stack.is(Items.TNT_MINECART) || stack.is(Items.HOPPER_MINECART)
                || stack.is(Items.END_CRYSTAL) || stack.is(Items.RESPAWN_ANCHOR) || stack.is(Items.PISTON) || stack.is(Items.STICKY_PISTON);
    }

    /**
     * An entity that holds items: any item frame (glow frames and Better Item Frames' too), a chest or hopper cart, a chest boat, a furnace
     * cart, a chested donkey, mule or llama, and anything living that wears or carries an item (an armour stand, a saddled
     * horse or camel, a wolf in armour, an allay). Using or hurting one needs the right to chests.
     */
    public static boolean holdsItems(Entity entity) {
        if (entity instanceof ItemFrame) return true;
        if (entity instanceof ContainerEntity || entity instanceof MinecartFurnace) return true;
        if (entity instanceof AbstractChestedHorse horse && horse.hasChest()) return true;
        if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                if (!living.getItemBySlot(slot).isEmpty()) return true;
            }
        }
        return false;
    }

    /**
     * What an outsider may not touch on land where protection is dropped (owner, 2026-11-27, "Block it"): a boat, a cart
     * or a leash knot, or anything while holding a lead, so nothing of the kingdom's is led, rowed or rolled out.
     */
    public static boolean carriesOff(Entity entity, Player player) {
        return entity instanceof AbstractBoat || entity instanceof net.minecraft.world.entity.vehicle.minecart.AbstractMinecart
                || entity instanceof net.minecraft.world.entity.decoration.LeashFenceKnotEntity
                || player.getMainHandItem().is(Items.LEAD) || player.getOffhandItem().is(Items.LEAD);
    }

    /** A full bucket: water, lava, a fish in water. An outsider pours none on land where protection is dropped. */
    public static boolean pours(ItemStack stack) {
        return stack.getItem() instanceof net.minecraft.world.item.BucketItem && !stack.is(Items.BUCKET);
    }

    /** A sneaking click with an empty hand: how a carry mod (Serverside CarryOn) picks up a mob or a block. */
    public static boolean picksUp(Player player) {
        return player.isSecondaryUseActive() && player.getMainHandItem().isEmpty();
    }

    /** Items an outsider may not use on land where protection is dropped: a lead, a boat, a cart. */
    public static boolean carriesOff(ItemStack stack) {
        return stack.is(Items.LEAD) || stack.getItem() instanceof net.minecraft.world.item.BoatItem
                || stack.getItem() instanceof net.minecraft.world.item.MinecartItem;
    }

    /** Whether an item frame hangs on this block, so breaking it would drop the frame and what it holds. */
    public static boolean holdsHangingItems(Level level, BlockPos pos) {
        for (ItemFrame frame : level.getEntitiesOfClass(ItemFrame.class, new AABB(pos).inflate(1.0))) {
            if (frame.getPos().relative(frame.getDirection().getOpposite()).equals(pos)) return true;
        }
        return false;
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
     * a plain boat or cart is a door (riding it). Anything holding items ({@link #holdsItems(Entity)}) is a container.
     * Villagers, bare armour stands and the rest stay with building.
     */
    public static Right toUseEntity(Entity entity) {
        if (holdsItems(entity)) return Right.CONTAINERS;
        if (entity instanceof Animal) return Right.FARMING;
        if (entity instanceof AbstractBoat || entity instanceof Minecart) return Right.DOORS;
        return Right.BUILDING;
    }

    /**
     * Hurting an entity: anything holding items is a container (killing a chested donkey or breaking a frame drops what
     * it holds), an animal is farming, anything else (a plain cart, a villager) is building.
     */
    public static Right toHurt(Entity entity) {
        if (holdsItems(entity)) return Right.CONTAINERS;
        return entity instanceof Animal ? Right.FARMING : Right.BUILDING;
    }
}
