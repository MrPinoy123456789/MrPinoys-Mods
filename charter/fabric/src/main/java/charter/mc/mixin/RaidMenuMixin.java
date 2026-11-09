package charter.mc.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A raider's clicks in a container menu: {@link charter.mc.raid.RaidWorld} looks before and after each one, so what left
 * a container is counted against the raid's caps however it moved (a click, a shift-click, a number key, a double
 * click), and a click that breaks a cap is put back.
 */
@Mixin(AbstractContainerMenu.class)
public abstract class RaidMenuMixin {

    @Inject(method = "clicked", at = @At("HEAD"))
    private void charter$raidBefore(int slot, int button, ContainerInput input, Player player, CallbackInfo ci) {
        charter.mc.raid.RaidWorld.beforeClick((AbstractContainerMenu) (Object) this, player);
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void charter$raidAfter(int slot, int button, ContainerInput input, Player player, CallbackInfo ci) {
        charter.mc.raid.RaidWorld.afterClick((AbstractContainerMenu) (Object) this, player);
    }
}
