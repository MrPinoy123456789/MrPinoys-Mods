package foundry.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the nether mobs add one goal to a mob as it loads (the Flue Keeper's ray). Read only access to the selector. */
@Mixin(Mob.class)
public interface MobGoals {
    @Accessor("goalSelector")
    GoalSelector foundry$goals();

    /** The target goals (the Axe of Dwarven Lords' stone ally fights hostile mobs only). */
    @Accessor("targetSelector")
    GoalSelector foundry$targets();
}
