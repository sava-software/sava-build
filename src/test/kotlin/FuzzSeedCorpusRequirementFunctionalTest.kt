import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** A fuzz target without a seedCorpus or a reasoned decline fails every route that uses its project's targets. */
class FuzzSeedCorpusRequirementFunctionalTest : HardeningToolExecFixture() {

  /** Adds targets beside the fixture's own, each run by the fakes, so a route that skipped the check would show it. */
  private fun writeTargets(vararg targets: Pair<String, String>, buildTail: String = "") {
    writeFixture(buildTail = buildString {
      appendLine(buildTail)
      appendLine("hardening {")
      targets.forEach { (name, body) ->
        appendLine("  fuzz.register(\"$name\") {")
        appendLine("    targetClass = \"com.example.BareFuzz\"")
        appendLine("    $body")
        appendLine("  }")
      }
      appendLine("}")
      targets.forEach { (name, _) ->
        val taskName = "fuzz" + name.replaceFirstChar(Char::uppercase)
        appendLine("tasks.named<JavaExec>(\"$taskName\") {")
        appendLine("  mainClass = \"com.example.FakeFuzz\"")
        appendLine("  classpath = files(layout.buildDirectory.dir(\"fuzz-classes\"))")
        appendLine("  jvmArgs = listOf<String>()")
        appendLine("}")
        appendLine("tasks.named<JavaExec>(\"${taskName}Minimize\") {")
        appendLine("  mainClass = \"com.example.FakeMerge\"")
        appendLine("  classpath = sourceSets[\"main\"].output")
        appendLine("  jvmArgs = listOf<String>()")
        appendLine("}")
      }
    })
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
  }

  private fun writeCorpuslessTarget(buildTail: String = "") = writeTargets("bare" to "", buildTail = buildTail)

  /** The fixture has no test of its own, and Gradle fails a test task that discovers none. */
  private val replacedTestSources =
    "sourceSets.test { java.setSrcDirs(listOf(\"src/test/java\")) }\ntasks.test { failOnNoDiscoveredTests = false }"

  private fun assertCorpusless(output: String, vararg targets: String, failedTask: String = ":validateFuzzSeedCorpora") {
    assertTrue(output.contains("Execution failed for task '$failedTask'"), output)
    val failure = output.substringAfter("* What went wrong:").substringBefore("* Try:")
    targets.forEach { target ->
      assertEquals(1, occurrences(failure, "fuzz target '$target' declares no seedCorpus"), output)
      assertTrue(
        output.contains("fix: seedCorpus = layout.projectDirectory.dir(\"src/test/resources/fuzz/$target\")"),
        output,
      )
    }
    assertTrue(output.contains("record why: declineSeedCorpus(\"...\")"), output)
    assertFalse(output.contains("fixture fuzz executed"), output)
    assertFalse(output.contains("fixture merge executed"), output)
  }

  @Test
  fun `check fails for a corpus-less target`() {
    // At the base check passes and the target is only an advisory.
    writeCorpuslessTarget()

    val failed = runner("check").buildAndFail().output

    assertCorpusless(failed, "bare")
    assertFalse(failed.contains("advisory finding"), failed)
  }

  @Test
  fun `a mutation suite fails too, since its recompile reads the generated replay tests`() {
    // At the base it runs.
    writeCorpuslessTarget()

    val failed = runner("pitestEncoding").buildAndFail().output

    assertCorpusless(failed, "bare")
    assertFalse(File(fixtureDir, "build/reports/pitest/encoding/mutations.csv").exists(), failed)
  }

  @Test
  fun `the corpus-less target's own fuzz task fails before Jazzer starts`() {
    // At the base it runs.
    writeCorpuslessTarget()

    assertCorpusless(runner("fuzzBare", "-PmaxFuzzTime=1").buildAndFail().output, "bare")
  }

  @Test
  fun `a fuzz task of a target that has a corpus fails too, since the rule is per project`() {
    // At the base it runs.
    writeCorpuslessTarget()

    assertCorpusless(runner("fuzzCodec", "-PmaxFuzzTime=1").buildAndFail().output, "bare")
  }

