package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.JavaExec
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.process.ExecOperations
import software.sava.build.hardening.HardeningExecutionLock
import software.sava.build.hardening.HardeningFuzzSession
import software.sava.build.hardening.MAX_FUZZ_RECEIPT_EXECUTIONS
import software.sava.build.hardening.FuzzCapturedLog
import software.sava.build.hardening.FuzzSeedCorpusRequirement
import software.sava.build.hardening.FuzzSourceIdentity
import software.sava.build.hardening.FuzzTargetObservation
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.Charset
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileVisitResult
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Coverage-guided Jazzer execution with an explicit writable local corpus. */
@UntrackedTask(because = "Fuzzing must execute for the requested wall-clock budget whenever selected")
abstract class FuzzRunTask : JavaExec() {

  @get:Input
  abstract val targetName: Property<String>

  @get:Input
  abstract val targetClass: Property<String>

  @get:Input
  abstract val maxFuzzTimeSeconds: Property<Int>

  @get:Input
  abstract val campaignProjectPath: Property<String>

  @get:Input
  @get:Optional
  abstract val maxLen: Property<Int>

  @get:LocalState
  abstract val localCorpus: DirectoryProperty

  /** Mutable diagnostic output; aggregate evidence continues to come from the live stream. */
  @get:LocalState
  abstract val logDirectory: DirectoryProperty

  /** Root used to express aggregate source identity paths relative to this project. */
  @get:Internal
  abstract val evidenceProjectDirectory: DirectoryProperty

  /** Source inputs bound to one aggregate fuzz observation. */
  @get:Internal
  abstract val evidenceSourceFiles: ConfigurableFileCollection

  /** Generated outputs under here are exempt from the clean-tree source-input refusal. */
  @get:Internal
  abstract val evidenceBuildDirectory: DirectoryProperty

  @get:Inject
  protected abstract val execOperations: ExecOperations

  /** Restores the pre-concise aggregate console without changing standalone target output. */
  @get:Input
  abstract val fullAggregateOutput: Property<Boolean>

  @get:InputDirectory
  @get:Optional
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val seedCorpus: DirectoryProperty

  /**
   * A corpus a task produces can only be taken as declared until that task has run, which it
   * has by the time this one executes. Set for the plugin's targets that record no decline.
   */
  @get:Input
  abstract val seedCorpusRequired: Property<Boolean>

  @get:ServiceReference("hardeningFuzzSession")
  abstract val fuzzSession: Property<HardeningFuzzSession>

  @get:ServiceReference("hardeningFuzzExecutionSlots")
  abstract val executionSlots: Property<HardeningExecutionLock>

  private val commandLineProvider = FuzzRunCommandLineProvider(
    targetClass, maxFuzzTimeSeconds, maxLen, localCorpus, seedCorpus
  )

  /**
   * Not nested: Gradle reads a nested launcher while it builds the task graph, and JavaExec fixes
   * its launcher on the first read, so the hardening plugin's JDK choice for a lowered
   * bytecodeRelease, made once the graph is ready, could not land. Both fuzz tasks are
   * untracked, so the launcher was never an up-to-date input.
   */
  @Internal
  abstract override fun getJavaLauncher(): Property<JavaLauncher>

  /** Tells this task's raw-log attempts from those of a same-named target of another project or build. */
  private val logOwner = "${project.projectDir.absolutePath}\n$path"

  init {
    // Keep the execution guarantee next to the JavaExec type so future registration
    // paths cannot accidentally restore Gradle output reuse.
    outputs.upToDateWhen { false }
    mainClass.convention("com.code_intelligence.jazzer.Jazzer")
    jvmArguments.convention(JAZZER_JVM_ARGUMENTS)
    fullAggregateOutput.convention(false)
    seedCorpusRequired.convention(false)
    argumentProviders.add(commandLineProvider)
  }

  @TaskAction
  override fun exec() {
    val session = fuzzSession.get()
    val projectPath = campaignProjectPath.get()
    val aggregateCampaign = try {
      session.requireRunnable(projectPath)
    } catch (failure: IllegalStateException) {
      throw GradleException(failure.message.orEmpty(), failure)
    }
    try {
      execute(session, projectPath, aggregateCampaign)
    } catch (failure: Throwable) {
      // Gradle skips fuzzAllComplete once a target fails; the campaign keeps this reason
      // for the refused record the session writes when the build ends.
      if (aggregateCampaign) {
        try {
          session.recordFailure(
            projectPath, targetName.get(), failure.message ?: failure::class.java.simpleName)
        } catch (recordFailure: Throwable) {
          failure.addSuppressed(recordFailure)
        }
      }
      throw failure
    }
  }

  private fun execute(
    session: HardeningFuzzSession,
    projectPath: String,
    aggregateCampaign: Boolean,
  ) {
    if (seedCorpusRequired.get() && !seedCorpus.isPresent) {
      throw GradleException(FuzzSeedCorpusRequirement.message(targetName.get()))
    }
    val budget = maxFuzzTimeSeconds.get()
    if (budget <= 0) {
      throw GradleException("fuzz '${targetName.get()}': maxFuzzTime must be positive, was $budget")
    }
    validateMaxLen(targetName.get(), maxLen.orNull)
    FuzzCorpusPaths.prepareRun(
      local = localCorpus.get().asFile,
      seed = seedCorpus.orNull?.asFile,
    )
    val target = targetName.get()
    val logs = prepareFuzzAttemptLogs(
      logDirectory.get().asFile,
      owner = logOwner,
      onUnremovedAttempts = { unremoved ->
        logger.warn(
          "$path: fuzz '$target' could not remove earlier raw-log attempt(s), left in place: " +
            unremoved.joinToString { (attempt, failure) -> "$attempt (${failure.message})" },
        )
      },
    ) { logPath, bytes ->
      logger.warn(
        "$path: fuzz '$target' retained raw log $logPath reached 1 GiB at $bytes bytes; " +
          "retaining the full stream.",
      )
    }
    try {
      executeWithLogs(session, projectPath, aggregateCampaign, budget, target, logs)
    } catch (failure: Throwable) {
      closeSuppressing({ logs.releaseLock() }, failure)
      throw failure
    }
    logs.releaseLock()
  }

  private fun executeWithLogs(
    session: HardeningFuzzSession,
    projectPath: String,
    aggregateCampaign: Boolean,
    budget: Int,
    target: String,
    logs: FuzzAttemptLogs,
  ) {
    val configuredStandardOutput: OutputStream? = getStandardOutput()
    val configuredErrorOutput: OutputStream? = getErrorOutput()
    val originalStandardOutput = configuredStandardOutput ?: System.out
    val originalErrorOutput = configuredErrorOutput ?: System.err
    // A standalone fuzz task keeps JavaExec's raw-console contract. Aggregate
    // campaigns are concise unless their compatibility flag explicitly opts out.
    // Preserve the public JavaExec customization surface: an explicitly configured
    // destination still receives every child byte.
    val commonForwarding = !aggregateCampaign || fullAggregateOutput.get()
    val executionCount = try {
      FuzzExecutionCountCapture(
        standardDelegate = originalStandardOutput,
        errorDelegate = originalErrorOutput,
        retainedStandardOutput = logs.standardSink,
        retainedErrorOutput = logs.errorSink,
        forwardStandard = commonForwarding || configuredStandardOutput != null,
        forwardError = commonForwarding || configuredErrorOutput != null,
        conciseProgress = { line -> logger.lifecycle("$path: $line") },
      )
    } catch (failure: Throwable) {
      listOf(logs.standardSink, logs.errorSink).forEach { output ->
        try {
          output.close()
        } catch (closeFailure: Throwable) {
          failure.addSuppressed(closeFailure)
        }
      }
      throw failure
    }
    if (aggregateCampaign) {
      logger.lifecycle(
        "$path: started fuzz '$target' with a ${budget}s budget; raw logs: " +
          "${logs.standardOutput}, ${logs.errorOutput}",
      )
    }
    standardOutput = executionCount.standardOutput
    errorOutput = executionCount.errorOutput
    var executionFailure: Throwable? = null
    var sourceBefore: FuzzSourceIdentity? = null
    var processStartedAtNanos: Long? = null
    var processFinishedAtNanos: Long? = null
    try {
      if (aggregateCampaign) {
        sourceBefore = FuzzSourceIdentity.capture(
          evidenceProjectDirectory.get().asFile,
          evidenceSourceFiles.files + listOfNotNull(seedCorpus.orNull?.asFile),
          execOperations,
          evidenceBuildDirectory.get().asFile,
        )
      }
      refuseUncheckableOutput("fuzz '$target'", commandLineProvider)
      processStartedAtNanos = System.nanoTime()
      super.exec()
      // A consumer may configure this public JavaExec with ignoreExitValue=true.
      // Campaign completion is stricter than that compatibility knob: a non-zero
      // Jazzer exit is never a completed fuzz observation and must not earn a receipt.
      executionResult.get().assertNormalExitValue()
    } catch (failure: Throwable) {
      executionFailure = failure
    } finally {
      standardOutput = originalStandardOutput
      errorOutput = originalErrorOutput
      try {
        executionCount.close()
      } catch (closeFailure: Throwable) {
        executionFailure = retainPrimaryFailure(executionFailure, closeFailure)
      } finally {
        processFinishedAtNanos = System.nanoTime()
      }
    }
    // Ahead of the exit value: a class the JVM refuses to load makes Jazzer report a
    // finding, which is the loss, not a defect in the target.
    executionCount.instrumentationLossFailure("fuzz '$target'")?.let { loss ->
      executionFailure?.let(loss::addSuppressed)
      if (aggregateCampaign) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
      }
      throw loss
    }
    executionFailure?.let { failure ->
      if (aggregateCampaign) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
      }
      throw failure
    }
    if (aggregateCampaign) {
      val executions = try {
        executionCount.requireUniquePositive(target)
      } catch (failure: Throwable) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
        throw failure
      }
      val sourceAfter = try {
        FuzzSourceIdentity.capture(
          evidenceProjectDirectory.get().asFile,
          evidenceSourceFiles.files + listOfNotNull(seedCorpus.orNull?.asFile),
          execOperations,
          evidenceBuildDirectory.get().asFile,
        )
      } catch (failure: Throwable) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
        throw failure
      }
      val observation = try {
        FuzzSourceIdentity.requireUnchanged(checkNotNull(sourceBefore), sourceAfter)
        val capturedLogs = logs.capturedEvidence()
        val elapsedNanos = checkNotNull(processFinishedAtNanos) -
          checkNotNull(processStartedAtNanos)
        check(elapsedNanos >= 0) { "fuzz '$target': monotonic execution duration was negative" }
        FuzzTargetObservation(
          elapsedMillis = TimeUnit.NANOSECONDS.toMillis(elapsedNanos),
          source = sourceAfter,
          attemptDirectory = logs.attemptDirectory.path,
          standardLog = capturedLogs.standardLog,
          errorLog = capturedLogs.errorLog,
        )
      } catch (failure: Throwable) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
        throw failure
      }
      try {
        session.recordObservation(projectPath, target, executions, observation)
      } catch (failure: Throwable) {
        logger.lifecycle(
          "$path: failed; raw logs: ${logs.standardOutput}, ${logs.errorOutput}",
        )
        throw failure
      }
      logger.lifecycle(
        "$path: completed $executions execution(s); raw logs: " +
          "${observation.standardLog.path} (${observation.standardLog.bytes} bytes), " +
          "${observation.errorLog.path} (${observation.errorLog.bytes} bytes)",
      )
    }
  }
}

