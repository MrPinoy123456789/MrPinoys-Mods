package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A mob tagged {@code foundry.no_loot} drops nothing from its loot table when it dies (the Nether Warden and its
 * minions: the fight's own loot set is the reward, so no skulls or bones on top). Experience and anything Foundry drops
 * itself are untouched.
 */
@Mixin(Mob.class)
public abstract class NoLootDrops {
    @Inject(method = "dropFromLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;Z)V",
            at = @At("HEAD"), cancellable = true)
    private void foundry$noLoot(ServerLevel level, DamageSource source, boolean playerKill, CallbackInfo ci) {
        if (((Mob) (Object) this).entityTags().contains(foundry.mc.NetherWarden.NO_LOOT_TAG)) ci.cancel();
    }
}
