import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Consumer arguments and JVM settings of the fuzz tasks, as asked and as Jazzer gets them. */
class FuzzConsumerSettingsFunctionalTest : HardeningToolExecFixture() {

  private fun launchedArguments(output: String, fake: String): List<String>? {
    val prefix = "fixture $fake arguments="
    return output.lineSequence().firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.split("|")
  }

  private val directoryReadingProviders = """
    class DirectoryArguments(private val label: String, private val directory: File) :
      org.gradle.process.CommandLineArgumentProvider {
      override fun asArguments(): Iterable<String> {
        println(label + " ready " + directory.isDirectory)
        if (!directory.isDirectory) throw GradleException("The " + label + " directory has not been prepared")
        return listOf("-seed=" + (directory.list().size + 1))
      }
    }
    tasks.named<software.sava.build.hardening.task.FuzzRunTask>("fuzzPlain") {
      argumentProviders.add(DirectoryArguments("Corpus", localCorpus.get().asFile))
    }
    tasks.named<software.sava.build.hardening.task.FuzzMinimizeTask>("fuzzCodecMinimize") {
      argumentProviders.add(DirectoryArguments("Staging", stagingCorpus.get().asFile))
    }
  """.trimIndent()

  @Test
  fun `a provider reading the local corpus is asked once, after it is prepared, and its values reach Jazzer`() {
    writeFixture(buildTail = directoryReadingProviders)

    val result = runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertEquals(listOf("Corpus ready true"), result.output.lines().filter { it.startsWith("Corpus ready") }, result.output)
    assertEquals("-seed=1", launchedArguments(result.output, "fuzz")?.last(), result.output)
  }

  @Test
  fun `a provider reading the staging directory is asked once, after it is prepared, and its values reach Jazzer`() {
    writeFixture(buildTail = directoryReadingProviders)
    writeSeedCorpus()

    val result = runner("fuzzCodecMinimize").build()

    assertEquals(listOf("Staging ready true"), result.output.lines().filter { it.startsWith("Staging ready") }, result.output)
    assertEquals("-seed=1", launchedArguments(result.output, "merge")?.last(), result.output)
  }

  @Test
  fun `consumer arguments reach Jazzer in Gradle's order, the plugin's own at its place`() {
    writeFixture(
      buildTail = """
        class ExtraArguments(private val values: List<String>) : org.gradle.process.CommandLineArgumentProvider {
          override fun asArguments(): Iterable<String> = values
        }
        if (providers.gradleProperty("consumerArguments").isPresent) {
          listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
            tasks.named<JavaExec>(name) {
              args("-rss_limit_mb=4096")
              argumentProviders.add(0, ExtraArguments(listOf("-seed=7", "-use_value_profile=1")))
              argumentProviders.add(ExtraArguments(listOf("-print_final_stats=1")))
            }
          }
        }
      """.trimIndent(),
    )
    listOf("fuzzPlain" to "fuzz", "fuzzCodecMinimize" to "merge").forEach { (task, fake) ->
      val extra = if (task == "fuzzPlain") arrayOf("-PmaxFuzzTime=1") else emptyArray()
      writeSeedCorpus()
      val own = launchedArguments(runner(task, *extra).build().output, fake)
      writeSeedCorpus()
      val configured = runner(task, *extra, "-PconsumerArguments").build()

      assertEquals(
        listOf("-rss_limit_mb=4096", "-seed=7", "-use_value_profile=1") + own.orEmpty() + "-print_final_stats=1",
        launchedArguments(configured.output, fake),
        "$task: ${configured.output}",
      )
    }
  }

