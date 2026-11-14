package foundry.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * No "Too Expensive!" at the anvil (owner, 2026-11-14): work of 40 levels or more is allowed and charged at its real
 * cost. No cost changes.
 *
 * <p>Vanilla's createResult (26.3) uses 40 three times, in this order:
 * <ol>
 *   <li>the cost a stack of more than one item is forced to, so a stack can never be enchanted: raised to
 *       {@link #NEVER}, so a stack stays refused;</li>
 *   <li>the rename alone line: a rename that would cost 40 or more costs 39. Kept, so renaming costs what it always
 *       did;</li>
 *   <li>the cap itself: raised to {@link #NEVER}, which no real cost reaches.</li>
 * </ol>
 * NEVER rather than Integer.MAX_VALUE, which a stack's added costs would wrap negative.
 *
 * <p>Skipped by {@link foundry.core.FoundryMixinPlugin} while the Anvil Too Expensive Fix mod is loaded: it rewrites
 * the same constants, and two such mixins on one constant fail to start the server.
 */
@Mixin(AnvilMenu.class)
abstract class AnvilNoCap {
    /** Higher than any real anvil cost. */
    private static final int NEVER = 1_000_000;

    @ModifyConstant(method = "createResult", constant = @Constant(intValue = 40, ordinal = 0))
    private int foundry$stackStaysRefused(int forty) {
        return NEVER;
    }

    @ModifyConstant(method = "createResult", constant = @Constant(intValue = 40, ordinal = 2))
    private int foundry$noCap(int forty) {
        return NEVER;
    }
}
