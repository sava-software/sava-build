import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * A fixture under the fixture policy refuses what nothing vouches for. The plugin under test and
 * its dependencies resolve, the first from the signed copy of the test publication and the rest
 * under the committed rules, and a module the fixture serves itself resolves when the run's key
 * signed it for one of the local groups and is refused otherwise: with no signature, with one that
 * no longer matches the bytes, and in a group the key is not trusted for. Each refusal is Gradle's
 * own, before the artifact reaches any classpath. A fixture outside the fixture policy verifies
 * nothing, so it fetches nothing: offline, in a Gradle user home of its own, it finds only what a
 * strict build put there, and reads a file repository of its own as it is.
 */
class FixtureVerificationFunctionalTest {

  @TempDir
  lateinit var fixtureDir: File

  private val repository get() = File(fixtureDir, "repo")

  @BeforeEach
  fun setUp() {
    enableTestKitConfigurationCache(fixtureDir)
  }

  private fun module(group: String, name: String): File {
    val version = File(repository, "${group.replace('.', '/')}/$name/1.0").apply { mkdirs() }
    File(version, "$name-1.0.pom").writeText(
      "<project><modelVersion>4.0.0</modelVersion><groupId>$group</groupId>" +
        "<artifactId>$name</artifactId><version>1.0</version></project>\n"
    )
    return File(version, "$name-1.0.jar").apply { writeText("$group:$name:1.0") }
  }

  private fun writeFixture(dependency: String) {
    File(fixtureDir, "settings.gradle.kts").writeText(
      """
        $savaBuildPluginManagement

        plugins {
          id("software.sava.build")
        }

        rootProject.name = "fixture-verification"

        dependencyResolutionManagement {
          repositories { maven { url = uri("repo") } }
        }
      """.trimIndent() + "\n"
    )
    File(fixtureDir, "build.gradle.kts").writeText(
      """
        val probe = configurations.create("probe")
        dependencies { probe("$dependency") }
        tasks.register("resolveProbe") {
          val files = probe.incoming.files
          doLast { files.files.forEach { println("RESOLVED " + it.name) } }
        }
      """.trimIndent() + "\n"
    )
  }

  private fun runner() = savaBuildRunner(fixtureDir, "resolveProbe", "--stacktrace")

  private fun assertRefused(result: BuildResult, artifact: String) {
    assertTrue(result.output.contains("Dependency verification failed"), result.output)
    assertTrue(result.output.contains(artifact), result.output)
    assertFalse(result.output.contains("RESOLVED"), result.output)
  }

  @Test
  fun `the plugin and a local module signed by the run's key resolve under the strict policy`() {
    module("org.example", "signed")
    FixtureVerification.signRepository(repository)
    writeFixture("org.example:signed:1.0")
    val (cold, reused) = assertConfigurationCacheRoundTrip { runner().build() }
    assertTrue(cold.output.contains("RESOLVED signed-1.0.jar"), cold.output)
    assertTrue(reused.output.contains("RESOLVED signed-1.0.jar"), reused.output)
    assertFalse(cold.output.contains("Dependency verification failed"), cold.output)
  }

  @Test
  fun `a local module with no signature is refused`() {
    module("org.example", "unsigned")
    writeFixture("org.example:unsigned:1.0")
    assertRefused(runner().buildAndFail(), "unsigned-1.0.jar (org.example:unsigned:1.0)")
  }

  @Test
  fun `a local module edited after it was signed is refused, and resolves once signed again`() {
    val jar = module("org.example", "edited")
    FixtureVerification.signRepository(repository)
    jar.appendText(" and more")
    writeFixture("org.example:edited:1.0")
    assertRefused(runner().buildAndFail(), "edited-1.0.jar (org.example:edited:1.0)")
    FixtureVerification.sign(jar)
    assertTrue(runner().build().output.contains("RESOLVED edited-1.0.jar"))
  }