/**
 * Staged libFuzzer merge followed by a guarded commit into the checked-in corpus.
 * The task remains [JavaExec], so existing consumer customization keeps working.
 */
@UntrackedTask(because = "Corpus minimization is an explicitly requested source-tree rewrite")
abstract class FuzzMinimizeTask : JavaExec() {

  @get:Input
  abstract val targetName: Property<String>

  @get:Input
  abstract val targetClass: Property<String>

  @get:Input
  @get:Optional
  abstract val maxLen: Property<Int>

  /** Both input and deliberate output; untracked because this task rewrites it. */
  @get:Internal
  abstract val seedCorpus: DirectoryProperty

  @get:LocalState
  abstract val stagingCorpus: DirectoryProperty

  @get:LocalState
  abstract val localCorpus: DirectoryProperty

  @get:Input
  abstract val adoptLocalCorpus: Property<Boolean>

  @get:ServiceReference("hardeningExecutionLock")
  abstract val executionLock: Property<HardeningExecutionLock>

  private val commandLineProvider = FuzzMinimizeCommandLineProvider(
    targetClass, maxLen, stagingCorpus, seedCorpus, localCorpus, adoptLocalCorpus
  )

  /** Not nested, for the reason given at [FuzzRunTask.getJavaLauncher]. */
  @Internal
  abstract override fun getJavaLauncher(): Property<JavaLauncher>

  init {
    // Corpus minimization is an explicit execution request even when its declared
    // inputs are byte-identical to the previous invocation.
    outputs.upToDateWhen { false }
    mainClass.convention("com.code_intelligence.jazzer.Jazzer")
    jvmArguments.convention(JAZZER_JVM_ARGUMENTS)
    adoptLocalCorpus.convention(false)
    argumentProviders.add(commandLineProvider)
  }

  @TaskAction
  override fun exec() {
    val target = targetName.get()
    validateMaxLen(target, maxLen.orNull)
    val corpus = seedCorpus.orNull?.asFile ?: throw GradleException(
      "fuzz target '$target' declares no seedCorpus — nothing to minimize into. " +
        "Commit a seed corpus first (see HARDENING.md 'Fuzzing')."
    )
    val paths = FuzzCorpusPaths.validateForMinimize(
      seed = corpus,
      staging = stagingCorpus.get().asFile,
      local = localCorpus.get().asFile,
    )
    if (!FuzzCorpusPaths.hasFlatRegularFile(paths.seed)) {
      throw GradleException(
        "fuzz target '$target': seed corpus at $corpus is missing or empty — " +
          "a merge cannot start from nothing."
      )
    }

    FuzzCorpusPaths.recreateEmptyStaging(paths)
    val configuredStandardOutput: OutputStream? = getStandardOutput()
    val configuredErrorOutput: OutputStream? = getErrorOutput()
    val originalStandardOutput = configuredStandardOutput ?: System.out
    val originalErrorOutput = configuredErrorOutput ?: System.err
    val capture = FuzzExecutionCountCapture(
      originalStandardOutput,
      originalErrorOutput,
      collectCounts = false,
      shareOneCapture = configuredStandardOutput != null &&
        configuredStandardOutput === configuredErrorOutput,
      closeStandardDelegate = configuredStandardOutput != null,
      closeErrorDelegate = configuredErrorOutput != null,
    )
    standardOutput = capture.standardOutput
    errorOutput = capture.errorOutput
    var mergeFailure: Throwable? = null
    try {
      refuseUncheckableOutput("fuzz '$target' minimize", commandLineProvider)
      super.exec()
    } catch (failure: Throwable) {
      mergeFailure = failure
    } finally {
      standardOutput = originalStandardOutput
      errorOutput = originalErrorOutput
      try {
        capture.close()
      } catch (closeFailure: Throwable) {
        mergeFailure = retainPrimaryFailure(mergeFailure, closeFailure)
      }
    }
    // A merge that loses classes still exits 0, and it can drop the seeds whose coverage
    // it no longer sees; ahead of the exit value for the same reason as the fuzz run.
    capture.instrumentationLossFailure(
      "fuzz '$target' minimize",
      " The seed corpus at $corpus was not changed; staging output: ${paths.staging}.",
    )?.let { loss ->
      mergeFailure?.let(loss::addSuppressed)
      throw loss
    }
    mergeFailure?.let { throw it }
    // Never let JavaExec's mutable ignoreExitValue setting turn a failed merge into
    // permission to commit its partial staging directory into the source tree.
    executionResult.get().assertNormalExitValue()

    val stats = try {
      FuzzCorpusCommit.commit(paths.staging.toFile(), paths.seed.toFile())
    } catch (failure: Exception) {
      throw GradleException(
        "fuzz '$target': ${failure.message} Staging output: ${paths.staging}; " +
          "the corpus commit did not complete cleanly. The cause states whether it was " +
          "refused, rolled back, or retained an explicitly named recovery backup.",
        failure,
      )
    }
    logger.lifecycle(
      "fuzz '$target': corpus minimized ${stats.beforeFiles} -> ${stats.afterFiles} file(s) " +
        "(${stats.beforeBytes} -> ${stats.afterBytes} bytes) at $corpus — " +
        "${stats.adoptedFiles} newly adopted, ${stats.removedFiles} redundant removed, " +
        "surviving seeds keep their names. Review the diff before committing: a removed " +
        "seed whose purpose no test pins is lost silently."
    )
  }
}

/**
 * Live parser for libFuzzer's canonical successful terminal line:
 * `Done N runs in S second(s)`. Each child stream is retained byte-for-byte and
 * buffered only until its next newline. Standalone tasks forward the raw stream;
 * aggregate tasks can instead surface only concise native progress. The evidence is
 * always the count parsed live into the invocation-local build service, never a
 * mutable output file.
 */