  private val stderrEncodingRoutes = """
    class CountedJvmArguments(private val values: List<String>) : org.gradle.process.CommandLineArgumentProvider {
      override fun asArguments(): Iterable<String> {
        println("JVM argument provider asked")
        return values
      }
    }
    val encoding = providers.gradleProperty("encoding").orNull
    val route = providers.gradleProperty("route").orNull
    listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
      tasks.named<JavaExec>(name) {
        if (encoding != null) when (route) {
          "systemProperty" -> systemProperty("stderr.encoding", encoding)
          "jvmArgs" -> jvmArgs("-Dstderr.encoding=" + encoding)
          "jvmArgumentProvider" -> jvmArgumentProviders.add(CountedJvmArguments(listOf("-Dstderr.encoding=" + encoding)))
          "environment" -> environment("JDK_JAVA_OPTIONS", "-Dstderr.encoding=" + encoding)
          "quotedToolOptions" -> environment("JAVA_TOOL_OPTIONS", "-Xss4m -Dstderr.encoding=\"" + encoding + "\"")
          "olderProperty" -> systemProperty("sun.stderr.encoding", encoding)
          "underscoreOptions" -> environment("_JAVA_OPTIONS", "-Dstderr.encoding=" + encoding)
          "insideQuotedValue" -> environment("JDK_JAVA_OPTIONS", "-Dnote=\"example -Dstderr.encoding=" + encoding + "\"")
        }
      }
    }
  """.trimIndent()

  private fun corpusBytes(): Map<String, List<Byte>> =
    File(fixtureDir, "corpus/codec").listFiles().orEmpty().associate { it.name to it.readBytes().toList() }

  private fun assertStderrEncodingRefused(route: String, setting: String) {
    writeFixture(buildTail = stderrEncodingRoutes)
    writeSeedCorpus()
    val corpusBefore = corpusBytes()
    val properties = arrayOf("-Pencoding=UTF-16LE", "-Proute=$route")
    val refusal = "refusing stderr.encoding=UTF-16LE, set by $setting: Jazzer's warnings in that encoding " +
      "are not the bytes the check reads, so the run could not be checked for classes Jazzer did not instrument."

    assertAll(
      {
        val standalone = runner("fuzzPlain", "-PmaxFuzzTime=1", *properties).buildAndFail()
        assertTrue(standalone.output.contains("fuzz 'plain': $refusal"), standalone.output)
        assertFalse(standalone.output.contains("fixture fuzz executed"), standalone.output)
      },
      {
        val minimize = runner("fuzzCodecMinimize", *properties).buildAndFail()
        assertTrue(minimize.output.contains("fuzz 'codec' minimize: $refusal"), minimize.output)
        assertFalse(minimize.output.contains("fixture merge executed"), minimize.output)
      },
      { assertEquals(corpusBefore, corpusBytes()) },
    )
  }

