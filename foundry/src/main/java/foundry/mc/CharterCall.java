package foundry.mc;

import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import net.fabricmc.loader.api.FabricLoader;

/**
 * One yes or no question to Charter, asked by reflection so Foundry does not need Charter to build or run. Without
 * Charter the answer is no. With Charter loaded, it fails closed: if the class or method has moved, or the call throws,
 * the answer is yes (so held land and spawn stay protected), and a warning is logged once. The method is looked up once.
 */
public final class CharterCall {
    /** Whether Charter is on the server. A test may replace it. */
    public static BooleanSupplier charterLoaded = () -> FabricLoader.getInstance().isModLoaded("charter");

    private final String className;
    private final String methodName;
    private final Class<?>[] params;
    private Method method;
    private boolean broken;
    private boolean warned;

    public CharterCall(String className, String methodName, Class<?>... params) {
        this.className = className;
        this.methodName = methodName;
        this.params = params;
    }

    /** Charter's answer; no without Charter, yes when Charter is there but cannot be asked. */
    public boolean ask(Object... args) {
        if (!charterLoaded.getAsBoolean()) return false;
        if (broken) return true;
        try {
            if (method == null) method = Class.forName(className).getMethod(methodName, params);
            return (boolean) method.invoke(null, args);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // a missing class or method stays broken; a call that threw is tried again next time
            if (method == null) broken = true;
            if (!warned) {
                warned = true;
                FoundryMod.LOG.warn("Foundry: could not ask Charter {}.{} ({}); treating the spot as protected.", className, methodName,
                        e.toString());
            }
            return true;
        }
    }
}
