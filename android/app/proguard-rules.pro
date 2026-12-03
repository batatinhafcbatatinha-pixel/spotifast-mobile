# JNI entry points are looked up by name from libspotifast_android.so.
-keep class io.github.batatinha.spotifast.Native { *; }

# jaudiotagger finds its tag formats by reflection, and names desktop
# Java classes (AWT, ImageIO) it only uses off Android.
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
