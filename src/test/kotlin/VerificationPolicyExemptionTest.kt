import org.gradle.api.internal.artifacts.verification.exceptions.DependencyVerificationException
import org.gradle.api.internal.artifacts.verification.serializer.DependencyVerificationsXmlReader
import org.gradle.api.internal.artifacts.verification.verifier.DependencyVerificationConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import software.sava.build.verification.VerificationPolicyRules
import java.io.File

/**
 * The one `<trust>` a policy may carry, the sources-jar exemption, and every other shape of the
 * element, each alone and beside the exemption, on a policy of this test's own. The rules are
 * called directly, so a shape Gradle refuses to read when a build starts is a case too. What a
 * case says Gradle makes of a shape is asked of Gradle's own reader.
 */
class VerificationPolicyExemptionTest {

  @TempDir
  lateinit var dir: File

  private val line = "<trust file=\".*-sources[.]jar\" regex=\"true\"/>"
  private val exemption = "<trusted-artifacts>$line</trusted-artifacts>"
  private val sourcesPin = "<component group=\"org.example\" name=\"lib\" version=\"1\"><artifact name=\"lib-1-sources.jar\">" +
    "<sha256 value=\"${"ab".repeat(32)}\" origin=\"test\" reason=\"Artifact is not signed\"/></artifact></component>"

  private fun problems(configuration: String = "", trustedKeys: String = "", components: String = "", outside: String = ""): List<String> {
    File(dir, "gradle/verification").mkdirs()
    File(dir, "gradle.properties").writeText("org.gradle.dependency.verification=strict\n")
    File(dir, VerificationPolicyRules.METADATA).writeText(
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
        "<verification-metadata xmlns=\"https://schema.gradle.org/dependency-verification\" " +
        "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n" +
        "<configuration>\n<verify-metadata>true</verify-metadata>\n<verify-signatures>true</verify-signatures>\n" +
        "<keyring-format>armored</keyring-format>\n<key-servers enabled=\"false\"/>\n$configuration\n" +
        "<trusted-keys>$trustedKeys</trusted-keys>\n</configuration>\n" +
        "<components>$components</components>\n$outside</verification-metadata>\n"
    )
    File(dir, VerificationPolicyRules.KEYRING).writeText("")
    File(dir, VerificationPolicyRules.VERSION_SCOPED_KEYS).writeText("# none\n")
    return VerificationPolicyRules.problems(dir, emptyList())
  }

  /** The exemptions Gradle reads from the policy [problems] last wrote. */
  private fun gradle(): List<DependencyVerificationConfiguration.TrustedArtifact> =
    File(dir, VerificationPolicyRules.METADATA).inputStream().use { DependencyVerificationsXmlReader.readFromXml(it) }.configuration.trustedArtifacts

  private fun assertNone(problems: List<String>) = assertEquals(emptyList<String>(), problems)

  /** One problem, which names [fragment] and states the one line a policy may carry. */
  private fun assertOne(problems: List<String>, fragment: String) {
    assertEquals(1, problems.size, problems.joinToString("\n"))
    assertTrue(fragment in problems.single(), "expected '$fragment' in:\n${problems.single()}")
    assertTrue("The one exemption a policy may carry is $line" in problems.single(), problems.single())
  }

  @Test
  fun `the sources-jar exemption passes, and so does a policy without it, a sources pin included`() {
    assertNone(problems(configuration = exemption))
    assertEquals(listOf(".*-sources[.]jar" to true), gradle().map { it.fileName to it.isRegex })
    assertNone(problems(components = sourcesPin))
    assertTrue(gradle().isEmpty())
    // attribute order, quotes, an end tag and a character reference change nothing the parser hands over
    assertNone(problems(configuration = "<trusted-artifacts>\n   <trust regex='true' file='.*-sources&#91;.]jar'></trust>\n</trusted-artifacts>"))
    // a commented-out entry is no entry, for Gradle or the guard
    assertNone(problems(configuration = "<!-- <trusted-artifacts><trust file=\".*\"/></trusted-artifacts> -->"))
    assertTrue(gradle().isEmpty())
    assertNone(problems(configuration = "<trusted-artifacts><!-- <trust file=\".*-javadoc[.]jar\" regex=\"true\"/> -->$line</trusted-artifacts>"))
  }

