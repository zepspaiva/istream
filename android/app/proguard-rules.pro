# R8 rules for the release build. The libraries (Compose, Room, Media3, OkHttp, Coil, kotlinx.serialization) bring
# their own; these keep readable stack traces in crash logs.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ical4j (the calendar on the resting screen): it finds its parts and time zones by name, so keep it whole. Its query
# language (Groovy, jparsec) and the Caffeine cache are left out of the app on purpose.
-keep class net.fortuna.ical4j.** { *; }
-dontwarn net.fortuna.ical4j.**
-dontwarn groovy.**
-dontwarn org.codehaus.groovy.**
-dontwarn org.apache.groovy.**
-dontwarn org.jparsec.**
-dontwarn com.github.benmanes.caffeine.**
-dontwarn org.slf4j.**
-dontwarn javax.cache.**
-dontwarn org.threeten.extra.**
