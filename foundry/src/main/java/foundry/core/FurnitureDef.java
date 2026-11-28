package foundry.core;

/**
 * A furniture definition, version 1. Furniture is a real block (barrier for solid, an invisible light block for
 * walk-through) with a display entity drawn over it; see docs/FURNITURE_DECISION.md. Exactly one of {@code block}
 * (a vanilla block drawn as a display) or {@code item} (an item drawn as a display, so Foundry items with custom
 * textures work) says what it looks like. Rotation is a cardinal facing chosen at placement, never stored here.
 *
 * <p>{@code bedrockBlock} is the vanilla block Bedrock players see instead (Geyser cannot draw the display); null keeps
 * the stand-in. {@code station} makes the piece another mod's station (see {@link Station}); null for plain furniture.
 *
 * <p>{@code blockModel} (a block model id) draws the piece as a real textured block on a spare vanilla state instead,
 * for every viewer, with Geyser mapping that state to a Bedrock custom block; then there is no display and no
 * bedrock_block. The model must cover all six faces of the block, since the client treats it as a full cube.
 *
 * <p>{@code material} is what the piece is made of, one of {@link #MATERIALS}: it picks the break sound and the tool
 * that mines it fast (an axe for wood, a pickaxe for stone and metal). Null mines like planks with any tool, as before.
 * Size {@code hardness} to match (owner, 2026-11-11): planks 2, stone 1.5, an iron block 5.
 *
 * <p>{@code requiresTool} drops the piece only when it is mined with its material's tool, as an enchanting table needs
 * a pickaxe (the Enchant Stripper, owner 2026-11-28). Off for everything else, which drops by hand as before.
 */
public record FurnitureDef(
        int schemaVersion,
        Ident id,
        Ident placedBy,
        Ident block,
        Ident item,
        double scale,
        double offsetY,
        boolean solid,
        double width,
        double height,
        double hardness,
        Ident bedrockBlock,
        Station station,
        Ident blockModel,
        String material,
        boolean requiresTool) {

    public static final int SCHEMA_VERSION = 1;
    public static final java.util.List<String> MATERIALS = java.util.List.of("wood", "stone", "metal");

    /** The tool that mines this piece fast: "axe", "pickaxe", or null for none in particular. */
    public String tool() {
        if (material == null) return null;
        return material.equals("wood") ? "axe" : "pickaxe";
    }

    /** Drops by hand with any tool. */
    public FurnitureDef(int schemaVersion, Ident id, Ident placedBy, Ident block, Ident item, double scale, double offsetY,
                        boolean solid, double width, double height, double hardness, Ident bedrockBlock, Station station,
                        Ident blockModel, String material) {
        this(schemaVersion, id, placedBy, block, item, scale, offsetY, solid, width, height, hardness, bedrockBlock, station,
                blockModel, material, false);
    }

    /** Before material: mines like planks with any tool. */
    public FurnitureDef(int schemaVersion, Ident id, Ident placedBy, Ident block, Ident item, double scale, double offsetY,
                        boolean solid, double width, double height, double hardness, Ident bedrockBlock, Station station,
                        Ident blockModel) {
        this(schemaVersion, id, placedBy, block, item, scale, offsetY, solid, width, height, hardness, bedrockBlock, station,
                blockModel, null);
    }

    /** Drawn with a display (no block_model). */
    public FurnitureDef(int schemaVersion, Ident id, Ident placedBy, Ident block, Ident item, double scale, double offsetY,
                        boolean solid, double width, double height, double hardness, Ident bedrockBlock, Station station) {
        this(schemaVersion, id, placedBy, block, item, scale, offsetY, solid, width, height, hardness, bedrockBlock, station, null);
    }

    /** Plain furniture: the stand-in for everyone, and no station. */
    public FurnitureDef(int schemaVersion, Ident id, Ident placedBy, Ident block, Ident item, double scale, double offsetY,
                        boolean solid, double width, double height, double hardness) {
        this(schemaVersion, id, placedBy, block, item, scale, offsetY, solid, width, height, hardness, null, null);
    }
}
