package foundry.core;

import java.util.List;
import java.util.Map;

/**
 * A recipe definition, version 1 of the recipe schema. Fields mirror schema/recipe.v1.schema.json; keep the two
 * in step. Ingredients and keys are item ids, or {@code #tag} entries that validation only shape-checks.
 * {@code unlockPermission}, when set, is the permission node that puts the recipe in a player's recipe book (a race
 * weapon's starter recipe); such a recipe gets no "holding the first ingredient" unlock. {@code keepEnchantments}
 * carries the ingredients' enchantments onto the result, those the result can take (the Guardbreaker from an enchanted
 * netherite axe, owner 2026-11-14), and their prior anvil work.
 */
public record RecipeDef(
        int schemaVersion,
        Ident id,
        String type,
        List<String> pattern,
        Map<String, String> key,
        List<String> ingredients,
        Ident result,
        int count,
        String group,
        String unlockPermission,
        boolean keepEnchantments,
        StoredEnchantment storedEnchantment,
        List<String> resultLore) {

    /**
     * A book result (the Fairy enchantments, owner 2026-11-20): the result (an enchanted book) carries this enchantment
     * at this level, so it goes on gear at an anvil or the Forge.
     */
    public record StoredEnchantment(Ident id, int level) {}

    public RecipeDef(int schemaVersion, Ident id, String type, List<String> pattern, Map<String, String> key,
            List<String> ingredients, Ident result, int count, String group, String unlockPermission, boolean keepEnchantments) {
        this(schemaVersion, id, type, pattern, key, ingredients, result, count, group, unlockPermission, keepEnchantments, null, List.of());
    }

    public RecipeDef(int schemaVersion, Ident id, String type, List<String> pattern, Map<String, String> key,
            List<String> ingredients, Ident result, int count, String group, String unlockPermission) {
        this(schemaVersion, id, type, pattern, key, ingredients, result, count, group, unlockPermission, false);
    }

    public static final int SCHEMA_VERSION = 1;
    public static final List<String> TYPES = List.of("shaped", "shapeless");
    public static final int MAX_GRID = 3;
    public static final int MAX_INGREDIENTS = 9;

    public boolean shaped() {
        return type.equals("shaped");
    }
}
