# ── REGRAS DO R8 ─────────────────────────────────────────────────────────────
#
# O build de release roda R8 (minify + shrink). Sem estas regras ele falha em
# `minifyReleaseWithR8` com "Missing class com.google.errorprone.annotations.*"
# — foi o erro do segundo build no CI.
#
# ── POR QUE ESSAS CLASSES FALTAM ─────────────────────────────────────────────
#
# `androidx.security:security-crypto` usa o Tink (com.google.crypto.tink) para
# cifrar a sessão. O Tink é anotado com `@CheckReturnValue`, `@Immutable` e
# `@RestrictedApi` do Error Prone — anotações de COMPILAÇÃO que não vêm no
# artefato de runtime. O R8 as procura e não acha.
#
# Elas não são usadas em tempo de execução: são só metadados de análise
# estática. `-dontwarn` diz ao R8 para não tratar a ausência como erro. Não
# removemos o Tink nem a criptografia — a sessão continua cifrada.

-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.crypto.tink.**
-dontwarn javax.annotation.**

# ── OKHTTP ───────────────────────────────────────────────────────────────────
# O OkHttp referencia classes opcionais (Conscrypt, BouncyCastle, JSR-305) que
# não estão no classpath do Android. Sem `-dontwarn` o R8 reclama delas.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ── TINK: PRESERVAR O QUE É REFLETIDO ────────────────────────────────────────
# O Tink carrega primitivas por nome de classe. Ofuscar esses nomes quebra a
# criptografia em runtime — e a sessão deixaria de ser lida.
-keep class com.google.crypto.tink.** { *; }
-keep class com.google.crypto.tink.subtle.** { *; }

# ── ANDROIDX SECURITY ────────────────────────────────────────────────────────
-keep class androidx.security.crypto.** { *; }

# ── MODELOS DO APP ───────────────────────────────────────────────────────────
# Os modelos são Kotlin puro e não usam reflexão, mas manter os nomes facilita
# a leitura de stack traces de crash no relatório do Play Console.
-keep class run.velixir.igpublisher.data.** { *; }

-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
