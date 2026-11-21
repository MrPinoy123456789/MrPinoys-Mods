package foundry.core;

import java.util.List;

/**
 * A custom item definition, version 1 of the item schema. Fields mirror
 * schema/item.v1.schema.json; keep the two in step.
 *
 * <p>{@code attackDamage} is the whole damage of a melee hit and {@code attackSpeed} the swings per second; 0 for
 * either leaves the base item's own behaviour alone (a plain item punches for 1 at 4 swings a second).
 *
 * <p>{@code requirePermission} (a node such as {@code race:azrak}, empty for none) locks the whole item: a holder
 * without it cannot use, charge, swing or hit with it, and {@code lockedMessage} says why. {@code keepOnDeath} returns
 * the stack to its owner after a death instead of dropping it. {@code handheld} makes a texture item show in the
 * hand the way a tool or sword does, held by the grip, instead of flat like a gem.
 */
public record ItemDef(
        int schemaVersion,
        Ident id,
        String displayName,
        List<String> lore,
        Ident baseItem,
        Ident model,
        Ident texture,
        int stackSize,
        int durability,
        boolean glint,
        String rarity,
        double attackDamage,
        double attackSpeed,
        String requirePermission,
        String lockedMessage,
        boolean keepOnDeath,
        boolean handheld,
        List<foundry.core.mechanics.MechanicDef> mechanics,
        List<String> wornSlots,
        boolean glider,
        Ident wornModel,
        Ident replacedBy,
        Ident heldModel,
        int enchantability,
        List<String> enchantableAs,
        Tool tool,
        List<String> enchantments,
        Gear gear,
        Consume consume,
        Guard guard) {

    /**
     * A held guard on right click, on vanilla's own shield rules (the Fae Thorn Guard, owner 2026-11-20: "thorn guard is
     * just a "guard" state like holding up a shield, it also stack with holding a shield"). While held it takes
     * {@code cut} (0 to 1) of each hit, in front only (a shield's 90 degrees) or {@code allRound}; a shield's exceptions
     * (fall, drowning, fire and the rest) always pass, and magic (MAGIC, INDIRECT_MAGIC) passes unless {@code magic}; an axe knocks it down when {@code axe}; and each melee blow taken pricks the attacker for
     * {@code prick} magic damage. An off hand shield blocks too while it is held (foundry.mc.Guards).
     */
    public record Guard(double cut, boolean allRound, boolean magic, boolean axe, double prick) {}

    /** As the full record, with no guard. */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel, int enchantability, List<String> enchantableAs, Tool tool,
                   List<String> enchantments, Gear gear, Consume consume) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, enchantability, enchantableAs, tool, enchantments, gear, consume, null);
    }

    /**
     * Eaten or drunk (the race crafts, owner 2026-11-20): {@code seconds} to finish, a drink or an eat, and when
     * {@code nutrition} is above 0 it is food with that much {@code saturation} (absolute, as vanilla's). {@code always}
     * lets it be had on a full stomach. {@code returns} is what is left in the hand (a glass bottle), or null. Its
     * on_consume mechanics run when it is finished.
     */
    public record Consume(double seconds, boolean drink, int nutrition, double saturation, boolean always, Ident returns) {}

    /** As the full record, with nothing to eat or drink. */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel, int enchantability, List<String> enchantableAs, Tool tool,
                   List<String> enchantments, Gear gear) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, enchantability, enchantableAs, tool, enchantments, gear, null, null);
    }

    /**
     * Gear of its own material (Runesteel, owner 2026-11-17): on an armour base, the piece's armour, toughness,
     * knockback resistance and movement speed share replace the vanilla material's, and it is worn with {@code asset}'s
     * look. On any base, {@code repair} is the item that mends it at an anvil and {@code fireproof} false keeps a
     * netherite base from being fire resistant. Null for an item with none of this. {@code speed} is a share of the base
     * movement speed (-0.02 is 2% slower); 0 for none. {@code health} is extra max health while held in the main hand
     * (2 is one heart; the Axe of Dwarven Lords). {@code mainHandOnly}: its right click powers fire only from the main
     * hand; in the off hand a right click does nothing and leaves the use to the other hand (owner, 2026-11-18).
     * {@code pierceResistance}: the share of armour piercing this worn piece shrugs off (foundry.mc.PierceGuard).
     */
    public record Gear(Ident asset, double armour, double toughness, double knockbackResistance, double speed, Ident repair,
                       boolean fireproof, double health, boolean mainHandOnly, double pierceResistance) {
        /** The item tag the repair item sits in (an armour material names its repair item by tag). */
        public Ident repairTag() {
            return repair == null ? null : Ident.parse("foundry:repairs/" + repair.namespace() + "/" + repair.path());
        }
    }

    /** As the full record, with no gear of its own. */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel, int enchantability, List<String> enchantableAs, Tool tool,
                   List<String> enchantments) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, enchantability, enchantableAs, tool, enchantments, null);
    }

    /**
     * How the item mines, as a vanilla tool of that kind and tier would (the war pick mines as a stone, iron or diamond
     * pickaxe by rank). Null for an item that mines like a bare hand. Kinds are in {@link #TOOL_KINDS}, tiers in
     * {@link #TOOL_TIERS}.
     */
    public record Tool(String kind, String tier) {}

    /** As the full record, taking no enchantment by its own id ({@code enchantments}, see {@link #takes(String)}). */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel, int enchantability, List<String> enchantableAs, Tool tool) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, enchantability, enchantableAs, tool, List.of());
    }

    /**
     * True when the item takes this enchantment (an id such as {@code minecraft:power}) by its own list, whatever the
     * enchantment's item tag says. The Arquebus takes Power this way without joining the bow tag, which would bring
     * Infinity and every other bow enchantment with it.
     */
    public boolean takes(String enchantment) {
        return enchantments != null && enchantments.contains(enchantment);
    }

    public static final List<String> TOOL_KINDS = List.of("pickaxe", "axe", "shovel", "hoe");
    public static final List<String> TOOL_TIERS = List.of("wood", "stone", "copper", "iron", "gold", "diamond", "netherite");

    /** As the full record, mining like a bare hand. */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel, int enchantability, List<String> enchantableAs) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, enchantability, enchantableAs, null);
    }

    /** As the full record, not enchantable. */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel,
                   Ident replacedBy, Ident heldModel) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel,
                replacedBy, heldModel, 0, List.of());
    }

    /** The same definition with no replacement (the shape most code and tests build). */
    public ItemDef(int schemaVersion, Ident id, String displayName, List<String> lore, Ident baseItem, Ident model, Ident texture,
                   int stackSize, int durability, boolean glint, String rarity, double attackDamage, double attackSpeed,
                   String requirePermission, String lockedMessage, boolean keepOnDeath, boolean handheld,
                   List<foundry.core.mechanics.MechanicDef> mechanics, List<String> wornSlots, boolean glider, Ident wornModel) {
        this(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint, rarity, attackDamage,
                attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, mechanics, wornSlots, glider, wornModel, null, null);
    }

    public ItemDef withMechanics(List<foundry.core.mechanics.MechanicDef> replacement) {
        return new ItemDef(schemaVersion, id, displayName, lore, baseItem, model, texture, stackSize, durability, glint,
                rarity, attackDamage, attackSpeed, requirePermission, lockedMessage, keepOnDeath, handheld, replacement,
                wornSlots, glider, wornModel, replacedBy, heldModel, enchantability, enchantableAs, tool, enchantments, gear, consume, guard);
    }

    /** True when the item is locked to holders of a permission node. */
    public boolean locked() {
        return !requirePermission.isEmpty();
    }

    /** True when the item can sit in a worn slot (a trinket). */
    public boolean worn() {
        return !wornSlots.isEmpty() || armorPiece() != null;
    }

    /** Vanilla armour materials an armour base may be made of, as their item ids spell them. */
    public static final List<String> ARMOR_MATERIALS = List.of("leather", "chainmail", "copper", "iron", "golden", "diamond", "netherite");
    public static final List<String> ARMOR_PIECES = List.of("helmet", "chestplate", "leggings", "boots");

    /**
     * For a vanilla armour base (such as minecraft:netherite_helmet) its material and piece, {"netherite", "helmet"}:
     * the item is then real armour of that kind (its armour points, slot and look) and counts as worn for while_worn.
     * Null for any other base.
     */
    public String[] armorPiece() {
        return armorPiece(baseItem);
    }

    /** As {@link #armorPiece()}, for a base item id. */
    public static String[] armorPiece(Ident baseItem) {
        if (baseItem == null || !baseItem.namespace().equals("minecraft")) return null;
        String path = baseItem.path();
        int cut = path.lastIndexOf('_');
        if (cut <= 0) return null;
        String material = path.substring(0, cut), piece = path.substring(cut + 1);
        return ARMOR_MATERIALS.contains(material) && ARMOR_PIECES.contains(piece) ? new String[] {material, piece} : null;
    }

    /** True when the item brings its own melee numbers. */
    public boolean hasMeleeStats() {
        return attackDamage > 0;
    }

    public static final int SCHEMA_VERSION = 1;
    public static final List<String> RARITIES = List.of("common", "uncommon", "rare", "epic");
    /** The sword's swing rate, used when an item names a damage but no speed. */
    public static final double DEFAULT_ATTACK_SPEED = 1.6;
}
