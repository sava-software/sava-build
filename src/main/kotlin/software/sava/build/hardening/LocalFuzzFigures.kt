package software.sava.build.hardening

import java.io.File
import java.io.IOException

internal class LocalFuzzElapsed(
  val receiptPath: String,
  /** Null when the receipt holds no figures this plugin reads. */
  val millisByTask: List<Pair<String, Long>>?,
)

internal object LocalFuzzFigures {
  const val RECEIPT_SCHEMA = 5

  /**
   * The budget is the sum, since each target fuzzes for its whole budget. How many run at once is
   * Gradle's to decide (its configuration cache chapter says when one project's tasks run in
   * parallel), so the figure at the full width is the least the fuzzing can take, and is given
   * as that. A target holds its slot until it ends, so a partial round costs a whole one.
   */
  fun startLineBudget(targets: Int, maxFuzzTimeSeconds: Long, parallelTargets: Long): String {
    require(targets >= 0 && maxFuzzTimeSeconds > 0 && parallelTargets > 0)
    val atOnce = minOf(parallelTargets, targets.toLong())
    val atFullWidth = if (atOnce < 2) "" else
      "; at least ${(targets + atOnce - 1) / atOnce * maxFuzzTimeSeconds}s with $atOnce at once"
    return "fuzzing budget ${targets * maxFuzzTimeSeconds}s " +
      "($targets target(s) of ${maxFuzzTimeSeconds}s each$atFullWidth), not a wall-clock ceiling: " +
      "other selected projects, compilation, scheduling and process cleanup add time"
  }

  fun readElapsed(receipt: File): LocalFuzzElapsed? {
    if (!receipt.exists()) return null
    val text = try {
      receipt.readText()
    } catch (_: IOException) {
      null
    }
    return LocalFuzzElapsed(receipt.path, text?.let(::elapsedRows))
  }

  internal fun elapsedRows(receipt: String): List<Pair<String, Long>>? {
    val lines = receipt.lines()
    if (lines.firstOrNull() != "schema\t$RECEIPT_SCHEMA") return null
    val rows = lines.map { it.split('\t') }.filter { it[0] == "targetObservation" }.map { row ->
      val millis = row.getOrNull(2)?.takeIf { Regex("0|[1-9][0-9]*").matches(it) }?.toLongOrNull()
      val task = row.getOrNull(1)?.takeIf { it.isNotBlank() }
      if (task == null || millis == null) return null
      task to millis
    }
    return rows
  }

  fun formatMillis(millis: Long): String = "${millis / 1000}.${(millis % 1000).toString().padStart(3, '0')}s"
}
