# Open source: shrink, but keep names so crash logs read as they are.
-dontobfuscate

# Built from C.
-keep class dev.vibenfs.nfs.** { *; }

# Started by name in Shizuku's process.
-keep class com.niconex.filevibes.data.Unmounter { *; }

# Found by name through java.security, or by reflection inside the libraries.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-keep class com.rapid7.** { *; }
-keep class net.engio.mbassy.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Optional halves of those libraries, for desktop Java.
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.**
-dontwarn sun.security.**
-dontwarn com.sun.jna.**
-dontwarn org.objectweb.asm.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.apache.commons.compress.**
-dontwarn java.rmi.**
-dontwarn java.lang.management.**

# The JPEG XL decoder makes and throws these from C++, by name.
-keep class com.awxkee.jxlcoder.** { *; }
