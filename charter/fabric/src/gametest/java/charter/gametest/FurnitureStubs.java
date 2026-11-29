package charter.gametest;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;

/** Registers the stand-ins for a Foundry station and a Decor stool (SpawnStationsSeatsGameTest). */
public final class FurnitureStubs implements ModInitializer {
    public static Block station;
    public static Block stool;

    @Override
    public void onInitialize() {
        station = register("stub_station", new foundry.mc.FurnitureBlock(props("stub_station")));
        stool = register("stub_stool", new decor.StoolBlock(props("stub_stool")));
    }

    private static Block.Properties props(String path) {
        return Block.Properties.of().strength(2f)
                .setId(ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("charter-gametest", path)));
    }

    private static Block register(String path, Block block) {
        return Registry.register(BuiltInRegistries.BLOCK, Identifier.fromNamespaceAndPath("charter-gametest", path), block);
    }
}
