# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }

# Modelos serializados manualmente (org.json) — nada a preservar além do padrão.
-keepattributes *Annotation*