  @Test
  fun `minimize of the corpus-less target fails with the corpus-less message`() {
    // At the base it fails in the task with 'nothing to minimize into'.
    writeCorpuslessTarget()

    val failed = runner("fuzzBareMinimize").buildAndFail().output

    assertCorpusless(failed, "bare")
    assertFalse(failed.contains("nothing to minimize into"), failed)
  }

  /** A campaign prints a target's own output only when asked, and "no target started" is read from that output. */
  private val campaign = arrayOf("-PmaxFuzzTime=1", "-PfullFuzzOutput")

  private fun assertFuzzAllRefused(buildTail: String = "", tasks: Array<String> = arrayOf("fuzzAll")) {
    writeCorpuslessTarget(buildTail)
    assertRefusedOverEarlierReceipt(runner(*tasks, *campaign))
  }

  private fun assertRefusedOverEarlierReceipt(run: FixtureRunner): String {
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running")
    receipt.parentFile.mkdirs()
    receipt.writeText("earlier completed campaign\n")
    running.delete()

    val failed = run.buildAndFail().output

    assertTrue(failed.contains("fuzzAll: fuzz target 'bare' declares no seedCorpus"), failed)
    assertTrue(failed.contains("record why: declineSeedCorpus(\"...\")"), failed)
    assertFalse(failed.contains("fixture fuzz executed"), failed)
    assertEquals("earlier completed campaign\n", receipt.readText())
    assertTrue(
      running.readText().startsWith("refused\tfuzz target 'bare' declares no seedCorpus: "),
      running.readText(),
    )
    return failed
  }

  @Test
  fun `fuzzAll refuses, recording the refusal over the earlier receipt, and starts no target`() {
    // At the base it runs every target and writes a receipt.
    assertFuzzAllRefused()
  }

  @Test
  fun `fuzzAll refuses even with the validation task disabled`() {
    // At the base it runs every target and writes a receipt.
    assertFuzzAllRefused("tasks.named(\"validateFuzzSeedCorpora\") { enabled = false }")
  }

  @Test
  fun `fuzzAll refuses when the consumer makes it depend on check`() {
    // At the base it is a circular dependency.
    assertFuzzAllRefused("tasks.named(\"fuzzAll\") { dependsOn(\"check\") }")
    assertFuzzAllRefused("tasks.named(\"fuzzAll\") { dependsOn(\"check\") }", arrayOf("check", "fuzzAll"))
  }

  @Test
  fun `fuzzAll refuses when invoked with check`() {
    assertFuzzAllRefused(tasks = arrayOf("check", "fuzzAll"))
  }

  @Test
  fun `a passing project runs a fuzzAll that depends on check and writes its receipt`() {
    // At the base it is a circular dependency.
    writeFixture(buildTail = "tasks.named(\"fuzzAll\") { dependsOn(\"check\") }")
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val output = runner("fuzzAll", *campaign).build().output

    assertTrue(output.contains(":check"), output)
    assertTrue(output.contains("fixture fuzz launch target=com.example.CodecFuzz"), output)
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv").readText()
    assertTrue(receipt.contains("target\tfuzzCodec\t"), receipt)
  }

  private fun writeConsumerRegisteredFuzzTasks() = writeCorpuslessTarget("""
      sourceSets.test { java.setSrcDirs(listOf("src/test/java")) }
      tasks.register<software.sava.build.hardening.task.FuzzRunTask>("fuzzOwn") {
        dependsOn("compileForFuzz")
        targetName = "own"
        targetClass = "com.example.BareFuzz"
        maxFuzzTimeSeconds = 1
        campaignProjectPath = project.path
        localCorpus = layout.buildDirectory.dir("own-corpus")
        logDirectory = layout.buildDirectory.dir("own-logs")
        mainClass = "com.example.FakeFuzz"
        classpath = files(layout.buildDirectory.dir("fuzz-classes"))
        jvmArgs = listOf<String>()
      }
      tasks.register<software.sava.build.hardening.task.FuzzMinimizeTask>("minimizeOwn") {
        dependsOn("compileForFuzz")
        targetName = "own"
        targetClass = "com.example.BareFuzz"
        seedCorpus = layout.projectDirectory.dir("corpus/codec")
        stagingCorpus = layout.buildDirectory.dir("own-minimized")
        localCorpus = layout.buildDirectory.dir("own-corpus")
        adoptLocalCorpus = false
        mainClass = "com.example.FakeMerge"
        classpath = sourceSets["main"].output
        jvmArgs = listOf<String>()
      }
    """.trimIndent())

