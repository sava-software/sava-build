import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** The end-of-build wall-clock lines for pitest<Suite> and hardeningCertify. */
class HardeningWallClockFunctionalTest : HardeningToolExecFixture() {

  private val header =
    "hardening wall-clock time of each mutation suite and certification that ran in this Gradle invocation:"

  private fun writeTwoSuiteFixture(skipOtherSuite: Boolean = false) {
    // The verify finalizer of a skipped suite would refuse the missing report.
    val skip = if (!skipOtherSuite) "" else """
        listOf("pitestOther", "pitestOtherVerify").forEach { name ->
          tasks.named(name) { onlyIf("fixture: this suite is skipped") { false } }
        }
    """.trimIndent()
    writeFixture(
      buildTail = """
        hardening {
          mutation.register("other") {
            targetClasses = listOf("com.example.*")
            targetTests = "com.example.*Test*"
          }
        }
        tasks.named<JavaExec>("pitestOther") {
          mainClass = "com.example.FakePit"
          classpath = sourceSets["main"].output
        }
      """.trimIndent() + "\n" + skip
    )
  }

  private fun assertBothSuitesTimed(output: String) {
    assertEquals(1, occurrences(output, header), output)
    assertEquals(1, wallClockLines(output, ":pitestEncoding"), output)
    assertEquals(1, wallClockLines(output, ":pitestOther"), output)
  }

  @Test
  fun `each executed suite prints its wall-clock time with the configuration cache off, stored and reused`() {
    writeTwoSuiteFixture()

    val uncached = runnerWithoutConfigurationCache("pitestEncoding", "pitestOther").build()
    assertFalse(uncached.output.contains("Configuration cache entry"), uncached.output)
    assertBothSuitesTimed(uncached.output)

    val stored = runner("pitestEncoding", "pitestOther").build()
    assertTrue(stored.output.contains("Configuration cache entry stored."), stored.output)
    assertBothSuitesTimed(stored.output)

    val reused = runner("pitestEncoding", "pitestOther").build()
    assertTrue(reused.output.contains("Configuration cache entry reused."), reused.output)
    assertBothSuitesTimed(reused.output)
  }

  @Test
  fun `a suite that did not execute prints no time`() {
    writeTwoSuiteFixture(skipOtherSuite = true)

    val skipped = runner("pitestEncoding", "pitestOther").build()
    assertEquals(TaskOutcome.SKIPPED, skipped.task(":pitestOther")?.outcome, skipped.output)
    assertEquals(1, wallClockLines(skipped.output, ":pitestEncoding"), skipped.output)
    assertFalse(skipped.output.contains("  :pitestOther — "), skipped.output)

    // The verify reads the report the run above left; no PIT task is in this graph.
    val verifyOnly = runner("pitestEncodingVerify").build()
    assertNull(verifyOnly.task(":pitestEncoding"), verifyOnly.output)
    assertFalse(verifyOnly.output.contains(header), verifyOnly.output)
  }

  @Test
  fun `a failed suite still prints its time`() {
    writeFixture()
    File(fixtureDir, "fake-pit-mode.txt").writeText("fail")

    val failed = runner("pitestEncoding").buildAndFail()
    assertEquals(TaskOutcome.FAILED, failed.task(":pitestEncoding")?.outcome, failed.output)
    assertEquals(1, occurrences(failed.output, header), failed.output)
    assertEquals(1, wallClockLines(failed.output, ":pitestEncoding", " (failed)"), failed.output)
    assertEquals(0, wallClockLines(failed.output, ":pitestEncoding"), failed.output)
  }

  @Test
  fun `certification prints its span beside its suite and leaves the receipt fields as they were`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")

    val certified = runner("clean", "hardeningCertify").build()
    assertEquals(1, occurrences(certified.output, header), certified.output)
    assertEquals(1, wallClockLines(certified.output, ":pitestEncoding"), certified.output)
    assertEquals(
      1,
      wallClockLines(certified.output, ":hardeningCertify", " since :hardeningCertifyPreflight"),
      certified.output,
    )

    val receipt = File(fixtureDir, ".pitest-history/pitest-certification.tsv").readText()
    val lines = receipt.lines().dropLast(1)
    assertEquals(
      listOf(
        "schema", "project", "session", "mode", "gitState", "gitCommit", "gitTree",
        "gitStatusSha256", "gitProjectDirectory", "pluginSha256", "suiteColumns", "suite",
      ),
      lines.map { it.substringBefore('\t') },
      receipt,
    )
    assertEquals("schema\t8", lines.first(), receipt)
    assertEquals(listOf("suiteColumns") + certificationSuiteColumns, lines[10].split('\t'), receipt)
    assertEquals(1 + certificationSuiteColumns.size, lines[11].split('\t').size, receipt)
  }

  @Test
  fun `a certification refused in its first action prints its span once, marked failed`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    // The suite passes and deletes the sentinel, so hardeningCertify's first action refuses.
    File(fixtureDir, "fake-pit-mode.txt").writeText("delete-certification-sentinel\n")

    val refused = runner("hardeningCertify").buildAndFail()
    assertEquals(TaskOutcome.FAILED, refused.task(":hardeningCertify")?.outcome, refused.output)
    assertEquals(1, wallClockLines(refused.output, ":pitestEncoding"), refused.output)
    assertEquals(
      1,
      wallClockLines(refused.output, ":hardeningCertify", " since :hardeningCertifyPreflight (failed)"),
      refused.output,
    )
    assertEquals(1, occurrences(refused.output, "  :hardeningCertify — "), refused.output)
  }

  @Test
  fun `a certification that a failed suite keeps from running prints no time`() {
    writeFixture()
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
    File(fixtureDir, "fake-pit-mode.txt").writeText("fail")

    val failed = runner("hardeningCertify").buildAndFail()
    assertNull(failed.task(":hardeningCertify"), failed.output)
    assertEquals(1, wallClockLines(failed.output, ":pitestEncoding", " (failed)"), failed.output)
    assertFalse(failed.output.contains("  :hardeningCertify — "), failed.output)
  }
}
