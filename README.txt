ContextLoop Local AI - complete Gradle build configuration replacement

Copy these two files into the root of your local repository, preserving paths:
- gradle/libs.versions.toml
- app/build.gradle.kts

Replace the existing files. Do not copy the parent ContextLoop_BuildFix folder itself.
Then commit and push both changed files.

The key fix is Room 2.8.5. All three Room artifacts use the same version catalog entry.
The app build file retains the Kotlin compilerOptions configuration and LiteRT-LM dependency.
This addresses the reported Room/KSP failure. It does not guarantee there are no later source/API compilation errors.