  @Test
  fun `a fuzz task the consumer registers fails without the generated replay sources`() {
    // At the base it runs: it reaches the validation only through the replay sources.
    writeConsumerRegisteredFuzzTasks()

    assertCorpusless(runner("fuzzOwn").buildAndFail().output, "bare")
  }

  @Test
  fun `a minimize task the consumer registers fails without the generated replay sources`() {
    // At the base it runs: it reaches the validation only through the replay sources.
    writeConsumerRegisteredFuzzTasks()

    assertCorpusless(runner("minimizeOwn").buildAndFail().output, "bare")
  }

  @Test
  fun `check and test fail when the consumer replaces the test source directories`() {
    // At the base both pass: the replaced directories drop the generated replay sources.
    writeCorpuslessTarget(replacedTestSources)

    assertCorpusless(runner("check").buildAndFail().output, "bare")
    assertCorpusless(runner("test").buildAndFail().output, "bare")
  }

  @Test
  fun `a seedCorpus produced by a task passes check, the target's fuzz task and fuzzAll on a clean build`() {
    // Without the configuration cache Gradle refuses a read of the corpus path before its producer has run.
    assertProducedCorpusPasses("produceCorpus.flatMap { it.out }")
  }

  @Test
  fun `a seedCorpus mapped from a task's output passes the same routes`() {
    // Gradle refuses even the presence of a mapped task output before its producer has run, and
    // with the configuration cache that read fails the store.
    assertProducedCorpusPasses("produceCorpus.flatMap { it.out }.map { it.dir(\"seeds\") }")
  }

  @Test
  fun `a build that does not run fuzzAll does not configure it`() {
    // As at the base.
    writeFixture(buildTail = """tasks.named("fuzzAll") { println("fuzzAll was configured") }""")

    val output = runnerWithoutConfigurationCache("help").build().output

    assertFalse(output.contains("fuzzAll was configured"), output)
  }

  private fun assertProducedCorpusPasses(seedCorpus: String) {
    writeFixture(buildTail = """
      abstract class ProduceCorpus : DefaultTask() {
        @get:OutputDirectory abstract val out: DirectoryProperty
        @TaskAction fun produce() {
          out.get().file("seed").asFile.writeText("produced")
          out.get().dir("seeds").asFile.apply { mkdirs() }.resolve("seed").writeText("produced")
        }
      }
      val produceCorpus = tasks.register<ProduceCorpus>("produceCorpus") {
        out = layout.buildDirectory.dir("produced-corpus")
      }
      hardening { fuzz.named("codec") { seedCorpus = $seedCorpus } }
    """.trimIndent())
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    // The rule reads whether a corpus is declared, not its path, so it waits for no producer.
    listOf(runnerWithoutConfigurationCache("validateFuzzSeedCorpora"), runner("validateFuzzSeedCorpora")).forEach { run ->
      File(fixtureDir, "build").deleteRecursively()
      val output = run.build().output
      assertFalse(output.contains(":produceCorpus"), output)
      assertFalse(output.contains("declares no seedCorpus"), output)
    }
    listOf(
      arrayOf("check"),
      arrayOf("fuzzCodec", "-PmaxFuzzTime=1"),
      arrayOf("fuzzAll", "-PmaxFuzzTime=1"),
    ).forEach { args ->
      listOf(runnerWithoutConfigurationCache(*args), runner(*args)).forEach { run ->
        File(fixtureDir, "build").deleteRecursively()
        val output = run.build().output
        assertTrue(output.contains(":produceCorpus"), output)
        assertFalse(output.contains("declares no seedCorpus"), output)
      }
    }
  }

