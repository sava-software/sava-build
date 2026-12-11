package software.sava.build.hardening

import org.gradle.api.Project
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainSpec
import org.gradle.jvm.toolchain.JvmImplementation
import org.gradle.jvm.toolchain.JvmVendorSpec
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FuzzToolchainTest {

  @TempDir
  lateinit var projectDir: File

  abstract class Spec : JavaToolchainSpec {
    override fun getDisplayName(): String = "test spec"
  }

  // Gradle's own message cannot show the implementation: the one other than its default, J9,
  // would also keep the test JVM from matching the toolchain.
  @Test
  fun `a lowered fuzz JDK keeps the toolchain's vendor and implementation`() {
    val project: Project = ProjectBuilder.builder().withProjectDir(projectDir).build()
    val toolchain = project.objects.newInstance(Spec::class.java).apply {
      languageVersion.set(JavaLanguageVersion.of(27))
      vendor.set(JvmVendorSpec.AZUL)
      implementation.set(JvmImplementation.J9)
    }
    val lowered = project.objects.newInstance(Spec::class.java)

    lowered.requestLoweredFuzzJdk(toolchain, 26)

    assertEquals(JavaLanguageVersion.of(26), lowered.languageVersion.get())
    assertEquals(JvmVendorSpec.AZUL, lowered.vendor.get())
    assertEquals(JvmImplementation.J9, lowered.implementation.get())
  }
}
