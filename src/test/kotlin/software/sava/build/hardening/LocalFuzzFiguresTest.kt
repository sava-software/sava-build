package software.sava.build.hardening

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LocalFuzzFiguresTest {

  @TempDir
  lateinit var directory: File

  private fun budget(targets: Int, seconds: Long, parallel: Long) =
    LocalFuzzFigures.startLineBudget(targets, seconds, parallel).substringBefore(", not")

  @Test
  fun `the budget is every target's time, and the figure at full width counts a partial round as a whole one`() {
    assertEquals("fuzzing budget 21s (3 target(s) of 7s each; at least 14s with 2 at once)", budget(3, 7, 2))
    assertEquals("fuzzing budget 80s (4 target(s) of 20s each; at least 40s with 2 at once)", budget(4, 20, 2))
    assertEquals("fuzzing budget 35s (5 target(s) of 7s each; at least 14s with 3 at once)", budget(5, 7, 3))
  }

  @Test
  fun `no more run at once than there are targets, and one at a time has one figure`() {
    assertEquals("fuzzing budget 14s (2 target(s) of 7s each; at least 7s with 2 at once)", budget(2, 7, 4))
    assertEquals("fuzzing budget 21s (3 target(s) of 7s each)", budget(3, 7, 1))
    assertEquals("fuzzing budget 7s (1 target(s) of 7s each)", budget(1, 7, 3))
    assertEquals("fuzzing budget 0s (0 target(s) of 7s each)", budget(0, 7, 3))
  }

  @Test
  fun `elapsed rows come from targetObservation rows in receipt order`() {
    assertEquals(
      listOf("fuzzCodec" to 61005L, "fuzzPlain" to 0L),
      LocalFuzzFigures.elapsedRows(
        "schema\t5\nproject\t:\ntarget\tfuzzCodec\t1\n" +
          "targetObservation\tfuzzCodec\t61005\t/a\t1\tx\t1\ty\n" +
          "targetSource\tfuzzCodec\tz\n" +
          "targetObservation\tfuzzPlain\t0\t/b\t1\tx\t1\ty\n",
      ),
    )
  }

  @Test
  fun `an older schema or a malformed row reads as none, and a campaign with no target as no rows`() {
    listOf(
      "schema\t4\ntargetObservation\tfuzzCodec\t5\n",
      "schema\t6\ntargetObservation\tfuzzCodec\t5\n",
      "schema\t5\ntargetObservation\tfuzzCodec\t-5\n",
      "schema\t5\ntargetObservation\tfuzzCodec\t05\n",
      "schema\t5\ntargetObservation\tfuzzCodec\t99999999999999999999\n",
      "schema\t5\ntargetObservation\tfuzzCodec\n",
      "schema\t5\ntargetObservation\t\t5\n",
      "schema\t5\ntargetObservation\tfuzzCodec\t5\ntargetObservation\tfuzzPlain\tsoon\n",
      "",
    ).forEach { text -> assertNull(LocalFuzzFigures.elapsedRows(text), text) }
    assertEquals(emptyList<Pair<String, Long>>(), LocalFuzzFigures.elapsedRows("schema\t5\nproject\t:\n"))
  }

  @Test
  fun `a missing receipt is no receipt and an unreadable one is named`() {
    assertNull(LocalFuzzFigures.readElapsed(directory.resolve("local-fuzz.tsv")))
    val asDirectory = directory.resolve("local-fuzz.tsv").apply { mkdirs() }
    val read = LocalFuzzFigures.readElapsed(asDirectory)
    assertEquals(asDirectory.path, read?.receiptPath)
    assertNull(read?.millisByTask)
  }

  @Test
  fun `help reports what the receipt holds, whatever is registered now`() {
    val gone = "fuzz" + "Longer".repeat(12) + "2"
    val receipt = LocalFuzzElapsed("/r/local-fuzz.tsv", listOf(gone to 61005L))
    val heading = "  Elapsed per target in the last local fuzz receipt, /r/local-fuzz.tsv:"
    // a target that is registered no longer, longer than every current name, keeps a gap before its figure
    for (registered in listOf(listOf("codec"), emptyList())) {
      val lines = HardeningHelpText.render(emptyList(), registered, receipt).lines()
      assertEquals(listOf(heading, "  $gone  61.005s"), lines.filter { it == heading || gone in it }, registered.toString())
    }
    val unreadable = HardeningHelpText.render(emptyList(), emptyList(), LocalFuzzElapsed("/r/local-fuzz.tsv", null))
    assertTrue(unreadable.lines().contains("  The last local fuzz receipt, /r/local-fuzz.tsv, has no elapsed figures this plugin reads."), unreadable)
    // a campaign that had no target leaves nothing to report
    val noRows = HardeningHelpText.render(emptyList(), emptyList(), LocalFuzzElapsed("/r/local-fuzz.tsv", emptyList()))
    assertEquals(HardeningHelpText.render(emptyList(), emptyList()), noRows)
  }

  @Test
  fun `elapsed milliseconds print as seconds to the millisecond`() {
    assertEquals("0.007s", LocalFuzzFigures.formatMillis(7))
    assertEquals("61.005s", LocalFuzzFigures.formatMillis(61005))
    assertEquals("120.000s", LocalFuzzFigures.formatMillis(120000))
  }
}