  @Test
  fun `fuzzAll records its refusal over the earlier receipt when a corpus producer would fail`() {
    // At the base the producer is a prerequisite of fuzzAll, fails first, and no refusal is recorded.
    writeCorpuslessTarget("""
      abstract class ProduceCorpus : DefaultTask() {
        @get:OutputDirectory abstract val out: DirectoryProperty
        @TaskAction fun produce() { throw GradleException("corpus producer failed") }
      }
      val produceCorpus = tasks.register<ProduceCorpus>("produceCorpus") {
        out = layout.buildDirectory.dir("produced-corpus")
      }
      hardening { fuzz.named("codec") { seedCorpus = produceCorpus.flatMap { it.out } } }
    """.trimIndent())

    listOf(runnerWithoutConfigurationCache("fuzzAll", *campaign), runner("fuzzAll", *campaign))
      .forEach { run ->
        File(fixtureDir, "build").deleteRecursively()
        assertRefusedOverEarlierReceipt(run)
      }
  }

  @Test
  fun `a sibling project without a corpus-less target passes its own check`() {
    // At the base both pass.
    writeFixture(settingsTail = "include(\"sibling\")", buildTail = """
      hardening { fuzz.register("bare") { targetClass = "com.example.BareFuzz" } }
    """.trimIndent())
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    File(fixtureDir, "sibling").mkdirs()
    File(fixtureDir, "sibling/build.gradle.kts").writeText(
      """
        plugins {
          java
          id("software.sava.build.feature.hardening")
        }

        hardening {
          fuzz.register("declined") {
            targetClass = "com.example.DeclinedFuzz"
            declineSeedCorpus("fixture: every prefix is valid and no finding has landed")
          }
        }
      """.trimIndent() + "\n"
    )

    val sibling = runner(":sibling:check").build().output
    assertFalse(sibling.contains("declares no seedCorpus"), sibling)

    assertCorpusless(runner(":check").buildAndFail().output, "bare")
  }

  @Test
  fun `a whitespace-only decline on a target that has a seedCorpus is silent and passes`() {
    // At the base it is reported as a stale decline that carries no reason.
    writeFixture(buildTail = "hardening { fuzz.named(\"codec\") { declineSeedCorpus(\" \\t \") } }")
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val output = runner("check").build().output

    assertFalse(output.contains("declares no seedCorpus"), output)
    assertFalse(output.contains("seedCorpus decline"), output)
    assertFalse(output.contains("advisory finding"), output)
  }

  @Test
  fun `help and an unrelated task succeed with a corpus-less target`() {
    // As at the base.
    writeCorpuslessTarget()

    listOf(arrayOf("help"), arrayOf("tasks", "--all"), arrayOf("compileJava"), arrayOf("hardeningHelp")).forEach { args ->
      val output = runner(*args).build().output
      assertFalse(output.contains("declares no seedCorpus"), output)
    }
  }

  @Test
  fun `a reasoned decline passes every route silently`() {
    // As at the base.
    writeTargets("bare" to "declineSeedCorpus(\"fixture: every prefix is valid and no finding has landed\")")

    listOf(
      arrayOf("check"),
      arrayOf("fuzzBare", "-PmaxFuzzTime=1"),
      arrayOf("fuzzCodec", "-PmaxFuzzTime=1"),
      arrayOf("fuzzAll", "-PmaxFuzzTime=1"),
      arrayOf("fuzzCodecMinimize"),
    ).forEach { args ->
      val output = runner(*args).build().output
      assertFalse(output.contains("declares no seedCorpus"), output)
      assertFalse(output.contains("seedCorpus decline"), output)
      assertFalse(output.contains("advisory finding"), output)
    }
    assertTrue(
      File(fixtureDir, "build/test-results/test/TEST-com.example.CodecFuzzSeedReplayTest.xml").isFile,
      "check did not replay the corpus",
    )
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv").readText()
    assertTrue(receipt.contains("target\tfuzzBare\t303"), receipt)
    assertTrue(File(fixtureDir, "corpus/codec/9f8e7d").isFile, "minimize did not run its merge")
  }

