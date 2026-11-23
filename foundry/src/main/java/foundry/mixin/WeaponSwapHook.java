package foundry.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player's melee hit and spear stab, cancelled when made mid swap with an Incendium item (foundry.mc.WeaponSwap). */
@Mixin(Player.class)
abstract class WeaponSwapHook {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void foundry$noIncendiumSwap(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player && foundry.mc.WeaponSwap.blocks(player)) ci.cancel();
    }

    @Inject(method = "stabAttack", at = @At("HEAD"), cancellable = true)
    private void foundry$noIncendiumSwapStab(EquipmentSlot slot, Entity target, float damage, boolean a, boolean b, boolean c,
            CallbackInfoReturnable<Boolean> cir) {
        if (slot == EquipmentSlot.MAINHAND && (Object) this instanceof net.minecraft.server.level.ServerPlayer player
                && foundry.mc.WeaponSwap.blocks(player)) cir.setReturnValue(false);
    }
}
