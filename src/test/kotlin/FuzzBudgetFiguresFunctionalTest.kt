import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** fuzzAll's start line states the planned fuzzing budget; hardeningHelp reports the last receipt's elapsed figures. */
class FuzzBudgetFiguresFunctionalTest : HardeningToolExecFixture() {

  private val receipt get() = File(fixtureDir, ".pitest-history/local-fuzz.tsv")

  private fun writeCampaignFixture(buildTail: String = "") {
    writeFixture(buildTail = buildTail)
    writeSeedCorpus()
    File(fixtureDir, "corpus/hollow").apply { mkdirs() }.resolve("seed").writeText("hollow")
  }

  @Test
  fun `fuzzAll's start line prints the fuzzing budget with the configuration cache off, stored and reused`() {
    // At the base the line ends after the concurrency.
    writeCampaignFixture()
    val args = arrayOf("fuzzAll", "-PmaxFuzzTime=7", "-PmaxParallelFuzzTargets=2")

    listOf(
      runnerWithoutConfigurationCache(*args) to null,
      runner(*args) to "Configuration cache entry stored.",
      runner(*args) to "Configuration cache entry reused.",
    ).forEach { (run, cacheLine) ->
      val output = run.build().output
      cacheLine?.let { assertTrue(output.contains(it), output) }
      assertTrue(
        output.lines().contains(
          "fuzzAll: started 3 target(s) in project ':'; up to 2 concurrently across selected projects; " +
            "fuzzing budget 21s (3 target(s) of 7s each; at least 14s with 2 at once), not a wall-clock ceiling: " +
            "other selected projects, compilation, scheduling and process cleanup add time",
        ),
        output,
      )
    }
  }

  @Test
  fun `hardeningHelp prints the elapsed figures the last receipt holds when it runs`() {
    // At the base hardeningHelp prints no figures.
    writeCampaignFixture()
    val heading = "  Elapsed per target in the last local fuzz receipt, ${receipt.canonicalFile.path}:"

    val stored = runner("hardeningHelp").build().output
    assertTrue(stored.contains("Configuration cache entry stored."), stored)
    assertFalse(stored.contains("last local fuzz receipt"), stored)

    runner("fuzzAll", "-PmaxFuzzTime=1").build()
    val afterCampaign = runner("hardeningHelp").build().output
    assertTrue(afterCampaign.contains("Configuration cache entry reused."), afterCampaign)
    assertTrue(afterCampaign.lines().contains(heading), afterCampaign)
    listOf("fuzzCodec", "fuzzHollow", "fuzzPlain").forEach { task ->
      assertTrue(
        afterCampaign.lines().any { it.matches(Regex("  $task +[0-9]+\\.[0-9]{3}s")) },
        afterCampaign,
      )
    }

    val figures = mapOf("fuzzCodec" to "61005", "fuzzHollow" to "7", "fuzzPlain" to "120000")
    receipt.writeText(receipt.readLines().joinToString("\n", postfix = "\n") { line ->
      val fields = line.split('\t')
      if (fields[0] == "targetObservation") {
        (fields.take(2) + figures.getValue(fields[1]) + fields.drop(3)).joinToString("\t")
      } else {
        line
      }
    })
    listOf(runner("hardeningHelp"), runnerWithoutConfigurationCache("hardeningHelp")).forEach { run ->
      val output = run.build().output
      val lines = output.lines()
      val at = lines.indexOf(heading)
      assertTrue(at >= 0, output)
      val rows = lines.subList(at + 1, at + 4)
      listOf("fuzzCodec" to "61.005s", "fuzzHollow" to "0.007s", "fuzzPlain" to "120.000s")
        .zip(rows).forEach { (expected, row) ->
          assertTrue(row.matches(Regex("  ${expected.first} +${Regex.escape(expected.second)}")), output)
        }
    }
  }

  @Test
  fun `hardeningHelp names a receipt it cannot read and still succeeds`() {
    // At the base hardeningHelp says nothing about the receipt.
    writeCampaignFixture()
    receipt.parentFile.mkdirs()
    val unreadable = "  The last local fuzz receipt, ${receipt.canonicalFile.path}, has no elapsed figures this plugin reads."

    listOf(
      // a receipt from before the targetObservation rows
      "schema\t4\nproject\t:\nmaxFuzzTimeSeconds\t1\nmaxParallelTargets\t1\ntotalExecutions\t101\ntarget\tfuzzCodec\t101\n",
      "schema\t5\nproject\t:\ntargetObservation\tfuzzCodec\tsoon\n",
      "not a receipt\n",
    ).forEach { text ->
      receipt.writeText(text)
      listOf(runner("hardeningHelp"), runnerWithoutConfigurationCache("hardeningHelp")).forEach { run ->
        val output = run.build().output
        assertTrue(output.lines().contains(unreadable), output)
        assertFalse(output.contains("Elapsed per target"), output)
      }
    }

    receipt.delete()
    val output = runner("hardeningHelp").build().output
    assertTrue(output.contains("Configuration cache entry reused."), output)
    assertFalse(output.contains("last local fuzz receipt"), output)
  }

  @Test
  fun `hardeningHelp configures neither fuzzAll nor any fuzz task`() {
    // As at the base.
    writeCampaignFixture(buildTail = """
      tasks.named { it.startsWith("fuzz") }.configureEach { println("configured task " + name) }
    """.trimIndent())

    listOf(runnerWithoutConfigurationCache("hardeningHelp"), runner("hardeningHelp")).forEach { run ->
      val output = run.build().output
      assertFalse(output.contains("configured task "), output)
    }
  }
}
