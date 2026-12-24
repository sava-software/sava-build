import com.sun.net.httpserver.HttpServer
import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Which documentation jars 'verifySavaAttestations' asks a repository for. Under the sources-jar
 * exemption Gradle accepts a sources jar it was never told to trust, so a build that downloads one
 * passes either way: these tests read what the repository was asked for.
 */
class AttestationDocumentationFunctionalTest {

  @TempDir
  lateinit var fixtureDir: File

  private val sava = Module("software.sava", "fake-lib", "1.0.0", moduleMetadata = true)
  private val example = Module("org.example", "other-lib", "1.0", moduleMetadata = true)
  private val examplePom = Module("org.example", "pom-lib", "1.0", moduleMetadata = false)

  private class Module(val group: String, val name: String, val version: String, val moduleMetadata: Boolean) {
    val prefix = "/repo/${group.replace('.', '/')}/$name/$version/$name-$version"
    val jar = "$name-$version.jar"
    val sources = "$name-$version-sources.jar"
    val javadoc = "$name-$version-javadoc.jar"
  }

  private class Server(private val unsigned: Set<String>) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val contents = ConcurrentHashMap<String, ByteArray>()
    val requests = ConcurrentLinkedQueue<String>()
    private val root = FixtureVerification.serverRoot()
    val url: String get() = "http://127.0.0.1:${server.address.port}$root"

    init {
      server.createContext("$root/repo/") { exchange ->
        val request = exchange.requestURI.path.removePrefix(root)
        requests.add(request)
        val content = contents[request]
          ?: contents[request.removeSuffix(".asc")]
            ?.takeIf { request.endsWith(".asc") && request.substringAfterLast('/').removeSuffix(".asc") !in unsigned }
            ?.let { FixtureVerification.signature(it).toByteArray() }
        if (content == null) {
          exchange.sendResponseHeaders(404, -1)
        } else if (exchange.requestMethod == "HEAD") {
          exchange.responseHeaders.add("Content-Length", content.size.toString())
          exchange.sendResponseHeaders(200, -1)
        } else {
          exchange.sendResponseHeaders(200, content.size.toLong())
          exchange.responseBody.use { it.write(content) }
        }
        exchange.close()
      }
      server.createContext("$root/orgs/sava-software/attestations/") { exchange ->
        exchange.requestBody.readAllBytes()
        val body = """{"attestations":[{"bundle":{"mock":"sigstore-bundle"}}]}""".toByteArray()
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
      }
      server.start()
    }

