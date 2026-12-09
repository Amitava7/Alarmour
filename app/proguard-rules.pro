# The app uses only framework APIs and no reflection, so R8's defaults are
# enough. Strip Kotlin's runtime null-check helpers' messages to save bytes.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkParameterIsNotNull(...);
    public static void checkNotNullParameter(...);
}