  @Test
  fun `a stderr encoding the check cannot read, set as a system property, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("systemProperty", "systemProperty(\"stderr.encoding\")")
  }

  @Test
  fun `a stderr encoding the check cannot read, set through jvmArgs, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("jvmArgs", "the JVM argument -Dstderr.encoding=UTF-16LE")
  }

  @Test
  fun `a stderr encoding the check cannot read, set through a JVM argument provider, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("jvmArgumentProvider", "the JVM argument -Dstderr.encoding=UTF-16LE")
  }

  @Test
  fun `a stderr encoding the check cannot read, set in JDK_JAVA_OPTIONS, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("environment", "-Dstderr.encoding=UTF-16LE in JDK_JAVA_OPTIONS")
  }

  @Test
  fun `a stderr encoding the check cannot read, quoted in JAVA_TOOL_OPTIONS, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("quotedToolOptions", "-Dstderr.encoding=UTF-16LE in JAVA_TOOL_OPTIONS")
  }

  @Test
  fun `a stderr encoding the check cannot read, set as the older property, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("olderProperty", "systemProperty(\"sun.stderr.encoding\")")
  }

  @Test
  fun `a stderr encoding the check cannot read, set in _JAVA_OPTIONS, is refused before Jazzer starts`() {
    assertStderrEncodingRefused("underscoreOptions", "-Dstderr.encoding=UTF-16LE in _JAVA_OPTIONS")
  }

  @Test
  fun `text that only looks like the setting inside a quoted value is not refused`() {
    writeFixture(buildTail = stderrEncodingRoutes)

    val result = runner("fuzzPlain", "-PmaxFuzzTime=1", "-Pencoding=UTF-16LE", "-Proute=insideQuotedValue").build()

    assertTrue(result.output.contains("fixture fuzz executed"), result.output)
  }

  @Test
  fun `a JVM options file, whose contents are not read, is refused before Jazzer starts`() {
    writeFixture(
      buildTail = """
        val optionsFile = file("fuzz.jvmoptions").apply { writeText("-Dstderr.encoding=UTF-16LE\n") }
        val route = providers.gradleProperty("route").get()
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) {
            jvmArgs(if (route == "argfile") "@" + optionsFile.absolutePath else "-XX:VMOptionsFile=" + optionsFile.absolutePath)
          }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()
    val corpusBefore = corpusBytes()

    listOf("argfile" to "@", "vmOptionsFile" to "-XX:VMOptionsFile=").forEach { (route, prefix) ->
      val standalone = runner("fuzzPlain", "-PmaxFuzzTime=1", "-Proute=$route").buildAndFail()
      val minimize = runner("fuzzCodecMinimize", "-Proute=$route").buildAndFail()

      assertTrue(standalone.output.contains("fuzz 'plain': refusing the JVM argument $prefix"), standalone.output)
      assertTrue(standalone.output.contains("the JVM options in that file are not read here"), standalone.output)
      assertFalse(standalone.output.contains("fixture fuzz executed"), standalone.output)
      assertTrue(minimize.output.contains("fuzz 'codec' minimize: refusing the JVM argument $prefix"), minimize.output)
      assertFalse(minimize.output.contains("fixture merge executed"), minimize.output)
    }
    assertEquals(corpusBefore, corpusBytes())
  }

  @Test
  fun `JVM argument providers are asked ahead of program argument providers, and after the raw-log directory exists`() {
    writeFixture(
      buildTail = """
        val asked = mutableListOf<String>()
        class Recording(private val label: String, private val log: MutableList<String>, private val directory: File, private val value: String) :
          org.gradle.process.CommandLineArgumentProvider {
          override fun asArguments(): Iterable<String> {
            log += label
            println("asked " + log.joinToString(",") + " logs=" + directory.isDirectory)
            return listOf(value)
          }
        }
        tasks.named<software.sava.build.hardening.task.FuzzRunTask>("fuzzPlain") {
          val logs = logDirectory.get().asFile
          argumentProviders.add(Recording("program", asked, logs, "-seed=3"))
          jvmArgumentProviders.add(Recording("jvm", asked, logs, "-Dfixture.asked=true"))
        }
      """.trimIndent(),
    )

    val result = runnerWithoutConfigurationCache("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertEquals(
      listOf("asked jvm logs=true", "asked jvm,program logs=true"),
      result.output.lines().filter { it.startsWith("asked ") },
      result.output,
    )
  }

  @Test
  fun `a stderr encoding the check cannot read fails fuzzAll without a receipt`() {
    writeFixture(buildTail = stderrEncodingRoutes)
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1", "-Pencoding=UTF-16LE", "-Proute=systemProperty").buildAndFail()

    assertTrue(failed.output.contains("fuzz 'plain': refusing stderr.encoding=UTF-16LE,"), failed.output)
    assertFalse(failed.output.contains("fixture fuzz launch target=com.example.PlainFuzz"), failed.output)
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a run that could not be checked earned a fuzzAll receipt",
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(running.startsWith("refused\tfuzzPlain failed: fuzz 'plain': refusing stderr.encoding=UTF-16LE,"), running)
  }

  @Test
  fun `a stderr encoding the check reads, or one the JVM does not know, still runs, and a JVM argument provider is asked once`() {
    writeFixture(buildTail = stderrEncodingRoutes)
    listOf("UTF-8", "US-ASCII", "ISO-8859-1", "x-no-such-charset").forEach { encoding ->
      listOf("fuzzPlain" to "fixture fuzz executed", "fuzzCodecMinimize" to "fixture merge executed")
        .forEach { (task, executed) ->
          writeSeedCorpus()
          val extra = if (task == "fuzzPlain") arrayOf("-PmaxFuzzTime=1") else emptyArray()
          val result = runner(task, *extra, "-Pencoding=$encoding", "-Proute=jvmArgumentProvider").build()

          assertTrue(result.output.contains(executed), "$task $encoding: ${result.output}")
          assertEquals(
            1,
            result.output.lines().count { it == "JVM argument provider asked" },
            "$task $encoding: ${result.output}",
          )
        }
    }
  }
}
