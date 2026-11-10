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
        Ident blockModel) {

    public static final int SCHEMA_VERSION = 1;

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