internal class FuzzExecutionCountCapture(
  standardDelegate: OutputStream,
  errorDelegate: OutputStream,
  retainedStandardOutput: OutputStream? = null,
  retainedErrorOutput: OutputStream? = null,
  forwardAll: Boolean = true,
  forwardStandard: Boolean = forwardAll,
  forwardError: Boolean = forwardAll,
  conciseProgress: (String) -> Unit = {},
  maxLostClassNames: Int = MAX_LOST_CLASS_NAMES,
  collectCounts: Boolean = true,
  shareOneCapture: Boolean = false,
  closeStandardDelegate: Boolean = false,
  closeErrorDelegate: Boolean = false,
) {
  private val observations = FuzzExecutionCountObservations()
  private val observe: (String) -> Unit = if (collectCounts) observations::observe else { _ -> }
  private val instrumentationLoss = FuzzInstrumentationLoss(maxLostClassNames)
  private val standardCapture = FuzzLineCaptureOutputStream(
    standardDelegate,
    retainedStandardOutput,
    forwardStandard,
    observe,
    conciseProgress,
    FuzzInstrumentationLossScanner(instrumentationLoss),
    closeStandardDelegate,
  )
  private val errorCapture = FuzzLineCaptureOutputStream(
    errorDelegate,
    retainedErrorOutput,
    forwardError,
    observe,
    conciseProgress,
    FuzzInstrumentationLossScanner(instrumentationLoss),
    closeErrorDelegate,
  )

  init {
    require(!shareOneCapture || standardDelegate === errorDelegate) {
      "one capture stands in for one delegate only"
    }
  }

  // Gradle reads both of the child's streams through one pipe and one thread when it is given
  // one object for both, as it was when a minimize consumer set one stream for both.
  private val captures =
    if (shareOneCapture) listOf(standardCapture) else listOf(standardCapture, errorCapture)

  val standardOutput: OutputStream = standardCapture
  val errorOutput: OutputStream = captures.last()

  fun close() {
    var failure: Throwable? = null
    captures.forEach { capture ->
      try {
        capture.finishAndCloseRetained()
      } catch (next: Throwable) {
        failure = retainPrimaryFailure(failure, next)
      }
    }
    failure?.let { throw it }
  }

  fun requireUniquePositive(target: String): Long = observations.requireUniquePositive(target)

  fun instrumentationLossFailure(subject: String, suffix: String = ""): GradleException? =
    instrumentationLoss.failure(subject, suffix)
}

private const val MAX_LOST_CLASS_NAMES = 1000
private const val MAX_LOST_CLASS_NAME_BYTES = 1024

/**
 * Jazzer logs a class it cannot instrument and runs it anyway, exiting 0, so such a run
 * fuzzes that class blind (Jazzer 0.30.0 on Java 27 class files: ASM reads up to major 70).
 * A loss counts from its marker alone; the class names and class-file versions only explain it.
 */
private class FuzzInstrumentationLoss(private val maxNames: Int) {
  private var detected = false
  private var unnamed = false
  private val names = LinkedHashSet<String>()
  private var namesOverflowed = false
  private val majors = sortedSetOf<Int>()

  @Synchronized
  fun detect() {
    detected = true
  }

  @Synchronized
  fun name(name: String) {
    if (name.isEmpty()) {
      unnamed = true
    } else if (name !in names) {
      if (names.size < maxNames) names += name else namesOverflowed = true
    }
  }

  @Synchronized
  fun major(major: Int) {
    if (major in CLASS_FILE_MAJORS) majors += major
  }

  @Synchronized
  fun failure(subject: String, suffix: String): GradleException? {
    if (!detected) return null
    val count = when {
      namesOverflowed -> "more than ${names.size}"
      unnamed -> "at least ${maxOf(names.size, 1)}"
      else -> names.size.toString()
    }
    val shown = names.take(SHOWN_NAMES)
    val rest = when {
      namesOverflowed -> ", and more"
      names.size > shown.size -> ", and ${names.size - shown.size} more"
      else -> ""
    }
    val unnamedNote = if (unnamed) {
      if (names.isEmpty()) "name not printed" else ", and one whose name was not printed"
    } else {
      ""
    }
    val versions = if (majors.isEmpty()) {
      "Jazzer printed no class-file version for them (see the raw log)"
    } else {
      "Jazzer reported class-file major version(s) ${majors.joinToString(", ")} " +
        "(Java ${majors.joinToString(", ") { (it - 44).toString() }}), newer than it reads"
    }
    return GradleException(
      "$subject: Jazzer could not instrument $count class(es) " +
        "(${shown.joinToString(", ")}$rest$unnamedNote), so this run fuzzed them blind; $versions. " +
        "Classes on the fuzz class path get their class-file version from their compilation " +
        "(hardening.bytecodeRelease for this project's), and the JDK's own classes from the JVM, " +
        "which is a JDK of hardening.bytecodeRelease when that release is 23 or later and below " +
        "the toolchain's language version, unless the fuzz task sets its own JVM or the build " +
        "reads or locks its launcher during configuration.$suffix",
    )
  }

  private companion object {
    const val SHOWN_NAMES = 5
    val CLASS_FILE_MAJORS = 45..0xFFFF
  }
}

private val LOSS_WARNING_BODIES = listOf(
  "Failed to instrument ",
  "Error retransforming class ",
  "Failed to load bytecode of class ",
)

/**
 * Finds Jazzer's loss markers in one child stream's raw bytes, so neither the line parser's
 * bound nor a write boundary can hide one. It keeps a match position per marker and at most
 * one bounded name or version in progress, whatever the stream's size or line lengths.
 * The markers leave out Jazzer's "WARN: " prefix: Jazzer 0.30.0 prints the prefix and the warning
 * in separate writes, so a target's own output can land between them, while each warning body
 * arrives with its class name in one write.
 */
private class FuzzInstrumentationLossScanner(private val loss: FuzzInstrumentationLoss) {
  private val matched = IntArray(MARKERS.size)
  private var capturing: Marker.Kind? = null
  private val captured = ByteArray(MAX_LOST_CLASS_NAME_BYTES)
  private var capturedLength = 0
  private var capturedCut = false

  fun accept(bytes: ByteArray, offset: Int, length: Int) {
    for (index in offset until offset + length) accept(bytes[index])
  }

  fun accept(value: Byte) {
    capturing?.let { kind -> capture(kind, value) }
    MARKERS.forEachIndexed { index, marker ->
      val next = marker.advance(matched[index], value)
      if (next == marker.bytes.size) {
        matched[index] = marker.restart
        endCapture()
        if (marker.kind == Marker.Kind.NAME) loss.detect()
        capturing = marker.kind
      } else {
        matched[index] = next
      }
    }
  }

  fun finish() {
    endCapture()
  }

  private fun capture(kind: Marker.Kind, value: Byte) {
    val ends = when (kind) {
      Marker.Kind.NAME -> value.toInt().toChar() in NAME_TERMINATORS
      Marker.Kind.MAJOR -> value !in '0'.code.toByte()..'9'.code.toByte()
    }
    if (ends) {
      endCapture()
    } else if (capturedLength < captured.size) {
      captured[capturedLength++] = value
    } else {
      capturedCut = true
    }
  }

  private fun endCapture() {
    when (capturing ?: return) {
      Marker.Kind.NAME -> {
        val raw = String(captured, 0, capturedLength, Charsets.UTF_8)
        val name = raw.trimEnd(':').replace('/', '.').ifEmpty { raw }
        loss.name(if (capturedCut) "$name..." else name)
      }
      Marker.Kind.MAJOR -> if (!capturedCut && capturedLength in 1..9) {
        loss.major(String(captured, 0, capturedLength, Charsets.US_ASCII).toInt())
      }
    }
    capturing = null
    capturedLength = 0
    capturedCut = false
  }

  private class Marker(text: String, val kind: Kind) {
    enum class Kind { NAME, MAJOR }

    val bytes = text.toByteArray(Charsets.US_ASCII)
    private val fallback = IntArray(bytes.size)

    init {
      var length = 0
      for (index in 1 until bytes.size) {
        while (length > 0 && bytes[index] != bytes[length]) length = fallback[length - 1]
        if (bytes[index] == bytes[length]) length++
        fallback[index] = length
      }
    }

    val restart: Int = fallback.last()

    fun advance(matched: Int, value: Byte): Int {
      var length = matched
      while (length > 0 && bytes[length] != value) length = fallback[length - 1]
      return if (bytes[length] == value) length + 1 else 0
    }
  }

  private companion object {
    val MARKERS = LOSS_WARNING_BODIES.map { Marker(it, Marker.Kind.NAME) } +
      Marker("Unsupported class file major version ", Marker.Kind.MAJOR)
    const val NAME_TERMINATORS = " \t\n\u000B\u000C\r"
  }
}

private class FuzzExecutionCountObservations {
  private val terminalCounts = mutableListOf<Long?>()

  @Synchronized
  fun observe(line: String) {
    val match = TERMINAL_COUNT.matchEntire(line.removeSuffix("\r")) ?: return
    terminalCounts += match.groupValues[1].toLongOrNull()
  }

  @Synchronized
  fun requireUniquePositive(target: String): Long {
    if (terminalCounts.isEmpty()) {
      throw GradleException(
        "fuzz '$target': successful Jazzer execution emitted no terminal " +
          "'Done N runs in S second(s)' count — refusing campaign receipt",
      )
    }
    if (terminalCounts.size != 1) {
      throw GradleException(
        "fuzz '$target': successful Jazzer execution emitted ${terminalCounts.size} terminal " +
          "run counts — refusing ambiguous campaign receipt",
      )
    }
    val count = terminalCounts.single() ?: throw GradleException(
      "fuzz '$target': terminal Jazzer execution count exceeds a signed 64-bit integer",
    )
    if (count <= 0) {
      throw GradleException(
        "fuzz '$target': terminal Jazzer execution count must be positive, was $count",
      )
    }
    if (count > MAX_FUZZ_RECEIPT_EXECUTIONS) {
      throw GradleException(
        "fuzz '$target': terminal Jazzer execution count $count exceeds JSON's " +
          "exact-integer boundary $MAX_FUZZ_RECEIPT_EXECUTIONS",
      )
    }
    return count
  }

