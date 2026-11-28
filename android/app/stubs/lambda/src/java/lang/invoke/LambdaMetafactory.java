package java.lang.invoke;

/**
 * COMPILE-TIME STUB ONLY (classpath for the on-device ECJ compiler; never dexed or shipped in
 * generated apps). android.jar has no LambdaMetafactory, so ECJ cannot compile Java 8 lambdas
 * or method references without it. D8 then desugars every lambda into a plain class, so this
 * stub is never called at runtime.
 */
public final class LambdaMetafactory {
    public static final int FLAG_SERIALIZABLE = 1 << 0;
    public static final int FLAG_MARKERS = 1 << 1;
    public static final int FLAG_BRIDGES = 1 << 2;

    private LambdaMetafactory() { }

    public static CallSite metafactory(MethodHandles.Lookup caller, String invokedName, MethodType invokedType,
                                       MethodType samMethodType, MethodHandle implMethod,
                                       MethodType instantiatedMethodType) throws LambdaConversionException {
        throw new UnsupportedOperationException("compile-time stub");
    }

    public static CallSite altMetafactory(MethodHandles.Lookup caller, String invokedName, MethodType invokedType,
                                          Object... args) throws LambdaConversionException {
        throw new UnsupportedOperationException("compile-time stub");
    }
}
