package foundry.mc;

import foundry.core.FurnitureDef;
import foundry.core.Ident;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Registration and placement for furniture blocks. Placement follows {@code BlockItem}: same replaceable check,
 * collision check, state for placement, placed sound and consumption rules, so a piece behaves like any block.
 * Registered blocks cannot change while the server runs; new or changed pieces need a restart.
 */
public final class Furniture {
    private static final Map<Ident, FurnitureBlock> BLOCKS = new ConcurrentHashMap<>();

    private Furniture() {}

    /**
     * The textured pieces that already have spare block states, in the order they first asked for them. Polymer hands
     * states out in request order, and Geyser's mapping (examples/bedrock/block_states.json) names them, so these keep
     * their place and a new textured piece asks after them (the Enchant Stripper, 2026-11-28). Sorting it in by id would
     * shift every later piece onto another state, and Bedrock players would see the wrong blocks.
     */
    static final java.util.List<String> FIRST_STATES = java.util.List.of("kingdoms:bounty_board", "kingdoms:fortune_machine",
            "kingdoms:guild_board", "kingdoms:order_board", "kingdoms:the_forge");

    /** Registration order: everything by id, except a textured piece not in FIRST_STATES, which comes after all of them. */
    public static final java.util.Comparator<FurnitureDef> REGISTRATION_ORDER = java.util.Comparator
            .<FurnitureDef>comparingInt(d -> d.blockModel() != null && !FIRST_STATES.contains(d.id().toString()) ? 1 : 0)
            .thenComparing(d -> d.id().toString());

    public static void register(FurnitureDef def) {
        Identifier id = Identifier.parse(def.id().toString());
        BlockBehaviour.Properties props = BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, id))
                .strength((float) def.hardness())
                .sound(def.material() == null || def.material().equals("wood") ? SoundType.WOOD
                        : def.material().equals("metal") ? SoundType.METAL : SoundType.STONE);
        // a display piece lets light through; a textured block is an opaque cube on the client, so it is one here too
        if (def.blockModel() == null) props.noOcclusion();
        if (!def.solid()) props.noCollision();
        // only drops when mined with its material's tool, as an enchanting table needs a pickaxe
        if (def.requiresTool()) props.requiresCorrectToolForDrops();
        FurnitureBlock block = def.blockModel() != null ? new TexturedFurnitureBlock(props, def) : new FurnitureBlock(props, def);
        BLOCKS.put(def.id(), Registry.register(BuiltInRegistries.BLOCK, id, block));
    }

    public static FurnitureBlock block(Ident id) {
        return BLOCKS.get(id);
    }

    public static Map<Ident, FurnitureBlock> all() {
        return Map.copyOf(BLOCKS);
    }

    /**
     * A placing item whose base item is itself a block item makes the client predict its own placement (a second place
     * sound and a flicker). Warn, with the fix, instead of failing: the piece still works.
     */
    static foundry.core.ContentSet checkPlacers(foundry.core.ContentSet set) {
        var problems = new java.util.ArrayList<>(set.problems());
        for (FurnitureDef f : set.furniture().values()) {
            var item = set.items().get(f.placedBy());
            if (item != null && BuiltInRegistries.BLOCK.containsKey(Identifier.parse(item.baseItem().toString()))) {
                problems.add(foundry.core.Problem.warning(f.placedBy().toString(), "base_item",
                        item.baseItem() + " is a block item, so the client predicts placing it and plays a second place sound.",
                        "Use a base item that is not a block, such as minecraft:paper, and give it a texture for its look."));
            }
        }
        return new foundry.core.ContentSet(set.items(), set.recipes(), java.util.List.copyOf(problems), set.sources(),
                set.furniture());
    }

    /** The furniture the given placing item creates, or null. */
    public static FurnitureDef forItem(Ident itemId) {
        for (FurnitureDef d : FoundryMod.loaded().furniture().values()) {
            if (d.placedBy().equals(itemId) && BLOCKS.containsKey(d.id())) return d;
        }
        return null;
    }

    /**
     * Places furniture from {@code useOn}. Returns true when it handled the click: placed, or a station refused (no
     * permission, or its mod's on_place command failed, in which case the block is taken back and the item kept).
     */
    public static boolean place(UseOnContext use, FurnitureDef def) {
        FurnitureBlock block = BLOCKS.get(def.id());
        if (block == null || !(use.getLevel() instanceof ServerLevel level) || !(use.getPlayer() instanceof ServerPlayer player)) {
            return false;
        }
        BlockPlaceContext context = new BlockPlaceContext(use);
        if (!context.canPlace()) return false;
        BlockPos pos = context.getClickedPos();
        var station = def.station();
        if (station != null && !Stations.mayPlace(player, station)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Only admins can set this up.")
                    .withStyle(net.minecraft.ChatFormatting.RED), true);
            return true;
        }
        BlockState state = block.getStateForPlacement(context);
        if (state == null || !state.canSurvive(level, pos) || !level.isInWorldBounds(pos)) return false;
        if (!level.isUnobstructed(state, pos, CollisionContext.of(player))) return false;
        if (!level.setBlock(pos, state, 11)) return false;
        block.setPlacedBy(level, pos, state, player, use.getItemInHand());
        // a station registers with its mod; if the mod says no, the block goes and the item stays
        if (station != null && !Stations.run(level, station.onPlace(), pos, state.getValue(FurnitureBlock.FACING), player)) {
            Stations.quietly(() -> level.removeBlock(pos, false));
            return true;
        }
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, state));
        SoundType sound = state.getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0f) / 2.0f,
                sound.getPitch() * 0.8f);
        if (!player.isCreative()) use.getItemInHand().shrink(1);
        return true;
    }
}
