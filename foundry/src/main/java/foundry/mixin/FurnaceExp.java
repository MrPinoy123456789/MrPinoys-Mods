package foundry.mixin;

import foundry.mc.RaceTraitsRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A race's {@code furnace_exp} (the Dwarves): more experience when they take smelted items out of a furnace, smoker or
 * blast furnace. It counts only for a player taking from the result slot: the experience of a furnace broken with its
 * smelts still inside belongs to nobody, so it stays at the plain amount.
 */
@Mixin(AbstractFurnaceBlockEntity.class)
abstract class FurnaceExp {
    /** The extra share for the player now taking, 0 otherwise. Only the server thread gets here. */
    @Unique
    private static double foundry$extra;

    @Inject(method = "awardUsedRecipesAndPopExperience", at = @At("HEAD"))
    private void foundry$taking(ServerPlayer player, CallbackInfo ci) {
        foundry$extra = RaceTraitsRuntime.of(player.getUUID()).furnaceExp();
    }

    @Inject(method = "awardUsedRecipesAndPopExperience", at = @At("RETURN"))
    private void foundry$taken(ServerPlayer player, CallbackInfo ci) {
        foundry$extra = 0;
    }

    @ModifyVariable(method = "createExperience", at = @At("HEAD"), argsOnly = true)
    private static float foundry$raceExp(float experience, ServerLevel level, Vec3 pos, int count) {
        return (float) (experience * (1 + foundry$extra));
    }
}
