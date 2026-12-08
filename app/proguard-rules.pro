# Keep Kotlin metadata and standard runtime classes intact while allowing R8 to strip unused code.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn java.lang.invoke.StringConcatFactory
