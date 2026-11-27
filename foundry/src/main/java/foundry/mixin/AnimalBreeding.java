package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Herder (a farming race): animals they breed can breed again sooner and their babies grow up sooner, by the shares in
 * race_traits.json. Who bred them is read before vanilla clears it; the waits are cut after vanilla sets them.
 */
@Mixin(Animal.class)
abstract class AnimalBreeding {
    @Unique
    private static final ThreadLocal<ServerPlayer> foundry$breeder = new ThreadLocal<>();

    @Inject(method = "finalizeSpawnChildFromBreeding", at = @At("HEAD"))
    private void foundry$who(ServerLevel level, Animal partner, AgeableMob baby, CallbackInfo ci) {
        ServerPlayer cause = ((Animal) (Object) this).getLoveCause();
        foundry$breeder.set(cause != null ? cause : partner.getLoveCause());
    }

    @Inject(method = "finalizeSpawnChildFromBreeding", at = @At("TAIL"))
    private void foundry$herder(ServerLevel level, Animal partner, AgeableMob baby, CallbackInfo ci) {
        ServerPlayer breeder = foundry$breeder.get();
        foundry$breeder.remove();
        // Wild Hunter (the Drakari) counts only animals nobody bred
        baby.addTag(foundry.mc.Hunting.BRED);
        if (breeder != null) foundry.mc.Farming.herder(breeder, (Animal) (Object) this, partner, baby);
    }
}
