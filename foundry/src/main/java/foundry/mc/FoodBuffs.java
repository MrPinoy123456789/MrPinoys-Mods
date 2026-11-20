package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Buff food (the Human craft, owner 2026-11-20: "The humans will get buff food", "keep the loaf"): one buff food at a
 * time. Eating one ({@code buff_food} in its on_consume) replaces whatever buff food came before; eating the same one
 * again starts its time over. A buff can make hunger drain slower ({@code hunger}, a scale on exhaustion; the
 * FoodBuffHunger mixin), tools and armour wear slower ({@code wear}, the chance each point of wear is skipped; the
 * FoodBuffWear mixin), or add max health ({@code health}). It ends when its time runs out or the player dies; it lasts
 * over a relog, but not over a server restart.
 */
public final class FoodBuffs {
    static final Identifier HEALTH_ID = Identifier.parse("foundry:food_buff_health");

    /** One player's buff food: its name, the tick it ends, and what it does. */
    public record Buff(String name, String label, long until, double hunger, double wear, double health) {}

    private static final Map<UUID, Buff> ACTIVE = new HashMap<>();

    private FoodBuffs() {}

    /** The buff in force for this player now, or null. */
    public static Buff of(ServerPlayer player) {
        Buff b = ACTIVE.get(player.getUUID());
        if (b == null) return null;
        if (player.level().getServer().getTickCount() < b.until()) return b;
        return null;
    }

    /** Puts this buff food's buff on the player, in place of any before it. */
    public static void feed(ServerPlayer player, String name, String label, int ticks, double hunger, double wear, double health) {
        long now = player.level().getServer().getTickCount();
        ACTIVE.put(player.getUUID(), new Buff(name, label, now + ticks, hunger, wear, health));
        sync(player);
        int minutes = Math.max(1, Math.round(ticks / 1200f));
        player.sendSystemMessage(Component.literal(label + ": " + minutes + "m").withStyle(net.minecraft.ChatFormatting.GOLD), true);
    }

    /** How much of each bit of hunger counts (1 with no buff). */
    public static float hungerScale(net.minecraft.world.entity.player.Player player) {
        if (!(player instanceof ServerPlayer sp)) return 1f;
        Buff b = of(sp);
        return b == null || b.hunger() <= 0 ? 1f : (float) b.hunger();
    }

    /** The chance each point of tool or armour wear is skipped (0 with no buff). */
    public static double wearSkip(ServerPlayer player) {
        if (player == null) return 0;
        Buff b = of(player);
        return b == null ? 0 : b.wear();
    }

    /** Keeps the max health modifier in step with the buff (added after a relog, gone when it ends). */
    static void sync(ServerPlayer player) {
        var attr = player.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) return;
        Buff b = of(player);
        double want = b == null ? 0 : b.health();
        var have = attr.getModifier(HEALTH_ID);
        if (have != null && have.amount() == want) return;
        if (have != null) attr.removeModifier(HEALTH_ID);
        if (want > 0) attr.addTransientModifier(new AttributeModifier(HEALTH_ID, want, AttributeModifier.Operation.ADD_VALUE));
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0 || ACTIVE.isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Buff b = ACTIVE.get(player.getUUID());
            if (b == null) continue;
            if (!player.isAlive()) {
                ACTIVE.remove(player.getUUID());
            } else if (server.getTickCount() >= b.until()) {
                ACTIVE.remove(player.getUUID());
                player.sendSystemMessage(Component.literal(b.label() + " wore off").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            }
            sync(player);
        }
    }

    /** A death ends the buff. */
    static void register() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p) ACTIVE.remove(p.getUUID());
        });
    }

    static void clear() {
        ACTIVE.clear();
    }
}