  private companion object {
    val TERMINAL_COUNT = Regex("Done ([0-9]+) runs in [0-9]+ second\\(s\\)")
  }
}

private class FuzzLineCaptureOutputStream(
  private val delegate: OutputStream,
  private val retained: OutputStream?,
  private val forwardAll: Boolean,
  private val observe: (String) -> Unit,
  private val conciseProgress: (String) -> Unit,
  private val lossScanner: FuzzInstrumentationLossScanner,
  private val closeDelegate: Boolean = false,
) : OutputStream() {
  private val line = ByteArrayOutputStream()
  private var overflow = false
  private var retainedFailed = false
  private var delegateFailed = false
  private var scanFailed = false
  private var processingFailed = false
  private var inputFinished = false
  private var retainedClosed = false
  private var delegateFlushed = false
  private var delegateClosed = false
  private var failure: Throwable? = null

  @Synchronized
  override fun write(value: Int) {
    scan { lossScanner.accept(value.toByte()) }
    writeRetained { it.write(value) }
    writeDelegate { it.write(value) }
    process { accept(value) }
  }

  @Synchronized
  override fun write(bytes: ByteArray, offset: Int, length: Int) {
    checkRange(bytes.size, offset, length)
    // ahead of the sinks: a consumer's stream may rewrite the array it is handed
    scan { lossScanner.accept(bytes, offset, length) }
    writeRetained { it.write(bytes, offset, length) }
    writeDelegate { it.write(bytes, offset, length) }
    process {
      for (index in offset until offset + length) accept(bytes[index].toInt() and 0xff)
    }
  }

  @Synchronized
  override fun flush() {
    writeRetained(OutputStream::flush)
    writeDelegate(OutputStream::flush)
  }

  /**
   * Gradle closes this stream on its background pipe-draining thread and swallows any
   * throwable. Never throw there: remember every sink/parser failure, stop retrying the
   * broken sink, and let [finishAndCloseRetained] report it on the task thread.
   */
  @Synchronized
  override fun close() {
    // Gradle calls close from its background pipe-draining threads and discards any
    // failure. It may safely finish parsing there, but retained evidence must remain
    // open until the task thread gathers every failure and performs the final close.
    finishInputWithoutThrowing()
    // Gradle closed a stream it was given when the child's output ended, and logged a failure to
    // close it without failing the task; a minimize consumer's stream was given to Gradle
    // directly before this capture stood in for it.
    if (closeDelegate && !delegateClosed) {
      delegateClosed = true
      delegate.close()
    }
  }

  @Synchronized
  fun finishAndCloseRetained() {
    finishInputWithoutThrowing()
    if (!retainedClosed && retained != null) {
      retainedClosed = true
      try {
        retained.close()
      } catch (next: Throwable) {
        remember(next)
      }
    }
    if (!delegateFlushed && forwardAll && !delegateClosed) {
      delegateFlushed = true
      try {
        // The delegate belongs to JavaExec's caller. The pre-retention wrapper never
        // closes it, and Gradle's output customization surface does not transfer
        // ownership to this task; flushing preserves compatibility for streams reused
        // by later tasks or build logic.
        delegate.flush()
      } catch (next: Throwable) {
        remember(next)
      }
    }
    failure?.let { throw it }
  }

  private fun finishInputWithoutThrowing() {
    if (inputFinished) return
    scan { lossScanner.finish() }
    try {
      flushBufferedLine()
    } catch (next: Throwable) {
      processingFailed = true
      remember(next)
    }
    inputFinished = true
  }

  private inline fun writeRetained(write: (OutputStream) -> Unit) {
    val output = retained ?: return
    if (retainedFailed || inputFinished) return
    try {
      write(output)
    } catch (next: Throwable) {
      retainedFailed = true
      remember(next)
    }
  }

  private inline fun writeDelegate(write: (OutputStream) -> Unit) {
    if (!forwardAll || delegateFailed || inputFinished) return
    try {
      write(delegate)
    } catch (next: Throwable) {
      delegateFailed = true
      remember(next)
    }
  }

  private inline fun scan(block: () -> Unit) {
    if (scanFailed || inputFinished) return
    try {
      block()
    } catch (next: Throwable) {
      scanFailed = true
      remember(next)
    }
  }

  private inline fun process(block: () -> Unit) {
    if (processingFailed || inputFinished) return
    try {
      block()
    } catch (next: Throwable) {
      processingFailed = true
      remember(next)
    }
  }

  private fun remember(next: Throwable) {
    if (failure === next) return
    failure = retainPrimaryFailure(failure, next)
  }

  private fun checkRange(size: Int, offset: Int, length: Int) {
    if (offset < 0 || length < 0 || offset > size - length) {
      throw IndexOutOfBoundsException("size=$size, offset=$offset, length=$length")
    }
  }

  private fun accept(value: Int) {
    if (value == '\n'.code) {
      flushBufferedLine()
    } else if (!overflow) {
      if (line.size() < MAX_CAPTURED_LINE_BYTES) line.write(value) else overflow = true
    }
  }

  private fun flushBufferedLine() {
    if (line.size() > 0 && !overflow) {
      val text = line.toString(Charsets.UTF_8).removeSuffix("\r")
      observe(text)
      if (!forwardAll && CONCISE_PROGRESS.matches(text)) conciseProgress(text)
    }
    line.reset()
    overflow = false
  }

  private companion object {
    const val MAX_CAPTURED_LINE_BYTES = 4096
    val CONCISE_PROGRESS = Regex("#[0-9]+\\s+(?:INITED|pulse|DONE)\\b.*")
  }
}

internal data class FuzzCapturedLogs(
  val standardLog: FuzzCapturedLog,
  val errorLog: FuzzCapturedLog,
)

internal class FuzzLogEvidenceOutputStream(
  private val path: String,
  private val sink: OutputStream,
  private val largeLogThresholdBytes: Long = FUZZ_LARGE_LOG_ADVISORY_BYTES,
  private val onLargeLog: (String, Long) -> Unit = { _, _ -> },
) : OutputStream() {
  private val digest = MessageDigest.getInstance("SHA-256")
  private var bytesWritten = 0L
  private var largeLogAdvised = false
  private var closed = false
  private var failure: Throwable? = null
  private var captured: FuzzCapturedLog? = null

  init {
    require(largeLogThresholdBytes > 0) { "large log threshold must be positive" }
  }

  @Synchronized
  override fun write(value: Int) {
    writeSuccessfully {
      sink.write(value)
      digest.update(value.toByte())
      bytesWritten = Math.addExact(bytesWritten, 1L)
    }
  }

  @Synchronized
  override fun write(bytes: ByteArray, offset: Int, length: Int) {
    if (offset < 0 || length < 0 || offset > bytes.size - length) {
      throw IndexOutOfBoundsException("size=${bytes.size}, offset=$offset, length=$length")
    }
    if (length == 0) return
    writeSuccessfully {
      // A throwing write may have emitted an unknown prefix. Do not advance either
      // counter or digest in that case; the remembered failure refuses the evidence.
      sink.write(bytes, offset, length)
      digest.update(bytes, offset, length)
      bytesWritten = Math.addExact(bytesWritten, length.toLong())
    }
  }

  @Synchronized
  override fun flush() {
    ensureWritable()
    try {
      sink.flush()
    } catch (next: Throwable) {
      remember(next)
      throw next
    }
  }

  @Synchronized
  override fun close() {
    if (closed) return
    closed = true
    try {
      sink.close()
    } catch (next: Throwable) {
      remember(next)
    }
    if (failure == null) {
      captured = FuzzCapturedLog(path, bytesWritten, digest.digest().toHex())
    }
    failure?.let { throw it }
  }

  /** Available only after the task thread has successfully closed this retained stream. */
  @Synchronized
  fun capturedLog(): FuzzCapturedLog {
    check(closed) { "fuzz log evidence for $path was requested before close" }
    failure?.let { throw IllegalStateException("fuzz log evidence for $path is incomplete", it) }
    return checkNotNull(captured) { "fuzz log evidence for $path was not finalized" }
  }

  @Synchronized
  fun bytesWritten(): Long = bytesWritten

  private inline fun writeSuccessfully(write: () -> Unit) {
    ensureWritable()
    try {
      write()
      if (!largeLogAdvised && bytesWritten >= largeLogThresholdBytes) {
        largeLogAdvised = true
        onLargeLog(path, bytesWritten)
      }
    } catch (next: Throwable) {
      remember(next)
      throw next
    }
  }

  private fun ensureWritable() {
    check(!closed) { "fuzz log evidence stream for $path is already closed" }
    failure?.let { throw IllegalStateException("fuzz log evidence stream for $path failed", it) }
  }

  private fun remember(next: Throwable) {
    failure = retainPrimaryFailure(failure, next)
  }
}

