package foundry.mixin;

import foundry.mc.DoubleJump;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Fae's and the Fairies' wing height is no mace smash (Fairies: FairyFlight.creditFall, 2026-11-09): as a player's attack starts, before vanilla reads the fall for the smash, a
 * Fae holding a mace has the fall cut to the drop below where their wings first climbed this time in the air
 * (DoubleJump.creditFall). Elytra height is no smash until the player lands (ElytraSmash). Server side.
 */
@Mixin(Player.class)
abstract class PlayerMaceDive {
    /** The fall ElytraSmash set aside for this blow, given back when it ends (NaN when nothing was set aside). */
    @org.spongepowered.asm.mixin.Unique
    private double foundry$heldFall = Double.NaN;

    @Inject(method = "attack", at = @At("HEAD"))
    private void foundry$wingHeightIsNoSmash(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player) {
            DoubleJump.creditFall(player);
            foundry.mc.FairyFlight.creditFall(player);
            // elytra height is no smash either, until the player has landed (2026-11-09)
            foundry$heldFall = foundry.mc.ElytraSmash.begin(player);
        }
    }

    @Inject(method = "attack", at = @At("RETURN"))
    private void foundry$giveTheFallBack(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player) {
            foundry.mc.ElytraSmash.end(player, foundry$heldFall);
            foundry$heldFall = Double.NaN;
        }
    }
}
