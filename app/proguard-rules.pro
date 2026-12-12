# Add project specific ProGuard rules here.
-keepattributes *Annotation*
-keep class dev.vscodium.mobile.data.model.** { *; }

# Tink (pulled in by androidx.security:security-crypto) references compile-time
# annotations that are not on the runtime classpath. Safe to ignore.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-keep class com.google.crypto.tink.** { *; }