internal class FuzzAttemptLogs(
  val attemptDirectory: File,
  val standardOutput: File,
  val errorOutput: File,
  val standardSink: FuzzLogEvidenceOutputStream,
  val errorSink: FuzzLogEvidenceOutputStream,
  private val lockChannel: FileChannel,
) {
  fun capturedEvidence(): FuzzCapturedLogs = FuzzCapturedLogs(
    standardLog = standardSink.capturedLog(),
    errorLog = errorSink.capturedLog(),
  )

  fun releaseLock() {
    lockChannel.close()
  }
}

internal fun prepareFuzzAttemptLogs(
  rawDirectory: File,
  owner: String,
  onUnremovedAttempts: (List<Pair<Path, Exception>>) -> Unit = {},
  onLargeLog: (String, Long) -> Unit = { _, _ -> },
): FuzzAttemptLogs {
  val targetDirectory = rawDirectory.toPath().toAbsolutePath().normalize()
  Files.createDirectories(targetDirectory)
  // Before this run's own attempt exists: probing a lock file this JVM holds and closing
  // the probe would drop the process's fcntl lock on it. That is also why the sweep opens
  // the lock of no other owner's attempt: that owner may be running in this JVM.
  removeEarlierFuzzAttempts(targetDirectory, owner)
    .takeIf { it.isNotEmpty() }?.let(onUnremovedAttempts)
  val (attemptDirectory, lockChannel) = createLockedFuzzAttempt(targetDirectory, owner)
  val standardPath = attemptDirectory.resolve(FUZZ_STANDARD_OUTPUT_LOG)
  val errorPath = attemptDirectory.resolve(FUZZ_ERROR_OUTPUT_LOG)
  val standardSink = try {
    FuzzLogEvidenceOutputStream(
      standardPath.toString(),
      Files.newOutputStream(
        standardPath,
        StandardOpenOption.CREATE_NEW,
        StandardOpenOption.WRITE,
        LinkOption.NOFOLLOW_LINKS,
      ),
      onLargeLog = onLargeLog,
    )
  } catch (failure: Throwable) {
    closeSuppressing(lockChannel, failure)
    throw failure
  }
  val errorSink = try {
    FuzzLogEvidenceOutputStream(
      errorPath.toString(),
      Files.newOutputStream(
        errorPath,
        StandardOpenOption.CREATE_NEW,
        StandardOpenOption.WRITE,
        LinkOption.NOFOLLOW_LINKS,
      ),
      onLargeLog = onLargeLog,
    )
  } catch (failure: Throwable) {
    closeSuppressing(standardSink, failure)
    closeSuppressing(lockChannel, failure)
    throw failure
  }
  return FuzzAttemptLogs(
    attemptDirectory = attemptDirectory.toFile(),
    standardOutput = standardPath.toFile(),
    errorOutput = errorPath.toFile(),
    standardSink = standardSink,
    errorSink = errorSink,
    lockChannel = lockChannel,
  )
}

private fun closeSuppressing(closeable: AutoCloseable, failure: Throwable) {
  try {
    closeable.close()
  } catch (closeFailure: Throwable) {
    failure.addSuppressed(closeFailure)
  }
}

private fun createLockedFuzzAttempt(targetDirectory: Path, owner: String): Pair<Path, FileChannel> {
  val attempt = Files.createTempDirectory(targetDirectory, FUZZ_ATTEMPT_PREFIX)
  val lockChannel = FileChannel.open(
    attempt.resolve(FUZZ_ATTEMPT_LOCK),
    StandardOpenOption.CREATE_NEW,
    StandardOpenOption.WRITE,
    LinkOption.NOFOLLOW_LINKS,
  )
  try {
    // Without its lock an attempt gets no record, so no sweep ever removes it: a filesystem
    // that refuses locks runs as before the lock existed.
    val locked = try {
      lockChannel.tryLock() != null
    } catch (_: IOException) {
      false
    }
    if (!locked) return attempt to lockChannel
    // The record comes last, so a sweep that finds it finds the lock already held.
    val pending = attempt.resolve(FUZZ_ATTEMPT_OWNER_PENDING)
    Files.write(
      pending,
      fuzzAttemptOwnerRecord(owner, attempt),
      StandardOpenOption.CREATE_NEW,
      StandardOpenOption.WRITE,
      LinkOption.NOFOLLOW_LINKS,
    )
    Files.move(pending, attempt.resolve(FUZZ_ATTEMPT_OWNER), StandardCopyOption.ATOMIC_MOVE)
    return attempt to lockChannel
  } catch (failure: Throwable) {
    closeSuppressing(lockChannel, failure)
    throw failure
  }
}

/** Names the attempt by its path, so a copy or a renamed attempt matches no run's record. */
private fun fuzzAttemptOwnerRecord(owner: String, attempt: Path): ByteArray =
  "$owner\n${attempt.toAbsolutePath().normalize()}".toByteArray(Charsets.UTF_8)

/** Removes the attempts a run of [owner] wrote and no longer holds, and nothing else. */
internal fun removeEarlierFuzzAttempts(targetDirectory: Path, owner: String): List<Pair<Path, Exception>> {
  val candidates = try {
    Files.newDirectoryStream(targetDirectory, "$FUZZ_ATTEMPT_PREFIX*").use { it.toList() }
  } catch (failure: Exception) {
    return listOf(targetDirectory to failure)
  }
  val unremoved = mutableListOf<Pair<Path, Exception>>()
  candidates
    .filter { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) }
    .forEach { attempt ->
      try {
        removeFuzzAttemptIfOwn(attempt, owner)
      } catch (failure: Exception) {
        unremoved += attempt to failure
      }
    }
  return unremoved
}

/** Deletes the files the task wrote; what else the directory holds stays, with the directory. */
private fun removeFuzzAttemptIfOwn(attempt: Path, owner: String) {
  if (!hasFuzzAttemptOwnerRecord(attempt, fuzzAttemptOwnerRecord(owner, attempt))) return
  val lock = attempt.resolve(FUZZ_ATTEMPT_LOCK)
  if (!Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS)) return
  val lockChannel = try {
    FileChannel.open(lock, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
  } catch (_: NoSuchFileException) {
    return
  }
  lockChannel.use { channel ->
    val held = try {
      channel.tryLock() == null
    } catch (_: OverlappingFileLockException) {
      true
    } catch (_: IOException) {
      true
    }
    if (held) return
    // The logs go first, so an attempt this leaves half removed still has its record and lock.
    FUZZ_ATTEMPT_FILES.map(attempt::resolve)
      .filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
      .forEach(Files::deleteIfExists)
  }
  try {
    Files.deleteIfExists(attempt)
  } catch (_: DirectoryNotEmptyException) {
  }
}

private fun hasFuzzAttemptOwnerRecord(attempt: Path, expected: ByteArray): Boolean {
  val record = attempt.resolve(FUZZ_ATTEMPT_OWNER)
  if (!Files.isRegularFile(record, LinkOption.NOFOLLOW_LINKS)) return false
  val buffer = ByteBuffer.allocate(expected.size + 1)
  try {
    Files.newByteChannel(record, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
      while (buffer.hasRemaining() && channel.read(buffer) >= 0) Unit
    }
  } catch (_: IOException) {
    return false
  }
  return buffer.position() == expected.size && buffer.array().copyOf(expected.size).contentEquals(expected)
}

private const val FUZZ_ATTEMPT_PREFIX = "attempt-"
internal const val FUZZ_ATTEMPT_LOCK = "attempt.lock"
internal const val FUZZ_ATTEMPT_OWNER = "attempt.owner"
private const val FUZZ_ATTEMPT_OWNER_PENDING = "attempt.owner.pending"
private val FUZZ_ATTEMPT_FILES =
  listOf(FUZZ_STANDARD_OUTPUT_LOG, FUZZ_ERROR_OUTPUT_LOG, FUZZ_ATTEMPT_OWNER, FUZZ_ATTEMPT_LOCK)
private const val FUZZ_STANDARD_OUTPUT_LOG = "jazzer.stdout.log"
private const val FUZZ_ERROR_OUTPUT_LOG = "jazzer.stderr.log"
internal const val FUZZ_LARGE_LOG_ADVISORY_BYTES = 1L shl 30

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

internal data class FuzzCorpusCommitStats(
  val beforeFiles: Int,
  val afterFiles: Int,
  val beforeBytes: Long,
  val afterBytes: Long,
  val adoptedFiles: Int,
  val removedFiles: Int,
)

internal data class ValidatedFuzzCorpusPaths(
  val seed: Path,
  val staging: Path,
  val local: Path,
)

/**
 * Path validation and checked deletion for the writable parts of a fuzz merge.
 *
 * Validation happens before the old staging directory is removed. In particular, a
 * spelling alias, parent/child overlap, or symbolic link cannot turn staging cleanup
 * into a deletion under the seed or local corpus.
 */
