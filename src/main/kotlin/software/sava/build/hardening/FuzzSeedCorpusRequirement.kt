package software.sava.build.hardening

import org.gradle.api.GradleException

/**
 * A corpus is where a fuzz finding lands as a committed seed that 'check' replays, and that
 * holds for every target, so a target without one fails every route that uses the project's
 * fuzz targets. A decline with a reason is the deliberate opt-out (owner's decision,
 * 2026-12-11).
 */
internal object FuzzSeedCorpusRequirement {

  /** Columns as the replay model holds them: an absent decline is "". */
  fun corpusless(names: List<String>, corpusDeclared: List<Boolean>, declines: List<String>): List<String> {
    check(names.size == corpusDeclared.size && names.size == declines.size) {
      "fuzz seed-corpus model columns have different lengths"
    }
    return names.indices
        .filter { !corpusDeclared[it] && declines[it].isBlank() }
        .map { names[it] }
        .sorted()
  }

  fun require(names: List<String>, corpusDeclared: List<Boolean>, declines: List<String>) {
    val missing = corpusless(names, corpusDeclared, declines)
    if (missing.isNotEmpty()) {
      throw GradleException(missing.joinToString("\n", transform = ::message))
    }
  }

  /**
   * Whether [failure] is Gradle refusing to read a task's output before that task has run. Its
   * type for that refusal is internal, so it is matched by name: the public supertype also covers
   * a consumer's own mistakes, which have to surface. A property wraps either in its query failure.
   */
  fun isProducerNotRun(failure: Throwable): Boolean =
      generateSequence(failure) { it.cause }
          .any { it.javaClass.name == "org.gradle.api.internal.provider.ProducerNotCompletedException" }

  fun message(name: String) =
      "fuzz target '$name' declares no seedCorpus: no replay test is generated, so nothing this " +
          "harness finds is re-run by 'check', and 'fuzz${name.replaceFirstChar(Char::uppercase)}Minimize' " +
          "will fail when reached.\n" +
          "  fix: seedCorpus = layout.projectDirectory.dir(\"src/test/resources/fuzz/$name\") " +
          "(a corpus under the test resources resolves hermetically), then commit at least one seed.\n" +
          "  A corpus is where a finding lands, so this holds even where a mutator reaches the format " +
          "from scratch — if it genuinely does not, record why: declineSeedCorpus(\"...\")."
}
