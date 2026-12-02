# R8 rules for release and beta builds. The libraries bring their own rules (Room, WorkManager,
# kotlinx.serialization, Ktor, OkHttp, Health Connect); this file only holds what Kilo needs on top.

# Kilo is open source, so renaming buys nothing and would make stack traces in tester feedback
# unreadable. Shrinking and optimizing still run.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
