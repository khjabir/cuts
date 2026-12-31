# kotlinx.serialization, Compose and Media3 all ship their own rules.

# The speech library's native code reads and fills these classes by field name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Keep line numbers so crash reports from release builds are readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
