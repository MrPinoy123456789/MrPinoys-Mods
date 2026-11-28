package charter.mc.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.decoration.Mannequin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The vanilla mannequin's own setters for the line under its name and for standing still, which are private in 26.3.
 * Click mannequins put their subtitle in that line. Both are saved with the entity by vanilla.
 */
@Mixin(Mannequin.class)
public interface MannequinAccess {

    @Invoker("setDescription")
    void charter$setDescription(Component description);

    @Invoker("setHideDescription")
    void charter$setHideDescription(boolean hide);

    @Invoker("setImmovable")
    void charter$setImmovable(boolean immovable);

    @Invoker("getImmovable")
    boolean charter$immovable();

    @Invoker("getDescription")
    Component charter$description();
}
