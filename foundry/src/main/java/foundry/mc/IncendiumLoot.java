package foundry.mc;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * Incendium's items as Incendium makes them: rolled from its own loot tables, and told apart by the name it stamps in
 * {@code custom_data} ({@code {incendium:{item:'<name>'}}}). Server thread only.
 */
public final class IncendiumLoot {
    private IncendiumLoot() {}

    /** Every stack one roll of {@code table} gives at {@code holder}; empty when the table is missing (no Incendium). */
    public static List<ItemStack> rollAll(ServerLevel level, String table, Entity holder) {
        return rollAt(level, table, holder.position(), holder);
    }

    /** Every stack one roll of {@code table} gives at {@code origin}, for {@code holder} (null: nobody, a chest's own roll). */
    public static List<ItemStack> rollAt(ServerLevel level, String table, net.minecraft.world.phys.Vec3 origin, Entity holder) {
        LootTable loot = level.getServer().reloadableRegistries()
                .getLootTable(ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(table)));
        if (loot == LootTable.EMPTY) return List.of();
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, origin)
                .withOptionalParameter(LootContextParams.THIS_ENTITY, holder)
                .create(LootContextParamSets.CHEST);
        return loot.getRandomItems(params);
    }

    /** The first stack one roll of {@code table} gives, or null. */
    public static ItemStack roll(ServerLevel level, String table, Entity holder) {
        for (ItemStack s : rollAll(level, table, holder)) if (!s.isEmpty()) return s;
        return null;
    }

    /** The Incendium item name a stack carries, or null when it is not an Incendium item. */
    public static String name(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        var tag = data.copyTag();
        if (!tag.contains("incendium")) return null;
        String name = tag.getCompoundOrEmpty("incendium").getStringOr("item", "");
        return name.isEmpty() ? null : name;
    }

    /** Whether the stack is the Incendium item {@code name}. */
    public static boolean is(ItemStack stack, String name) {
        return name.equals(name(stack));
    }
}
