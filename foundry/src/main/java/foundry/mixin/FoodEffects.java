package foundry.mixin;

import foundry.mc.RaceTraitsRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Iron Gut (the Goblins): the harmful effects of what they eat are left out, so rotten flesh, raw chicken, spider eyes and
 * pufferfish cost them nothing. This is the one place food puts an effect on, so a spider's bite, a witch's potion or a
 * Fae's thorn still poison them as anyone. The good effects of the same food (a golden apple's) are kept.
 */
@Mixin(ApplyStatusEffectsConsumeEffect.class)
abstract class FoodEffects {
    @Inject(method = "apply", at = @At("HEAD"), cancellable = true)
    private void foundry$ironGut(Level level, ItemStack stack, LivingEntity user, CallbackInfoReturnable<Boolean> cir) {
        if (!(user instanceof ServerPlayer player) || !RaceTraitsRuntime.of(player.getUUID()).ironGut()) return;
        ApplyStatusEffectsConsumeEffect self = (ApplyStatusEffectsConsumeEffect) (Object) this;
        var kept = RaceTraitsRuntime.harmless(self.effects());
        if (kept.size() == self.effects().size()) return;
        cir.setReturnValue(!kept.isEmpty() && new ApplyStatusEffectsConsumeEffect(kept, self.probability()).apply(level, stack, user));
    }
}
