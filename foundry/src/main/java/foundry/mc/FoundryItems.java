package foundry.mc;

import foundry.core.ItemDef;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/**
 * Registers one {@link FoundryItem} per definition. Item registration cannot be undone while the server runs,
 * so definitions registered at startup are fixed until the next restart; see docs/DECISIONS.md.
 */
final class FoundryItems {
    private static final Map<foundry.core.Ident, Item> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<foundry.core.Ident, String> NAMES = new ConcurrentHashMap<>();

    private FoundryItems() {}

    static void register(ItemDef def) {
        Identifier id = Identifier.parse(def.id().toString());
        Item base = BuiltInRegistries.ITEM.getValue(Identifier.parse(def.baseItem().toString()));
        Item.Properties props = new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, id))
                .stacksTo(def.stackSize())
                .rarity(Rarity.valueOf(def.rarity().toUpperCase(Locale.ROOT)));
        if (def.durability() > 0) props.durability(def.durability());
        if (def.glint()) props.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        if (def.tool() != null) props.component(DataComponents.TOOL, tool(def.tool()));
        if (def.enchantability() > 0) props.enchantable(def.enchantability());
        // A shield base blocks for real: vanilla's own shield numbers (Items.SHIELD; components are not bound yet at
        // registration, so they are built the same way), so a raised Foundry shield stops hits as the vanilla one does
        // and its on_block mechanics answer the attacker (ShieldBlocks). It goes in the off hand on a shift click too.
        if (base == net.minecraft.world.item.Items.SHIELD) {
            props.equippableUnswappable(net.minecraft.world.entity.EquipmentSlot.OFFHAND)
                    .delayedComponent(DataComponents.BLOCKS_ATTACKS, context -> new net.minecraft.world.item.component.BlocksAttacks(
                            0.25f, 1.0f, List.of(new net.minecraft.world.item.component.BlocksAttacks.DamageReduction(90.0f, java.util.Optional.empty(), 0.0f, 1.0f)),
                            new net.minecraft.world.item.component.BlocksAttacks.ItemDamageFunction(3.0f, 1.0f, 1.0f),
                            java.util.Optional.of(context.getOrThrow(net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD)),
                            java.util.Optional.of(net.minecraft.sounds.SoundEvents.SHIELD_BLOCK),
                            java.util.Optional.of(net.minecraft.sounds.SoundEvents.SHIELD_BREAK)))
                    .component(DataComponents.BREAK_SOUND, net.minecraft.sounds.SoundEvents.SHIELD_BREAK);
        }
        // A spear base is a real spear: vanilla's own spear numbers for that tier (Items, 26.3), so the hold to charge,
        // the jab, the reach, Lunge and the spear's damage work as on the vanilla one. Durability, enchantability and melee
        // numbers from the definition still win below.
        float[] spear = SPEARS.get(def.baseItem().toString());
        if (spear != null) {
            props.spear(SPEAR_TIERS.get(def.baseItem().toString()), spear[0], spear[1], spear[2], spear[3], spear[4], spear[5],
                    spear[6], spear[7], spear[8]);
            if (def.durability() > 0) props.durability(def.durability());
            if (def.enchantability() > 0) props.enchantable(def.enchantability());
            if (def.baseItem().toString().equals("minecraft:netherite_spear")) props.fireResistant();
        }
        // An axe base is a real axe (owner, 2026-11-14: the Guardbreaker "should function like a netherite axe"): vanilla's
        // own axe for that tier (Items, 26.3), so it chops at the tier's speed, strips, scrapes and unwaxes (the axe block
        // transformer), and its blow disables a raised shield for 5s, as the vanilla one does. Fire resistant when it is
        // netherite. It never wears unless the definition gives it a durability (UNWORN, applyNames). Melee numbers and
        // enchantability from the definition still win below.
        var axe = AXES.get(def.baseItem().toString());
        if (axe != null) {
            props.axe(axe, AXE_DAMAGE.get(def.baseItem().toString()), AXE_SPEED.get(def.baseItem().toString()));
            if (axe == net.minecraft.world.item.ToolMaterial.NETHERITE && (def.gear() == null || def.gear().fireproof())) props.fireResistant();
            if (def.durability() > 0) props.durability(def.durability());
            else UNWORN.add(def.id());
            if (def.enchantability() > 0) props.enchantable(def.enchantability());
        }
        // An armour base is real armour: vanilla's own numbers for that material and piece (points, toughness, slot, look,
        // repair), as vanilla builds them; durability and enchantability from the definition still win below.
        String[] armour = def.armorPiece();
        if (armour != null && def.gear() != null) {
            gearArmour(props, def.gear(), armour[1]);
            if (def.durability() > 0) props.durability(def.durability());
            if (def.enchantability() > 0) props.enchantable(def.enchantability());
        } else if (armour != null) {
            armour(props, armour[0], armour[1]);
            if (def.durability() > 0) props.durability(def.durability());
            if (def.enchantability() > 0) props.enchantable(def.enchantability());
        }
        if (def.id().toString().equals(Goggles.ID)) {
            // the Safety Goggles: worn in the helmet slot (a leather helmet base) with no equipment asset, so every client
            // draws their 3D model on the head as it draws any head item (steampunk brass and leather)
            props.component(DataComponents.EQUIPPABLE, net.minecraft.world.item.equipment.Equippable.builder(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .setEquipSound(net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER)
                    .build());
        }
        if (!def.wornSlots().isEmpty() && WornItems.trinkets()) TrinketsHook.equippable(props, def.wornSlots());
        if (def.glider()) {
            // Wings are an elytra: the same glider and chest slot components, so the server lets a client glide with them.
            props.component(DataComponents.GLIDER, net.minecraft.util.Unit.INSTANCE);
            props.component(DataComponents.EQUIPPABLE, net.minecraft.world.item.equipment.Equippable.builder(net.minecraft.world.entity.EquipmentSlot.CHEST)
                    .setEquipSound(net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_ELYTRA)
                    .setAsset(net.minecraft.world.item.equipment.EquipmentAssets.ELYTRA)
                    .setDamageOnHurt(false).build());
        }
        if (base == net.minecraft.world.item.Items.MACE) {
            // A mace base is a real mace (FoundryItem lends it vanilla's smash): the mace's own 6 damage at 0.6 a second
            // unless the definition says otherwise, and its tool rule, so a creative player's swing breaks no block.
            // No weapon component, so a blow costs no durability.
            props.attributes(net.minecraft.world.item.MaceItem.createAttributes());
            props.component(DataComponents.TOOL, net.minecraft.world.item.MaceItem.createToolProperties());
        }
        // gear of its own material mends with its own item (a Runesteel sword with a Runesteel Ingot)
        if (def.gear() != null && def.gear().repair() != null && armour == null) {
            props.repairable(net.minecraft.tags.TagKey.create(Registries.ITEM, Identifier.parse(def.gear().repairTag().toString())));
        }
        // a gear weapon wears one point a blow, as a vanilla sword does (an axe base already does; the axe's own weapon
        // component, which also disables shields, is kept)
        if (def.gear() != null && def.hasMeleeStats() && def.durability() > 0 && axe == null) {
            props.component(DataComponents.WEAPON, new net.minecraft.world.item.component.Weapon(1));
        }
        if (def.hasMeleeStats()) {
            // The base values are the player's own 1 damage and 4 swings a second, so the modifiers are the difference.
            var melee = ItemAttributeModifiers.builder()
                    .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID,
                            def.attackDamage() - 1, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                    .add(Attributes.ATTACK_SPEED, new AttributeModifier(Item.BASE_ATTACK_SPEED_ID,
                            def.attackSpeed() - 4, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
            // gear that gives a heart or more while held (the Axe of Dwarven Lords)
            if (def.gear() != null && def.gear().health() > 0) {
                melee.add(Attributes.MAX_HEALTH, new AttributeModifier(Identifier.parse("foundry:gear_health"),
                        def.gear().health(), AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
            }
            props.attributes(melee.build());
        }
        if (def.consume() != null) props.component(DataComponents.CONSUMABLE, consumable(def.consume()));
        // built on the Book and Quill (the Message in a Bottle): the game's own writing screen opens and saves onto it
        if ("minecraft:writable_book".equals(String.valueOf(def.baseItem()))) {
            props.component(DataComponents.WRITABLE_BOOK_CONTENT, net.minecraft.world.item.component.WritableBookContent.EMPTY);
        }
        if (def.guard() != null) {
            // a held guard on vanilla's own shield rules: raised with right click, slowed as a shield, no item wear
            var g = def.guard();
            props.delayedComponent(DataComponents.BLOCKS_ATTACKS, context -> new net.minecraft.world.item.component.BlocksAttacks(
                    0f, g.axe() ? 1f : 0f,
                    List.of(new net.minecraft.world.item.component.BlocksAttacks.DamageReduction(g.allRound() ? 180f : 90f,
                            java.util.Optional.empty(), 0f, (float) g.cut())),
                    new net.minecraft.world.item.component.BlocksAttacks.ItemDamageFunction(1000f, 0f, 0f),
                    // a shield's exceptions always (fall, drowning, fire, starving and the rest pass); a magic guard
                    // cuts MAGIC and INDIRECT_MAGIC itself in foundry.mc.Guards (review L2, 2026-11-21)
                    java.util.Optional.of(context.getOrThrow(net.minecraft.tags.DamageTypeTags.BYPASSES_SHIELD)),
                    java.util.Optional.of(net.minecraft.sounds.SoundEvents.SHIELD_BLOCK),
                    java.util.Optional.of(net.minecraft.sounds.SoundEvents.SHIELD_BREAK)));
        }
        if (def.consume() != null && def.consume().nutrition() > 0) {
            props.component(DataComponents.FOOD, new net.minecraft.world.food.FoodProperties(def.consume().nutrition(),
                    (float) def.consume().saturation(), def.consume().always()));
        }
        if (def.consume() != null && def.consume().returns() != null) {
            props.usingConvertsTo(BuiltInRegistries.ITEM.getValue(Identifier.parse(def.consume().returns().toString())));
        }
        if (!def.lore().isEmpty()) {
            List<Component> lines = def.lore().stream().<Component>map(Component::literal).toList();
            props.component(DataComponents.LORE, new ItemLore(lines));
        }
        // The client item definition shares the item id; foundry.core.PackFiles generates it.
        Identifier model = foundry.core.PackFiles.hasCustomLook(def) ? id : null;
        Item item = Registry.register(BuiltInRegistries.ITEM, id, new FoundryItem(props, base, model, def.id()));
        REGISTERED.put(def.id(), item);
        NAMES.put(def.id(), def.displayName());
    }

    /** Vanilla's axe tiers and Item.Properties.axe numbers (Items, 26.3). */
    private static final Map<String, net.minecraft.world.item.ToolMaterial> AXES = Map.of(
            "minecraft:wooden_axe", net.minecraft.world.item.ToolMaterial.WOOD,
            "minecraft:stone_axe", net.minecraft.world.item.ToolMaterial.STONE,
            "minecraft:copper_axe", net.minecraft.world.item.ToolMaterial.COPPER,
            "minecraft:iron_axe", net.minecraft.world.item.ToolMaterial.IRON,
            "minecraft:golden_axe", net.minecraft.world.item.ToolMaterial.GOLD,
            "minecraft:diamond_axe", net.minecraft.world.item.ToolMaterial.DIAMOND,
            "minecraft:netherite_axe", net.minecraft.world.item.ToolMaterial.NETHERITE);
    private static final Map<String, Float> AXE_DAMAGE = Map.of("minecraft:wooden_axe", 6.0f, "minecraft:stone_axe", 7.0f,
            "minecraft:copper_axe", 7.0f, "minecraft:iron_axe", 6.0f, "minecraft:golden_axe", 6.0f,
            "minecraft:diamond_axe", 5.0f, "minecraft:netherite_axe", 5.0f);
    private static final Map<String, Float> AXE_SPEED = Map.of("minecraft:wooden_axe", -3.2f, "minecraft:stone_axe", -3.2f,
            "minecraft:copper_axe", -3.2f, "minecraft:iron_axe", -3.1f, "minecraft:golden_axe", -3.0f,
            "minecraft:diamond_axe", -3.0f, "minecraft:netherite_axe", -3.0f);
    /** Axe based items with no durability of their own: vanilla's axe gives them one, taken off in applyNames. */
    /** An eat or a drink of so many seconds, with the matching sound and no effects of its own (on_consume does those). */
    static net.minecraft.world.item.component.Consumable consumable(ItemDef.Consume c) {
        var b = c.drink() ? net.minecraft.world.item.component.Consumables.defaultDrink() : net.minecraft.world.item.component.Consumables.defaultFood();
        return b.consumeSeconds((float) c.seconds()).build();
    }

    private static final java.util.Set<foundry.core.Ident> UNWORN = ConcurrentHashMap.newKeySet();

    /** Vanilla's Item.Properties.spear numbers for each spear (Items, 26.3). */
    private static final Map<String, float[]> SPEARS = Map.of(
            "minecraft:wooden_spear", new float[] {0.65f, 0.7f, 0.75f, 5.0f, 14.0f, 10.0f, 5.1f, 15.0f, 4.6f},
            "minecraft:stone_spear", new float[] {0.75f, 0.82f, 0.7f, 4.5f, 13.0f, 9.0f, 5.1f, 13.75f, 4.6f},
            "minecraft:copper_spear", new float[] {0.85f, 0.82f, 0.65f, 4.0f, 12.0f, 8.25f, 5.1f, 12.5f, 4.6f},
            "minecraft:iron_spear", new float[] {0.95f, 0.95f, 0.6f, 2.5f, 11.0f, 6.75f, 5.1f, 11.25f, 4.6f},
            "minecraft:golden_spear", new float[] {0.95f, 0.7f, 0.7f, 3.5f, 13.0f, 8.5f, 5.1f, 13.75f, 4.6f},
            "minecraft:diamond_spear", new float[] {1.05f, 1.075f, 0.5f, 3.0f, 10.0f, 6.5f, 5.1f, 10.0f, 4.6f},
            "minecraft:netherite_spear", new float[] {1.15f, 1.2f, 0.4f, 2.5f, 9.0f, 5.5f, 5.1f, 8.75f, 4.6f});
    private static final Map<String, net.minecraft.world.item.ToolMaterial> SPEAR_TIERS = Map.of(
            "minecraft:wooden_spear", net.minecraft.world.item.ToolMaterial.WOOD,
            "minecraft:stone_spear", net.minecraft.world.item.ToolMaterial.STONE,
            "minecraft:copper_spear", net.minecraft.world.item.ToolMaterial.COPPER,
            "minecraft:iron_spear", net.minecraft.world.item.ToolMaterial.IRON,
            "minecraft:golden_spear", net.minecraft.world.item.ToolMaterial.GOLD,
            "minecraft:diamond_spear", net.minecraft.world.item.ToolMaterial.DIAMOND,
            "minecraft:netherite_spear", net.minecraft.world.item.ToolMaterial.NETHERITE);

    /**
     * Makes {@code props} armour of the gear's own material (Runesteel): its armour, toughness and knockback resistance
     * on that piece, worn with the gear's asset, mended by its repair item, never fire resistant, and a movement speed
     * share on top (taken off the base speed, so four pieces at -0.02 are 8% slower).
     */
    static void gearArmour(Item.Properties props, ItemDef.Gear gear, String piece) {
        var type = switch (piece) {
            case "helmet" -> net.minecraft.world.item.equipment.ArmorType.HELMET;
            case "chestplate" -> net.minecraft.world.item.equipment.ArmorType.CHESTPLATE;
            case "leggings" -> net.minecraft.world.item.equipment.ArmorType.LEGGINGS;
            default -> net.minecraft.world.item.equipment.ArmorType.BOOTS;
        };
        var asset = ResourceKey.create(net.minecraft.world.item.equipment.EquipmentAssets.ROOT_ID,
                Identifier.parse(gear.asset().toString()));
        var repair = gear.repair() == null ? net.minecraft.tags.ItemTags.REPAIRS_NETHERITE_ARMOR
                : net.minecraft.tags.TagKey.create(Registries.ITEM, Identifier.parse(gear.repairTag().toString()));
        // one material per piece: only this piece's points matter, so every type gets the same number
        var defense = new java.util.EnumMap<net.minecraft.world.item.equipment.ArmorType, Integer>(net.minecraft.world.item.equipment.ArmorType.class);
        for (var t : net.minecraft.world.item.equipment.ArmorType.values()) defense.put(t, (int) Math.round(gear.armour()));
        var material = new net.minecraft.world.item.equipment.ArmorMaterial(37, defense, 15,
                net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_NETHERITE, (float) gear.toughness(), (float) gear.knockbackResistance(),
                repair, asset);
        props.humanoidArmor(material, type);
        var attributes = material.createAttributes(type);
        if (gear.speed() != 0) {
            attributes = attributes.withModifierAdded(Attributes.MOVEMENT_SPEED,
                    new AttributeModifier(Identifier.parse("foundry:gear_speed_" + piece), gear.speed(),
                            AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
                    EquipmentSlotGroup.bySlot(type.getSlot()));
        }
        props.attributes(attributes);
    }

    /** Makes {@code props} vanilla armour of that material and piece (see ItemDef.armorPiece). */
    private static void armour(Item.Properties props, String material, String piece) {
        var m = switch (material) {
            case "leather" -> net.minecraft.world.item.equipment.ArmorMaterials.LEATHER;
            case "chainmail" -> net.minecraft.world.item.equipment.ArmorMaterials.CHAINMAIL;
            case "copper" -> net.minecraft.world.item.equipment.ArmorMaterials.COPPER;
            case "iron" -> net.minecraft.world.item.equipment.ArmorMaterials.IRON;
            case "golden" -> net.minecraft.world.item.equipment.ArmorMaterials.GOLD;
            case "diamond" -> net.minecraft.world.item.equipment.ArmorMaterials.DIAMOND;
            default -> net.minecraft.world.item.equipment.ArmorMaterials.NETHERITE;
        };
        var type = switch (piece) {
            case "helmet" -> net.minecraft.world.item.equipment.ArmorType.HELMET;
            case "chestplate" -> net.minecraft.world.item.equipment.ArmorType.CHESTPLATE;
            case "leggings" -> net.minecraft.world.item.equipment.ArmorType.LEGGINGS;
            default -> net.minecraft.world.item.equipment.ArmorType.BOOTS;
        };
        props.humanoidArmor(m, type);
        if (material.equals("netherite")) props.fireResistant();
    }

    /**
     * The vanilla tool component for a kind and tier, built the way vanilla builds its own tools: blocks below the tier
     * drop nothing, blocks of the kind mine at the tier's speed and drop, everything else at hand speed.
     */
    static net.minecraft.world.item.component.Tool tool(ItemDef.Tool t) {
        var material = switch (t.tier()) {
            case "wood" -> net.minecraft.world.item.ToolMaterial.WOOD;
            case "stone" -> net.minecraft.world.item.ToolMaterial.STONE;
            case "copper" -> net.minecraft.world.item.ToolMaterial.COPPER;
            case "iron" -> net.minecraft.world.item.ToolMaterial.IRON;
            case "gold" -> net.minecraft.world.item.ToolMaterial.GOLD;
            case "diamond" -> net.minecraft.world.item.ToolMaterial.DIAMOND;
            default -> net.minecraft.world.item.ToolMaterial.NETHERITE;
        };
        var mineable = switch (t.kind()) {
            case "axe" -> net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE;
            case "shovel" -> net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL;
            case "hoe" -> net.minecraft.tags.BlockTags.MINEABLE_WITH_HOE;
            default -> net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE;
        };
        var blocks = BuiltInRegistries.acquireBootstrapRegistrationLookup(BuiltInRegistries.BLOCK);
        return new net.minecraft.world.item.component.Tool(List.of(
                net.minecraft.world.item.component.Tool.Rule.deniesDrops(blocks.getOrThrow(material.incorrectBlocksForDrops())),
                net.minecraft.world.item.component.Tool.Rule.minesAndDrops(blocks.getOrThrow(mineable), material.speed())),
                1.0F, 1, true);
    }

    /**
     * Item.Properties cannot carry a custom name: the Item constructor replaces ITEM_NAME with the translation key.
     * Fabric's default-component event runs after construction, so the name is applied there.
     */
    static void applyNames() {
        DefaultItemComponentEvents.MODIFY.register(context -> REGISTERED.forEach((id, item) ->
                context.modify(item, builder -> {
                    builder.set(DataComponents.ITEM_NAME, Component.literal(NAMES.get(id)));
                    if (UNWORN.contains(id)) {
                        // an axe base that never wears: no durability, so no bar and nothing to repair
                        builder.set(DataComponents.MAX_DAMAGE, null);
                        builder.set(DataComponents.DAMAGE, null);
                        builder.set(DataComponents.REPAIRABLE, null);
                    }
                })));
    }

    static Item get(foundry.core.Ident id) {
        return REGISTERED.get(id);
    }

    static Map<foundry.core.Ident, Item> all() {
        return Map.copyOf(REGISTERED);
    }
}
