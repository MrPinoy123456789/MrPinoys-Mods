package foundry.mixin;

import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks a mob the world spawned on its own (reason NATURAL or CHUNK_GENERATION), so the race mob swap
 * ({@link foundry.mc.RaceMobs}) only ever touches wild mobs: never a spawner, a spawn egg, a command or another
 * mod's mob. Every listed mob's own finalizeSpawn calls this one first; the mark is read and removed when the mob loads.
 */
@Mixin(Mob.class)
public abstract class NaturalSpawnMark {
    @Inject(method = "finalizeSpawn", at = @At("HEAD"))
    private void foundry$markNatural(ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason reason,
                                     SpawnGroupData data, CallbackInfoReturnable<SpawnGroupData> cir) {
        if (reason != EntitySpawnReason.NATURAL && reason != EntitySpawnReason.CHUNK_GENERATION) return;
        Mob mob = (Mob) (Object) this;
        // only the types that can become a race mob are marked; nothing else ever carries the tag
        String type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if (foundry.core.RaceMobRules.BASES.contains(type)) mob.addTag(foundry.core.RaceMobRules.NATURAL);
    }
}
