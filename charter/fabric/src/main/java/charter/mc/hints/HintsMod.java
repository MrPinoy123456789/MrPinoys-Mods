package charter.mc.hints;

/**
 * The world hints and the Primer page: one register call from {@code CharterMod}. The saved block, the event hooks,
 * the Primer lecterns' upkeep and the operators' commands.
 */
public final class HintsMod {

    private HintsMod() {
    }

    public static void register() {
        HintStore.registerBlock();
        Hints.register();
        PrimerLecterns.register();
        HintCommands.register();
    }
}