internal object FuzzCorpusPaths {
  fun prepareRun(local: File, seed: File?) {
    rejectSelectedPathSymlinks(listOfNotNull(local.toPath(), seed?.toPath()))
    val resolvedLocal = resolveWithoutSymbolicLinks(local.toPath())
    val resolvedSeed = seed?.let { resolveWithoutSymbolicLinks(it.toPath()) }
    if (resolvedSeed != null) {
      require(
        !resolvedLocal.startsWith(resolvedSeed) && !resolvedSeed.startsWith(resolvedLocal)
      ) {
        "writable local and committed seed corpus directories must not overlap: " +
          "$resolvedLocal, $resolvedSeed"
      }
      if (Files.exists(resolvedLocal, NO_FOLLOW) && Files.exists(resolvedSeed, NO_FOLLOW)) {
        require(!Files.isSameFile(resolvedLocal, resolvedSeed)) {
          "writable local and committed seed corpus directories resolve to the same location: " +
            resolvedLocal
        }
      }
      rejectSymbolicLinkEntries("seed", resolvedSeed)
    }
    rejectSymbolicLinkEntries("local", resolvedLocal)
    Files.createDirectories(resolvedLocal)
    check(Files.isDirectory(resolvedLocal, NO_FOLLOW) && !Files.isSymbolicLink(resolvedLocal)) {
      "failed to create an ordinary writable local corpus at $resolvedLocal"
    }
  }

  fun validateForMinimize(seed: File, staging: File, local: File): ValidatedFuzzCorpusPaths {
    rejectSelectedPathSymlinks(listOf(seed.toPath(), staging.toPath(), local.toPath()))
    val named = listOf(
      "seed" to resolveWithoutSymbolicLinks(seed.toPath()),
      "staging" to resolveWithoutSymbolicLinks(staging.toPath()),
      "local" to resolveWithoutSymbolicLinks(local.toPath()),
    )
    for (leftIndex in named.indices) {
      for (rightIndex in leftIndex + 1 until named.size) {
        val (leftLabel, left) = named[leftIndex]
        val (rightLabel, right) = named[rightIndex]
        require(!left.startsWith(right) && !right.startsWith(left)) {
          "fuzz corpus directories must not overlap: $leftLabel=$left, $rightLabel=$right"
        }
        if (Files.exists(left, NO_FOLLOW) && Files.exists(right, NO_FOLLOW)) {
          require(!Files.isSameFile(left, right)) {
            "fuzz corpus directories resolve to the same location: " +
              "$leftLabel=$left, $rightLabel=$right"
          }
        }
      }
    }
    named.forEach { (label, path) -> rejectSymbolicLinkEntries(label, path) }
    return ValidatedFuzzCorpusPaths(named[0].second, named[1].second, named[2].second)
  }

  fun recreateEmptyStaging(paths: ValidatedFuzzCorpusPaths) {
    val current = validateForMinimize(
      paths.seed.toFile(), paths.staging.toFile(), paths.local.toFile()
    )
    require(current == paths) {
      "fuzz corpus paths changed after validation: expected $paths, found $current"
    }
    checkedDeleteTree(paths.staging)
    Files.createDirectories(paths.staging)
    check(Files.isDirectory(paths.staging, NO_FOLLOW) && !Files.isSymbolicLink(paths.staging)) {
      "failed to create an ordinary staging directory at ${paths.staging}"
    }
    check(Files.newDirectoryStream(paths.staging).use { !it.iterator().hasNext() }) {
      "new staging directory is not empty: ${paths.staging}"
    }
  }

  fun hasFlatRegularFile(directory: Path): Boolean {
    if (!Files.isDirectory(directory, NO_FOLLOW) || Files.isSymbolicLink(directory)) return false
    return Files.newDirectoryStream(directory).use { entries ->
      var found = false
      entries.forEach { entry ->
        require(!Files.isSymbolicLink(entry)) {
          "symbolic-link corpus entry is not allowed: $entry"
        }
        require(Files.isRegularFile(entry, NO_FOLLOW)) {
          "corpus entries must be ordinary files: $entry"
        }
        found = true
      }
      found
    }
  }

  internal fun resolveWithoutSymbolicLinks(input: Path): Path {
    val absolute = input.toAbsolutePath().normalize()
    var existing = absolute
    while (!Files.exists(existing, NO_FOLLOW)) {
      existing = existing.parent ?: throw IllegalArgumentException("path has no existing root: $input")
    }
    require(!Files.isSymbolicLink(existing)) {
      "symbolic-link path component is not allowed: $existing"
    }
    if (existing != absolute) require(Files.isDirectory(existing, NO_FOLLOW)) {
      "non-directory path component is not allowed: $existing"
    }
    val realExisting = existing.toRealPath()
    return realExisting.resolve(existing.relativize(absolute)).normalize()
  }

  /**
   * Reject links in the caller-selected portion of a path while allowing a platform
   * alias above the paths' common workspace ancestor (macOS `/var` -> `/private/var`,
   * for example). Canonicalization below still makes spelling aliases compare equal.
   */
  internal fun rejectSelectedPathSymlinks(inputs: List<Path>) {
    require(inputs.isNotEmpty()) { "no fuzz corpus paths were supplied" }
    val absolute = inputs.map { it.toAbsolutePath().normalize() }
    var common = absolute.first()
    while (absolute.any { !it.startsWith(common) }) {
      common = common.parent ?: throw IllegalArgumentException(
        "fuzz corpus paths have no common filesystem ancestor: ${absolute.joinToString()}")
    }
    absolute.forEach { selected ->
      var current = common
      if (Files.exists(current, NO_FOLLOW)) {
        require(!Files.isSymbolicLink(current)) {
          "symbolic-link path component is not allowed: $current"
        }
      }
      for (component in common.relativize(selected)) {
        current = current.resolve(component)
        if (!Files.exists(current, NO_FOLLOW)) break
        require(!Files.isSymbolicLink(current)) {
          "symbolic-link path component is not allowed: $current"
        }
        if (current != selected) require(Files.isDirectory(current, NO_FOLLOW)) {
          "non-directory path component is not allowed: $current"
        }
      }
    }
  }

  internal fun rejectSymbolicLinkEntries(label: String, root: Path) {
    if (!Files.exists(root, NO_FOLLOW)) return
    require(Files.isDirectory(root, NO_FOLLOW) && !Files.isSymbolicLink(root)) {
      "$label corpus path is not an ordinary directory: $root"
    }
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
      override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
        require(!attrs.isSymbolicLink && !Files.isSymbolicLink(dir)) {
          "symbolic-link entry is not allowed in the $label corpus: $dir"
        }
        return FileVisitResult.CONTINUE
      }

      override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        require(!attrs.isSymbolicLink && !Files.isSymbolicLink(file)) {
          "symbolic-link entry is not allowed in the $label corpus: $file"
        }
        return FileVisitResult.CONTINUE
      }

      override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = throw exc
    })
  }

  internal fun checkedDeleteTree(root: Path) {
    if (!Files.exists(root, NO_FOLLOW)) return
    resolveWithoutSymbolicLinks(root)
    rejectSymbolicLinkEntries("deletion", root)
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
      override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        require(!attrs.isSymbolicLink && !Files.isSymbolicLink(file)) {
          "refusing to delete symbolic-link entry: $file"
        }
        Files.delete(file)
        check(!Files.exists(file, NO_FOLLOW)) { "failed to delete $file" }
        return FileVisitResult.CONTINUE
      }

      override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = throw exc

      override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
        if (exc != null) throw exc
        require(!Files.isSymbolicLink(dir)) { "refusing to delete symbolic-link directory: $dir" }
        Files.delete(dir)
        check(!Files.exists(dir, NO_FOLLOW)) { "failed to delete $dir" }
        return FileVisitResult.CONTINUE
      }
    })
    check(!Files.exists(root, NO_FOLLOW)) { "failed to delete directory tree $root" }
  }
}

/** Content-addressed commit step kept independent from Gradle for deterministic tests. */
internal object FuzzCorpusCommit {
  fun commit(staging: File, corpus: File): FuzzCorpusCommitStats {
    val roots = validateCommitRoots(staging.toPath(), corpus.toPath())
    val staged = snapshotDirectory(roots.first, "staging")
    require(staged.isNotEmpty()) {
      "the merge produced an empty corpus — refusing to touch ${roots.second}."
    }
    val before = snapshotDirectory(roots.second, "seed")
    require(before.isNotEmpty()) { "the committed seed corpus is empty: ${roots.second}" }
    val plan = replacementPlan(staged, before)
    return executePlan(roots.first, roots.second, staged, before, plan)
  }

  private data class Fingerprint(val size: Long, val sha256: String)

  private data class CorpusFile(
    val name: String,
    val path: Path,
    val fingerprint: Fingerprint,
  )

  private data class PlannedFile(
    val name: String,
    val source: CorpusFile,
    val preservesOriginal: Boolean,
  )

  private fun validateCommitRoots(staging: Path, corpus: Path): Pair<Path, Path> {
    FuzzCorpusPaths.rejectSelectedPathSymlinks(listOf(staging, corpus))
    val resolvedStaging = FuzzCorpusPaths.resolveWithoutSymbolicLinks(staging)
    val resolvedCorpus = FuzzCorpusPaths.resolveWithoutSymbolicLinks(corpus)
    FuzzCorpusPaths.rejectSymbolicLinkEntries("staging", resolvedStaging)
    FuzzCorpusPaths.rejectSymbolicLinkEntries("seed", resolvedCorpus)
    require(
      !resolvedStaging.startsWith(resolvedCorpus) && !resolvedCorpus.startsWith(resolvedStaging)
    ) {
      "staging and seed corpus directories must not overlap: " +
        "$resolvedStaging, $resolvedCorpus"
    }
    if (Files.exists(resolvedStaging, NO_FOLLOW) && Files.exists(resolvedCorpus, NO_FOLLOW)) {
      require(!Files.isSameFile(resolvedStaging, resolvedCorpus)) {
        "staging and seed corpus directories resolve to the same location: $resolvedStaging"
      }
    }
    return resolvedStaging to resolvedCorpus
  }