  /** A component whose POM marks Gradle module metadata, with a library, a sources and a javadoc variant; [sources] is the sources variant's file. */
  private fun gradleModule(name: String, sources: String = "$name-1.0-sources.jar") {
    val version = File(repository, "org/example/$name/1.0").apply { mkdirs() }
    File(version, "$name-1.0.pom").writeText(
      "<project><!-- do_not_remove: published-with-gradle-metadata --><modelVersion>4.0.0</modelVersion>" +
        "<groupId>org.example</groupId><artifactId>$name</artifactId><version>1.0</version></project>\n"
    )
    fun variant(variant: String, attributes: String, file: String) =
      "{\"name\":\"$variant\",\"attributes\":{$attributes,\"org.gradle.dependency.bundling\":\"external\",\"org.gradle.usage\":\"java-runtime\"}," +
        "\"files\":[{\"name\":\"$file\",\"url\":\"$file\"}]}"
    fun documentation(type: String) = "\"org.gradle.category\":\"documentation\",\"org.gradle.docstype\":\"$type\""
    File(version, "$name-1.0.module").writeText(
      "{\"formatVersion\":\"1.1\",\"component\":{\"group\":\"org.example\",\"module\":\"$name\",\"version\":\"1.0\"},\"variants\":[" +
        variant("runtimeElements", "\"org.gradle.category\":\"library\",\"org.gradle.libraryelements\":\"jar\"", "$name-1.0.jar") + "," +
        variant("sourcesElements", documentation("sources"), sources) + "," +
        variant("javadocElements", documentation("javadoc"), "$name-1.0-javadoc.jar") + "]}\n"
    )
    listOf("$name-1.0.jar", sources, "$name-1.0-javadoc.jar").forEach { File(version, it).writeText("org.example:$name:1.0 $it") }
  }

  /** A POM-backed component with a jar, a sources jar, a javadoc jar and each of [extra]. */
  private fun pomModule(name: String, vararg extra: String) {
    val version = module("org.example", name).parentFile
    (listOf("$name-1.0-sources.jar", "$name-1.0-javadoc.jar") + extra).forEach { File(version, it).writeText("org.example:$name:1.0 $it") }
  }

  /** Signs the repository, all but [unsigned] in the version directory of the component [name]. */
  private fun signAllBut(name: String, unsigned: String) {
    FixtureVerification.signRepository(repository)
    val signature = File(repository, "org/example/$name/1.0/$unsigned.asc")
    check(signature.delete()) { "no signature of $unsigned to remove" }
  }

  /**
   * A fixture that resolves [dependency] as a JVM library and prints the files of its variant, or,
   * with [docs], of the documentation variant of that type, the way an IDE asks for sources.
   */
  private fun writeVariantFixture(dependency: String, docs: String? = null, exemption: Boolean = true) {
    FixtureVerification.install(fixtureDir, sourcesExemption = exemption)
    writeFixture(dependency)
    val files = if (docs == null) "probe.incoming.files" else
      """probe.incoming.artifactView {
            withVariantReselection()
            attributes {
              attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.DOCUMENTATION))
              attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named("$docs"))
            }
          }.files"""
    File(fixtureDir, "build.gradle.kts").writeText(
      """
        plugins { `jvm-ecosystem` }
        val probe = configurations.create("probe") {
          attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
          }
        }
        dependencies { probe("$dependency") }
        tasks.register("resolveProbe") {
          val files = $files
          doLast { files.files.forEach { println("RESOLVED " + it.name) } }
        }
      """.trimIndent() + "\n"
    )
  }

  private fun assertResolved(result: BuildResult, file: String) {
    assertTrue(result.output.contains("RESOLVED $file\n"), result.output)
    assertFalse(result.output.contains("Dependency verification failed"), result.output)
  }

  @Test
  fun `under the sources-jar exemption an unsigned sources jar of module metadata resolves, and its jar, metadata, javadoc jar and a near miss are still refused`() {
    gradleModule("gm-sources")
    signAllBut("gm-sources", "gm-sources-1.0-sources.jar")
    writeVariantFixture("org.example:gm-sources:1.0", docs = "sources")
    assertResolved(runner().build(), "gm-sources-1.0-sources.jar")
    // the negative control: the same sources jar without the exemption
    writeVariantFixture("org.example:gm-sources:1.0", docs = "sources", exemption = false)
    assertRefused(runner().buildAndFail(), "gm-sources-1.0-sources.jar (org.example:gm-sources:1.0)")
    for ((name, unsigned, docs) in listOf(
      Triple("gm-jar", "gm-jar-1.0.jar", null),
      Triple("gm-metadata", "gm-metadata-1.0.module", "sources"),
      Triple("gm-javadoc", "gm-javadoc-1.0-javadoc.jar", "javadoc"),
    )) {
      gradleModule(name)
      signAllBut(name, unsigned)
      writeVariantFixture("org.example:$name:1.0", docs = docs)
      assertRefused(runner().buildAndFail(), "$unsigned (org.example:$name:1.0)")
    }
    // the dot is literal: a file that a bare . would let through
    gradleModule("gm-near", sources = "gm-near-1.0-sources-jar")
    signAllBut("gm-near", "gm-near-1.0-sources-jar")
    writeVariantFixture("org.example:gm-near:1.0", docs = "sources")
    assertRefused(runner().buildAndFail(), "gm-near-1.0-sources-jar (org.example:gm-near:1.0)")
  }

