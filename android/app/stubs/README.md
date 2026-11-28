# Compile-time stubs for the on-device compiler

`lambda/src/java/lang/invoke/LambdaMetafactory.java` -> `android/app/src/main/assets/lambda-stubs.jar`.
It is put on ECJ's classpath (never dexed) so generated code may use Java 8 lambdas; D8 desugars them.

Rebuild (from `android/app`, JDK 17, ECJ 3.14 from the Gradle cache):

    java -jar ecj-3.14.0.jar -source 1.8 -target 1.8 -nowarn -encoding UTF-8 \
      -bootclasspath src/main/assets/android.jar -d stubs/lambda/classes \
      stubs/lambda/src/java/lang/invoke/LambdaMetafactory.java
    jar cf src/main/assets/lambda-stubs.jar -C stubs/lambda/classes .
