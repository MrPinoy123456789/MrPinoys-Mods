package foundry.mc;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Daybreaker's gold on a kill is for player kills only (owner, 2026-11-09), so it can never farm gold off mobs. The
 * gold comes from Incendium's own kill reward (its technical/on_kill advancement runs
 * item/patron/daybreaker/on_kill, which summons a gold nugget or ingot by the killer). That function cannot see what
 * died, so Foundry remembers the victim while a player is awarded a kill (KillVictim) and takes back any gold the
 * reward summons when the victim was not a player. Nothing else changes: the particles and sound stay.
 */
public final class DaybreakerGold {
    private DaybreakerGold() {}

    /** What the player now being awarded a kill killed, null outside an award. Server thread only. */
    private static Entity victim;

    /** Marks the start of a kill award; returns the outer victim, for a kill inside a kill. */
    public static Entity awarding(Entity killed) {
        Entity outer = victim;
        victim = killed;
        return outer;
    }

    /** Marks the end of a kill award, putting back the outer one. */
    public static void awarded(Entity outer) {
        victim = outer;
    }

    /**
     * True when a command summoned this entity as a mob kill's Daybreaker gold: a gold nugget or ingot item, summoned
     * by a player holding the Daybreaker while they are awarded a kill of something that is not a player.
     */
    public static boolean refuse(CommandSourceStack source, Entity summoned) {
        if (victim == null || victim instanceof Player) return false;
        if (!(summoned instanceof ItemEntity item)) return false;
        if (!item.getItem().is(Items.GOLD_NUGGET) && !item.getItem().is(Items.GOLD_INGOT)) return false;
        return source.getEntity() instanceof ServerPlayer p && "daybreaker".equals(IncendiumLoot.name(p.getMainHandItem()));
    }
}
