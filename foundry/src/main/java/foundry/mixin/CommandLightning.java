package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lightning and small fireballs summoned by a command (Incendium's item powers summon both) never set blocks alight.
 * A summoned bolt becomes a drawn one: seen and heard, never added to the world, and it hurts and burns the living
 * things it strikes as a real bolt does, with no mob conversions and no fire on the ground. A summoned small fireball
 * is marked so it burns what it hits but places no fire. See IncendiumRevival. Daybreaker gold summoned for a mob
 * kill is taken back at once (DaybreakerGold).
 */
@Mixin(SummonCommand.class)
abstract class CommandLightning {
    @Inject(method = "createEntity", at = @At("HEAD"), cancellable = true)
    private static void foundry$drawnBolt(CommandSourceStack source, Holder.Reference<EntityType<?>> type, Vec3 pos, CompoundTag tag,
            boolean randomize, CallbackInfoReturnable<Entity> cir) {
        if (type.value() == EntityTypes.LIGHTNING_BOLT) {
            Entity drawn = IncendiumRevival.drawnBolt(source.getLevel(), pos);
            if (drawn != null) cir.setReturnValue(drawn);
        }
    }

    @Inject(method = "createEntity", at = @At("RETURN"))
    private static void foundry$tameFireball(CommandSourceStack source, Holder.Reference<EntityType<?>> type, Vec3 pos, CompoundTag tag,
            boolean randomize, CallbackInfoReturnable<Entity> cir) {
        if (foundry.mc.DaybreakerGold.refuse(source, cir.getReturnValue())) {
            cir.getReturnValue().discard();
            return;
        }
        IncendiumRevival.summoned(cir.getReturnValue());
    }
}
