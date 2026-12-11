package software.sava.build.hardening

import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainSpec

/**
 * Jazzer instruments the JDK's own classes as well as the recompiled ones, so a lowered
 * bytecodeRelease needs a JDK of that release for Jazzer's ASM to read them; the toolchain's
 * vendor and implementation still apply to it.
 */
internal fun JavaToolchainSpec.requestLoweredFuzzJdk(toolchain: JavaToolchainSpec, release: Int) {
  languageVersion.set(JavaLanguageVersion.of(release))
  vendor.set(toolchain.vendor)
  implementation.set(toolchain.implementation)
}