  @Test
  fun `an empty and a whitespace-only decline fail as no decline`() {
    // At the base both pass the fuzz task; the whitespace one is reported as a stale decline.
    val root = fixtureDir
    listOf("empty" to "", "blank" to " \\t ").forEach { (label, reason) ->
      fixtureDir = root.resolve(label).apply { mkdirs() }
      enableTestKitConfigurationCache(fixtureDir)
      writeTargets("bare" to "declineSeedCorpus(\"$reason\")")

      val failed = runner("fuzzBare", "-PmaxFuzzTime=1").buildAndFail().output

      assertCorpusless(failed, "bare")
      assertFalse(failed.contains("is stale"), failed)
    }
  }

  @Test
  fun `every corpus-less target of the project is named in one failure`() {
    // At the base each is one advisory.
    writeTargets("bare" to "", "other" to "")

    assertCorpusless(runner("fuzzCodec", "-PmaxFuzzTime=1").buildAndFail().output, "bare", "other")
  }

  @Test
  fun `a seedCorpus set from a provider without a value counts as none`() {
    // At the base it is one advisory.
    writeTargets("bare" to "seedCorpus = layout.projectDirectory.dir(providers.gradleProperty(\"noSuchCorpus\"))")

    assertCorpusless(runner("fuzzBare", "-PmaxFuzzTime=1").buildAndFail().output, "bare")
    assertRefusedOverEarlierReceipt(runner("fuzzAll", *campaign))
  }

  @Test
  fun `the configuration cache is stored and reused on a passing run`() {
    // As at the base.
    writeTargets("bare" to "declineSeedCorpus(\"fixture: every prefix is valid and no finding has landed\")")

    listOf(arrayOf("check"), arrayOf("fuzzBare", "-PmaxFuzzTime=1")).forEach { args ->
      val stored = runner(*args).build().output
      assertTrue(stored.contains("Configuration cache entry stored."), stored)
      val reused = runner(*args).build().output
      assertTrue(reused.contains("Configuration cache entry reused."), reused)
      assertTrue(reused.contains(":validateFuzzSeedCorpora"), reused)
    }
  }

  /** The producer runs and leaves nothing for the target, as an import with no seeds for it would. */
  private fun writeAbsentProducedCorpus(buildTail: String = "", target: String = "codec") {
    writeFixture(buildTail = listOf(
      "abstract class ProduceCorpus : DefaultTask() {",
      "  @get:OutputDirectory abstract val out: DirectoryProperty",
      "  @TaskAction fun produce() { out.get().dir(\"other\").asFile.mkdirs() }",
      "}",
      "val produceCorpus = tasks.register<ProduceCorpus>(\"produceCorpus\") {",
      "  out = layout.buildDirectory.dir(\"produced-corpus\")",
      "}",
      "hardening {",
      "  fuzz.named(\"$target\") {",
      "    seedCorpus = produceCorpus.flatMap { it.out }.map { it.dir(\"$target\") }.filter { it.asFile.isDirectory }",
      "  }",
      "}",
      buildTail,
    ).joinToString("\n"))
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
  }

  /** Without the cache, then storing an entry, then reusing it. */
  private fun eachCacheMode(vararg args: String, run: (FixtureRunner) -> String) {
    listOf(runnerWithoutConfigurationCache(*args), runner(*args)).forEach { run(it) }
    val reused = run(runner(*args))
    assertTrue(reused.contains("Reusing configuration cache."), reused)
  }

  private fun assertAbsentProducedCorpusFails(vararg args: String) = eachCacheMode(*args) { run ->
    File(fixtureDir, "build").deleteRecursively()
    val failed = run.buildAndFail().output
    assertTrue(failed.contains(":produceCorpus"), failed)
    val failure = failed.substringAfter("* What went wrong:").substringBefore("* Try:")
    assertEquals(1, occurrences(failure, "fuzz target 'codec' declares no seedCorpus"), failed)
    assertFalse(failed.contains("fixture fuzz executed"), failed)
    failed
  }