  private fun snapshotDirectory(directory: Path, label: String): List<CorpusFile> {
    require(Files.isDirectory(directory, NO_FOLLOW) && !Files.isSymbolicLink(directory)) {
      "$label corpus is not an ordinary directory: $directory"
    }
    return Files.newDirectoryStream(directory).use { stream ->
      stream.map { path ->
        require(!Files.isSymbolicLink(path) && Files.isRegularFile(path, NO_FOLLOW)) {
          "$label corpus entries must be ordinary files: $path"
        }
        CorpusFile(path.fileName.toString(), path, fingerprint(path))
      }.sortedBy(CorpusFile::name).toList()
    }
  }

  private fun replacementPlan(staged: List<CorpusFile>, before: List<CorpusFile>): List<PlannedFile> {
    val groups = mutableListOf<MutableList<CorpusFile>>()
    staged.forEach { candidate ->
      val group = groups.firstOrNull { sameContent(it.first(), candidate) }
      if (group == null) groups += mutableListOf(candidate) else group += candidate
    }
    val beforeByName = before.associateBy(CorpusFile::name)
    val result = groups.map { stagedCopies ->
      val representative = stagedCopies.first()
      val originals = before.filter { sameContent(it, representative) }
      if (originals.isNotEmpty()) {
        val original = originals.minBy(CorpusFile::name)
        PlannedFile(original.name, original, preservesOriginal = true)
      } else {
        stagedCopies.forEach { novel ->
          val collision = beforeByName[novel.name]
          require(collision == null) {
            "staged novel seed '${novel.name}' collides with an existing different-content seed; " +
              "refusing to replace ${collision!!.path}"
          }
        }
        val novel = stagedCopies.minBy(CorpusFile::name)
        PlannedFile(novel.name, novel, preservesOriginal = false)
      }
    }.sortedBy(PlannedFile::name)
    require(result.isNotEmpty()) { "the validated replacement plan is empty" }
    require(result.map(PlannedFile::name).distinct().size == result.size) {
      "the validated replacement plan contains duplicate destination names"
    }
    return result
  }

  private fun executePlan(
    staging: Path,
    corpus: Path,
    staged: List<CorpusFile>,
    before: List<CorpusFile>,
    plan: List<PlannedFile>,
  ): FuzzCorpusCommitStats {
    val parent = corpus.parent ?: throw IllegalArgumentException("seed corpus has no parent: $corpus")
    FuzzCorpusPaths.resolveWithoutSymbolicLinks(parent)
    verifyAtomicDirectoryMoves(parent, corpus.fileName.toString())
    val replacement = Files.createTempDirectory(parent, ".${corpus.fileName}.replacement-")
    var replacementExists = true
    try {
      plan.forEach { planned ->
        verifyUnchanged(planned.source)
        val destination = replacement.resolve(planned.name)
        Files.copy(planned.source.path, destination)
        check(Files.isRegularFile(destination, NO_FOLLOW) && !Files.isSymbolicLink(destination)) {
          "copy did not create an ordinary replacement seed: $destination"
        }
        val copied = CorpusFile(planned.name, destination, fingerprint(destination))
        check(copied.fingerprint == planned.source.fingerprint && sameContent(copied, planned.source)) {
          "replacement copy verification failed for ${planned.source.path} -> $destination"
        }
      }
      val desired = plan.associate { it.name to it.source.fingerprint }
      checkManifest(replacement, desired, "complete replacement")
      check(snapshotManifest(snapshotDirectory(staging, "staging")) == snapshotManifest(staged)) {
        "staging corpus changed while the replacement was being built"
      }
      check(snapshotManifest(snapshotDirectory(corpus, "seed")) == snapshotManifest(before)) {
        "seed corpus changed while the replacement was being built"
      }

      swapWithRollback(corpus, replacement, snapshotManifest(before), desired)
      replacementExists = false
      return FuzzCorpusCommitStats(
        beforeFiles = before.size,
        afterFiles = plan.size,
        beforeBytes = before.sumOf { it.fingerprint.size },
        afterBytes = plan.sumOf { it.source.fingerprint.size },
        adoptedFiles = plan.count { !it.preservesOriginal },
        removedFiles = before.size - plan.count(PlannedFile::preservesOriginal),
      )
    } catch (failure: Exception) {
      if (replacementExists && Files.exists(replacement, NO_FOLLOW)) {
        try {
          FuzzCorpusPaths.checkedDeleteTree(replacement)
        } catch (cleanupFailure: Exception) {
          failure.addSuppressed(cleanupFailure)
        }
      }
      throw failure
    }
  }

  private fun swapWithRollback(
    corpus: Path,
    replacement: Path,
    original: Map<String, Fingerprint>,
    desired: Map<String, Fingerprint>,
  ) {
    val parent = corpus.parent
    val backup = unusedSibling(parent, ".${corpus.fileName}.backup-")
    var oldMoved = false
    var newMoved = false
    try {
      atomicMove(corpus, backup)
      oldMoved = true
      checkManifest(backup, original, "seed backup")
      atomicMove(replacement, corpus)
      newMoved = true
      checkManifest(corpus, desired, "committed seed corpus")
    } catch (failure: Exception) {
      val inferredOldMoved = oldMoved || (Files.exists(backup, NO_FOLLOW) && !Files.exists(corpus, NO_FOLLOW))
      if (inferredOldMoved) {
        try {
          rollback(corpus, backup, original, newMoved || Files.exists(corpus, NO_FOLLOW))
        } catch (rollbackFailure: Exception) {
          failure.addSuppressed(rollbackFailure)
          throw IllegalStateException(
            "corpus swap failed and rollback could not be completed; original backup is at $backup",
            failure,
          )
        }
      }
      throw failure
    }

    try {
      FuzzCorpusPaths.checkedDeleteTree(backup)
    } catch (failure: Exception) {
      throw IllegalStateException(
        "corpus replacement succeeded, but checked cleanup of backup $backup failed",
        failure,
      )
    }
    checkManifest(corpus, desired, "committed seed corpus after backup cleanup")
  }

  private fun rollback(
    corpus: Path,
    backup: Path,
    original: Map<String, Fingerprint>,
    newAtCorpus: Boolean,
  ) {
    var quarantine: Path? = null
    if (newAtCorpus && Files.exists(corpus, NO_FOLLOW)) {
      quarantine = unusedSibling(corpus.parent, ".${corpus.fileName}.failed-replacement-")
      atomicMove(corpus, quarantine)
    }
    check(!Files.exists(corpus, NO_FOLLOW)) {
      "cannot roll back while an unverified corpus still exists at $corpus"
    }
    check(Files.isDirectory(backup, NO_FOLLOW) && !Files.isSymbolicLink(backup)) {
      "original corpus backup is missing or unsafe: $backup"
    }
    atomicMove(backup, corpus)
    checkManifest(corpus, original, "rolled-back seed corpus")
    if (quarantine != null) FuzzCorpusPaths.checkedDeleteTree(quarantine)
  }

  private fun verifyAtomicDirectoryMoves(parent: Path, corpusName: String) {
    val probe = Files.createTempDirectory(parent, ".$corpusName.atomic-probe-")
    val moved = unusedSibling(parent, ".$corpusName.atomic-probe-moved-")
    var current = probe
    try {
      atomicMove(probe, moved)
      current = moved
      atomicMove(moved, probe)
      current = probe
    } finally {
      if (Files.exists(current, NO_FOLLOW)) FuzzCorpusPaths.checkedDeleteTree(current)
      if (Files.exists(probe, NO_FOLLOW)) FuzzCorpusPaths.checkedDeleteTree(probe)
      if (Files.exists(moved, NO_FOLLOW)) FuzzCorpusPaths.checkedDeleteTree(moved)
    }
  }

