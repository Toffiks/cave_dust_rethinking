# Shared legacy client implementation

Forge 1.20.1 and NeoForge 1.21.1 compile these sources into their own jars. Loader-specific bootstrap, key registration, particle registry adapter, and GUI rendering remain in their corresponding loader project. Both regular `build` tasks run the shared regression suite using the target JDK.

The optional `src/test/java/net/lizistired/cavedust/CaveDustLegacyRegression.java` exercises real vanilla Minecraft block states and the shared opacity math. This is intentionally not an automatic Gradle JavaExec task: patched NeoForge/Forge Minecraft classes require their loader's initialization to bootstrap registries. It can be run in an isolated development folder against an **unmodified Mojang-mapped client/joined jar** and the exact libraries listed in that version's official Minecraft client manifest, with the mod's compiled **Mojang-mapped** `build/classes/java/main` (not the reobfuscated Forge distribution jar).

For example, after preparing these classpath entries and selecting the target Java 17 or 21 JDK:

```sh
mkdir -p legacy-regression-classes
javac -cp "$MOD_CLASSES:$VANILLA_MAPPED_CLASSPATH" -d legacy-regression-classes \
  src/test/java/net/lizistired/cavedust/CaveDustLegacyRegression.java
java -Djava.awt.headless=true -cp "legacy-regression-classes:$MOD_CLASSES:$VANILLA_MAPPED_CLASSPATH" \
  net.lizistired.cavedust.CaveDustLegacyRegression
```

This verifies lit/extinguished normal and soul campfire heat and nonzero plume opacity. It is not a substitute for a real loader-launched client test. The regression was executed successfully on the official mapped vanilla 1.21.1 classes with Java 21. Do not mix in older library versions used by Gradle's build tools.