    fun publish(module: Module) {
      val marker = if (module.moduleMetadata) "<!-- do_not_remove: published-with-gradle-metadata -->" else ""
      contents["${module.prefix}.pom"] = """
        <project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>
        <groupId>${module.group}</groupId><artifactId>${module.name}</artifactId><version>${module.version}</version>
        $marker</project>
      """.trimIndent().toByteArray()
      for (file in listOf(module.jar, module.sources, module.javadoc)) {
        contents["${module.prefix.substringBeforeLast('/')}/$file"] = "$file, served by ${module.group}".toByteArray()
      }
      if (module.moduleMetadata) {
        fun variant(name: String, file: String, attributes: String) =
          """{"name":"$name","attributes":{$attributes},"files":[{"name":"$file","url":"$file"}]}"""
        val docs = """"org.gradle.category":"documentation","org.gradle.usage":"java-runtime","org.gradle.docstype""""
        contents["${module.prefix}.module"] = (
          """{"formatVersion":"1.1","component":{"group":"${module.group}","module":"${module.name}","version":"${module.version}"},"variants":[""" +
            listOf(
              variant("runtimeElements", module.jar, """"org.gradle.category":"library","org.gradle.usage":"java-runtime""""),
              variant("sourcesElements", module.sources, """$docs:"sources""""),
              variant("javadocElements", module.javadoc, """$docs:"javadoc""""),
            ).joinToString(",") + "]}"
          ).toByteArray()
      }
    }

    /** The documentation files of [group] the repository was asked for, in any form (signature or checksum included). */
    fun documentationRequests(group: String): List<String> = requests.filter {
      it.startsWith("/repo/${group.replace('.', '/')}/") && ("-sources.jar" in it || "-javadoc.jar" in it)
    }

    override fun close() = server.stop(0)
  }

  private fun writeFixture(server: Server, sourcesExemption: Boolean, extensionConfig: String = "", taskConfig: String = "") {
    enableTestKitConfigurationCache(fixtureDir)
    FixtureVerification.install(fixtureDir, sourcesExemption)
    listOf(sava, example, examplePom).forEach(server::publish)
    val cosignStub = File(fixtureDir, "cosign-stub.sh")
    cosignStub.writeText("#!/bin/sh\nexit 0\n")
    cosignStub.setExecutable(true)
    File(fixtureDir, "settings.gradle.kts").writeText(
      """
        $savaBuildPluginManagement

        rootProject.name = "attest-docs"
      """.trimIndent() + "\n"
    )
    File(fixtureDir, "build.gradle.kts").writeText(
      """
        plugins {
          java
          id("software.sava.build.check.attestations")
        }

        repositories {
          maven {
            url = uri("${server.url}/repo/")
            isAllowInsecureProtocol = true
          }
        }

        dependencies {
          implementation("${sava.group}:${sava.name}:${sava.version}")
          implementation("${example.group}:${example.name}:${example.version}")
          implementation("${examplePom.group}:${examplePom.name}:${examplePom.version}")
        }

        savaAttestations {
          cosignExecutable = "${cosignStub.absolutePath}"
          githubToken = "test-token"
          verifyBuildPlugin = false
          $extensionConfig
        }

        tasks.named<software.sava.build.attest.VerifySavaAttestationsTask>("verifySavaAttestations") {
          apiBaseUrl = "${server.url}"
          $taskConfig
        }
      """.trimIndent() + "\n"
    )
  }

  private fun roundTrip(): Pair<BuildResult, BuildResult> =
    assertConfigurationCacheRoundTrip { savaBuildRunner(fixtureDir, "verifySavaAttestations", "--stacktrace").build() }

  private fun assertVerified(results: Pair<BuildResult, BuildResult>, vararg jars: String) {
    for (result in results.toList()) {
      jars.forEach { assertTrue(result.output.contains("$it: VERIFIED"), result.output) }
      assertTrue(result.output.contains("verified=${jars.size} missing=0 failed=0"), result.output)
    }
  }

  /** The repository was asked for the runtime jars of [modules]: no assertion here passes for want of a build that resolved. */
  private fun assertRuntimeJarsRequested(server: Server, vararg modules: Module) {
    val requests = server.requests.toList()
    modules.forEach { module -> assertTrue(requests.any { it.endsWith("/${module.jar}") }, requests.toString()) }
  }

  @Test
  fun `only the configured groups' documentation jars are requested, and an unpinned off-group one needs no pin`() {
    // Without the exemption an off-group documentation jar the policy does not trust is refused
    // when it is requested at all.
    Server(unsigned = setOf(example.sources, example.javadoc, examplePom.sources, examplePom.javadoc)).use { server ->
      writeFixture(server, sourcesExemption = false)
      val results = roundTrip()
      // without the configuration cache the filter runs in the task action, not when the task is stored
      val uncached = savaBuildRunner(fixtureDir, "verifySavaAttestations", "--no-configuration-cache", "--stacktrace").build()

      assertVerified(results, sava.jar, sava.sources, sava.javadoc)
      assertVerified(uncached to uncached, sava.jar, sava.sources, sava.javadoc)
      assertEquals(emptyList<String>(), server.documentationRequests("org.example"))
      assertRuntimeJarsRequested(server, sava, example, examplePom)
    }
  }

  @Test
  fun `under the sources-jar exemption no off-group documentation jar is requested, and an in-group sources jar is still attested`() {
    // The exempt jars here are unsigned: Gradle would accept every one of them, so only the
    // repository's record tells whether the off-group ones were fetched.
    Server(unsigned = setOf(sava.sources, example.sources, examplePom.sources)).use { server ->
      writeFixture(server, sourcesExemption = true)
      val results = roundTrip()

      assertVerified(results, sava.jar, sava.sources, sava.javadoc)
      assertEquals(emptyList<String>(), server.documentationRequests("org.example"))
      assertRuntimeJarsRequested(server, sava, example, examplePom)
    }
  }

  @Test
  fun `groups set on the extension after the plugin is applied choose the documentation jars`() {
    Server(unsigned = setOf(sava.sources, sava.javadoc)).use { server ->
      writeFixture(server, sourcesExemption = false, extensionConfig = "groups = setOf(\"org.example\")")
      val results = roundTrip()

      assertVerified(
        results,
        example.jar, example.sources, example.javadoc, examplePom.jar, examplePom.sources, examplePom.javadoc,
      )
      assertEquals(emptyList<String>(), server.documentationRequests("software.sava"))
      assertRuntimeJarsRequested(server, sava, example, examplePom)
    }
  }

  @Test
  fun `groups set on the task override the extension's for the documentation jars too`() {
    Server(unsigned = setOf(example.sources, example.javadoc, examplePom.sources, examplePom.javadoc)).use { server ->
      writeFixture(
        server,
        sourcesExemption = false,
        extensionConfig = "groups = setOf(\"org.example\")",
        taskConfig = "groups = setOf(\"software.sava\")",
      )
      val results = roundTrip()

      assertVerified(results, sava.jar, sava.sources, sava.javadoc)
      assertEquals(emptyList<String>(), server.documentationRequests("org.example"))
      assertRuntimeJarsRequested(server, sava, example, examplePom)
    }
  }

  @Test
  fun `with documentation verification off no documentation jar is requested`() {
    Server(unsigned = emptySet()).use { server ->
      writeFixture(server, sourcesExemption = false, extensionConfig = "verifyDocumentation = false")
      val results = roundTrip()

      assertVerified(results, sava.jar)
      assertEquals(emptyList<String>(), server.requests.filter { "-sources.jar" in it || "-javadoc.jar" in it })
      assertRuntimeJarsRequested(server, sava, example, examplePom)
    }
  }

  @Test
  fun `documentation follows groups and a switch given as Gradle properties, from one run to the next`() {
    // A run with other values must not reuse documentation chosen for the old ones.
    Server(unsigned = emptySet()).use { server ->
      writeFixture(
        server,
        sourcesExemption = false,
        taskConfig = "groups = providers.gradleProperty(\"attestGroups\").map { setOf(it) }\n" +
          "verifyDocumentation = providers.gradleProperty(\"attestDocs\").map { it.toBoolean() }",
      )
      fun run(groups: String, docs: Boolean) =
        savaBuildRunner(fixtureDir, "verifySavaAttestations", "-PattestGroups=$groups", "-PattestDocs=$docs", "--stacktrace").build()

      val withoutDocs = run("software.sava", docs = false)
      assertTrue(withoutDocs.output.contains("verified=1 missing=0 failed=0"), withoutDocs.output)
      assertEquals(emptyList<String>(), server.requests.filter { "-sources.jar" in it || "-javadoc.jar" in it })
      val withDocs = run("software.sava", docs = true)
      for (jar in listOf(sava.sources, sava.javadoc)) {
        assertTrue(withDocs.output.contains("$jar: VERIFIED"), withDocs.output)
      }
      assertEquals(emptyList<String>(), server.documentationRequests("org.example"))
      val otherGroup = run("org.example", docs = true)
      for (jar in listOf(example.sources, example.javadoc, examplePom.sources, examplePom.javadoc)) {
        assertTrue(otherGroup.output.contains("$jar: VERIFIED"), otherGroup.output)
      }
      assertTrue(otherGroup.output.contains("verified=6 missing=0 failed=0"), otherGroup.output)
    }
  }

  @Test
  fun `a selected javadoc jar the policy does not trust is refused, with or without the sources-jar exemption`() {
    for (sourcesExemption in listOf(false, true)) {
      Server(unsigned = setOf(sava.javadoc)).use { server ->
        writeFixture(server, sourcesExemption)
        val result = savaBuildRunner(fixtureDir, "verifySavaAttestations", "--stacktrace").buildAndFail()

        assertTrue(result.output.contains("Dependency verification failed for configuration ':runtimeClasspath'"), result.output)
        assertTrue(
          result.output.contains(
            "One artifact failed verification: ${sava.javadoc} (${sava.group}:${sava.name}:${sava.version}) from repository maven"
          ),
          result.output,
        )
      }
    }
  }
}
