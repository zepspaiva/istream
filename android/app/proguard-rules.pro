# R8 rules for the release build. The libraries (Compose, Room, Media3, OkHttp, Coil, kotlinx.serialization) bring
# their own; these keep readable stack traces in crash logs.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
