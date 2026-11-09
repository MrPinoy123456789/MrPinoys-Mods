package foundry.mixin;

import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Zombies never break doors, on any difficulty (owner, 2026-11-09). Spawning, Hard difficulty and loading a saved
 * zombie all go through setCanBreakDoors, so it always hears false. Husks, drowned and zombie villagers are zombies too.
 */
@Mixin(Zombie.class)
abstract class ZombieDoors {
    @ModifyVariable(method = "setCanBreakDoors", at = @At("HEAD"), argsOnly = true)
    private boolean foundry$neverBreakDoors(boolean wanted) {
        return false;
    }
}