  /** Each shape refused in configuration's own trusted-artifacts: alone, and beside the exemption. */
  private val refusedEntries = listOf(
    "<trust regex=\"true\"/>" to "<trust regex=\"true\"/>",
    // another pattern
    "<trust file=\".*-javadoc[.]jar\" regex=\"true\"/>" to "file=\".*-javadoc[.]jar\"",
    "<trust file=\".*-sources.jar\" regex=\"true\"/>" to "file=\".*-sources.jar\"",
    "<trust file=\".*sources[.]jar\" regex=\"true\"/>" to "file=\".*sources[.]jar\"",
    "<trust file=\"lib-1-sources.jar\"/>" to "<trust file=\"lib-1-sources.jar\"/>",
    // an unknown attribute, the one the trusted-key messages leave out included, and an added coordinate or reason
    "<trust file=\".*-sources[.]jar\" id=\"x\" regex=\"true\"/>" to "id=\"x\"",
    "<trust file=\".*-sources[.]jar\" regex=\"true\" unknown=\"x\"/>" to "unknown=\"x\"",
    "<trust file=\".*-sources[.]jar\" group=\"org.example\" regex=\"true\"/>" to "group=\"org.example\"",
    "<trust file=\".*-sources[.]jar\" name=\"lib\" regex=\"true\"/>" to "name=\"lib\"",
    "<trust file=\".*-sources[.]jar\" regex=\"true\" version=\"1\"/>" to "version=\"1\"",
    "<trust file=\".*-sources[.]jar\" reason=\"IDE sync\" regex=\"true\"/>" to "reason=\"IDE sync\"",
    // a prefixed attribute, which Gradle does not read as the one it names, and a namespace declaration
    "<trust xsi:file=\".*-sources[.]jar\" regex=\"true\"/>" to "xsi:file=",
    "<trust file=\".*-sources[.]jar\" xsi:regex=\"true\"/>" to "xsi:regex=",
    "<trust file=\".*-sources[.]jar\" regex=\"true\" xsi:type=\"x\"/>" to "xsi:type=",
    "<trust xmlns=\"urn:x\" file=\".*-sources[.]jar\" regex=\"true\"/>" to "xmlns=\"urn:x\"",
    // regex missing, or not the lower-case word
    "<trust file=\".*-sources[.]jar\"/>" to "<trust file=\".*-sources[.]jar\"/>",
    "<trust file=\".*-sources[.]jar\" regex=\"TRUE\"/>" to "regex=\"TRUE\"",
    "<trust file=\".*-sources[.]jar\" regex=\"True\"/>" to "regex=\"True\"",
    "<trust file=\".*-sources[.]jar\" regex=\"false\"/>" to "regex=\"false\"",
    "<trust file=\".*-sources[.]jar\" regex=\" true\"/>" to "regex=\" true\"",
    // a prefixed element, and one with content
    "<xsi:trust file=\".*-sources[.]jar\" regex=\"true\"/>" to "<xsi:trust ",
    "<trust file=\".*-sources[.]jar\" regex=\"true\">lib</trust>" to ">...</trust>",
    "<trust file=\".*-sources[.]jar\" regex=\"true\"> </trust>" to ">...</trust>",
  )

  @Test
  fun `any other trust entry is refused, alone and beside the exemption, and the message gives the one line allowed`() {
    for ((entry, named) in refusedEntries) {
      assertOne(problems(configuration = "<trusted-artifacts>$entry</trusted-artifacts>"), named)
      assertOne(problems(configuration = "<trusted-artifacts>$line$entry</trusted-artifacts>"), named)
      assertOne(problems(configuration = "$exemption\n<trusted-artifacts>$entry</trusted-artifacts>"), named)
    }
  }

  @Test
  fun `Gradle reads no prefixed attribute as the one it names, and reads the regex flag in any case`() {
    // a prefixed file leaves the entry no coordinate, and Gradle refuses to read the policy
    assertOne(problems(configuration = "<trusted-artifacts><trust xsi:file=\".*-sources[.]jar\" regex=\"true\"/></trusted-artifacts>"), "xsi:file=")
    assertThrows(DependencyVerificationException::class.java) { gradle() }
    // a prefixed regex flag leaves the pattern a file name, which no file has
    assertOne(problems(configuration = "<trusted-artifacts><trust file=\".*-sources[.]jar\" xsi:regex=\"true\"/></trusted-artifacts>"), "xsi:regex=")
    assertEquals(listOf(".*-sources[.]jar" to false), gradle().map { it.fileName to it.isRegex })
    assertOne(problems(configuration = "<trusted-artifacts><trust file=\".*-sources[.]jar\" regex=\"TRUE\"/></trusted-artifacts>"), "regex=\"TRUE\"")
    assertEquals(listOf(".*-sources[.]jar" to true), gradle().map { it.fileName to it.isRegex })
  }

  @Test
  fun `the exemption anywhere but directly in configuration's trusted-artifacts is refused, alone and beside it`() {
    val nested = "<trusted-artifacts><group>$line</group></trusted-artifacts>"
    for (placed in listOf<(String) -> List<String>>(
      // nested deeper, which Gradle still reads as an exemption
      { problems(configuration = it + nested) },
      { problems(configuration = it, trustedKeys = line) },
      { problems(configuration = it, components = exemption) },
      // in a configuration that is not the root's own, which Gradle reads as it reads the root's
      { problems(configuration = it, components = "<configuration>$exemption</configuration>") },
      { problems(configuration = it, outside = exemption) },
      { problems(configuration = it, outside = line) },
    )) {
      assertOne(placed(""), "$line in ")
      assertOne(placed(exemption), "$line in ")
    }
    assertOne(problems(configuration = nested), "$line in verification-metadata/configuration/trusted-artifacts/group")
    assertEquals(listOf(".*-sources[.]jar" to true), gradle().map { it.fileName to it.isRegex })
  }

  @Test
  fun `the exemption twice is refused, in one container or two`() {
    val twice = "$line appears 2 times"
    assertOne(problems(configuration = "<trusted-artifacts>$line$line</trusted-artifacts>"), twice)
    assertOne(problems(configuration = "$exemption\n$exemption"), twice)
  }
}
