# AGRI release rules. Release builds currently keep names (isMinifyEnabled=false)
# so Signal's JNI bridge and kotlinx.serialization stay intact. If you enable R8,
# keep these packages and re-test encryption on a real device.
-keep class org.signal.libsignal.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class com.agri.app.data.model.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature
-dontwarn org.signal.libsignal.**