  @Test
  fun `a task-produced corpus that turns out absent fails check and the target's fuzz task`() {
    // Before its producer has run Gradle refuses to say whether such a corpus exists, and check passed without a replay test.
    writeAbsentProducedCorpus()

    assertAbsentProducedCorpusFails("check")
    assertAbsentProducedCorpusFails("fuzzCodec", "-PmaxFuzzTime=1")
  }

  @Test
  fun `every route asks again where the consumer replaces the test source directories`() {
    // Nothing compiled the generated replay sources, so nothing ran their generation: check and
    // test passed, and so did the fuzz task and the minimize of a target that has a corpus.
    writeAbsentProducedCorpus(replacedTestSources)
    val hollow = File(fixtureDir, "corpus/hollow")
    val seeds = hollow.listFiles()!!.sortedBy { it.name }.map { it.name to it.readBytes().toList() }

    assertAbsentProducedCorpusFails("check")
    assertAbsentProducedCorpusFails("test")
    assertAbsentProducedCorpusFails("fuzzCodec", "-PmaxFuzzTime=1")
    assertAbsentProducedCorpusFails("fuzzHollow", "-PmaxFuzzTime=1")
    assertAbsentProducedCorpusFails("fuzzHollowMinimize")
    assertEquals(seeds, hollow.listFiles()!!.sortedBy { it.name }.map { it.name to it.readBytes().toList() })
  }

  @Test
  fun `a campaign with a task-produced corpus that turns out absent ends refused over the earlier receipt`() {
    // The target ran without a corpus and the campaign wrote a receipt.
    val root = fixtureDir
    listOf(
      "plain" to "",
      "afterCheck" to "tasks.named(\"fuzzAll\") { dependsOn(\"check\") }",
      "blankDecline" to "hardening { fuzz.named(\"codec\") { declineSeedCorpus(\" \\t \") } }",
    ).forEach { (label, tail) ->
      fixtureDir = root.resolve(label).apply { mkdirs() }
      enableTestKitConfigurationCache(fixtureDir)
      writeAbsentProducedCorpus(tail)
      val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")
      val running = File(fixtureDir, ".pitest-history/local-fuzz.running")

      eachCacheMode("fuzzAll", *campaign) { run ->
        File(fixtureDir, "build").deleteRecursively()
        receipt.parentFile.mkdirs()
        receipt.writeText("earlier completed campaign\n")
        running.delete()

        val failed = run.buildAndFail().output

        assertTrue(failed.contains("fuzz target 'codec' declares no seedCorpus"), failed)
        assertFalse(failed.contains("fixture fuzz launch target=com.example.CodecFuzz"), failed)
        assertEquals("earlier completed campaign\n", receipt.readText())
        val marker = running.readText()
        assertTrue(marker.startsWith("refused\t"), marker)
        assertTrue(marker.contains("fuzz target 'codec' declares no seedCorpus"), marker)
        failed
      }
    }
  }

  @Test
  fun `check asks again after a campaign has generated the replay tests`() {
    // Replay generation was up to date after the campaign, where it does not ask, and check passed.
    val root = fixtureDir
    listOf(
      Triple("plain", "", ::runner),
      Triple(
        "afterCheck",
        "tasks.named(\"fuzzAll\") { dependsOn(\"check\") }\n" +
          "tasks.named(\"produceCorpus\") { mustRunAfter(\"validateFuzzSeedCorpora\") }",
        ::runnerWithoutConfigurationCache,
      ),
    ).forEach { (label, tail, run) ->
      fixtureDir = root.resolve(label).apply { mkdirs() }
      enableTestKitConfigurationCache(fixtureDir)
      writeAbsentProducedCorpus(tail)
      val refused = run(arrayOf("fuzzAll", "-PmaxFuzzTime=1", "--max-workers=1")).buildAndFail()
      assertEquals(TaskOutcome.SUCCESS, refused.task(":generateFuzzReplayTests")?.outcome, refused.output)

      val next = run(arrayOf("validateFuzzSeedCorpora", "check", "--max-workers=1")).buildAndFail()

      assertEquals(TaskOutcome.SUCCESS, next.task(":validateFuzzSeedCorpora")?.outcome, next.output)
      assertEquals(TaskOutcome.FAILED, next.task(":generateFuzzReplayTests")?.outcome, next.output)
      val failed = next.output
      assertEquals(
        1,
        occurrences(failed.substringAfter("* What went wrong:").substringBefore("* Try:"), "fuzz target 'codec' declares no seedCorpus"),
        failed,
      )
    }
  }

