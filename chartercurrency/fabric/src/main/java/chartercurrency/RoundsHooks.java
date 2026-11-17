package chartercurrency;

import net.minecraft.world.level.Level;

/** What the round mixins ask; public because the mixins live in another package. */
public final class RoundsHooks {

    private RoundsHooks() {
    }

    /** The Looting a kill's loot reads: the looter round's level for a player's mob kill outside a dungeon. */
    public static int looting(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
                              net.minecraft.world.entity.LivingEntity killer,
                              net.minecraft.world.level.storage.loot.LootContext ctx, int vanilla) {
        return ServerRounds.looting(enchantment, killer, ctx, vanilla);
    }

    /** The Fortune a block's loot reads: the prospector round's level for a player's break outside a dungeon. */
    public static int fortune(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
                              net.minecraft.world.level.storage.loot.LootContext ctx, int vanilla) {
        return ServerRounds.fortune(enchantment, ctx, vanilla);
    }

    /** 2 while Scholar's Round runs outside a dungeon, else 1. */
    public static int xpScale(Level level) {
        return ServerRounds.xpScale(level);
    }
}