  @Test
  fun `under the sources-jar exemption an unsigned sources jar of a POM resolves, and its jar, POM, javadoc jar and near misses are still refused`() {
    pomModule("pom-sources")
    signAllBut("pom-sources", "pom-sources-1.0-sources.jar")
    writeVariantFixture("org.example:pom-sources:1.0", docs = "sources")
    assertResolved(runner().build(), "pom-sources-1.0-sources.jar")
    // the negative control: the same sources jar without the exemption
    writeVariantFixture("org.example:pom-sources:1.0", docs = "sources", exemption = false)
    assertRefused(runner().buildAndFail(), "pom-sources-1.0-sources.jar (org.example:pom-sources:1.0)")
    for ((name, unsigned, docs) in listOf(
      Triple("pom-jar", "pom-jar-1.0.jar", null),
      Triple("pom-metadata", "pom-metadata-1.0.pom", "sources"),
      Triple("pom-javadoc", "pom-javadoc-1.0-javadoc.jar", "javadoc"),
    )) {
      pomModule(name)
      signAllBut(name, unsigned)
      writeVariantFixture("org.example:$name:1.0", docs = docs)
      assertRefused(runner().buildAndFail(), "$unsigned (org.example:$name:1.0)")
    }
    // the match is of the whole file name, case and ending included
    for ((classifier, file) in listOf(":Sources" to "Sources.jar", ":source" to "source.jar", ":sources@zip" to "sources.zip")) {
      val name = "pom-near-" + file.replace('.', '-').lowercase()
      pomModule(name, "$name-1.0-$file")
      signAllBut(name, "$name-1.0-$file")
      writeVariantFixture("org.example:$name:1.0$classifier")
      assertRefused(runner().buildAndFail(), "$name-1.0-$file (org.example:$name:1.0)")
    }
  }

  @Test
  fun `under the sources-jar exemption a sources-classifier dependency resolves unverified, the limit the exemption accepts`() {
    pomModule("classified")
    signAllBut("classified", "classified-1.0-sources.jar")
    writeVariantFixture("org.example:classified:1.0:sources")
    assertResolved(runner().build(), "classified-1.0-sources.jar")
  }

  /** The fixture as an own-policy class has it: nothing of the fixture policy, and no declaration. */
  private fun withoutFixturePolicy() {
    File(fixtureDir, "gradle").deleteRecursively()
    enableTestKitConfigurationCache(fixtureDir, fixturePolicy = false)
  }

  @Test
  fun `a fixture outside the fixture policy runs in a Gradle user home of its own, where it cannot fetch what no strict build resolved`() {
    // A strict fixture resolves the module, so this test JVM's TestKit home holds it.
    writeFixture("net.sf.jopt-simple:jopt-simple:5.0.4")
    File(fixtureDir, "settings.gradle.kts").appendText("println(\"GRADLE_USER_HOME=\" + gradle.gradleUserHomeDir)\n")
    val strict = runner().build()
    assertTrue(strict.output.contains("GRADLE_USER_HOME=${FixtureVerification.testKitHome.absolutePath}\n"), strict.output)
    assertTrue(strict.output.contains("RESOLVED jopt-simple-5.0.4.jar"))
    // An own-policy fixture does not look there. It runs offline in its own Gradle user home,
    // which only the strict primer downloads into, and the primer never asked for this module.
    withoutFixturePolicy()
    val result = savaBuildRunnerWithOwnPolicy(fixtureDir, "resolveProbe", "--stacktrace").buildAndFail()
    assertTrue(result.output.contains("GRADLE_USER_HOME=${FixtureVerification.ownPolicyGradleHome.absolutePath}\n"), result.output)
    assertTrue(result.output.contains("net.sf.jopt-simple:jopt-simple:5.0.4"), result.output)
    assertTrue(result.output.contains("available for offline mode"), result.output)
    assertFalse(result.output.contains("RESOLVED"), result.output)
  }

  @Test
  fun `a fixture outside the fixture policy reads a file repository as it is`() {
    // Where the own-policy runner's guarantee ends: offline cuts off remote repositories, not
    // what the test itself wrote beside the build, and nothing verifies that there.
    module("org.example", "unsigned")
    withoutFixturePolicy()
    writeFixture("org.example:unsigned:1.0")
    val result = savaBuildRunnerWithOwnPolicy(fixtureDir, "resolveProbe", "--stacktrace").build()
    assertTrue(result.output.contains("RESOLVED unsigned-1.0.jar"), result.output)
  }

  @Test
  fun `the run's key vouches for nothing outside the local groups`() {
    module("com.elsewhere", "foreign")
    FixtureVerification.signRepository(repository)
    writeFixture("com.elsewhere:foreign:1.0")
    assertRefused(runner().buildAndFail(), "foreign-1.0.jar (com.elsewhere:foreign:1.0)")
  }
}
