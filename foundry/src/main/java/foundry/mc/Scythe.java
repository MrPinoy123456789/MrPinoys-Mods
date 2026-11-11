package foundry.mc;

import java.util.Map;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * The Shel'dorian Harvest Scythe's farm use (2026-11-10). Right click a crop: every ripe crop in a square around it is
 * harvested and replanted from its own drops, the rest dropping at the wielder's feet, 1 durability a crop; unripe
 * crops are left. Right click dirt or grass: the square is tilled, 1 durability a block. A 3 by 3 at tiers I and II, 5
 * by 5 at III. The fight side is plain item data (a sword's sweep, through the swords tag). Only the race's own may use
 * it, as with every race weapon.
 */
public final class Scythe {
    /** How far the square reaches from the block clicked, by item id. */
    static final Map<String, Integer> REACH = Map.of(
            "kingdoms:sheldorian_scythe_1", 1,
            "kingdoms:sheldorian_scythe_2", 1,
            "kingdoms:sheldorian_scythe_3", 2);
    static final String RACE = "race:shel_dorian";
    /** What a harvested crop is replanted from. */
    static final Map<Block, Item> SEED = Map.of(
            Blocks.WHEAT, Items.WHEAT_SEEDS,
            Blocks.BEETROOTS, Items.BEETROOT_SEEDS,
            Blocks.CARROTS, Items.CARROT,
            Blocks.POTATOES, Items.POTATO,
            Blocks.NETHER_WART, Items.NETHER_WART);

    private Scythe() {}

    static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer p) || !(level instanceof ServerLevel server) || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            int reach = reach(p.getMainHandItem());
            if (reach < 0 || !Gate.hasNode(p, RACE)) return InteractionResult.PASS;
            int done = use(server, p, hit.getBlockPos(), reach);
            return done > 0 ? InteractionResult.SUCCESS : InteractionResult.PASS;
        });
    }

    /** This stack's reach, or -1 when it is not a scythe. */
    public static int reach(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof FoundryItem f)) return -1;
        return REACH.getOrDefault(f.contentId(), -1);
    }

    /** Harvests or tills the square around {@code at}; returns how many blocks it worked. Public for tests. */
    public static int use(ServerLevel level, ServerPlayer player, BlockPos at, int reach) {
        BlockState clicked = level.getBlockState(at);
        if (Farming.isCrop(clicked)) return harvest(level, player, at, reach);
        if (tillable(level, at)) return till(level, player, at, reach);
        return 0;
    }

    private static int harvest(ServerLevel level, ServerPlayer player, BlockPos at, int reach) {
        ItemStack tool = player.getMainHandItem();
        int done = 0;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-reach, 0, -reach), at.offset(reach, 0, reach))) {
            if (tool.isEmpty()) break;
            BlockState state = level.getBlockState(pos);
            if (!Farming.ripe(state) || !SEED.containsKey(state.getBlock())) continue;
            BlockPos here = pos.immutable();
            var drops = Block.getDrops(state, level, here, null, player, tool);
            Item seed = SEED.get(state.getBlock());
            boolean replanted = false;
            for (ItemStack d : drops) {
                if (!replanted && d.is(seed)) {
                    d.shrink(1);
                    replanted = true;
                }
            }
            level.setBlock(here, replanted ? young(state) : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            for (ItemStack d : drops) if (!d.isEmpty()) Block.popResource(level, player.blockPosition(), d);
            Farming.harvestBonus(level, player, player.blockPosition(), state, tool);
            tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
            done++;
        }
        if (done > 0) level.playSound(null, at, SoundEvents.CROP_BREAK, SoundSource.PLAYERS, 1.0f, 1.0f);
        return done;
    }

    /** The crop at its first stage. */
    private static BlockState young(BlockState state) {
        for (var p : state.getProperties()) {
            if (p instanceof IntegerProperty age && p.getName().equals("age")) return state.setValue(age, 0);
        }
        return state;
    }

    private static boolean tillable(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return (s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT_PATH)) && level.getBlockState(pos.above()).isAir();
    }

    private static int till(ServerLevel level, ServerPlayer player, BlockPos at, int reach) {
        ItemStack tool = player.getMainHandItem();
        int done = 0;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-reach, 0, -reach), at.offset(reach, 0, reach))) {
            if (tool.isEmpty()) break;
            if (!tillable(level, pos)) continue;
            level.setBlock(pos.immutable(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_ALL);
            tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
            done++;
        }
        if (done > 0) level.playSound(null, at, SoundEvents.HOE_TILL.value(), SoundSource.PLAYERS, 1.0f, 1.0f);
        return done;
    }
}
