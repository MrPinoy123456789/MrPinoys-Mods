package charter.gametest;

import charter.mc.CharterPerms;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A test only command, {@code /clickprobe <word>}, open to everyone, that writes down who ran it and whether that source
 * had the operator commands. {@link ClickMannequinGameTest} points mannequins at it to see a click run as the player.
 */
public final class ClickProbe implements ModInitializer {

    /** One run: the entity behind the source (null for the console), whether it passed the admin check, the word. */
    public record Ran(UUID entity, boolean admin, String word) {
    }

    public static final List<Ran> RAN = new CopyOnWriteArrayList<>();

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("clickprobe").then(Commands.argument("word", StringArgumentType.greedyString()).executes(ctx -> {
                    var source = ctx.getSource();
                    RAN.add(new Ran(source.getEntity() == null ? null : source.getEntity().getUUID(), CharterPerms.admin(source),
                            StringArgumentType.getString(ctx, "word")));
                    return 1;
                }))));
    }

    /** The runs with this word. */
    public static List<Ran> runs(String word) {
        return RAN.stream().filter(r -> r.word().equals(word)).toList();
    }
}
