# R8 rules for Nava (release). The app's own code is shrunk and optimized.
# Readable stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile
-repackageclasses ''

# The playback service is named in the manifest (kept by AAPT rules); Media3,
# Room and Compose ship their own consumer rules.

# Release only (R8 runs for release and benchmark builds, never for debug):
# drop Compose's source information and trace hooks, which only tools read,
# and debug logging.
-assumenosideeffects class androidx.compose.runtime.ComposerKt {
    void sourceInformation(androidx.compose.runtime.Composer, java.lang.String);
    void sourceInformationMarkerStart(androidx.compose.runtime.Composer, int, java.lang.String);
    void sourceInformationMarkerEnd(androidx.compose.runtime.Composer);
    boolean isTraceInProgress();
    void traceEventStart(int, int, int, java.lang.String);
    void traceEventEnd();
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
