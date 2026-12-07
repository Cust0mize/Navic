-dontobfuscate

-keepattributes SourceFile, LineNumberTable
-keepattributes *Annotation*

-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepnames class paige.navic.**,dev.zt64.** { *; }

# net.i2p.crypto:eddsa references a jdk-only class in an instanceof check, dead on android
-dontwarn sun.security.x509.X509Key
