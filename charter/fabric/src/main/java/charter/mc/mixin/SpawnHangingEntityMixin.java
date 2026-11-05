package charter.mc.mixin;

import charter.mc.land.Hazards;
import charter.mc.land.SpawnRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Spawn rules: paintings, item frames and leash knots in the spawn are not broken by an arrow, a trident or an explosion
 * from outside. They are not living, so the damage event does not see them; item frames hurt in their own method.
 * Kingdom land: the same hits are refused in protected land unless the player behind them may act there, and an armour
 * stand (which overrides the living damage path) is covered too.
 */
@Mixin({BlockAttachedEntity.class, ItemFrame.class, ArmorStand.class})
public abstract class SpawnHangingEntityMixin {

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void charter$spareInSpawn(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (SpawnRules.sparesThing(self, source) || !Hazards.thingMayBeHurt(level, self, source)) cir.setReturnValue(false);
    }
}
