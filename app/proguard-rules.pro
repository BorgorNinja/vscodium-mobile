# Add project specific ProGuard rules here.
-keepattributes *Annotation*
-keep class dev.vscodium.mobile.data.model.** { *; }

# Tink (pulled in by androidx.security:security-crypto) references compile-time
# annotations that are not on the runtime classpath. Safe to ignore.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-keep class com.google.crypto.tink.** { *; }

# Optional runtime dependencies referenced by JGit / Tink that are absent on Android.
-dontwarn com.google.api.client.**
-dontwarn java.lang.ProcessHandle
-dontwarn java.lang.management.**
-dontwarn javax.management.**
-dontwarn org.ietf.jgss.**
-dontwarn org.joda.time.**
-dontwarn org.slf4j.**

# R8 crashes optimizing JGit's SystemReader (IndexOutOfBoundsException). Keep JGit unshrunk.
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
