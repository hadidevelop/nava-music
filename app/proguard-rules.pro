# R8 rules for Nava (release). The app's own code is shrunk and optimized.
# Readable stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# The playback service is named in the manifest (kept by AAPT rules); Media3,
# Room and Compose ship their own consumer rules.
