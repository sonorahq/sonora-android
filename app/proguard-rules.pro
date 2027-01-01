# The core's library finds its JNI entry point by class and method name.
-keepclasseswithmembernames class org.sonorahq.sonora.** {
    native <methods>;
}

# The generated bindings go through JNA, which reads names, fields and callbacks by reflection.
-dontwarn java.awt.*
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class org.sonorahq.sonora.core.** { *; }

# What the page of the hidden web player calls.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
