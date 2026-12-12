import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import software.sava.build.hardening.PitestEvidence
import software.sava.build.hardening.task.FUZZ_ATTEMPT_LOCK
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/** Fuzz execution receipts, corpus adoption, and build-wide execution slots. */
class HardeningToolFuzzExecFunctionalTest : HardeningToolExecFixture() {

  private fun fuzzAttemptDirectories(target: String): List<File> {
    val directory = File(fixtureDir, "build/reports/fuzz/$target")
    return directory.listFiles()
      .orEmpty()
      .filter { it.isDirectory && it.name.startsWith("attempt-") }
      .sortedBy { it.name }
  }

  @Test
  fun `a fuzz target execution is configuration-cache clean`() {
    writeFixture()

    val first = runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    assertTrue(first.output.contains("fixture fuzz executed"), first.output)
    val firstAttempt = fuzzAttemptDirectories("plain").single()
    val stdoutLog = firstAttempt.resolve("jazzer.stdout.log")
    val stderrLog = firstAttempt.resolve("jazzer.stderr.log")
    assertTrue(stdoutLog.readText().contains("fixture fuzz executed"), stdoutLog.readText())
    assertTrue(stderrLog.readText().contains("\tNEW "), stderrLog.readText())
    stdoutLog.appendText("stale stdout bytes\n")
    stderrLog.appendText("stale stderr bytes\n")
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a standalone fuzz target must not create an aggregate receipt",
    )
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.running").exists(),
      "a standalone fuzz target must not activate an aggregate campaign",
    )

    val second = runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    assertTrue(second.output.contains("Configuration cache entry reused."), second.output)
    assertTrue(second.output.contains("fixture fuzz executed"), second.output)
    val secondAttempt = fuzzAttemptDirectories("plain").single()
    assertFalse(firstAttempt.exists(), "a run must remove its target's earlier attempt")
    val secondStdout = secondAttempt.resolve("jazzer.stdout.log")
    val secondStderr = secondAttempt.resolve("jazzer.stderr.log")
    assertTrue(secondStdout.readText().contains("fixture fuzz executed"), secondStdout.readText())
    assertFalse(secondStdout.readText().contains("stale stdout bytes"), secondStdout.readText())
    assertFalse(secondStderr.readText().contains("stale stderr bytes"), secondStderr.readText())
  }

  @Test
  fun `a fuzz run leaves its target's attempt whose lock another process holds`() {
    // At the base every attempt stays.
    writeFixture()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val held = fuzzAttemptDirectories("plain").single()
    val heldLog = held.resolve("jazzer.stdout.log").readText()

    val result = FileChannel.open(held.resolve(FUZZ_ATTEMPT_LOCK).toPath(), StandardOpenOption.WRITE).use { channel ->
      channel.lock().use { runner("fuzzPlain", "-PmaxFuzzTime=1").build() }
    }

    assertTrue(result.output.contains("fixture fuzz executed"), result.output)
    assertFalse(result.output.contains("could not remove earlier raw-log attempt(s)"), result.output)
    assertEquals(heldLog, held.resolve("jazzer.stdout.log").readText())
    val attempts = fuzzAttemptDirectories("plain")
    assertEquals(2, attempts.size, attempts.toString())
    val newAttempt = attempts.single { it != held }
    assertTrue(
      newAttempt.resolve("jazzer.stdout.log").readText().contains("fixture fuzz executed"),
      newAttempt.resolve("jazzer.stdout.log").readText(),
    )
  }

  @Test
  fun `fuzzAll attests every configured target completed in this invocation`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val result = runner("fuzzAll", "-PmaxFuzzTime=1").build()
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")

    assertTrue(
      result.output.contains(
        "fuzzAll: started 3 target(s) in project ':'; up to 1 concurrently across selected projects",
      ),
      result.output,
    )
    assertFalse(result.output.contains("fixture fuzz executed"), result.output)
    assertFalse(result.output.contains("\tNEW "), result.output)
    assertFalse(result.output.contains("\tREDUCE "), result.output)
    mapOf("fuzzCodec" to 101L, "fuzzHollow" to 202L, "fuzzPlain" to 303L)
        .forEach { (taskName, executions) ->
      assertTrue(result.output.contains(":$taskName: #1\tINITED"), result.output)
      assertTrue(result.output.contains(":$taskName: #3\tpulse"), result.output)
      assertTrue(
        result.output.contains(":$taskName: #$executions\tDONE cov: 2 ft: 2"),
        result.output,
      )
      val target = taskName.removePrefix("fuzz").replaceFirstChar(Char::lowercase)
      val attempt = fuzzAttemptDirectories(target).single()
      val stdout = attempt.resolve("jazzer.stdout.log")
      val stderr = attempt.resolve("jazzer.stderr.log")
      assertTrue(stdout.isFile, "missing retained stdout for $taskName:\n${result.output}")
      assertTrue(stderr.isFile, "missing retained stderr for $taskName:\n${result.output}")
      assertTrue(stdout.readText().contains("fixture fuzz executed"), stdout.readText())
      assertTrue(stderr.readText().contains("\tNEW "), stderr.readText())
      assertTrue(stderr.readText().contains("\tREDUCE "), stderr.readText())
      assertTrue(stderr.readText().contains("Done "), stderr.readText())
    }
    assertTrue(receipt.isFile, "fuzzAll did not write its receipt:\n${result.output}")
    assertEquals(
      listOf(
        "schema\t5",
        "project\t:",
        "pluginSha256\t" + receipt.readLines().single { it.startsWith("pluginSha256\t") }
          .substringAfter('\t'),
        "maxFuzzTimeSeconds\t1",
        "maxParallelTargets\t1",
        "totalExecutions\t606",
        "target\tfuzzCodec\t101",
        "target\tfuzzHollow\t202",
        "target\tfuzzPlain\t303",
      ),
      receipt.readLines().filterNot {
        it.startsWith("targetObservation\t") || it.startsWith("targetSource\t")
      },
    )
    val rows = receipt.readLines().map { it.split('\t') }
    assertEquals(3, rows.count { it[0] == "targetObservation" })
    assertEquals(3, rows.count { it[0] == "targetSource" })
    listOf("codec", "hollow", "plain").forEach { target ->
      val taskName = "fuzz${target.replaceFirstChar(Char::uppercase)}"
      val observation = rows.single { it[0] == "targetObservation" && it[1] == taskName }
      assertEquals(8, observation.size)
      assertTrue(observation[2].toLong() > 0, "elapsed target time must be observed")
      val attempt = fuzzAttemptDirectories(target).single()
      assertEquals(attempt.canonicalPath, File(observation[3]).canonicalPath)
      listOf("jazzer.stdout.log" to 4, "jazzer.stderr.log" to 6).forEach { (name, index) ->
        val log = attempt.resolve(name)
        assertEquals(log.length().toString(), observation[index])
        assertEquals(PitestEvidence.sha256(log), observation[index + 1])
      }
      val source = rows.single { it[0] == "targetSource" && it[1] == taskName }
      assertEquals(8, source.size)
      assertTrue(source[2].matches(Regex("[0-9a-f]{64}")))
      assertEquals(List(5) { "unavailable" }, source.drop(3))
    }
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.running").exists(),
      "successful campaign retained its running sentinel",
    )
  }

  @Test
  fun `fuzzAll refuses source edits during execution and retains prior evidence`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    val (commit, tree) = initializeGitFixture()
    File(fixtureDir, "src/main/java/com/example/FakeFuzz.java")
      .appendText("\n// dirty before the campaign\n")
    runner("fuzzAll", "-PmaxFuzzTime=1").build()
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")
    val previous = receipt.readBytes()
    receipt.readLines().filter { it.startsWith("targetSource\t") }.forEach { row ->
      assertEquals(listOf("dirty", commit, tree), row.split('\t').subList(3, 6))
    }
    File(fixtureDir, "fake-fuzz-mode.txt").writeText("change-fuzz-source\n")
    val statusBefore = git("status", "--porcelain=v1", "--untracked-files=all")
    val attemptsBefore = listOf("codec", "hollow", "plain").flatMap(::fuzzAttemptDirectories)

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()

    assertTrue(failed.output.contains("fuzz source identity changed"), failed.output)
    assertTrue(failed.output.contains("Configuration cache entry reused."), failed.output)
    assertArrayEquals(previous, receipt.readBytes())
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running")
    assertTrue(
      running.readText().startsWith("refused\t") &&
        running.readText().contains("failed: ") &&
        running.readText().contains("fuzz source identity changed"),
      "a failed target left the campaign state active:\n${running.readText()}",
    )
    val attemptsAfter = listOf("codec", "hollow", "plain").map { fuzzAttemptDirectories(it).single() }
    val failedRunAttempts = attemptsAfter - attemptsBefore.toSet()
    assertTrue(failedRunAttempts.isNotEmpty(), "the failed campaign wrote no attempt")
    failedRunAttempts.forEach { attempt ->
      assertTrue(
        attempt.resolve("jazzer.stdout.log").readText().contains("fixture fuzz executed"),
        "a failed run must keep its own logs: $attempt",
      )
    }
    assertEquals(statusBefore, git("status", "--porcelain=v1", "--untracked-files=all"))
  }

  @Test
  fun `fuzzAll full-output compatibility flag restores raw console while retaining logs`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val result = runner("fuzzAll", "-PmaxFuzzTime=1", "-PfullFuzzOutput").build()

    assertEquals(3, occurrences(result.output, "fixture fuzz executed"), result.output)
    assertEquals(3, occurrences(result.output, "\tNEW cov: 2 ft: 2"), result.output)
    assertEquals(3, occurrences(result.output, "\tREDUCE cov: 2 ft: 2"), result.output)
    listOf("codec", "hollow", "plain").forEach { target ->
      assertTrue(
        fuzzAttemptDirectories(target).single().resolve("jazzer.stderr.log").isFile,
        "missing retained stderr for $target:\n${result.output}",
      )
    }
  }

  @Test
  fun `fuzzAll invalid parallel width preserves old evidence under its refusal sentinel`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv").apply {
      parentFile.mkdirs()
      writeText("prior completed campaign\n")
    }
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running")

    val failed = runner(
      "fuzzAll",
      "-PmaxFuzzTime=1",
      "-PmaxParallelFuzzTargets=0",
    ).buildAndFail()

    assertTrue(
      failed.output.contains(
        "-PmaxParallelFuzzTargets must be positive whole targets without leading zeros",
      ),
      "invalid parallel width was misreported:\n${failed.output}",
    )
    assertEquals(
      "prior completed campaign\n",
      receipt.readText(),
      "invalid settings destroyed the last successful receipt",
    )
    assertTrue(running.isFile, "invalid settings did not retain the refusal sentinel")
    assertTrue(
      running.readText().startsWith("refused\t") &&
          running.readText().contains("-PmaxParallelFuzzTargets must be positive whole targets"),
      "invalid settings retained the wrong campaign state:\n${running.readText()}",
    )
  }

  @Test
  fun `fuzzAll refuses missing ambiguous and zero live execution counts`() {
    listOf(
      "missing" to "emitted no terminal",
      "ambiguous" to "ambiguous campaign receipt",
      "zero" to "must be positive",
    ).forEach { (mode, message) ->
      writeFixture()
      writeSeedCorpus()
      File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
      File(fixtureDir, "fake-fuzz-mode.txt").writeText("$mode\n")

      val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()

      assertTrue(failed.output.contains(message), "$mode failure was misreported:\n${failed.output}")
      assertFalse(
        File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
        "$mode execution evidence earned a fuzzAll receipt",
      )
      val running = File(fixtureDir, ".pitest-history/local-fuzz.running")
      assertTrue(
        running.readText().startsWith("refused\t") && running.readText().contains(message),
        "$mode execution evidence did not retain a refused record:\n${running.readText()}",
      )
    }
  }

  @Test
  fun `fuzzAll cannot attest a failed target when JavaExec ignores its exit value`() {
    writeFixture(buildTail = """
      tasks.named<JavaExec>("fuzzPlain") {
        isIgnoreExitValue = true
      }
    """.trimIndent())
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    File(fixtureDir, "fake-fuzz-mode.txt").writeText("fail\n")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()
    val attempt = fuzzAttemptDirectories("plain").single()
    val stdoutLog = attempt.resolve("jazzer.stdout.log")
    val stderrLog = attempt.resolve("jazzer.stderr.log")

    assertTrue(failed.output.contains("non-zero exit value 4"), failed.output)
    assertTrue(failed.output.contains("failed; raw logs:"), failed.output)
    assertTrue(failed.output.contains(stdoutLog.absolutePath), failed.output)
    assertTrue(failed.output.contains(stderrLog.absolutePath), failed.output)
    assertTrue(stdoutLog.readText().contains("fixture fuzz executed"), stdoutLog.readText())
    assertTrue(stderrLog.readText().contains("\tREDUCE "), stderrLog.readText())
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a failed target earned a fuzzAll receipt",
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running")
    assertTrue(
      running.readText().startsWith("refused\tfuzzPlain failed: ") &&
        running.readText().contains("non-zero exit value 4"),
      "a failed campaign did not retain a refused record:\n${running.readText()}",
    )
  }

  @Test
  fun `fuzzAll refuses every exclusion before children while standalone exclusions preserve evidence`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running")

    receipt.parentFile.mkdirs()
    receipt.writeText("stale successful receipt\n")
    running.writeText("stale running sentinel\n")
    val excludedTarget = runner(
      "fuzzAll", "-PmaxFuzzTime=1", "-x", "fuzzPlain",
    ).buildAndFail()
    assertTrue(
      excludedTarget.output.contains("fuzzAll requires its complete task graph"),
      excludedTarget.output,
    )
    assertTrue(excludedTarget.output.contains("-x fuzzPlain"), excludedTarget.output)
    assertEquals(
      "stale successful receipt\n",
      receipt.readText(),
      "excluded target destroyed last-success evidence",
    )
    assertTrue(running.isFile, "excluded target did not leave an incomplete-campaign sentinel")

    receipt.writeText("another stale successful receipt\n")
    assertTrue(running.delete(), "could not model a prior completed campaign")
    File(fixtureDir, "fake-fuzz-mode.txt").writeText("fail\n")
    val excludedPreflight = runner(
      "fuzzAll", "-PmaxFuzzTime=1", "-x", "fuzzAllPreflight",
    ).buildAndFail()
    assertTrue(
      excludedPreflight.output.contains("fuzzAll requires its complete task graph"),
      excludedPreflight.output,
    )
    assertTrue(excludedPreflight.output.contains("-x fuzzAllPreflight"), excludedPreflight.output)
    assertFalse(
      excludedPreflight.output.contains("fixture fuzz executed"),
      "excluded preflight allowed a target to run before invalidation:\n${excludedPreflight.output}",
    )
    assertEquals(
      "another stale successful receipt\n",
      receipt.readText(),
      "excluded preflight destroyed last-success evidence",
    )
    assertTrue(running.isFile, "excluded preflight did not publish a running sentinel")
    assertTrue(
      running.readText().startsWith("refused\t") &&
          running.readText().contains("-x fuzzAllPreflight"),
      "excluded preflight did not replace the stale sentinel:\n${running.readText()}",
    )

    receipt.writeText("valid aggregate evidence untouched by standalone work\n")
    assertTrue(running.delete(), "could not model a completed aggregate before standalone work")
    File(fixtureDir, "fake-fuzz-mode.txt").delete()
    val standalone = runner(
      "fuzzPlain", "-PmaxFuzzTime=1", "-x", "fuzzAllPreflight",
    ).build()
    assertTrue(standalone.output.contains("fixture fuzz executed"), standalone.output)
    assertEquals(
      "valid aggregate evidence untouched by standalone work\n",
      receipt.readText(),
      "a standalone target invalidated unrelated aggregate evidence",
    )
    assertFalse(running.exists(), "a standalone target activated an aggregate campaign")

    val excludedInternals = runner(
      "fuzzAll", "-PmaxFuzzTime=1",
      "-x", "fuzzAllPreflight", "-x", "validateFuzzBudget",
    ).buildAndFail()
    assertTrue(
      excludedInternals.output.contains("fuzzAll requires its complete task graph"),
      excludedInternals.output,
    )
    assertFalse(
      excludedInternals.output.contains("fixture fuzz executed"),
      "excluding both old internal boundaries allowed a child to run:\n${excludedInternals.output}",
    )
    assertEquals(
      "valid aggregate evidence untouched by standalone work\n",
      receipt.readText(),
      "excluded internal tasks destroyed last-success evidence",
    )
    assertTrue(running.isFile, "excluded internal tasks did not leave a refusal sentinel")
  }

  @Test
  fun `clean fuzzAll exempts generated build inputs but refuses ignored source inputs`() {
    writeFixture(buildTail = "sourceSets.main { java.srcDir(layout.buildDirectory.dir(\"generated\")) }")
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    File(fixtureDir, "build/generated/Generated.java").apply {
      parentFile.mkdirs()
      writeText("class Generated {}\n")
    }
    initializeGitFixture(listOf("Integ.java"))

    val completed = runner("fuzzAll", "-PmaxFuzzTime=1").build()
    val receipt = File(fixtureDir, ".pitest-history/local-fuzz.tsv")
    val sourceRows = receipt.readLines().filter { it.startsWith("targetSource\t") }
    assertEquals(3, sourceRows.size, "${receipt.readText()}\n${completed.output}")
    sourceRows.forEach { row -> assertEquals("clean", row.split('\t')[3], row) }

    File(fixtureDir, "src/main/java/com/example/Integ.java")
      .writeText("package com.example; final class Integ {}\n")
    assertEquals("", git("status", "--porcelain=v1", "--untracked-files=all"))
    val refused = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail().output
    assertTrue(
      refused.contains("clean Git fuzz campaign cannot bind 1 source input(s) absent from its captured tree") &&
        refused.contains("  src/main/java/com/example/Integ.java") &&
        refused.contains("run the fuzz campaign from a detached worktree of this commit") &&
        refused.contains("(git worktree add --detach <dir> ") &&
        !refused.contains("certify from a detached worktree"),
      refused,
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(
      running.startsWith("refused\tfuzz") &&
        running.contains("failed: clean Git fuzz campaign cannot bind 1 source input(s)") &&
        running.endsWith("\n") && running.count { it == '\n' } == 1,
      running,
    )
    assertEquals(3, receipt.readLines().count { it.startsWith("targetSource\t") }, "the last receipt survives")
  }

  @Test
  fun `minimize adopts novel inputs, keeps surviving seed names, and drops redundant seeds`() {
    writeFixture()
    writeSeedCorpus()

    val result = runner("fuzzCodecMinimize").build()
    val corpus = File(fixtureDir, "corpus/codec")
    assertEquals("alpha", corpus.resolve("seedA").readText(), "surviving seed must keep its committed name")
    assertEquals("novel", corpus.resolve("9f8e7d").readText(), "novel input not adopted")
    assertFalse(corpus.resolve("seedB").exists(), "redundant seed not removed")
    assertTrue(result.output.contains("corpus minimized 2 -> 2 file(s)"), result.output)
    assertTrue(result.output.contains("1 newly adopted, 1 redundant removed"), result.output)
    assertTrue(result.output.contains("fixture merge executed"), result.output)
  }

  private val lossMessage =
    "Jazzer could not instrument 1 class(es) (java.util.regex.Pattern\$BnM), so this run fuzzed them blind"

  private fun writeLossFixture(fuzzMode: String) {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    File(fixtureDir, "fake-fuzz-mode.txt").writeText("$fuzzMode\n")
  }

  @Test
  fun `a class Jazzer could not instrument fails fuzzAll and a standalone run without a receipt`() {
    writeLossFixture("uninstrumented")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()

    assertTrue(failed.output.contains("fuzz 'plain': $lossMessage"), failed.output)
    assertTrue(failed.output.contains("failed; raw logs:"), failed.output)
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a run that fuzzed a class blind earned a fuzzAll receipt",
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(
      running.startsWith("refused\tfuzzPlain failed: fuzz 'plain': $lossMessage") &&
        running.contains("or locks its launcher during configuration.") &&
        running.count { it == '\n' } == 1,
      running,
    )

    val standalone = runner("fuzzPlain", "-PmaxFuzzTime=1").buildAndFail()
    assertTrue(standalone.output.contains("fixture fuzz executed"), standalone.output)
    assertTrue(standalone.output.contains("fuzz 'plain': $lossMessage"), standalone.output)
  }

  @Test
  fun `an instrumentation loss outranks the exit value it causes`() {
    writeLossFixture("uninstrumented-crash")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()

    assertTrue(failed.output.contains("> fuzz 'plain': $lossMessage"), failed.output)
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(
      running.startsWith("refused\tfuzzPlain failed: fuzz 'plain': $lossMessage") &&
        !running.contains("non-zero exit value 77"),
      running,
    )
  }

  @Test
  fun `minimize refuses a merge that lost a class and leaves the corpus untouched`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("uninstrumented\n")
    val corpus = File(fixtureDir, "corpus/codec")

    val failed = runner("fuzzCodecMinimize").buildAndFail()

    assertTrue(failed.output.contains("fuzz 'codec' minimize: $lossMessage"), failed.output)
    assertTrue(failed.output.contains("The seed corpus at "), failed.output)
    assertTrue(
      Regex("was not changed; staging output: \\S*build/fuzz/codec-minimized\\.")
        .containsMatchIn(failed.output),
      failed.output,
    )
    assertEquals(setOf("seedA", "seedB"), corpus.list().orEmpty().toSet())
    assertEquals("alpha", corpus.resolve("seedA").readText())
    assertEquals("beta-longer", corpus.resolve("seedB").readText())
  }

  private val onlyTheTestJdk = arrayOf(
    "-Dorg.gradle.java.installations.auto-detect=false",
    "-Dorg.gradle.java.installations.auto-download=false",
    "-Dorg.gradle.java.installations.paths=${System.getProperty("java.home")}",
  )

  @Test
  fun `fuzz tasks run Jazzer on the toolchain JDK when bytecodeRelease is not lowered`() {
    writeFixture()
    writeSeedCorpus()

    val result = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()
    val minimize = runner("fuzzCodecMinimize", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(result.output, "fuzz"), result.output)
    assertEquals(testJavaHome, launchedJavaHome(minimize.output, "merge"), minimize.output)
  }

  @Test
  fun `a bytecodeRelease provider without a value leaves the fuzz tasks on the toolchain JDK`() {
    writeFixture(
      buildTail = """
        hardening { bytecodeRelease.set(providers.gradleProperty("absentFuzzRelease").map { it.toInt() }) }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val result = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()
    val minimize = runner("fuzzCodecMinimize", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(result.output, "fuzz"), result.output)
    assertEquals(testJavaHome, launchedJavaHome(minimize.output, "merge"), minimize.output)
  }

  @Test
  fun `with bytecodeRelease unchanged a launcher provider changed once the graph is ready does not move the JVM`() {
    val feature = Runtime.version().feature()
    writeFixture(
      buildTail = """
        val chosen = objects.property(JavaLauncher::class.java)
          .convention(javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of($feature) })
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { javaLauncher.set(chosen) }
        }
        gradle.taskGraph.whenReady {
          chosen.set(javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(${feature + 40}) })
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val result = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()
    val minimize = runner("fuzzCodecMinimize", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(result.output, "fuzz"), result.output)
    assertEquals(testJavaHome, launchedJavaHome(minimize.output, "merge"), minimize.output)
  }

  @Test
  fun `fuzz tasks ask for a JDK of a lowered bytecodeRelease and the toolchain's vendor`() {
    val feature = Runtime.version().feature()
    val lowered = feature - 1
    val vendor = System.getProperty("java.vendor")
    writeFixture(
      buildTail = """
        java.toolchain {
          languageVersion = JavaLanguageVersion.of($feature)
          vendor = JvmVendorSpec.matching("$vendor")
        }
        hardening { bytecodeRelease = $lowered }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()
    val minimize = runner("fuzzCodecMinimize", *onlyTheTestJdk).buildAndFail()

    listOf(run, minimize).forEach { failed ->
      assertTrue(
        failed.output.contains("{languageVersion=$lowered, vendor=vendor matching('$vendor'),"),
        failed.output,
      )
      assertFalse(failed.output.contains("fixture fuzz executed"), failed.output)
      assertFalse(failed.output.contains("fixture merge executed"), failed.output)
    }
    val corpus = File(fixtureDir, "corpus/codec")
    assertEquals(setOf("seedA", "seedB"), corpus.list().orEmpty().toSet())
  }

  private val testJavaHome: String = File(System.getProperty("java.home")).canonicalPath
  private val testJava: String = File(System.getProperty("java.home"), "bin/java").absolutePath

  private fun launchedJavaHome(output: String, fake: String): String? =
    Regex("fixture $fake java\\.home=(.+)").find(output)?.groupValues?.get(1)
      ?.let { File(it.trim()).canonicalPath }

  /** The launched JVM's input arguments, without the -D options Gradle adds to a JavaExec. */
  private fun launchedJvmArguments(output: String, fake: String): List<String>? {
    val prefix = "fixture $fake jvm arguments="
    val line = output.lineSequence().firstOrNull { it.startsWith(prefix) } ?: return null
    return line.removePrefix(prefix).removeSurrounding("[", "]").split(", ")
      .filter { it.isNotEmpty() && (!it.startsWith("-D") || it.startsWith("-Dfixture.")) }
  }

  @Test
  fun `a class lost behind unterminated harness output fails fuzzAll and a standalone run`() {
    writeLossFixture("uninstrumented-after-unterminated")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()
    val standalone = runner("fuzzPlain", "-PmaxFuzzTime=1").buildAndFail()

    assertTrue(failed.output.contains("fuzz 'plain': $lossMessage"), failed.output)
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a run that fuzzed a class blind earned a fuzzAll receipt",
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(running.startsWith("refused\tfuzzPlain failed: fuzz 'plain': $lossMessage"), running)
    assertTrue(standalone.output.contains("fixture fuzz executed"), standalone.output)
    assertTrue(standalone.output.contains("fuzz 'plain': $lossMessage"), standalone.output)
  }

  @Test
  fun `a class lost behind unterminated harness output fails minimize and leaves the corpus as it was`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("uninstrumented-after-unterminated\n")
    val corpus = File(fixtureDir, "corpus/codec")
    fun corpusBytes() = corpus.listFiles().orEmpty().associate { it.name to it.readBytes().toList() }
    val corpusBefore = corpusBytes()

    val minimize = runner("fuzzCodecMinimize").buildAndFail()

    assertTrue(minimize.output.contains("fixture merge executed"), minimize.output)
    assertTrue(minimize.output.contains("fuzz 'codec' minimize: $lossMessage"), minimize.output)
    assertEquals(corpusBefore, corpusBytes())
  }

  @Test
  fun `a warning another writer separated from its prefix fails fuzzAll and a standalone run`() {
    writeLossFixture("uninstrumented-interleaved")

    val failed = runner("fuzzAll", "-PmaxFuzzTime=1").buildAndFail()
    val standalone = runner("fuzzPlain", "-PmaxFuzzTime=1").buildAndFail()

    assertTrue(failed.output.contains("fuzz 'plain': $lossMessage"), failed.output)
    assertFalse(
      File(fixtureDir, ".pitest-history/local-fuzz.tsv").exists(),
      "a run that fuzzed a class blind earned a fuzzAll receipt",
    )
    val running = File(fixtureDir, ".pitest-history/local-fuzz.running").readText()
    assertTrue(running.startsWith("refused\tfuzzPlain failed: fuzz 'plain': $lossMessage"), running)
    assertTrue(standalone.output.contains("fixture fuzz executed"), standalone.output)
    assertTrue(standalone.output.contains("fuzz 'plain': $lossMessage"), standalone.output)
  }

  @Test
  fun `a warning another writer separated from its prefix fails minimize and leaves the corpus as it was`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("uninstrumented-interleaved\n")
    val corpus = File(fixtureDir, "corpus/codec")
    fun corpusBytes() = corpus.listFiles().orEmpty().associate { it.name to it.readBytes().toList() }
    val corpusBefore = corpusBytes()

    val minimize = runner("fuzzCodecMinimize").buildAndFail()

    assertTrue(minimize.output.contains("fixture merge executed"), minimize.output)
    assertTrue(minimize.output.contains("fuzz 'codec' minimize: $lossMessage"), minimize.output)
    assertEquals(corpusBefore, corpusBytes())
  }

  private val libFuzzerArgumentRoutes = """
    class ExtraArguments(private val values: List<String>) : org.gradle.process.CommandLineArgumentProvider {
      override fun asArguments(): Iterable<String> = values
    }
    val viaArgs = providers.gradleProperty("viaArgs").orNull?.split(",")
    val viaProvider = providers.gradleProperty("viaProvider").orNull?.split(",")
    listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
      tasks.named<JavaExec>(name) {
        viaArgs?.let { args(it) }
        viaProvider?.let { argumentProviders.add(ExtraArguments(it)) }
      }
    }
  """.trimIndent()

  private val fuzzTasksAndSubjects = listOf("fuzzPlain" to "fuzz 'plain'", "fuzzCodecMinimize" to "fuzz 'codec' minimize")

  private fun libFuzzerArgumentBuild(task: String, vararg properties: String): Array<String> =
    if (task == "fuzzPlain") arrayOf(task, "-PmaxFuzzTime=1", *properties) else arrayOf(task, *properties)

  private fun assertLibFuzzerArgumentRefused(argument: String, reason: String) {
    writeFixture(buildTail = libFuzzerArgumentRoutes)
    writeSeedCorpus()
    val corpus = File(fixtureDir, "corpus/codec")
    listOf("viaArgs", "viaProvider").forEach { route ->
      fuzzTasksAndSubjects.forEach { (task, subject) ->
        val failed = runner(*libFuzzerArgumentBuild(task, "-P$route=$argument")).buildAndFail()

        assertTrue(
          failed.output.contains(
            "$subject: refusing the libFuzzer argument $argument: $reason, so the run could not " +
              "be checked for classes Jazzer did not instrument."
          ),
          "$task $route: ${failed.output}",
        )
        assertFalse(
          failed.output.contains("fixture fuzz executed") || failed.output.contains("fixture merge executed"),
          "$task $route: Jazzer started: ${failed.output}",
        )
      }
    }
    assertEquals(setOf("seedA", "seedB"), corpus.list().orEmpty().toSet())
  }

  private fun assertLibFuzzerArgumentRuns(argument: String) {
    writeFixture(buildTail = libFuzzerArgumentRoutes)
    listOf("viaArgs", "viaProvider").forEach { route ->
      listOf("fuzzPlain" to "fixture fuzz executed", "fuzzCodecMinimize" to "fixture merge executed")
        .forEach { (task, executed) ->
          writeSeedCorpus()
          val result = runner(*libFuzzerArgumentBuild(task, "-P$route=$argument")).build()
          assertTrue(result.output.contains(executed), "$task $route: ${result.output}")
        }
    }
  }

  private val stderrToNullDevice = "its stderr bit points Jazzer's standard error at the null device"

  @Test
  fun `-close_fd_mask=2 through args or an argument provider is refused before Jazzer starts`() {
    assertLibFuzzerArgumentRefused("-close_fd_mask=2", stderrToNullDevice)
  }

  @Test
  fun `-close_fd_mask=3 through args or an argument provider is refused before Jazzer starts`() {
    assertLibFuzzerArgumentRefused("-close_fd_mask=3", stderrToNullDevice)
  }

  @Test
  fun `-fork=1 through args or an argument provider is refused before Jazzer starts`() {
    assertLibFuzzerArgumentRefused(
      "-fork=1", "it runs the inputs in child processes whose output does not reach the task")
  }

  @Test
  fun `-jobs=2 through args or an argument provider is refused before Jazzer starts`() {
    assertLibFuzzerArgumentRefused(
      "-jobs=2", "libFuzzer writes each job's output to a fuzz-N.log file instead of the task's streams")
  }

  @Test
  fun `-close_fd_mask=1 keeps stderr and still runs`() {
    assertLibFuzzerArgumentRuns("-close_fd_mask=1")
  }

  @Test
  fun `-close_fd_mask=0 still runs`() {
    assertLibFuzzerArgumentRuns("-close_fd_mask=0")
  }

  @Test
  fun `-fork=0 still runs`() {
    assertLibFuzzerArgumentRuns("-fork=0")
  }

  @Test
  fun `every occurrence of a libFuzzer argument is checked, in args and in argument providers`() {
    writeFixture(buildTail = libFuzzerArgumentRoutes)
    writeSeedCorpus()

    listOf(
      arrayOf("-PviaArgs=-fork=1,-fork=0"),
      arrayOf("-PviaArgs=-fork=0,-fork=1"),
      arrayOf("-PviaArgs=-fork=1", "-PviaProvider=-fork=0"),
      arrayOf("-PviaArgs=-fork=0", "-PviaProvider=-fork=1"),
    ).forEach { routes ->
      val refused = runner("fuzzPlain", "-PmaxFuzzTime=1", *routes).buildAndFail()

      assertTrue(
        refused.output.contains("fuzz 'plain': refusing the libFuzzer argument -fork=1:"), refused.output)
      assertFalse(refused.output.contains("fixture fuzz executed"), refused.output)
    }
  }

  private val minimizeProbeStreams = """
    class ProbeStream : java.io.OutputStream() {
      val writers = mutableSetOf<String>()
      var closes = 0
      @Synchronized override fun write(b: Int) { writers += Thread.currentThread().name }
      @Synchronized override fun write(b: ByteArray, o: Int, l: Int) { writers += Thread.currentThread().name }
      @Synchronized override fun close() { closes++ }
    }
    class GzipFile(file: File) : java.util.zip.GZIPOutputStream(file.outputStream())
    val probe = ProbeStream()
    tasks.named<JavaExec>("fuzzCodecMinimize") {
      if (providers.gradleProperty("gzipOutputs").isPresent) {
        standardOutput = GzipFile(file("minimize-out.gz"))
        errorOutput = GzipFile(file("minimize-err.gz"))
      } else {
        standardOutput = probe
        errorOutput = probe
      }
      doLast { println("probe writers=${'$'}{probe.writers.size} closes=${'$'}{probe.closes}") }
    }
  """.trimIndent()

  @Test
  fun `minimize with one stream for both outputs has it written by one thread, as Gradle does`() {
    writeFixture(buildTail = minimizeProbeStreams)
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("both-streams\n")

    val result = runnerWithoutConfigurationCache("fuzzCodecMinimize").build()

    assertTrue(result.output.contains("probe writers=1 closes=1"), result.output)
  }

  @Test
  fun `minimize closes the consumer's streams when the merge's output ends, as Gradle does`() {
    writeFixture(buildTail = minimizeProbeStreams)
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("both-streams\n")

    runnerWithoutConfigurationCache("fuzzCodecMinimize", "-PgzipOutputs").build()

    fun gunzip(name: String) = java.util.zip.GZIPInputStream(File(fixtureDir, name).inputStream())
      .use { it.readBytes().toString(Charsets.UTF_8) }
    assertTrue(gunzip("minimize-out.gz").contains("fixture merge stdout 49"))
    assertTrue(gunzip("minimize-err.gz").contains("fixture merge stderr 49"))
  }

  private val jazzerJvmArguments = listOf("-XX:+EnableDynamicAgentLoading", "--enable-native-access=ALL-UNNAMED")

  private val staticJazzerJvmArguments = jazzerJvmArguments + "--sun-misc-unsafe-memory-access=allow"

  private fun assumeTestJvmTakesTheUnsafeFlag() =
    assumeTrue(Runtime.version().feature() >= 23, "--sun-misc-unsafe-memory-access needs Java 23")

  @Test
  fun `with no JVM arguments configured and bytecodeRelease unchanged Jazzer gets the plugin's list`() {
    assumeTestJvmTakesTheUnsafeFlag()
    writeFixture(keepJazzerJvmArgs = true)
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1").build()

    assertEquals(staticJazzerJvmArguments, launchedJvmArguments(run.output, "fuzz"), run.output)
    assertEquals(staticJazzerJvmArguments, launchedJvmArguments(run.output, "merge"), run.output)
  }

  @Test
  fun `a JVM argument added through jvmArgs replaces the plugin's, so a deny stays the only setting`() {
    assumeTestJvmTakesTheUnsafeFlag()
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { jvmArgs("--sun-misc-unsafe-memory-access=deny") }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1").build()

    val expected = listOf("--sun-misc-unsafe-memory-access=deny")
    assertEquals(expected, launchedJvmArguments(run.output, "fuzz"), run.output)
    assertEquals(expected, launchedJvmArguments(run.output, "merge"), run.output)
  }

  @Test
  fun `jvmArgs extended from their own value keep the plugin's arguments first`() {
    assumeTestJvmTakesTheUnsafeFlag()
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { jvmArgs = jvmArgs.orEmpty() + "-Xss4m" }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1").build()

    val expected = staticJazzerJvmArguments + "-Xss4m"
    assertEquals(expected, launchedJvmArguments(run.output, "fuzz"), run.output)
    assertEquals(expected, launchedJvmArguments(run.output, "merge"), run.output)
  }

  @Test
  fun `replaced jvmArgs are exactly what Jazzer gets`() {
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { jvmArgs = listOf("-Dfixture.replaced=1") }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1").build()

    val expected = listOf("-Dfixture.replaced=1")
    assertEquals(expected, launchedJvmArguments(run.output, "fuzz"), run.output)
    assertEquals(expected, launchedJvmArguments(run.output, "merge"), run.output)
  }

  @Test
  fun `jvmArgs extended during configuration leave the launcher free for a javaLauncher set later`() {
    assumeTestJvmTakesTheUnsafeFlag()
    val feature = Runtime.version().feature()
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        java.toolchain { languageVersion = JavaLanguageVersion.of($feature) }
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { jvmArgs = jvmArgs.orEmpty() + "-Xss4m" }
        }
        afterEvaluate {
          listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
            tasks.named<JavaExec>(name) {
              javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of($feature) }
            }
          }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(run.output, "fuzz"), run.output)
    assertEquals(testJavaHome, launchedJavaHome(run.output, "merge"), run.output)
    assertEquals(staticJazzerJvmArguments + "-Xss4m", launchedJvmArguments(run.output, "fuzz"), run.output)
  }

  @Test
  fun `a jvmArgs read during configuration with bytecodeRelease lowered needs no JDK of that release`() {
    val lowered = Runtime.version().feature() - 1
    writeLoweredFixture(
      """
        println("fixture configuration jvmArgs=" + tasks.named<JavaExec>("fuzzPlain").get().jvmArgs)
      """,
      keepJazzerJvmArgs = true,
    )

    val help = runner("help", *onlyTheTestJdk).build()
    val fuzz = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()

    assertTrue(help.output.contains("fixture configuration jvmArgs=$staticJazzerJvmArguments"), help.output)
    assertTrue(fuzz.output.contains("{languageVersion=$lowered, "), fuzz.output)
    assertFalse(fuzz.output.contains("fixture fuzz executed"), fuzz.output)
  }

  /**
   * bytecodeRelease below the test JVM, whose JDK is the only one Gradle may use, so a run
   * on the lowered launcher cannot start and a run on the test JVM shows the plugin left it.
   */
  private fun writeLoweredFixture(
    consumerTail: String,
    keepJazzerJvmArgs: Boolean = false,
    lowered: Int = Runtime.version().feature() - 1,
  ) {
    val feature = Runtime.version().feature()
    writeFixture(
      keepJazzerJvmArgs = keepJazzerJvmArgs,
      buildTail = """
        java.toolchain { languageVersion = JavaLanguageVersion.of($feature) }
        hardening { bytecodeRelease = $lowered }
      """.trimIndent() + "\n" + consumerTail.trimIndent(),
    )
    writeSeedCorpus()
  }

  private fun assertRanOnTheTestJvm(consumerTail: String) {
    writeLoweredFixture(consumerTail)

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(run.output, "fuzz"), run.output)
    assertEquals(testJavaHome, launchedJavaHome(run.output, "merge"), run.output)
  }

  @Test
  fun `an executable set after the hardening block keeps its JVM when bytecodeRelease is lowered`() {
    assertRanOnTheTestJvm(
      """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { setExecutable("$testJava") }
        }
      """,
    )
  }

  @Test
  fun `an executable set in the consumer's afterEvaluate keeps its JVM when bytecodeRelease is lowered`() {
    assertRanOnTheTestJvm(
      """
        afterEvaluate {
          listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
            tasks.named<JavaExec>(name) { setExecutable("$testJava") }
          }
        }
      """,
    )
  }

  @Test
  fun `an executable set by a configureEach registered after the plugin keeps its JVM`() {
    assertRanOnTheTestJvm(
      """
        tasks.withType<JavaExec>().configureEach {
          if (name == "fuzzPlain" || name == "fuzzCodecMinimize") setExecutable("$testJava")
        }
      """,
    )
  }

  @Test
  fun `an explicit javaLauncher wins over a lowered bytecodeRelease`() {
    assertRanOnTheTestJvm(
      """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) {
            javaLauncher = javaToolchains.launcherFor {
              languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()})
            }
          }
        }
      """,
    )
  }

  @Test
  fun `an explicit javaLauncher read during configuration runs when bytecodeRelease is lowered`() {
    assertRanOnTheTestJvm(
      """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) {
            javaLauncher = javaToolchains.launcherFor {
              languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()})
            }
            println("fixture configuration launcher=" + javaLauncher.get().metadata.languageVersion)
          }
        }
      """,
    )
  }

  @Test
  fun `a launcher read during configuration keeps the toolchain JDK when bytecodeRelease is lowered`() {
    writeLoweredFixture(
      """
        tasks.named<JavaExec>("fuzzPlain") {
          println("fixture configuration launcher=" + javaLauncher.get().metadata.languageVersion)
        }
      """,
      keepJazzerJvmArgs = true,
    )

    val run = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()

    assertEquals(testJavaHome, launchedJavaHome(run.output, "fuzz"), run.output)
    assertEquals(staticJazzerJvmArguments, launchedJvmArguments(run.output, "fuzz"), run.output)
  }

  @Test
  fun `JVM arguments added through jvmArgumentProviders leave the launcher to be lowered`() {
    val lowered = Runtime.version().feature() - 1
    writeLoweredFixture(
      """
        tasks.named<JavaExec>("fuzzPlain") {
          jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Xss4m") })
        }
      """,
      keepJazzerJvmArgs = true,
    )

    val failed = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()

    assertTrue(failed.output.contains("{languageVersion=$lowered, "), failed.output)
  }

  private fun lockedTail(property: String, value: String, lock: String, vararg tasks: String) = """
    listOf(${tasks.joinToString { "\"$it\"" }}).forEach { name ->
      tasks.named<JavaExec>(name) {
        $property = $value
        $property.$lock()
      }
    }
  """

  private val lockedJvmArguments = listOf("-Dfixture.locked=1")

  private fun lockedJvmArgumentsTail(lock: String, vararg tasks: String) =
    lockedTail("jvmArguments", "listOf(\"-Dfixture.locked=1\")", lock, *tasks)

  /** Gets past graph preparation: the run then asks for the lowered JDK, which only the test JVM's absence stops. */
  private fun assertAsksForTheLoweredJdk(consumerTail: String) {
    val lowered = Runtime.version().feature() - 1
    writeLoweredFixture(consumerTail, keepJazzerJvmArgs = true)

    val run = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()
    val minimize = runner("fuzzCodecMinimize", *onlyTheTestJdk).buildAndFail()

    listOf(run, minimize).forEach { failed ->
      assertFalse(failed.output.contains("cannot be changed any further"), failed.output)
      assertTrue(failed.output.contains("{languageVersion=$lowered, "), failed.output)
    }
  }

  @Test
  fun `with bytecodeRelease lowered a jvmArguments list locked by disallowChanges leaves the launcher to be lowered`() {
    assertAsksForTheLoweredJdk(lockedJvmArgumentsTail("disallowChanges", "fuzzPlain", "fuzzCodecMinimize"))
  }

  @Test
  fun `with bytecodeRelease lowered a jvmArguments list locked by finalizeValue leaves the launcher to be lowered`() {
    assertAsksForTheLoweredJdk(lockedJvmArgumentsTail("finalizeValue", "fuzzPlain", "fuzzCodecMinimize"))
  }

  @Test
  fun `with bytecodeRelease lowered a javaLauncher convention of the consumer's gives way to the lowered JDK`() {
    assertAsksForTheLoweredJdk(
      """
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) {
            javaLauncher.convention(
              javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()}) }
            )
          }
        }
      """,
    )
  }

  private fun lockedLauncherTail(lock: String, vararg tasks: String) = lockedTail(
    "javaLauncher",
    "javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()}) }",
    lock,
    *tasks,
  )

  @Test
  fun `with bytecodeRelease lowered a javaLauncher locked by disallowChanges runs Jazzer on that launcher`() {
    assertRanOnTheTestJvm(lockedLauncherTail("disallowChanges", "fuzzPlain", "fuzzCodecMinimize"))
  }

  @Test
  fun `with bytecodeRelease lowered a javaLauncher locked by finalizeValue runs Jazzer on that launcher`() {
    assertRanOnTheTestJvm(lockedLauncherTail("finalizeValue", "fuzzPlain", "fuzzCodecMinimize"))
  }

  private val classFileVersionLossMessage =
    "fuzz 'plain': Jazzer could not instrument 1 class(es) (java.util.regex.Pattern\$BnM), " +
      "so this run fuzzed them blind; Jazzer reported class-file major version(s) 71 (Java 27), " +
      "newer than it reads. Classes on the fuzz class path get their class-file version from their " +
      "compilation (hardening.bytecodeRelease for this project's), and the JDK's own classes from " +
      "the JVM, which is a JDK of hardening.bytecodeRelease when that release is 23 or later and " +
      "below the toolchain's language version, unless the fuzz task sets its own JVM or the build " +
      "reads or locks its launcher during configuration."

  private fun assertLossOnTheTestJvm(consumerTail: String, lowered: Int) {
    writeLoweredFixture(consumerTail, lowered = lowered)
    File(fixtureDir, "fake-fuzz-mode.txt").writeText("uninstrumented\n")

    val failed = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()

    assertEquals(testJavaHome, launchedJavaHome(failed.output, "fuzz"), failed.output)
    assertTrue(failed.output.contains("> $classFileVersionLossMessage"), failed.output)
  }

  @Test
  fun `an instrumentation loss on a launcher the task set with bytecodeRelease lowered names what moves the JVM`() {
    assertLossOnTheTestJvm(
      """
        tasks.named<JavaExec>("fuzzPlain") {
          javaLauncher = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()})
          }
        }
      """,
      lowered = Runtime.version().feature() - 1,
    )
  }

  @Test
  fun `an instrumentation loss with bytecodeRelease below 23 names what moves the JVM`() {
    assertLossOnTheTestJvm("", lowered = 22)
  }

  private data class Launch(val javaHome: String, val jvmArguments: List<String>)

  /** Each target's launch as the fake reported it, without the -D options Gradle adds. */
  private fun launches(output: String): Map<String, Launch> =
    Regex("fixture fuzz launch target=com\\.example\\.(\\w+) java\\.home=(\\S+) jvm arguments=\\[(.*)]")
      .findAll(output)
      .associate { match ->
        val (target, home, arguments) = match.destructured
        target to Launch(
          File(home).canonicalPath,
          arguments.split(", ").filter { it.isNotEmpty() && (!it.startsWith("-D") || it.startsWith("-Dfixture.")) },
        )
      }

  /** What a consumer can do to a fuzz task's launcher and JVM arguments, one target each. */
  private fun launchConfigurations(): Map<String, String> {
    val testJdk = "javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()}) }"
    return linkedMapOf(
      "Unset" to "",
      "ArgumentsValue" to "jvmArguments = listOf(\"-Dfixture.value=1\")",
      "ArgumentsConvention" to "jvmArguments.convention(listOf(\"-Dfixture.convention=1\"))",
      "ArgumentsValueDisallowChanges" to "jvmArguments = listOf(\"-Dfixture.locked=1\"); jvmArguments.disallowChanges()",
      "ArgumentsValueFinalizeValue" to "jvmArguments = listOf(\"-Dfixture.locked=1\"); jvmArguments.finalizeValue()",
      "ArgumentsDisallowChanges" to "jvmArguments.disallowChanges()",
      "ArgumentsFinalizeValue" to "jvmArguments.finalizeValue()",
      "ArgumentsRead" to "println(\"fixture configuration jvmArguments=\" + jvmArguments.get())",
      "ArgumentsExtended" to "jvmArgs = jvmArgs.orEmpty() + \"-Xss4m\"",
      "LauncherValue" to "javaLauncher = $testJdk",
      "LauncherConvention" to "javaLauncher.convention($testJdk)",
      "LauncherValueDisallowChanges" to "javaLauncher = $testJdk; javaLauncher.disallowChanges()",
      "LauncherValueFinalizeValue" to "javaLauncher = $testJdk; javaLauncher.finalizeValue()",
      "LauncherDisallowChanges" to "javaLauncher.disallowChanges()",
      "LauncherFinalizeValue" to "javaLauncher.finalizeValue()",
      "LauncherRead" to "println(\"fixture configuration launcher=\" + javaLauncher.get().metadata.languageVersion)",
    )
  }

  private fun writeLaunchConfigurationFixture(bytecodeRelease: Int?, configurations: Map<String, String>) {
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = buildString {
        appendLine("java.toolchain { languageVersion = JavaLanguageVersion.of(${Runtime.version().feature()}) }")
        bytecodeRelease?.let { appendLine("hardening { bytecodeRelease = $it }") }
        appendLine("hardening {")
        configurations.keys.forEach { appendLine("  fuzz.register(\"case$it\") { targetClass = \"com.example.$it\"; declineSeedCorpus(\"fixture: launch configuration only\") }") }
        appendLine("}")
        configurations.forEach { (case, consumer) ->
          appendLine("tasks.named<JavaExec>(\"fuzzCase$case\") {")
          appendLine("  mainClass = \"com.example.FakeFuzz\"")
          appendLine("  classpath = files(layout.buildDirectory.dir(\"fuzz-classes\"))")
          appendLine("  $consumer")
          appendLine("}")
        }
      },
    )
  }

  private fun runLaunchConfigurations(configurations: Map<String, String>, vararg jdks: String) =
    runner(*configurations.keys.map { "fuzzCase$it" }.toTypedArray(), "-PmaxFuzzTime=1", *jdks).build()

  private fun launchesAtTheBase(configurations: Map<String, String>) = configurations.keys.associateWith { case ->
    Launch(
      testJavaHome,
      when (case) {
        "ArgumentsValue" -> listOf("-Dfixture.value=1")
        "ArgumentsConvention" -> listOf("-Dfixture.convention=1")
        "ArgumentsValueDisallowChanges", "ArgumentsValueFinalizeValue" -> lockedJvmArguments
        "ArgumentsExtended" -> staticJazzerJvmArguments + "-Xss4m"
        else -> staticJazzerJvmArguments
      },
    )
  }

  @Test
  fun `with bytecodeRelease unchanged every launcher and argument configuration launches as at the base`() {
    assumeTestJvmTakesTheUnsafeFlag()
    val configurations = launchConfigurations()
    writeLaunchConfigurationFixture(null, configurations)

    val run = runLaunchConfigurations(configurations, *onlyTheTestJdk)

    assertEquals(launchesAtTheBase(configurations), launches(run.output), run.output)
  }

  @Test
  fun `with bytecodeRelease below 23 every launcher and argument configuration launches as with it unchanged`() {
    assumeTestJvmTakesTheUnsafeFlag()
    val configurations = launchConfigurations()
    writeLaunchConfigurationFixture(22, configurations)

    val run = runLaunchConfigurations(configurations, *onlyTheTestJdk)

    assertEquals(launchesAtTheBase(configurations), launches(run.output), run.output)
  }

  @Test
  fun `fuzz tasks ask for a JDK of a bytecodeRelease of 23`() {
    assumeTrue(Runtime.version().feature() > 23, "the toolchain must be newer than 23")
    writeLoweredFixture("", lowered = 23)

    val failed = runner("fuzzPlain", "-PmaxFuzzTime=1", *onlyTheTestJdk).buildAndFail()

    assertTrue(failed.output.contains("{languageVersion=23, "), failed.output)
    assertFalse(failed.output.contains("fixture fuzz executed"), failed.output)
  }

  private class InstalledJdk(val home: File, val feature: Int, val runtimeVersion: String) {
    val earlyAccess = runtimeVersion.contains("-ea")
    override fun toString() = "$runtimeVersion at $home"
  }

  /**
   * JDKs at the places JDK installers and CI runners put them, read from each one's release
   * file. The fixtures these tests pick from name no toolchain vendor, so any vendor is usable.
   */
  private val installedJdks: List<InstalledJdk> by lazy {
    val home = System.getProperty("user.home")
    val roots = listOf("/Library/Java/JavaVirtualMachines", "$home/Library/Java/JavaVirtualMachines", "/usr/lib/jvm")
      .map(::File)
    val candidates = roots.flatMap { it.listFiles().orEmpty().toList() }
      .map { if (File(it, "Contents/Home").isDirectory) File(it, "Contents/Home") else it } +
      System.getenv().filterKeys { it.startsWith("JAVA_HOME_") }.values.map(::File)
    candidates.mapNotNull { jdk ->
      val release = File(jdk, "release").takeIf { it.isFile }?.readText() ?: return@mapNotNull null
      fun field(name: String) = Regex("(?m)^$name=\"([^\"]*)\"").find(release)?.groupValues?.get(1)
      val version = field("JAVA_VERSION") ?: return@mapNotNull null
      val feature = Regex("^(?:1\\.)?([0-9]+)").find(version)?.groupValues?.get(1)?.toIntOrNull()
        ?: return@mapNotNull null
      if (!File(jdk, "bin/java").canExecute()) return@mapNotNull null
      InstalledJdk(jdk.canonicalFile, feature, field("JAVA_RUNTIME_VERSION") ?: version)
    }.distinctBy { it.home }
  }

  /** The newest general-availability JDK whose feature release [accept]s; the test is skipped without one. */
  private fun assumeInstalledJdk(wanted: String, accept: (Int) -> Boolean): InstalledJdk {
    val chosen = installedJdks.filter { !it.earlyAccess && accept(it.feature) }.maxByOrNull { it.feature }
    assumeTrue(chosen != null, "no general-availability JDK $wanted here; found: $installedJdks")
    return chosen!!
  }

  @Test
  fun `with bytecodeRelease unchanged jvmArgs read during configuration and an executable of another JDK set later run on that JDK`() {
    val feature = Runtime.version().feature()
    // FakeFuzz and FakeMerge are compiled at the test JVM's release, which a newer JDK runs
    val newer = assumeInstalledJdk("newer than $feature") { it > feature }
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        java.toolchain { languageVersion = JavaLanguageVersion.of($feature) }
        listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
          tasks.named<JavaExec>(name) { jvmArgs = jvmArgs.orEmpty() + "-Xss4m" }
        }
        afterEvaluate {
          listOf("fuzzPlain", "fuzzCodecMinimize").forEach { name ->
            tasks.named<JavaExec>(name) { setExecutable("${File(newer.home, "bin/java").absolutePath}") }
          }
        }
      """.trimIndent(),
    )
    writeSeedCorpus()

    val run = runner("fuzzPlain", "fuzzCodecMinimize", "-PmaxFuzzTime=1", *onlyTheTestJdk).build()

    assertEquals(newer.home.canonicalPath, launchedJavaHome(run.output, "fuzz"), run.output)
    assertEquals(newer.home.canonicalPath, launchedJavaHome(run.output, "merge"), run.output)
    assertEquals(staticJazzerJvmArguments + "-Xss4m", launchedJvmArguments(run.output, "fuzz"), run.output)
  }

  @Test
  fun `a reused configuration cache entry still runs Jazzer on the lowered JDK with its arguments`() {
    val feature = Runtime.version().feature()
    // FakeFuzz is compiled at bytecodeRelease, so the lowered JDK runs it; only fuzzPlain runs,
    // since FakeMerge is compiled at the test JVM's release.
    val lower = assumeInstalledJdk("from 23 below $feature") { it in 23 until feature }
    writeFixture(
      keepJazzerJvmArgs = true,
      buildTail = """
        java.toolchain { languageVersion = JavaLanguageVersion.of($feature) }
        hardening { bytecodeRelease = ${lower.feature} }
      """.trimIndent(),
    )
    val bothJdks = arrayOf(
      "-Dorg.gradle.java.installations.auto-detect=false",
      "-Dorg.gradle.java.installations.auto-download=false",
      "-Dorg.gradle.java.installations.paths=${System.getProperty("java.home")},${lower.home.path}",
    )

    val first = runner("fuzzPlain", "-PmaxFuzzTime=1", *bothJdks).build()
    val second = runner("fuzzPlain", "-PmaxFuzzTime=1", *bothJdks).build()

    assertTrue(second.output.contains("Configuration cache entry reused."), second.output)
    listOf(first, second).forEach { run ->
      assertEquals(lower.home.canonicalPath, launchedJavaHome(run.output, "fuzz"), run.output)
      assertEquals(staticJazzerJvmArguments, launchedJvmArguments(run.output, "fuzz"), run.output)
    }
  }

  private fun writeCaseAliasFixture() {
    writeFixture(
      buildTail = """
        hardening {
          fuzz.register("jsonRpc") { targetClass = "com.example.PlainFuzz"; declineSeedCorpus("fixture: names that differ only in case") }
          fuzz.register("jsonRPC") { targetClass = "com.example.PlainFuzz"; declineSeedCorpus("fixture: names that differ only in case") }
        }
        listOf("fuzzJsonRpc", "fuzzJsonRPC").forEach { name ->
          tasks.named<JavaExec>(name) {
            mainClass = "com.example.FakeFuzz"
            classpath = files(layout.buildDirectory.dir("fuzz-classes"))
            jvmArgs = listOf<String>()
          }
        }
      """.trimIndent(),
    )
  }

  private fun fixtureFoldsCase(): Boolean {
    val probe = File(fixtureDir, "case-probe").apply { mkdirs() }
    return File(fixtureDir, "CASE-PROBE").isDirectory.also { probe.delete() }
  }

  @Test
  fun `targets whose names differ only in case both run and keep their latest attempt where the filesystem folds case`() {
    // At the base both run and every attempt stays.
    assumeTrue(fixtureFoldsCase(), "the fixture's filesystem tells case apart")
    writeCaseAliasFixture()

    runner("fuzzJsonRpc", "-PmaxFuzzTime=1").build()
    val firstAttempt = fuzzAttemptDirectories("jsonRpc").single()
    runner("fuzzJsonRPC", "-PmaxFuzzTime=1").build()
    val otherAttempt = (fuzzAttemptDirectories("jsonRpc") - firstAttempt).single()
    val otherLog = otherAttempt.resolve("jazzer.stdout.log").readText()
    runner("fuzzJsonRpc", "-PmaxFuzzTime=1").build()

    val attempts = fuzzAttemptDirectories("jsonRpc")
    assertEquals(2, attempts.size, attempts.toString())
    assertTrue(otherAttempt in attempts, "the other target's attempt was removed")
    assertFalse(firstAttempt in attempts, "the target's earlier attempt stayed")
    assertEquals(otherLog, otherAttempt.resolve("jazzer.stdout.log").readText())
  }

  @Test
  fun `targets whose names differ only in case keep separate logs where the filesystem tells case apart`() {
    // At the base both run and every attempt stays.
    assumeFalse(fixtureFoldsCase(), "the fixture's filesystem folds case")
    writeCaseAliasFixture()

    runner("fuzzJsonRpc", "-PmaxFuzzTime=1").build()
    val firstAttempt = fuzzAttemptDirectories("jsonRpc").single()
    val firstLog = firstAttempt.resolve("jazzer.stdout.log").readText()
    runner("fuzzJsonRPC", "-PmaxFuzzTime=1").build()

    val secondLog = fuzzAttemptDirectories("jsonRPC").single().resolve("jazzer.stdout.log").readText()
    assertTrue(secondLog.contains("fixture fuzz executed"), secondLog)
    assertEquals(listOf(firstAttempt), fuzzAttemptDirectories("jsonRpc"))
    assertEquals(firstLog, firstAttempt.resolve("jazzer.stdout.log").readText())
  }

  private fun attemptsIn(directory: File): List<File> =
    directory.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith("attempt-") }.sortedBy { it.name }

  /** The fake prints a different execution count for each target: plain 303, codec 101, hollow 202. */
  private fun executionsIn(attempt: File): String? =
    Regex("Done (\\d+) runs").find(attempt.resolve("jazzer.stderr.log").readText())?.groupValues?.get(1)

  private fun logDirectoryTail(directory: String, vararg tasks: String) = """
    listOf(${tasks.joinToString { "\"$it\"" }}).forEach { name ->
      tasks.named<software.sava.build.hardening.task.FuzzRunTask>(name) { logDirectory = file("$directory") }
    }
  """.trimIndent()

  @Test
  fun `targets sharing a custom log directory each keep their latest attempt and remove nothing of the other's`() {
    // At the base every attempt stays.
    writeFixture(buildTail = logDirectoryTail("shared-logs", "fuzzPlain", "fuzzCodec"))
    writeSeedCorpus()
    val shared = File(fixtureDir, "shared-logs")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    runner("fuzzCodec", "-PmaxFuzzTime=1").build()
    val codecAttempt = attemptsIn(shared).single { executionsIn(it) == "101" }
    val firstPlainAttempt = attemptsIn(shared).single { executionsIn(it) == "303" }
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val attempts = attemptsIn(shared)
    assertEquals(listOf("101", "303"), attempts.map(::executionsIn).sortedBy { it }, attempts.toString())
    assertTrue(codecAttempt in attempts, "the other target's attempt was removed")
    assertFalse(firstPlainAttempt in attempts, "the target's earlier attempt stayed")
  }

  @Test
  fun `a custom log directory reached through a link runs and keeps the target's latest attempt`() {
    // At the base both attempts stay.
    val real = File(fixtureDir, "real-logs").apply { mkdirs() }
    java.nio.file.Files.createSymbolicLink(File(fixtureDir, "linked-logs").toPath(), real.toPath())
    writeFixture(buildTail = logDirectoryTail("linked-logs", "fuzzPlain"))

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = attemptsIn(real).single()
    val second = runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertTrue(second.output.contains("fixture fuzz executed"), second.output)
    val latest = attemptsIn(real).single()
    assertFalse(latest == first, "the earlier attempt stayed")
    assertEquals("303", executionsIn(latest))
  }

  @Test
  fun `a target with a custom log directory keeps its latest attempt there`() {
    // At the base both attempts stay.
    writeFixture(buildTail = logDirectoryTail("custom-logs", "fuzzPlain"))
    val custom = File(fixtureDir, "custom-logs")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = attemptsIn(custom).single()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val latest = attemptsIn(custom).single()
    assertFalse(latest == first, "the earlier attempt stayed")
    assertEquals("303", executionsIn(latest))
  }

  @Test
  fun `an attempt without an owner record in a custom log directory is left`() {
    // At the base every attempt stays.
    writeFixture(buildTail = logDirectoryTail("custom-logs", "fuzzPlain"))
    val legacy = File(fixtureDir, "custom-logs/attempt-legacy").apply { mkdirs() }
    legacy.resolve("jazzer.stdout.log").writeText("legacy stdout\n")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertEquals("legacy stdout\n", legacy.resolve("jazzer.stdout.log").readText())
    assertEquals(2, attemptsIn(File(fixtureDir, "custom-logs")).size)
  }

  @Test
  fun `a target logging into another target's default directory removes nothing of the other's`() {
    // At the base every attempt stays.
    writeFixture(buildTail = logDirectoryTail("build/reports/fuzz/plain", "fuzzCodec"))
    writeSeedCorpus()
    val plainDirectory = File(fixtureDir, "build/reports/fuzz/plain")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val firstPlain = attemptsIn(plainDirectory).single()
    runner("fuzzCodec", "-PmaxFuzzTime=1").build()
    val codec = (attemptsIn(plainDirectory) - firstPlain).single()
    runner("fuzzCodec", "-PmaxFuzzTime=1").build()
    val latestCodec = (attemptsIn(plainDirectory) - firstPlain).single()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val attempts = attemptsIn(plainDirectory)
    assertFalse(codec in attempts, "the codec target's earlier attempt stayed")
    assertTrue(latestCodec in attempts, "the plain target removed the codec target's attempt")
    assertFalse(firstPlain in attempts, "the plain target's earlier attempt stayed")
    assertEquals(listOf("101", "303"), attempts.map(::executionsIn).sortedBy { it }, attempts.toString())
  }

  @Test
  fun `same-named targets of two builds sharing one absolute log directory remove nothing of each other's`() {
    // At the base every attempt stays. The two builds' task paths are both :fuzzPlain.
    val shared = File(fixtureDir, "shared-logs")
    writeFixture(buildTail = logDirectoryTail(shared.absolutePath, "fuzzPlain"))
    val second = File(fixtureDir, "second").apply { mkdirs() }
    enableTestKitConfigurationCache(second)
    listOf("settings.gradle.kts", "build.gradle.kts").forEach { File(fixtureDir, it).copyTo(second.resolve(it)) }
    File(fixtureDir, "src").copyRecursively(second.resolve("src"))

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = attemptsIn(shared).single()
    savaBuildRunner(second, "fuzzPlain", "-PmaxFuzzTime=1", "--configuration-cache", "--stacktrace").build()
    val other = (attemptsIn(shared) - first).single()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val attempts = attemptsIn(shared)
    assertEquals(2, attempts.size, attempts.toString())
    assertTrue(other in attempts, "the other build's attempt was removed")
    assertFalse(first in attempts, "this build's earlier attempt stayed")
  }

  @Test
  fun `a copy of the target's attempt under another attempt name is left`() {
    // At the base every attempt stays.
    writeFixture()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = fuzzAttemptDirectories("plain").single()
    val copy = File(first.parentFile, "attempt-copy")
    first.copyRecursively(copy)
    val copiedLog = copy.resolve("jazzer.stdout.log").readText()

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val attempts = fuzzAttemptDirectories("plain")
    assertEquals(2, attempts.size, attempts.toString())
    assertFalse(first in attempts, "the target's earlier attempt stayed")
    assertEquals(copiedLog, copy.resolve("jazzer.stdout.log").readText())
  }

  @Test
  fun `the target's attempt holding a file the plugin did not write keeps that file and loses its logs`() {
    // At the base every attempt stays.
    writeFixture()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = fuzzAttemptDirectories("plain").single()
    first.resolve("notes.txt").writeText("notes\n")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertEquals(2, fuzzAttemptDirectories("plain").size)
    assertEquals(listOf("notes.txt"), first.list().orEmpty().toList())
    assertEquals("notes\n", first.resolve("notes.txt").readText())
  }

  @Test
  fun `the target's attempts whose lock entry is a directory or a link are left and the run goes on`() {
    // At the base every attempt stays.
    writeFixture()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val directoryLock = fuzzAttemptDirectories("plain").single()
    directoryLock.resolve(FUZZ_ATTEMPT_LOCK).apply { delete() }.mkdir()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val linkedLock = (fuzzAttemptDirectories("plain") - directoryLock).single()
    val elsewhere = File(fixtureDir, "lock-elsewhere").apply { writeText("elsewhere\n") }
    java.nio.file.Files.createSymbolicLink(
      linkedLock.resolve(FUZZ_ATTEMPT_LOCK).apply { delete() }.toPath(),
      elsewhere.toPath(),
    )

    val run = runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertTrue(run.output.contains("fixture fuzz executed"), run.output)
    val attempts = fuzzAttemptDirectories("plain")
    assertEquals(3, attempts.size, attempts.toString())
    assertTrue(directoryLock.resolve(FUZZ_ATTEMPT_LOCK).isDirectory)
    assertTrue(java.nio.file.Files.isSymbolicLink(linkedLock.resolve(FUZZ_ATTEMPT_LOCK).toPath()))
    assertEquals("elsewhere\n", elsewhere.readText())
  }

  @Test
  fun `a fuzz task the consumer registers without evidenceBuildDirectory runs standalone`() {
    // At the base it runs and keeps every attempt.
    writeFixture(
      buildTail = """
        tasks.register<software.sava.build.hardening.task.FuzzRunTask>("fuzzOwn") {
          dependsOn("compileForFuzz")
          targetName = "own"
          targetClass = "com.example.PlainFuzz"
          maxFuzzTimeSeconds = 1
          campaignProjectPath = project.path
          localCorpus = layout.buildDirectory.dir("own-corpus")
          logDirectory = layout.buildDirectory.dir("own-logs")
          mainClass = "com.example.FakeFuzz"
          classpath = files(layout.buildDirectory.dir("fuzz-classes"))
          jvmArgs = listOf<String>()
        }
      """.trimIndent(),
    )

    val run = runner("fuzzOwn").build()

    assertTrue(run.output.contains("fixture fuzz executed"), run.output)
    assertEquals("303", executionsIn(attemptsIn(File(fixtureDir, "build/own-logs")).single()))
  }

  @Test
  fun `a target with the default log directory keeps only its latest attempt there`() {
    // At the base both attempts stay.
    writeFixture()

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()
    val first = fuzzAttemptDirectories("plain").single()
    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    val latest = fuzzAttemptDirectories("plain").single()
    assertFalse(latest == first, "the earlier attempt stayed")
    assertEquals("303", executionsIn(latest))
  }

  @Test
  fun `an attempt without an owner record in the default log directory is left`() {
    // At the base every attempt stays.
    writeFixture()
    val legacy = File(fixtureDir, "build/reports/fuzz/plain/attempt-legacy").apply { mkdirs() }
    legacy.resolve("jazzer.stdout.log").writeText("legacy stdout\n")
    legacy.resolve("jazzer.stderr.log").writeText("legacy stderr\n")

    runner("fuzzPlain", "-PmaxFuzzTime=1").build()

    assertEquals("legacy stdout\n", legacy.resolve("jazzer.stdout.log").readText())
    assertEquals("legacy stderr\n", legacy.resolve("jazzer.stderr.log").readText())
    assertEquals(2, fuzzAttemptDirectories("plain").size)
  }

  @Test
  fun `minimize cannot commit a failed merge when JavaExec ignores its exit value`() {
    writeFixture(buildTail = """
      tasks.named<JavaExec>("fuzzCodecMinimize") {
        isIgnoreExitValue = true
      }
    """.trimIndent())
    writeSeedCorpus()
    File(fixtureDir, "fake-merge-mode.txt").writeText("fail\n")
    val corpus = File(fixtureDir, "corpus/codec")

    val failed = runner("fuzzCodecMinimize").buildAndFail()

    assertTrue(failed.output.contains("non-zero exit value 5"), failed.output)
    assertEquals("alpha", corpus.resolve("seedA").readText())
    assertEquals("beta-longer", corpus.resolve("seedB").readText())
    assertFalse(corpus.resolve("9f8e7d").exists(), "a failed merge committed its partial staging")
  }

  @Test
  fun `adoptLocalCorpus adds the local finds as a merge source only when requested`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "build/fuzz/codec-corpus").apply { mkdirs() }
      .resolve("local-find").writeText("from-local")
    val corpus = File(fixtureDir, "corpus/codec")

    // without the flag the local dir is never passed to the merge, however non-empty
    runner("fuzzCodecMinimize").build()
    assertFalse(corpus.resolve("feedface").exists(), "local corpus must not be a source by default")

    // reset the corpus (the first merge dropped seedB) and adopt deliberately
    corpus.resolve("9f8e7d").delete()
    writeSeedCorpus()
    val adopted = runner("fuzzCodecMinimize", "-PadoptLocalCorpus").build()
    assertEquals("from-local", corpus.resolve("feedface").readText(), "local find not folded into the merge")
    assertTrue(adopted.output.contains("2 newly adopted"), adopted.output)
  }

  @Test
  fun `minimize refuses an empty merge, a missing corpus, and an undeclared one`() {
    writeFixture()
    writeSeedCorpus()

    // an empty merge result must never replace the committed corpus
    File(fixtureDir, "fake-merge-mode.txt").writeText("empty")
    val empty = runner("fuzzCodecMinimize").buildAndFail()
    assertTrue(empty.output.contains("the merge produced an empty corpus — refusing to touch"), empty.output)
    val corpus = File(fixtureDir, "corpus/codec")
    assertEquals("alpha", corpus.resolve("seedA").readText(), "committed corpus touched by a refused merge")
    assertEquals("beta-longer", corpus.resolve("seedB").readText(), "committed corpus touched by a refused merge")

    val undeclared = runner("fuzzPlainMinimize").buildAndFail()
    assertTrue(
      undeclared.output.contains("declares no seedCorpus — nothing to minimize into"),
      undeclared.output
    )

    val missing = runner("fuzzHollowMinimize").buildAndFail()
    assertTrue(
      missing.output.contains("missing or empty — a merge cannot start from nothing"),
      missing.output
    )
  }

  @Test
  fun `fuzz targets honor configurable build-wide slots across projects with cache reuse`() {
    File(fixtureDir, "settings.gradle.kts").writeText(
      """
        $savaBuildPluginManagement

        rootProject.name = "parallel-fuzz-lock-smoke-test"
        include("b")
      """.trimIndent() + "\n"
    )
    fun writeProject(projectDir: File, targets: List<String>) {
      projectDir.mkdirs()
      val projectLabel = if (projectDir == fixtureDir) "root" else projectDir.name
      val registrations = targets.joinToString("\n") { target ->
        """
          fuzz.register("$target") {
            targetClass = "com.example.${target.replaceFirstChar(Char::uppercase)}Fuzz"
            declineSeedCorpus("fixture: execution slots only")
          }
        """.trimIndent()
      }
      val taskWiring = targets.joinToString("\n") { target ->
        val taskName = "fuzz" + target.replaceFirstChar(Char::uppercase)
        """
          tasks.named<JavaExec>("$taskName") {
            mainClass = "com.example.FakeParallelFuzz"
            classpath = sourceSets["main"].output
            jvmArgs = listOf(
              "-DparallelFuzzSlotDir=${fixtureDir.resolve("parallel-fuzz-slots").absolutePath}",
              "-DparallelFuzzName=$projectLabel:$taskName",
              "-DparallelFuzzCapacity=" +
                  providers.gradleProperty("maxParallelFuzzTargets").orElse("1").get(),
            )
          }
        """.trimIndent()
      }
      File(projectDir, "build.gradle.kts").writeText(
        """
          plugins {
            java
            id("software.sava.build.feature.hardening")
          }

          repositories { mavenCentral() }

          hardening {
            $registrations
          }

          $taskWiring
        """.trimIndent() + "\n"
      )
      val source = File(projectDir, "src/main/java/com/example/FakeParallelFuzz.java")
      source.parentFile.mkdirs()
      source.writeText(
        """
          package com.example;

          import java.nio.file.Files;
          import java.nio.file.Path;
          import java.nio.file.StandardOpenOption;

          public final class FakeParallelFuzz {
            public static void main(String[] args) throws Exception {
              Path stateDir = Path.of(System.getProperty("parallelFuzzSlotDir"));
              Path events = stateDir.resolveSibling("parallel-fuzz.events");
              Path overlapSeen = stateDir.resolveSibling("parallel-fuzz-overlap-seen");
              String name = System.getProperty("parallelFuzzName");
              int capacity = Integer.parseInt(System.getProperty("parallelFuzzCapacity"));
              Files.createDirectories(stateDir);
              Path counterLock = stateDir.resolve("counter.lock");
              Path counter = stateDir.resolve("active");
              int activeAfterStart;
              try (var channel = java.nio.channels.FileChannel.open(counterLock,
                  StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                  var ignored = channel.lock()) {
                int active = Files.exists(counter)
                    ? Integer.parseInt(Files.readString(counter).trim()) : 0;
                activeAfterStart = active + 1;
                Files.writeString(counter, Integer.toString(activeAfterStart),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                if (activeAfterStart >= 2) {
                  Files.writeString(overlapSeen, "observed\n",
                      StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                }
              }
              Files.writeString(events, "start " + name + "\n",
                  StandardOpenOption.CREATE, StandardOpenOption.APPEND);
              try {
                if (activeAfterStart > capacity) {
                  throw new IllegalStateException(
                      "fuzz concurrency exceeded " + capacity + ": " + activeAfterStart);
                }
                Thread.sleep(600);
              } finally {
                Files.writeString(events, "end " + name + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                try (var channel = java.nio.channels.FileChannel.open(counterLock,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    var ignored = channel.lock()) {
                  int active = Integer.parseInt(Files.readString(counter).trim());
                  Files.writeString(counter, Integer.toString(active - 1),
                      StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                }
              }
              System.err.println("Done 17 runs in 1 second(s)");
            }
          }
        """.trimIndent() + "\n"
      )
    }
    writeProject(fixtureDir, listOf("alpha", "beta"))
    writeProject(File(fixtureDir, "b"), listOf("gamma"))

    fun runAndAssert(capacity: Int, expectReuse: Boolean) {
      val eventsFile = File(fixtureDir, "parallel-fuzz.events")
      if (eventsFile.exists()) assertTrue(eventsFile.delete(), "could not reset fuzz event log")
      val overlapSeen = File(fixtureDir, "parallel-fuzz-overlap-seen")
      if (overlapSeen.exists()) assertTrue(overlapSeen.delete(), "could not reset overlap marker")
      File(fixtureDir, "parallel-fuzz-slots").deleteRecursively()
      val result = runner(
        ":fuzzAlpha",
        ":fuzzBeta",
        ":b:fuzzGamma",
        "-PmaxParallelFuzzTargets=$capacity",
        "--parallel",
        "--max-workers=4",
      ).build()

      assertFalse(result.output.contains("fuzz concurrency exceeded"), result.output)
      if (expectReuse) assertTrue(result.output.contains("Configuration cache entry reused."), result.output)
      val events = eventsFile.readLines()
      assertEquals(6, events.size, "three fuzz tasks must record complete intervals: $events")
      var active = 0
      var observedMaximum = 0
      events.forEach { event ->
        if (event.startsWith("start ")) {
          active++
          observedMaximum = maxOf(observedMaximum, active)
        } else {
          assertTrue(event.startsWith("end "), events.toString())
          active--
        }
        assertTrue(active in 0..capacity, "configured fuzz capacity $capacity was exceeded: $events")
      }
      assertEquals(0, active, events.toString())
      assertEquals(capacity, observedMaximum, "configured fuzz capacity was not observed: $events")
      assertEquals(capacity > 1, overlapSeen.isFile, "overlap marker disagreed with capacity $capacity")
      assertEquals(
        setOf("root:fuzzAlpha", "root:fuzzBeta", "b:fuzzGamma"),
        events.filter { it.startsWith("start ") }.map { it.removePrefix("start ") }.toSet(),
      )
    }

    runAndAssert(capacity = 1, expectReuse = false)
    runAndAssert(capacity = 2, expectReuse = false)
    runAndAssert(capacity = 2, expectReuse = true)
  }
}
