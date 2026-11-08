package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.data.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A data command never charges a creeper (Incendium's Ragnarok did): a charged creeper's blast breaks blocks. */
@Mixin(EntityDataAccessor.class)
abstract class CommandCreeperCharge {
    @Shadow @Final private Entity entity;
    @Unique private boolean foundry$wasPowered;

    @Inject(method = "setData", at = @At("HEAD"))
    private void foundry$before(CompoundTag tag, CallbackInfo ci) {
        foundry$wasPowered = entity instanceof Creeper c && c.isPowered();
    }

    @Inject(method = "setData", at = @At("TAIL"))
    private void foundry$after(CompoundTag tag, CallbackInfo ci) {
        if (!foundry$wasPowered && entity instanceof Creeper c && c.isPowered()) IncendiumRevival.uncharge(c);
    }
}
