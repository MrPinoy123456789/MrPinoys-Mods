package chartercurrency.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Reaches the game's own single player save, which is protected. A deposit writes the player's file before it
 * credits the bank, so a hard crash can lose a deposit but never keep both the coins and the balance (review N3).
 */
@Mixin(PlayerList.class)
public interface PlayerListSaver {
    @Invoker("save")
    void chartercurrency$save(ServerPlayer player);
}
