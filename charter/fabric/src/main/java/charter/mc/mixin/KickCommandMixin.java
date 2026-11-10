package charter.mc.mixin;

import charter.mc.combat.CombatLog;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.KickCommand;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/** An operator's {@code /kick} is not a combat log: the kicked player leaves no body ({@link CombatLog}). */
@Mixin(KickCommand.class)
public abstract class KickCommandMixin {

    @Inject(method = "kickPlayers", at = @At("HEAD"))
    private static void charter$noBodyForAKick(CommandSourceStack source, Collection<ServerPlayer> targets, Component reason,
                                               CallbackInfoReturnable<Integer> cir) {
        CombatLog.kicked(targets);
    }
}