  @Test
  fun `a seedCorpus provider that fails is reported, not taken as a declared corpus`() {
    // Only Gradle's refusal to read a task output early is taken as declared; both of these passed,
    // the second because it is the public supertype of that refusal.
    val root = fixtureDir
    listOf("GradleException", "InvalidUserCodeException").forEach { type ->
      fixtureDir = root.resolve(type).apply { mkdirs() }
      enableTestKitConfigurationCache(fixtureDir)
      writeTargets(
        "bare" to "seedCorpus = layout.projectDirectory.dir(provider<String> { throw $type(\"the corpus path is not usable\") })",
        buildTail = replacedTestSources,
      )

      listOf(arrayOf("validateFuzzSeedCorpora"), arrayOf("check")).forEach { args ->
        listOf(runnerWithoutConfigurationCache(*args), runner(*args)).forEach { run ->
          val failed = run.buildAndFail().output
          assertTrue(failed.contains("the corpus path is not usable"), failed)
        }
      }
    }
  }

  private fun committedSeeds() =
    File(fixtureDir, "corpus/codec").listFiles()!!.sortedBy { it.name }.map { it.name to it.readBytes().toList() }

  @Test
  fun `minimize named with fuzzAll fails before it rewrites the seeds`() {
    // The validation task is skipped in a campaign, so minimize rewrote the corpus before fuzzAll refused.
    writeCorpuslessTarget()
    val seeds = committedSeeds()
    val oneWorker = arrayOf(*campaign, "--max-workers=1")

    listOf(
      runnerWithoutConfigurationCache("fuzzCodecMinimize", "fuzzAll", *oneWorker),
      runner("fuzzCodecMinimize", "fuzzAll", *oneWorker),
    ).forEach { run ->
      assertCorpusless(run.buildAndFail().output, "bare", failedTask = ":fuzzCodecMinimize")
      assertEquals(seeds, committedSeeds())
    }
    listOf(
      runnerWithoutConfigurationCache("fuzzAll", "fuzzCodecMinimize", "--continue", *oneWorker),
      runner("fuzzAll", "fuzzCodecMinimize", "--continue", *oneWorker),
    ).forEach { run ->
      val failed = assertRefusedOverEarlierReceipt(run)
      assertFalse(failed.contains("fixture merge executed"), failed)
      assertEquals(seeds, committedSeeds())
    }
  }

  /** Of minimize's own failure: in a campaign the target's fuzz task fails with the same text. */
  private fun minimizeFailure(output: String) =
    output.substringAfter("Execution failed for task ':fuzzCodecMinimize'", "").substringBefore("* Try:")

  @Test
  fun `minimize named with fuzzAll fails before it rewrites the seeds when a sibling's task-produced corpus turns out absent`() {
    // With the configuration cache minimize read the answer taken before the producer ran: it
    // rewrote the corpus, and only then did the campaign refuse.
    val root = fixtureDir
    listOf(
      arrayOf("fuzzCodecMinimize", "fuzzAll", "--max-workers=1"),
      // Without --continue the sibling's fuzz task can fail first, and minimize then never starts.
      arrayOf("fuzzCodecMinimize", "fuzzAll", "--continue"),
      arrayOf("fuzzAll", "fuzzCodecMinimize", "--continue", "--max-workers=1"),
    ).forEachIndexed { index, tasks ->
      fixtureDir = root.resolve("order$index").apply { mkdirs() }
      enableTestKitConfigurationCache(fixtureDir)
      writeAbsentProducedCorpus(target = "hollow")
      writeSeedCorpus()
      val seeds = committedSeeds()

      eachCacheMode(*tasks, *campaign) { run ->
        File(fixtureDir, "build").deleteRecursively()
        val failed = run.buildAndFail()
        assertEquals(TaskOutcome.SUCCESS, failed.task(":produceCorpus")?.outcome, failed.output)
        assertTrue(minimizeFailure(failed.output).contains("fuzz target 'hollow' declares no seedCorpus"), failed.output)
        assertFalse(failed.output.contains("fixture merge executed"), failed.output)
        assertEquals(seeds, committedSeeds())
        failed.output
      }
    }
  }

