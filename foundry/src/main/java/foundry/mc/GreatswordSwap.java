package foundry.mc;

import foundry.mixin.LastEquipment;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * The Greatsword of Sacrifice's price cannot be dodged by swapping items mid swing (reported 2026-11-09). A hit made in
 * the same tick as a swap still uses the Greatsword's damage, because vanilla refreshes attack attributes only once a
 * tick, while Incendium checks the item in hand at the hit and so skips the wielder's health drain. When a player
 * attacks with the Greatsword's attributes still in force but something else in hand, and the blow lands, Foundry runs
 * Incendium's own drain for that hit, under Incendium's own shared weapon cooldown. A hit with the Greatsword really in
 * hand is left to Incendium, so the price is never paid twice.
 */
public final class GreatswordSwap {
    static final String GREATSWORD = "greatsword_of_sacrifice";
    static final String DRAIN = "incendium:item/greatsword_of_sacrifice/on_hit";

    /** A swing that may owe the drain: the target and its health before the blow. */
    private record Owed(Entity target, float health) {}

    private static final Map<UUID, Owed> OWED = new HashMap<>();

    private GreatswordSwap() {}

    /** As the attack starts: does this swing use the Greatsword's damage without the Greatsword in hand? */
    public static void before(ServerPlayer player, Entity target) {
        OWED.remove(player.getUUID());
        if (!(target instanceof LivingEntity living)) return;
        ItemStack inForce = ((LastEquipment) player).foundry$lastEquipment().get(EquipmentSlot.MAINHAND);
        if (IncendiumLoot.is(inForce, GREATSWORD) && !IncendiumLoot.is(player.getMainHandItem(), GREATSWORD)) {
            OWED.put(player.getUUID(), new Owed(target, living.getHealth()));
        }
    }

    /** As the attack ends: if the blow landed, the wielder pays the Greatsword's price. */
    public static void after(ServerPlayer player, Entity target) {
        Owed owed = OWED.remove(player.getUUID());
        if (owed == null || owed.target() != target || !(target instanceof LivingEntity living)) return;
        boolean landed = living.getHealth() < owed.health() || !living.isAlive();
        if (!landed || cooldown(player) > 0) return;
        IncendiumRevival.run(player.level().getServer(), DRAIN, player);
    }

    /** Incendium's shared weapon cooldown for this player (0 when unset). */
    static int cooldown(ServerPlayer player) {
        var board = player.level().getServer().getScoreboard();
        var objective = board.getObjective("in.cd_weapon");
        if (objective == null) return 0;
        var info = board.getPlayerScoreInfo(player, objective);
        return info == null ? 0 : info.value();
    }
}
