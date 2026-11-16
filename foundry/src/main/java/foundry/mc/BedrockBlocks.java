package foundry.mc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Collectors;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Checks, once the server has started, that Geyser's block mapping (custom_mappings/foundry_blocks.json, shipped with the
 * Bedrock pack) covers the spare states Polymer actually handed to each textured furniture block. Those states come from
 * a shared pool in request order, so a mod that asks for one first would shift them, and Bedrock players would see the
 * wrong block with nothing else to say so. This says it, loudly, in the log.
 */
public final class BedrockBlocks {
    private BedrockBlocks() {}

    /** A state as Geyser's mapping names it: {@code minecraft:note_block[instrument=harp,note=0,powered=true]}. */
    public static String key(BlockState state) {
        String props = state.getProperties().stream()
                .sorted(Comparator.comparing(Property::getName))
                .map(p -> p.getName() + "=" + name(state, p))
                .collect(Collectors.joining(","));
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "[" + props + "]";
    }

    private static <T extends Comparable<T>> String name(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    static void check(Path geyserMappings) {
        boolean any = MazeSigil.block() != null || Furniture.all().values().stream().anyMatch(b -> b instanceof TexturedFurnitureBlock);
        if (!any) return;
        Path file = geyserMappings.resolve("foundry_blocks.json");
        if (!Files.isRegularFile(file)) {
            FoundryMod.LOG.warn("Foundry: no {}; Bedrock players will not see Foundry's block pieces.", file);
            return;
        }
        JsonObject blocks;
        try {
            blocks = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("blocks");
        } catch (Exception e) {
            FoundryMod.LOG.error("Foundry: cannot read {}: {}", file, e.toString());
            return;
        }
        int bad = 0;
        for (FurnitureBlock b : Furniture.all().values()) {
            if (!(b instanceof TexturedFurnitureBlock textured)) continue;
            String name = b.definition().id().namespace() + "_" + b.definition().id().path();
            for (Direction facing : TexturedFurnitureBlock.FACINGS) {
                String k = key(textured.shownState(facing));
                String javaBlock = k.substring(0, k.indexOf('['));
                String props = k.substring(k.indexOf('[') + 1, k.length() - 1);
                JsonObject entry = blocks == null ? null : blocks.getAsJsonObject(javaBlock);
                JsonObject override = entry == null || !entry.has("state_overrides") ? null : entry.getAsJsonObject("state_overrides").getAsJsonObject(props);
                boolean ok = override != null && override.toString().contains("\"" + name + "\"");
                if (!ok) {
                    bad++;
                    FoundryMod.LOG.error("Foundry: Bedrock mapping is out of step: {} facing {} is {}, which {} does not draw as {}. "
                            + "Bedrock players will see the wrong block. Fix examples/bedrock/block_states.json and rerun gen_bedrock.py.",
                            b.definition().id(), facing.getSerializedName(), k, file.getFileName(), name);
                }
            }
        }
        if (MazeSigil.block() != null) {
            for (boolean lit : new boolean[] {false, true}) for (Direction facing : MazeSigil.FACINGS) {
                String name = "kingdoms_maze_sigil" + (lit ? "_lit" : "");
                String k = key(MazeSigil.block().shownState(lit, facing));
                String javaBlock = k.substring(0, k.indexOf('['));
                String props = k.substring(k.indexOf('[') + 1, k.length() - 1);
                JsonObject entry = blocks == null ? null : blocks.getAsJsonObject(javaBlock);
                JsonObject override = entry == null || !entry.has("state_overrides") ? null : entry.getAsJsonObject("state_overrides").getAsJsonObject(props);
                if (override == null || !override.toString().contains("\"" + name + "\"")) {
                    bad++;
                    FoundryMod.LOG.error("Foundry: Bedrock mapping is out of step: the maze sigil (lit={}, facing {}) is {}, which {} does not draw as {}. "
                            + "Fix examples/bedrock/block_states.json and rerun gen_bedrock.py.", lit, facing.getSerializedName(), k, file.getFileName(), name);
                }
            }
        }
        if (bad == 0) FoundryMod.LOG.info("Foundry: Bedrock block mapping matches the states Foundry was given.");
    }
}
