package chartercurrency;

import chartercurrency.core.KingdomNames;
import chartercurrency.core.KingdomSource;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Tab completion for every {@code <kingdom>} argument: kingdom names, quoted when they hold a space, never
 * Charter's {@code org:} codes. The argument itself still accepts a name or an id (see {@link KingdomNames#resolve}).
 */
final class KingdomArgs {

    private KingdomArgs() {
    }

    static SuggestionProvider<CommandSourceStack> names(Supplier<KingdomSource> source, boolean withCommons,
                                                        String... extra) {
        return (ctx, builder) -> {
            List<String> all = new ArrayList<>(KingdomNames.suggestions(source.get(), withCommons));
            for (String e : extra) all.add(e);
            for (String m : KingdomNames.matching(all, builder.getRemaining())) builder.suggest(m);
            return builder.buildFuture();
        };
    }
}
