-dontobfuscate

-keepattributes SourceFile, LineNumberTable
-keepattributes *Annotation*

-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepnames class paige.navic.**,dev.zt64.** { *; }
