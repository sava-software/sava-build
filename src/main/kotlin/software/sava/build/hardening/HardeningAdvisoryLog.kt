package software.sava.build.hardening

import org.gradle.api.logging.Logging
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The advisories this collects never fail a build by design — load can time out any
 * mutant, a cause can legitimately land after its row — but "advisory" was becoming
 * "invisible": a full gate runs a dozen suites, so a warning from the third one sits
 * several hundred lines above the last line of output, and full certification is the
 * only place these checks run at all (CI runs 'check', which has no mutation suites in
 * it). A reviewer-stop nobody scrolls back to is not a stop.
 *
 * Implemented as a build service closed at the end of the build rather than as a
 * dataflow action, because a service is registered once per build no matter how many
 * projects apply the plugin — the same registration from a project plugin would queue
 * one summary per project.
 */
abstract class HardeningAdvisoryLog : BuildService<BuildServiceParameters.None>, AutoCloseable {

  private data class Advisory(val scope: String, val summary: String)
  private data class Certification(
    val projectPath: String,
    val suiteCount: Int,
    val receiptPath: String,
  )

  private data class WallClock(val taskPath: String, val elapsedNanos: Long, val detail: String)

  private val advisories = ConcurrentLinkedQueue<Advisory>()
  private val certifications = ConcurrentHashMap<String, Certification>()
  private val wallClocks = ConcurrentLinkedQueue<WallClock>()

  /**
   * Records one finding. [scope] identifies the repository, project, suite, or other
   * hardening scope it came from; [summary] is a short noun phrase, not the full
   * advice — the full text has already been logged where the finding was made.
   */
  fun record(scope: String, summary: String) {
    advisories.add(Advisory(scope, summary))
  }

  /** Records a receipt only after its project has published it and cleared its sentinel. */
  fun recordCertification(projectPath: String, suiteCount: Int, receiptPath: String) {
    certifications[projectPath] = Certification(projectPath, suiteCount, receiptPath)
  }

  fun recordWallClock(taskPath: String, elapsedNanos: Long, detail: String = "") {
    wallClocks.add(WallClock(taskPath, elapsedNanos, detail))
  }

  override fun close() {
    val logger = Logging.getLogger(HardeningAdvisoryLog::class.java)
    val found = advisories.toList()
    if (found.isNotEmpty()) {
      val byScope = found.groupBy { it.scope }.toSortedMap()
      logger.warn(
        buildString {
          append(
            "hardening: ${counted(found.size, "advisory finding")} across " +
              "${counted(byScope.size, "scope")} — none failed the build; each is printed in " +
              "full above, next to the scope that found it:"
          )
          byScope.forEach { (scope, entries) ->
            append("\n  $scope: ${entries.joinToString(", ") { it.summary }}")
          }
        }
      )
    }

    val published = certifications.values.sortedBy { it.projectPath }
    if (published.isNotEmpty()) {
      val totalSuites = published.sumOf { it.suiteCount }
      logger.lifecycle(
        buildString {
          append(
            "hardeningCertify: ${counted(published.size, "project-scoped receipt")} published " +
              "by this Gradle invocation; ${counted(totalSuites, "suite")} certified total:"
          )
          published.forEach { certification ->
            append(
              "\n  ${certification.projectPath} — " +
                "${counted(certification.suiteCount, "suite")} — ${certification.receiptPath}"
            )
          }
        }
      )
    }

    // Not an advisory: a time is no finding. Its header does not start "hardening: ", the
    // mark by which a log reader finds the advisory summary.
    val timed = wallClocks.sortedBy { it.taskPath }
    if (timed.isNotEmpty()) {
      logger.lifecycle(
        buildString {
          append(
            "hardening wall-clock time of each mutation suite and certification that ran in this " +
              "Gradle invocation:"
          )
          timed.forEach { append("\n  ${it.taskPath} — ${seconds(it.elapsedNanos)}${it.detail}") }
        }
      )
    }
  }

  // Integer tenths, so no locale can turn the decimal point into a comma.
  private fun seconds(nanos: Long): String {
    val tenths = (nanos.coerceAtLeast(0) + 50_000_000) / 100_000_000
    return "${tenths / 10}.${tenths % 10} s"
  }

  private fun counted(count: Int, singular: String, plural: String = "${singular}s"): String =
    "$count ${if (count == 1) singular else plural}"
}