  private fun atomicMove(source: Path, destination: Path) {
    try {
      Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE)
    } catch (failure: AtomicMoveNotSupportedException) {
      throw IllegalStateException(
        "filesystem does not support the atomic directory move required for a safe corpus swap: " +
          "$source -> $destination",
        failure,
      )
    }
    check(!Files.exists(source, NO_FOLLOW) && Files.exists(destination, NO_FOLLOW)) {
      "atomic move postcondition failed: $source -> $destination"
    }
  }

  private fun unusedSibling(parent: Path, prefix: String): Path {
    repeat(100) { attempt ->
      val candidate = parent.resolve("$prefix${System.nanoTime()}-$attempt")
      if (!Files.exists(candidate, NO_FOLLOW)) return candidate
    }
    throw IllegalStateException("could not reserve a sibling path under $parent with prefix $prefix")
  }

  private fun checkManifest(directory: Path, expected: Map<String, Fingerprint>, label: String) {
    val actual = snapshotManifest(snapshotDirectory(directory, label))
    check(actual == expected) {
      "$label verification failed at $directory: expected $expected, found $actual"
    }
  }

  private fun snapshotManifest(files: List<CorpusFile>): Map<String, Fingerprint> =
    files.associate { it.name to it.fingerprint }

  private fun verifyUnchanged(file: CorpusFile) {
    check(
      Files.isRegularFile(file.path, NO_FOLLOW) && !Files.isSymbolicLink(file.path) &&
        fingerprint(file.path) == file.fingerprint
    ) { "corpus source changed after validation: ${file.path}" }
  }

  private fun sameContent(left: CorpusFile, right: CorpusFile): Boolean =
    left.fingerprint == right.fingerprint && Files.mismatch(left.path, right.path) == -1L

  private fun fingerprint(path: Path): Fingerprint {
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path).use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count > 0) digest.update(buffer, 0, count)
      }
    }
    return Fingerprint(
      Files.size(path),
      digest.digest().joinToString("") { byte -> "%02x".format(byte) },
    )
  }
}

private val NO_FOLLOW = LinkOption.NOFOLLOW_LINKS

private class FuzzRunCommandLineProvider(
  private val targetClass: Property<String>,
  private val maxFuzzTimeSeconds: Property<Int>,
  private val maxLen: Property<Int>,
  private val localCorpus: DirectoryProperty,
  private val seedCorpus: DirectoryProperty,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> = HardeningCommandLines.fuzzRun(
    HardeningCommandLines.FuzzRun(
      targetClass = targetClass.get(),
      maxTotalTimeSeconds = maxFuzzTimeSeconds.get(),
      maxLen = maxLen.orNull,
      localCorpus = localCorpus.get().asFile,
      seedCorpus = seedCorpus.orNull?.asFile,
    )
  )
}

private class FuzzMinimizeCommandLineProvider(
  private val targetClass: Property<String>,
  private val maxLen: Property<Int>,
  private val stagingCorpus: DirectoryProperty,
  private val seedCorpus: DirectoryProperty,
  private val localCorpus: DirectoryProperty,
  private val adoptLocalCorpus: Property<Boolean>,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> {
    val local = localCorpus.get().asFile
    return HardeningCommandLines.fuzzMinimize(
      HardeningCommandLines.FuzzMinimize(
        targetClass = targetClass.get(),
        maxLen = maxLen.orNull,
        stagingCorpus = stagingCorpus.get().asFile,
        seedCorpus = seedCorpus.get().asFile,
        localCorpus = local.takeIf {
          adoptLocalCorpus.get() && it.listFiles()?.any(File::isFile) == true
        },
      )
    )
  }
}

/**
 * Asks each consumer provider once, where Gradle would have asked it, and leaves its values in
 * its place: Gradle would otherwise ask again, and a provider may answer differently, so the
 * values checked would not be the ones Jazzer gets.
 */
private fun MutableList<CommandLineArgumentProvider>.freezeExcept(own: CommandLineArgumentProvider?): List<String> {
  val values = mutableListOf<String>()
  replaceAll { provider ->
    if (provider === own) {
      provider
    } else {
      val given = provider.asArguments().toList()
      values += given
      CommandLineArgumentProvider { given }
    }
  }
  return values
}

private fun JavaExec.refuseUncheckableOutput(subject: String, own: CommandLineArgumentProvider) {
  // Gradle asks the JVM-argument providers ahead of the program-argument ones.
  val jvmOptions = jvmArguments.orNull.orEmpty() + jvmArgumentProviders.freezeExcept(null)
  refuseUncheckableLibFuzzerArguments(subject, args.orEmpty() + argumentProviders.freezeExcept(own))
  val settings = buildList {
    STDERR_ENCODING_PROPERTIES.forEach { name ->
      systemProperties[name]?.let { add("systemProperty(\"$name\")" to it.toString()) }
    }
    jvmOptions.forEach { option ->
      refuseUnreadJvmOptionsFile(subject, option, "the JVM argument $option")
      stderrEncodingOf(option)?.let { add("the JVM argument $option" to it) }
    }
    JVM_OPTION_VARIABLES.forEach { variable ->
      environment[variable]?.toString()?.let(::jvmOptionWords)?.forEach { option ->
        refuseUnreadJvmOptionsFile(subject, option, "$option in $variable")
        stderrEncodingOf(option)?.let { add("$option in $variable" to it) }
      }
    }
  }
  refuseUncheckableStderrEncoding(subject, settings)
}

/** The property the JVM reads, and the older one it falls back to when that is not set. */
private val STDERR_ENCODING_PROPERTIES = listOf(STDERR_ENCODING, "sun.stderr.encoding")

private val JVM_OPTION_VARIABLES = listOf("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")

private fun stderrEncodingOf(option: String): String? =
  STDERR_ENCODING_PROPERTIES.map { "-D$it=" }.firstOrNull(option::startsWith)?.let(option::removePrefix)

private fun refuseUnreadJvmOptionsFile(subject: String, option: String, setting: String) {
  if (option.startsWith("@") || option.startsWith("-XX:VMOptionsFile=")) {
    throw GradleException(
      "$subject: refusing $setting: the JVM options in that file are not read here, and a stderr " +
        "encoding set there could keep the run from being checked for classes Jazzer did not " +
        "instrument. Give the task its JVM options directly.",
    )
  }
}

/** Splits as the JVM does for its option variables: on whitespace outside quotes, dropping the quotes. */
internal fun jvmOptionWords(text: String): List<String> {
  val words = mutableListOf<String>()
  val word = StringBuilder()
  var quote: Char? = null
  var open = false
  for (character in text) {
    when {
      quote != null -> if (character == quote) quote = null else word.append(character)
      character == '"' || character == '\'' -> {
        quote = character
        open = true
      }
      character.isWhitespace() -> if (open) {
        words += word.toString()
        word.clear()
        open = false
      }
      else -> {
        word.append(character)
        open = true
      }
    }
  }
  if (open) words += word.toString()
  return words
}

private class UncheckableLibFuzzerFlag(
  val name: String,
  val allows: (Long) -> Boolean,
  val reason: String,
)

/**
 * Flags that take Jazzer's output away from the task's streams, where the loss markers are
 * looked for. Every occurrence is checked, not the one libFuzzer ends up using: which one that
 * is depends on its own parsing. Only a plain decimal value known to keep the output is let
 * through.
 */
private val UNCHECKABLE_LIBFUZZER_FLAGS = listOf(
  UncheckableLibFuzzerFlag(
    "close_fd_mask",
    { value -> value <= Int.MAX_VALUE && value and 2L == 0L },
    "its stderr bit points Jazzer's standard error at the null device",
  ),
  UncheckableLibFuzzerFlag(
    "fork",
    { value -> value == 0L },
    "it runs the inputs in child processes whose output does not reach the task",
  ),
  UncheckableLibFuzzerFlag(
    "jobs",
    { value -> value == 0L },
    "libFuzzer writes each job's output to a fuzz-N.log file instead of the task's streams",
  ),
)

internal fun refuseUncheckableLibFuzzerArguments(subject: String, arguments: List<String>) {
  UNCHECKABLE_LIBFUZZER_FLAGS.forEach { flag ->
    arguments.filter { it.startsWith("-${flag.name}=") }.forEach { argument ->
      val value = argument.substringAfter('=')
        .takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }
        ?.toLongOrNull()
      if (value == null || !flag.allows(value)) {
        val reason = if (value == null) "its value is not a plain decimal number, which libFuzzer " +
          "may read as one that takes Jazzer's output away from the task" else flag.reason
        throw GradleException(
          "$subject: refusing the libFuzzer argument $argument: $reason, so the run " +
            "could not be checked for classes Jazzer did not instrument. Remove it from the " +
            "task's arguments.",
        )
      }
    }
  }
}

private const val STDERR_ENCODING = "stderr.encoding"

internal fun refuseUncheckableStderrEncoding(subject: String, settings: List<Pair<String, String>>) {
  settings.forEach { (setting, value) ->
    val charset = try {
      Charset.forName(value)
    } catch (_: IllegalArgumentException) {
      return@forEach
    }
    val readable = charset.canEncode() && LOSS_WARNING_BODIES.all { body ->
      body.toByteArray(charset).contentEquals(body.toByteArray(Charsets.US_ASCII))
    }
    if (!readable) {
      throw GradleException(
        "$subject: refusing $STDERR_ENCODING=$value, set by $setting: Jazzer's warnings in that " +
          "encoding are not the bytes the check reads, so the run could not be checked for classes " +
          "Jazzer did not instrument. Remove the setting from the task.",
      )
    }
  }
}

private fun validateMaxLen(targetName: String, maxLen: Int?) {
  if (maxLen != null && maxLen <= 0) {
    throw GradleException("fuzz '$targetName': maxLen must be positive, was $maxLen")
  }
}

private val JAZZER_JVM_ARGUMENTS = listOf(
  "-XX:+EnableDynamicAgentLoading",
  "--enable-native-access=ALL-UNNAMED",
  "--sun-misc-unsafe-memory-access=allow",
)