  @Test
  fun `minimize in a reused configuration cache entry asks about the corpus its producer left this time`() {
    // The entry is stored while the producer supplies the sibling's corpus, and reused after it stops.
    writeAbsentProducedCorpus(
      "tasks.named<ProduceCorpus>(\"produceCorpus\") {\n" +
        "  val supplied = layout.projectDirectory.file(\"supply-hollow\").asFile\n" +
        "  doLast { if (supplied.exists()) out.get().dir(\"hollow\").asFile.apply { mkdirs() }.resolve(\"seed\").writeText(\"produced\") }\n}",
      target = "hollow",
    )
    val supply = File(fixtureDir, "supply-hollow")
    writeSeedCorpus()
    val seeds = committedSeeds()
    fun mixed(): FixtureRunner {
      File(fixtureDir, "build").deleteRecursively()
      File(fixtureDir, "corpus/codec").deleteRecursively()
      writeSeedCorpus()
      return runner("fuzzCodecMinimize", "fuzzAll", *campaign, "--max-workers=1")
    }

    supply.writeText("")
    val stored = mixed().build().output
    assertTrue(stored.contains("fixture merge executed"), stored)
    assertFalse(seeds == committedSeeds(), stored)

    supply.delete()
    val absent = mixed().buildAndFail().output
    assertTrue(absent.contains("Reusing configuration cache."), absent)
    assertTrue(minimizeFailure(absent).contains("fuzz target 'hollow' declares no seedCorpus"), absent)
    assertFalse(absent.contains("fixture merge executed"), absent)
    assertEquals(seeds, committedSeeds())

    supply.writeText("")
    val again = mixed().build().output
    assertTrue(again.contains("Reusing configuration cache."), again)
    assertTrue(again.contains("fixture merge executed"), again)
    assertFalse(seeds == committedSeeds(), again)
  }

  @Test
  fun `minimize asks again about a corpus that was there for replay generation and is gone since`() {
    // Without the configuration cache the corpus paths are the ones replay generation read.
    writeFixture(buildTail = """
      hardening {
        fuzz.named("hollow") { seedCorpus = layout.buildDirectory.dir("imported/hollow").filter { it.asFile.isDirectory } }
      }
      val dropImport = tasks.register<Delete>("dropImport") {
        delete(layout.buildDirectory.dir("imported/hollow"))
        mustRunAfter("generateFuzzReplayTests")
      }
      tasks.named("processResources") { dependsOn(dropImport) }
    """.trimIndent())
    writeSeedCorpus()
    File(fixtureDir, "build/imported/hollow").apply { mkdirs() }.resolve("seed").writeText("imported")
    val seeds = committedSeeds()

    val failed = runnerWithoutConfigurationCache("fuzzCodecMinimize").buildAndFail()

    assertEquals(TaskOutcome.SUCCESS, failed.task(":generateFuzzReplayTests")?.outcome, failed.output)
    assertEquals(TaskOutcome.SUCCESS, failed.task(":dropImport")?.outcome, failed.output)
    assertTrue(minimizeFailure(failed.output).contains("fuzz target 'hollow' declares no seedCorpus"), failed.output)
    assertFalse(failed.output.contains("fixture merge executed"), failed.output)
    assertEquals(seeds, committedSeeds())
  }
}
