package charter.mc.mixin;

import charter.mc.CharterServer;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Creepers break no blocks unless {@code creeperBlockDamage} is on (owner, 2026-11-27). The blast still hurts and
 * pushes players and mobs: only its block interaction turns to NONE, charged creepers included.
 */
@Mixin(Creeper.class)
public abstract class CreeperBlockDamageMixin {

    @ModifyArg(method = "explodeCreeper", index = 5, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)V"))
    private Level.ExplosionInteraction charter$noCreeperBlockDamage(Level.ExplosionInteraction interaction) {
        if (!CharterServer.running() || CharterServer.runtime().knobs.creeperBlockDamage) return interaction;
        return Level.ExplosionInteraction.NONE;
    }
}
