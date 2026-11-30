# sing-box libbox is a generated gomobile API with JNI/native entry points.
-keep class io.nekohasekai.libbox.** { *; }
-keepclasseswithmembers class * { native <methods>; }

# libbox / gomobile: JNI looks these classes up by name
-keep class go.** { *; }
-keep class io.nekohasekai.libbox.** { *; }
