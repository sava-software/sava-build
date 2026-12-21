package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.gradle.api.file.FileCollection
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.JavaExec
import org.gradle.process.CommandLineArgumentProvider
import org.gradle.work.DisableCachingByDefault
import software.sava.build.hardening.AutomaticRerun
import software.sava.build.hardening.BaselineFiles
import software.sava.build.hardening.BaselineWriteOperation
import software.sava.build.hardening.ExclusionAudit
import software.sava.build.hardening.FilterSourceRecord
import software.sava.build.hardening.HardeningAdvisoryLog
import software.sava.build.hardening.HardeningCertificationSession
import software.sava.build.hardening.HardeningExecutionLock
import software.sava.build.hardening.HardeningOperationSession
import software.sava.build.hardening.HardeningPluginIdentityGuard
import software.sava.build.hardening.MutatorAdvice
import software.sava.build.hardening.MutationToolchainRecord
import software.sava.build.hardening.PitestEvidence
import software.sava.build.hardening.PitestEvidenceSnapshot
import software.sava.build.hardening.PitestEvidenceSnapshotInput
import software.sava.build.hardening.RecompileSourceStamp
import software.sava.build.hardening.UncompiledSourceRecord
import software.sava.build.hardening.qualifiedHardeningTaskPath
import java.io.File
import java.io.OutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

internal const val PITEST_COVERAGE_TEST_COST_ADVISORY_MILLIS = 250L

/** PIT release whose arcmutateMissing meaning was audited; re-audit before changing. */
private const val ARCMUTATE_MISSING_AUDITED_PIT = "1.31.1"

internal fun shouldAdvisePitestCoverageTestCost(durationMillis: Long): Boolean =
  durationMillis >= PITEST_COVERAGE_TEST_COST_ADVISORY_MILLIS

/** Shared closure contract for generated reports discarded by an aggregate workflow. */
internal fun generatedReportRetryGuidance(
  retryAction: String,
  workflowDescription: String,
  reportDescription: String = "incomplete",
): String =
  workflowRetryGuidance(retryAction) + " A later successful, clean " +
    "$workflowDescription workflow is sufficient closure and replaces the $reportDescription " +
    "generated report; that report creates no persistent mutation-record debt, and the " +
    "successful rerun does not diagnose the earlier failure's cause."

/** Shared retry sentence when the caller owns a more specific closure contract. */
internal fun workflowRetryGuidance(retryAction: String): String =
  "Retry: after resolving the preceding failure, $retryAction."

/**
 * Common typed PIT process with execution-time lifecycle and evidence ownership.
 *
 * The task remains a [JavaExec] for the supported launcher, tool-classpath, and
 * main-class compatibility surface. PIT arguments themselves are owned by typed,
 * evidence-bound properties; arbitrary direct arguments/providers are refused.
 * All values read by [exec] are managed properties or named build-service references;
 * no execution action reaches through `Task.project` or a script object.
 */
@DisableCachingByDefault(because = "Abstract process base; concrete PIT tasks are always untracked")
abstract class PitestExecTask : JavaExec() {

  /**
   * Stable managed view of the effective JavaExec tool classpath. JavaExec replaces
   * its backing collection on `classpath = ...`; evidence recomputers must retain a
   * stable object while still observing that late compatibility customization.
   */
  @get:Internal
  abstract val effectiveToolClasspath: ConfigurableFileCollection

  @get:Input
  abstract val suiteName: Property<String>

  @get:Input
  abstract val targetClasses: ListProperty<String>

  @get:Input
  abstract val excludedClasses: ListProperty<String>

  @get:Input
  abstract val targetTests: Property<String>

  /** Globs removed from [targetTests]' selection; the suite's reasons stay in the DSL. */
  @get:Input
  abstract val excludedTestClasses: ListProperty<String>

  @get:Input
  abstract val mutators: Property<String>

  @get:Input
  abstract val threads: Property<Int>

  @get:Input
  abstract val minionJvmArgs: ListProperty<String>

  @get:Input
  abstract val timeoutFactor: Property<Double>

  @get:Input
  abstract val timeoutConst: Property<Long>

  /** Zero for normal PIT batching; one only for the scoped contamination diagnostic. */
  @get:Input
  abstract val mutationUnitSize: Property<Int>

  @get:Input
  abstract val outputFormats: ListProperty<String>

  @get:Input
  abstract val timestampedReports: Property<Boolean>

  /** PIT process logging level. DEFAULT is omitted from the command line and evidence text. */
  @get:Input
  abstract val verbosity: Property<String>

  @get:Input
  @get:Optional
  abstract val mutateOnly: Property<String>

  /** Classes and dependencies handed to PIT's `--classPath`, not PIT's own jars. */
  @get:Classpath
  abstract val applicationClasspath: ConfigurableFileCollection

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sourceDirectories: ConfigurableFileCollection

  /**
   * The report is deliberately regenerated on every invocation. Not a customization
   * surface on the ratcheted run task, which locks it after wiring: the ratchet reads
   * a fixed path, so a relocated report would read as a run that never happened.
   * Diagnostic tasks relocate their own copies and lock them separately.
   */
  @get:OutputDirectory
  abstract val reportDirectory: DirectoryProperty

  /**
   * Scoped iteration output is isolated from the suite's full-population evidence.
   * This remains internal; plugin wiring supplies the isolated location.
   */
  @get:Internal
  abstract val scopedReportDirectory: DirectoryProperty

  @get:LocalState
  abstract val historyFile: RegularFileProperty

  @get:Input
  abstract val historyRequested: Property<Boolean>

  @get:Input
  abstract val historyLicensed: Property<Boolean>

  @get:Input
  abstract val historyExplicitlyDisabled: Property<Boolean>

  @get:Input
  abstract val enforceExit: Property<Boolean>

  @get:Input
  abstract val bindSuiteEvidence: Property<Boolean>

  /** True only for the isolated, non-evidence diagnostic task family. */
  @get:Input
  abstract val diagnosticMode: Property<Boolean>

  @get:Input
  abstract val certifyingProjectPath: Property<String>

  /** Root used to normalize paths in the evidence fingerprints. */
  @get:Internal
  abstract val evidenceProjectDirectory: DirectoryProperty

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val evidenceSourceFiles: ConfigurableFileCollection

  /**
   * The files 'compileForPitest' compiles. Whatever [evidenceSourceFiles] holds outside
   * this tree is fingerprinted into the uncompiled-source sidecar, because a class
   * fingerprint cannot vouch for it.
   */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val recompiledSourceFiles: ConfigurableFileCollection

  /** What 'compileForPitest' published about the sources it read and the tree it wrote. */
  @get:Internal
  abstract val recompileStamp: RegularFileProperty

  /**
   * Whether 'compileForPitest' is in this invocation's task graph. Its stamp names the
   * sources and the class tree, not the compile classpath or compiler settings, which
   * Gradle tracks only while the task is scheduled; excluded, it leaves a tree the stamp
   * still vouches for after a dependency or release change.
   */
  @get:Internal
  abstract val recompileScheduled: Property<Boolean>

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val evidenceClassFiles: ConfigurableFileCollection

  /** Runtime resources/dependencies, excluding the recompiled class root. */
  @get:Classpath
  abstract val evidenceClasspath: ConfigurableFileCollection

  /** The jar or classes directory containing this hardening implementation. */
  @get:Classpath
  abstract val evidencePluginCode: ConfigurableFileCollection

  /** SHA captured when the hardening convention was applied, before task execution. */
  @get:Input
  abstract val expectedPluginSha256: Property<String>

  @get:Input
  abstract val localRepoArtifactPath: Property<String>

  @get:Input
  abstract val expectedLocalRepoArtifactSha256: Property<String>

  @get:Input
  abstract val pitestVersion: Property<String>

  @get:Input
  abstract val junitPluginVersion: Property<String>

  @get:Input
  abstract val arcMutateBaseVersion: Property<String>

  @get:Input
  abstract val mutationBytecodeRelease: Property<Int>

  @get:Input
  abstract val recompileExcludes: ListProperty<String>

  /** Named references replace script-captured service providers in task actions. */
  @get:ServiceReference("hardeningCertificationSession")
  abstract val certificationSession: Property<HardeningCertificationSession>

  @get:ServiceReference("hardeningOperationSession")
  abstract val operationSession: Property<HardeningOperationSession>

  @get:ServiceReference("hardeningExecutionLock")
  abstract val executionLock: Property<HardeningExecutionLock>

  private val commandLineProvider = PitestCommandLineProvider(
    applicationClasspath,
    targetClasses,
    mutateOnly,
    excludedClasses,
    targetTests,
    excludedTestClasses,
    sourceDirectories,
    reportDirectory,
    scopedReportDirectory,
    evidenceProjectDirectory,
    mutators,
    outputFormats,
    timestampedReports,
    verbosity,
    threads,
    minionJvmArgs,
    timeoutFactor,
    timeoutConst,
    mutationUnitSize,
    historyFile,
  )

  init {
    // Gradle does not retain @UntrackedTask or doNotTrackState for decorated
    // JavaExec subclasses. The output predicate survives decoration, build-cache
    // lookup, and configuration-cache reuse, so every explicitly selected PIT
    // observation executes in this invocation.
    outputs.upToDateWhen { false }
    mainClass.convention(PitestEvidenceSnapshot.DEFAULT_MAIN_CLASS)
    outputFormats.convention(listOf("HTML", "XML", "CSV"))
    timestampedReports.convention(false)
    verbosity.convention(HardeningCommandLines.PitestVerbosity.DEFAULT)
    historyRequested.convention(true)
    historyLicensed.convention(false)
    historyExplicitlyDisabled.convention(false)
    mutationUnitSize.convention(0)
    enforceExit.convention(true)
    bindSuiteEvidence.convention(true)
    diagnosticMode.convention(false)
    isIgnoreExitValue = true
    argumentProviders.add(commandLineProvider)
  }

  /**
   * System properties Gradle routes past [getSystemProperties]: it keeps a reserved set
   * (`file.encoding`, `user.language`, `java.io.tmpdir`, the `javax.net.ssl` stores, ...)
   * in a map of its own and emits them only on the command line, from where PIT forwards
   * every `-D` to the minions. Recorded on the way in by behaviour rather than by a copy
   * of Gradle's list: whatever a setter did not land in the mutable map was reserved.
   */
  private val reservedSystemPropertyKeys = mutableSetOf<String>()

  /** JavaExec reports the daemon's own charset when nothing was set, so record the setter. */
  private var characterEncodingConfigured: String? = null

  /** Deprecated in Gradle, and it parses -D entries past every other setter here. */
  private var allJvmArgsConfigured: List<String>? = null

  override fun setAllJvmArgs(arguments: List<String>) {
    super.setAllJvmArgs(arguments)
    allJvmArgsConfigured = arguments.toList()
  }

  override fun setAllJvmArgs(arguments: Iterable<*>) {
    super.setAllJvmArgs(arguments)
    allJvmArgsConfigured = arguments.map { it.toString() }
  }

  override fun setDefaultCharacterEncoding(defaultCharacterEncoding: String?) {
    super.setDefaultCharacterEncoding(defaultCharacterEncoding)
    characterEncodingConfigured = defaultCharacterEncoding ?: "<null>"
  }

  override fun systemProperty(name: String, value: Any?): JavaExec {
    val result = super.systemProperty(name, value)
    if (!systemProperties.containsKey(name)) reservedSystemPropertyKeys.add(name)
    return result
  }

  override fun systemProperties(properties: Map<String, *>): JavaExec {
    val result = super.systemProperties(properties)
    properties.keys.filterNot(systemProperties::containsKey).forEach(reservedSystemPropertyKeys::add)
    return result
  }

  override fun setSystemProperties(properties: Map<String, *>) {
    super.setSystemProperties(properties)
    properties.keys.filterNot(systemProperties::containsKey).forEach(reservedSystemPropertyKeys::add)
  }

  override fun setClasspath(classpath: FileCollection): JavaExec {
    val result = super.setClasspath(classpath)
    effectiveToolClasspath.setFrom(classpath)
    return result
  }

  override fun classpath(vararg paths: Any?): JavaExec {
    val result = super.classpath(*paths)
    effectiveToolClasspath.setFrom(super.getClasspath())
    return result
  }

  /** Flavor-specific refusal or cleanup that must happen before any marker is touched. */
  protected open fun beforeAttempt() = Unit

  /**
   * Flavor-specific work that must see the attempt sentinel but precede the PIT
   * process. A failure here deliberately leaves `.running`, so a verify finalizer
   * cannot mistake an older report for evidence from this invocation.
   */
  protected open fun afterAttemptStarted() = Unit

  /** Advice that is meaningful only after PIT produced a complete successful report. */
  protected open fun afterSuccessfulAttempt(
    slowestTestName: String?,
    slowestTestDurationMillis: Long?,
  ) = Unit

  /** Optional task-family context for a non-zero exit that this task deliberately tolerates. */
  protected open fun toleratedNonZeroExitContext(): String? = null

  /** Optional aggregate-workflow retry for a failed attempt that left generated partial output. */
  protected open fun failedGeneratedReportGuidance(): String? = null

  /**
   * Whether a first attempt that ended with a minion PIT never heard from is repeated
   * once (see [EarlyMinionDeaths]). Only the ratcheted run task ever says yes.
   */
  protected open fun rerunsEarlyMinionDeath(): Boolean = false

  /** Where a replaced first attempt's logs and report are kept; null where nothing is repeated. */
  protected open fun firstAttemptKeepDirectory(): File? = null

  /** Called once the repeat's PIT process has ended, with a one-line summary for the build's advisories. */
  protected open fun onEarlyMinionDeathRepeat(summary: String) = Unit

  private fun withFailedGeneratedReportGuidance(failure: Throwable): Throwable {
    val guidance = failedGeneratedReportGuidance() ?: return failure
    if (!currentReportDirectory().resolve(RUNNING_MARKER).isFile) return failure
    return GradleException(
      (failure.message ?: failure::class.java.simpleName) + "\n" + guidance,
      failure,
    )
  }

  /**
   * The master JVM's own configuration is not in the evidence and is refused rather
   * than recorded.
   *
   * A `-Dmode=b` given to a main class that reads it produces a different report from
   * `-Dmode=a`, so the report could validate under the other's identity. Recording it
   * was tried and is not stable: `JavaExec` moves a `-D` out of `jvmArgs` into
   * `systemProperties` while assembling the process, and a fresh task that has not
   * executed holds a third shape — so one run's pre- and post-capture disagreed and
   * the two converge rounds disagreed, the guard firing on its own bookkeeping.
   *
   * Refusing is the same answer this task already gives to direct `args(...)`, and
   * for the same reason: the supported surface is the launcher, the tool classpath,
   * the main class and verbosity. PIT's child JVMs — the ones that actually run the
   * tests — are configured through the suite's `minionJvmArgs`, which is
   * evidence-bound.
   *
   * The reserved-key properties, `jvmArgumentProviders` and `defaultCharacterEncoding`
   * reach the minions by the same road (PIT forwards every master `-D`) and were caught
   * by nothing but the build script's bytes inside `sourceSha256`. `environment(...)` is
   * deliberately left alone: it has no unconfigured value to compare against, so it stays
   * an inherited, unrecorded input like the shell it came from.
   */
  private fun requireUnconfiguredMasterJvm() {
    val configured = buildList {
      jvmArgs?.takeIf { it.isNotEmpty() }?.let { add("jvmArgs=$it") }
      systemProperties.takeIf { it.isNotEmpty() }?.let { add("systemProperties=${it.keys.sorted()}") }
      reservedSystemPropertyKeys.takeIf { it.isNotEmpty() }?.let {
        add("reserved system properties=${it.sorted()}")
      }
      jvmArgumentProviders.takeIf { it.isNotEmpty() }?.let { add("jvmArgumentProviders=${it.size}") }
      characterEncodingConfigured?.let { add("defaultCharacterEncoding=$it") }
      allJvmArgsConfigured?.let { add("allJvmArgs=$it") }
    }
    if (configured.isEmpty()) return
    throw GradleException(
      "pitest '${suiteName.get()}': the PIT master JVM carries configuration the evidence does " +
        "not record (${configured.joinToString("; ")}), so two runs that behaved differently " +
        "would share one identity. Configure PIT's child JVMs with the suite's evidence-bound " +
        "minionJvmArgs instead."
    )
  }

  /**
   * The class tree PIT is about to mutate must be the one 'compileForPitest' produced from
   * the sources on disk. Its stamp says so; a missing or mismatching stamp means the
   * recompile was excluded, failed, or something changed since it ran, and a report
   * taken now would bind the current source fingerprint to classes that do not come
   * from it *(casebook: the green run against stale classes)*.
   */
  private fun requireRecompileVouchesForClasses() {
    if (!recompileScheduled.get()) {
      throw GradleException(
        "pitest '${suiteName.get()}': compileForPitest is not in this invocation's task graph " +
          "(-x compileForPitest?), so nothing recompiled the class tree PIT would mutate " +
          "against the current sources, compile classpath and compiler settings. Run with " +
          "the recompile in the graph."
      )
    }
    if (!certificationSession.get().ownsMutationClasses(certifyingProjectPath.get())) {
      throw GradleException(
        "pitest '${suiteName.get()}': this build does not own the mutation class tree " +
          "(lockMutationClasses did not run: -x lockMutationClasses, or the task disabled), " +
          "so another invocation could recompile it under this run. Run with the lock task " +
          "in the graph."
      )
    }
    if (!certificationSession.get().mutationRecompileChecked(certifyingProjectPath.get())) {
      throw GradleException(
        "pitest '${suiteName.get()}': compileForPitest neither ran nor checked its inputs in " +
          "this invocation (skipped by an onlyIf, or disabled), so nothing compared the class " +
          "tree with the compile classpath and compiler settings. Let the recompile run."
      )
    }
    val vouched = RecompileSourceStamp.matches(
      recompileStamp.get().asFile,
      evidenceProjectDirectory.get().asFile,
      recompiledSourceFiles.files,
      evidenceClassFiles.files,
    )
    if (!vouched) {
      throw GradleException(
        "pitest '${suiteName.get()}': compileForPitest has published no stamp naming the " +
          "sources and classes now on disk (it failed or was skipped, or a source or class " +
          "changed since it ran), so the class tree PIT would mutate is not shown to come " +
          "from the sources on disk. The recompile runs again whenever the stamp does not " +
          "match, so if this repeats, check that compileForPitest executed rather than " +
          "SKIPPED; otherwise something else is editing sources or building this checkout: " +
          "wait for it to stop, then run again."
      )
    }
  }

  @TaskAction
  override fun exec() {
    if (unmanagedPitArgumentsPresent()) {
      throw GradleException(
        "pitest '${suiteName.get()}': direct JavaExec args/argumentProviders are not supported — " +
          "they bypass typed PIT configuration and its evidence identity. Configure " +
          "hardening.mutation instead; a missing PIT option needs a first-class typed, " +
          "evidence-bound plugin property."
      )
    }
    requirePluginCodeUnchanged("pitest '${suiteName.get()}' before execution")
    // Validate before the report lifecycle starts. Command-line assembly and
    // evidence capture repeat this normalization at their own trust boundaries.
    HardeningCommandLines.PitestVerbosity.normalize(verbosity.get())
    // Resolve and validate the effective engine before touching the attempt
    // sentinel. An expired, malformed, or ambiguous certificate must not leave an
    // older report looking like an interrupted current run.
    val initialToolchain = mutationToolchainRecord()
    requireUnconfiguredMasterJvm()
    if (bindSuiteEvidence.get()) requireRecompileVouchesForClasses()
    beforeAttempt()
    if (diagnosticMode.get()) {
      initialToolchain.arcMutateBaseVersion?.let { baseVersion ->
        // The toolchain capture above is the activation and licence boundary. Make
        // that distinction visible before PIT's poorly named raw field can send an
        // incident investigation in the wrong direction.
        val rawFieldMeaning = if (
          initialToolchain.pitestVersion == ARCMUTATE_MISSING_AUDITED_PIT
        ) {
          " With audited PIT $ARCMUTATE_MISSING_AUDITED_PIT, its raw " +
            "arcmutateMissing field controls only the HTML promotion."
        } else ""
        logger.lifecycle(
          "pitest '${suiteName.get()}': licensed ArcMutate base $baseVersion was validated " +
            "on the effective tool classpath; that captured toolchain is sava-build's " +
            "ArcMutate activation identity.$rawFieldMeaning"
        )
      }
    }

    val historyActive = historyActiveNow()
    // Freeze this invocation's decision before JavaExec realizes its argument
    // providers. The same value owns the command line, evidence manifest, and
    // completion markers even if another task publishes build-service state later.
    commandLineProvider.useHistory(historyActive)

    val keepDirectory = firstAttemptKeepDirectory()
    val eligible = keepDirectory != null && rerunsEarlyMinionDeath() &&
      bindSuiteEvidence.get() && enforceExit.get() && !diagnosticMode.get() &&
      mutationUnitSize.get() == 0 && currentScope() == PitestEvidence.FULL_SCOPE &&
      initialToolchain.pitestVersion == EARLY_MINION_DEATH_AUDITED_PITEST &&
      EarlyMinionDeaths.readableVerbosity(
        HardeningCommandLines.PitestVerbosity.normalize(verbosity.get())
      )
    // The history file as it stood before PIT touched it. A first attempt that reaches the
    // end of its mutation phase rewrites the file with its own results, and a repeat must
    // read what the first attempt read, never what it wrote. Where no copy can be taken
    // nothing is repeated: preparing for a repeat must never cost a run that needs none.
    var historyBefore: HistorySnapshot? = null
    val repeatsEarlyMinionDeath = eligible && (!historyActive || try {
      historyBefore = HistorySnapshot.take(historyFile.get().asFile, temporaryDir)
      true
    } catch (failure: Exception) {
      logger.info(
        "pitest '${suiteName.get()}': the history file could not be copied aside ($failure); " +
          "an early minion death will not be repeated in this run"
      )
      false
    })

    try {
      val first = runAttempt(historyActive, initialToolchain, replaced = null)
      val death = if (repeatsEarlyMinionDeath) earlyMinionDeath(first) else null
      if (death == null) {
        finishAttempt(first, historyActive, replaced = null)
        return
      }
      // Decided before the exit value is acted on and before completeAttempt, which never
      // reads rows: a RUN_ERROR report exits 0 and would otherwise be written up as
      // completed evidence for the verify to refuse.
      val replaced = replaceFirstAttempt(first, death, checkNotNull(keepDirectory), historyBefore)
      // The repeat is one more whole attempt: its own invocation, session attempt,
      // sentinel, pre-run evidence and toolchain record. Nothing of the first is reused.
      val second = runAttempt(historyActive, initialToolchain, replaced)
      // Only now has PIT run twice; a repeat that could not start is a failure, not a count.
      onEarlyMinionDeathRepeat("PIT ran twice: the first attempt was discarded after ${death.advisory}")
      finishAttempt(second, historyActive, replaced)
    } finally {
      try {
        historyBefore?.discard()
      } catch (failure: IOException) {
        logger.info("pitest '${suiteName.get()}': the copy of the history file was not removed ($failure)")
      }
    }
  }

  /**
   * One PIT process, from the attempt sentinel to closed logs. [replaced] is the first
   * attempt this one repeats, or null when this is the first.
   */
  private fun runAttempt(
    historyActive: Boolean,
    firstToolchain: MutationToolchainRecord,
    replaced: ReplacedAttempt?,
  ): AttemptRun {
    var attemptLogs: PitestAttemptLogs? = null
    var outputSummary: PitestOutputSummary? = null
    var executionFailure: Throwable? = null
    var pitRan = false
    return try {
      val toolchain = if (replaced == null) {
        firstToolchain
      } else {
        // What the first attempt mutated must still be what is on disk for the second,
        // which is checked against a toolchain record of its own.
        requireRecompileVouchesForClasses()
        mutationToolchainRecord()
      }
      val attempt = beginAttempt(historyActive, toolchain, firstAttempt = replaced == null)
      val logs = PitestAttemptLogs(currentReportDirectory())
      attemptLogs = logs
      // Gradle's default process streams are represented as null after a
      // configuration-cache round trip. Their documented effective destinations are
      // the console streams; make that fallback explicit before crossing Kotlin's
      // non-null boundary so minion deduplication remains active on a cache hit.
      val originalStandardOutput: OutputStream = getStandardOutput() ?: System.out
      val originalErrorOutput: OutputStream = getErrorOutput() ?: System.err
      val retainedStandardOutput = logs.standardOutput.outputStream()
      var retainedErrorOutput: OutputStream? = null
      val filters = try {
        retainedErrorOutput = logs.errorOutput.outputStream()
        MinionOutputFilters(
          originalStandardOutput,
          originalErrorOutput,
          retainedStandardOutput,
          retainedErrorOutput,
        )
      } catch (failure: Throwable) {
        listOfNotNull(retainedStandardOutput, retainedErrorOutput).forEach { output ->
          try {
            output.close()
          } catch (closeFailure: Throwable) {
            failure.addSuppressed(closeFailure)
          }
        }
        throw failure
      }
      standardOutput = filters.standardOutput
      errorOutput = filters.errorOutput
      if (diagnosticMode.get()) {
        logger.lifecycle(
          "pitest '${suiteName.get()}': verbose diagnostic raw logs (not mutation evidence): " +
            "${logs.standardOutput}, ${logs.errorOutput}"
        )
      }
      try {
        if (replaced == null) {
          afterAttemptStarted()
        } else {
          // The class tree was audited before the first attempt and is unchanged. The
          // marker is written, and the repeat announced, only now: with this attempt's
          // invocation and with nothing left that could stop its process from starting,
          // so that neither ever describes a second run that did not happen.
          AutomaticRerun.write(
            currentReportDirectory(),
            AutomaticRerun(attempt.invocationId, replaced.death.phase, replaced.directory.path),
          )
          logger.warn(replaced.notice)
        }
        super.exec()
        // JavaExec ignores the exit value here, so it throws only where the process could
        // not be started or waited for. Only a process that ended is a PIT run.
        pitRan = true
      } catch (failure: Throwable) {
        executionFailure = failure
        throw failure
      } finally {
        standardOutput = originalStandardOutput
        errorOutput = originalErrorOutput
        var postExecutionFailure: Throwable? = executionFailure
        try {
          outputSummary = filters.closeAndSummarize()
        } catch (closeFailure: Throwable) {
          postExecutionFailure = retainPrimaryFailure(postExecutionFailure, closeFailure)
        }
        val summary = outputSummary
        if (summary != null && summary.suppressedMinionLines > 0) {
          logger.lifecycle(
            "pitest: suppressed ${summary.suppressedMinionLines} repeated minion log line(s) — " +
                "first occurrence of each is above"
          )
        }
        try {
          requirePluginCodeUnchanged("pitest '${suiteName.get()}' after execution")
        } catch (identityFailure: Throwable) {
          postExecutionFailure = retainPrimaryFailure(postExecutionFailure, identityFailure)
        }
        if (executionFailure == null) {
          postExecutionFailure?.let { throw it }
        }
      }
      AttemptRun(attempt, logs, outputSummary, executionResult.get().exitValue)
    } catch (failure: Throwable) {
      attemptLogs?.let { printAttemptLogs(it, AttemptLogDisposition.FAILED) }
      if (replaced != null && !pitRan) {
        // The marker says the report beside it is a second PIT run. There was none.
        try {
          BaselineFiles.deleteIfExists(currentReportDirectory().resolve(AutomaticRerun.FILE_NAME))
        } catch (markerFailure: Exception) {
          failure.addSuppressed(markerFailure)
        }
      }
      throw withAttemptFailureContext(failure, replaced, repeatRan = pitRan)
    }
  }

  /** Acts on a finished attempt's exit value: the only attempt, or the repeat of [replaced]. */
  private fun finishAttempt(run: AttemptRun, historyActive: Boolean, replaced: ReplacedAttempt?) {
    if (run.exitValue != 0) {
      if (enforceExit.get()) {
        printAttemptLogs(run.logs, AttemptLogDisposition.FAILED)
        try {
          executionResult.get().assertNormalExitValue()
        } catch (failure: Throwable) {
          throw withAttemptFailureContext(failure, replaced)
        }
      } else {
        printAttemptLogs(run.logs, AttemptLogDisposition.TOLERATED_NON_ZERO, run.exitValue)
      }
      return
    }
    try {
      completeAttempt(run.attempt, historyActive)
      afterSuccessfulAttempt(
        run.outputSummary?.slowestTest?.name,
        run.outputSummary?.slowestTest?.durationMillis,
      )
    } catch (failure: Throwable) {
      printAttemptLogs(run.logs, AttemptLogDisposition.FAILED)
      throw withAttemptFailureContext(failure, replaced)
    }
  }

  private fun printAttemptLogs(
    logs: PitestAttemptLogs,
    disposition: AttemptLogDisposition,
    exitValue: Int? = null,
  ) {
    val prefix = when (disposition) {
      AttemptLogDisposition.FAILED -> "failed attempt raw logs"
      AttemptLogDisposition.TOLERATED_NON_ZERO -> buildString {
        append("tolerated non-zero exit ")
        append(requireNotNull(exitValue))
        toleratedNonZeroExitContext()?.let { context ->
          append("; ")
          append(context)
        }
        append(". Raw logs")
      }
    }
    logger.lifecycle(
      "pitest '${suiteName.get()}': $prefix (diagnostic only; not evidence): " +
        "${logs.standardOutput}, ${logs.errorOutput}"
    )
  }

  /**
   * A failure after the first attempt was set aside says so, and says whether PIT ran a
   * second time, so nobody takes it for a first failure or runs a third attempt unread.
   */
  private fun withAttemptFailureContext(
    failure: Throwable,
    replaced: ReplacedAttempt?,
    repeatRan: Boolean = true,
  ): Throwable {
    val guided = withFailedGeneratedReportGuidance(failure)
    if (replaced == null) return guided
    val firstAttempt = "The first attempt ended with an early minion death in the " +
      "${replaced.death.phase} phase and was set aside; its logs are kept, as diagnostics " +
      "only, in ${replaced.directory}."
    return GradleException(
      (guided.message ?: guided::class.java.simpleName) + "\n" +
        if (repeatRan) {
          "pitest '${suiteName.get()}': this failure is in the plugin's one automatic repeat. " +
            "$firstAttempt Read both attempts' logs before running the suite again."
        } else {
          "pitest '${suiteName.get()}': the plugin's one automatic repeat did not get as far " +
            "as a finished PIT process, so PIT ran once. $firstAttempt"
        },
      guided,
    )
  }

  /**
   * Whether the first attempt ended with a minion PIT never heard from. Reading it must
   * never cost a run that would otherwise have passed or change how one fails.
   */
  private fun earlyMinionDeath(run: AttemptRun): EarlyMinionDeath? = try {
    EarlyMinionDeaths.classify(run.exitValue, currentCsvReport(), run.logs.errorOutput)
  } catch (failure: Exception) {
    logger.info(
      "pitest '${suiteName.get()}': the attempt could not be read for an early minion death " +
        "($failure); it is handled as the only attempt"
    )
    null
  }

  /**
   * Sets the first attempt aside so that the repeat starts from what the first found: its
   * logs and report leave the report directory for [keepDirectory], and a history file its
   * mutation phase rewrote goes back to what it was.
   */
  private fun replaceFirstAttempt(
    first: AttemptRun,
    death: EarlyMinionDeath,
    keepDirectory: File,
    historyBefore: HistorySnapshot?,
  ): ReplacedAttempt {
    val suite = suiteName.get()
    val rows = (death as? EarlyMinionDeath.Mutation)?.rows.orEmpty()
    val rowText = if (rows.isEmpty()) "" else "\n  first-attempt rows marked RUN_ERROR:\n" +
      rows.joinToString("\n") { "    $it" }
    val kept = mutableListOf<File>()
    val toKeep = listOf(first.logs.errorOutput, first.logs.standardOutput, currentCsvReport())
      .filter(File::isFile)
    try {
      // Before anything else can fail, because it is the one thing that would outlast this
      // task: a mutation phase that ran to its end left its own results in the history
      // file. A coverage-phase death ends PIT before that file is opened for writing.
      if (death is EarlyMinionDeath.Mutation) historyBefore?.restore()
      BaselineFiles.requireDirectoryOrMissing(keepDirectory)
      if (!keepDirectory.isDirectory && !keepDirectory.mkdirs()) {
        throw IOException("cannot create $keepDirectory")
      }
      toKeep.forEach { source ->
        val target = keepDirectory.resolve(source.name)
        BaselineFiles.requireRegularFileOrMissing(target)
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        kept.add(target)
      }
    } catch (failure: Exception) {
      throw GradleException(
        "pitest '$suite': the first attempt ended with an early minion death, but it could " +
          "not be set aside for a repeat ($failure), so PIT ran once and the attempt stands " +
          "as a failed one. ${death.description}. Its raw logs and report (diagnostic only; " +
          "not evidence): moved to $keepDirectory: ${kept.map(File::getName)}; left in " +
          "${currentReportDirectory()}: ${toKeep.map(File::getName) - kept.map(File::getName).toSet()}." +
          rowText,
        failure,
      )
    }
    return ReplacedAttempt(
      death,
      keepDirectory,
      "pitest '$suite': PIT's first attempt is discarded and the suite runs once more. " +
        "${death.description}. Nothing from that attempt is evidence; kept as diagnostics " +
        "only: ${kept.joinToString()}. This is what PIT reports when a minion's connection " +
        "reached another program that held PIT's port (HARDENING.md, 'Invalid execution " +
        "outcomes are not mutation results'). The log does not prove that cause, and a " +
        "repeat that is hit again fails as an invalid run with no further repeat." + rowText,
    )
  }

  private fun historyActiveNow(): Boolean =
      historyRequested.get() &&
      historyLicensed.get() &&
      !historyExplicitlyDisabled.get() &&
      mutationUnitSize.get() == 0 &&
      operationSession.get().suiteOperation(
        certifyingProjectPath.get(), suiteName.get()
      ) == BaselineWriteOperation.CHECK &&
      !certificationSession.get().isActive(certifyingProjectPath.get())

  private fun beginAttempt(
    historyActive: Boolean,
    toolchain: MutationToolchainRecord,
    firstAttempt: Boolean,
  ): PitestAttempt {
    val suite = suiteName.get()
    val reportDir = currentReportDirectory()
    if (historyActive) {
      val history = historyFile.get().asFile
      history.parentFile.mkdirs()
      logger.lifecycle("pitest '$suite': arcmutate history active — $history")
    }

    val invocationId = UUID.randomUUID().toString()
    val bindsEvidence = bindSuiteEvidence.get()
    if (bindsEvidence) {
      certificationSession.get().startAttempt(certifyingProjectPath.get(), suite, invocationId)
    }

    prepareAttemptDirectory(reportDir)
    // After the report's own leaves, its repeat marker among them, were validated and
    // removed: a refused preparation must not leave a marker pointing at deleted files.
    if (firstAttempt) clearKeptFirstAttempt()
    reportDir.resolve(RUNNING_MARKER).writeText("")
    if (!bindsEvidence) return PitestAttempt(invocationId, null, toolchain, null, null)

    Files.deleteIfExists(reportDir.resolve(EVIDENCE_FILE).toPath())
    Files.deleteIfExists(reportDir.resolve(TOOLCHAIN_FILE).toPath())
    reportDir.resolve(EVIDENCE_INVOCATION_FILE).writeText("$invocationId\n")
    return PitestAttempt(
      invocationId,
      evidenceSnapshot(
        invocationId = invocationId,
        reportSha256 = "",
        scope = currentScope(),
        historyAssisted = historyActive,
        mutationToolchainSha256 = toolchain.identitySha256,
      ),
      toolchain,
      uncompiledSourceFingerprint(),
      filterSourceFingerprint(),
    )
  }

  private fun uncompiledSourceFingerprint(): String = UncompiledSourceRecord.fingerprint(
    evidenceProjectDirectory.get().asFile,
    evidenceSourceFiles.files,
    recompiledSourceFiles.files,
  )

  /** What ArcMutate's source-reading filters could see: the evidence sources under PIT's source roots. */
  private fun filterSourceFingerprint(): String = FilterSourceRecord.fingerprint(
    evidenceProjectDirectory.get().asFile,
    sourceDirectories.files,
    evidenceSourceFiles.files,
  )

  private fun completeAttempt(attempt: PitestAttempt, historyActive: Boolean) {
    val suite = suiteName.get()
    val reportDir = currentReportDirectory()
    val scope = currentScope()
    val scopedMarker = reportDir.resolve(SCOPED_MARKER)
    var completedEvidence: PitestEvidence? = null
    var completedUncompiledSources: UncompiledSourceRecord? = null
    var completedFilterSources: FilterSourceRecord? = null

    if (bindSuiteEvidence.get()) {
      val report = reportDir.resolve(REPORT_FILE)
      if (!report.isFile) {
        throw GradleException(
          "pitest '$suite' exited successfully but wrote no CSV report at $report — " +
            "cannot create completed-run evidence"
        )
      }
      val before = attempt.preRunEvidence ?: throw GradleException(
        "pitest '$suite' has no pre-run evidence fingerprint — refusing to certify its report"
      )
      val completedToolchain = mutationToolchainRecord()
      val after = evidenceSnapshot(
        invocationId = before.invocationId,
        reportSha256 = "",
        scope = scope,
        historyAssisted = historyActive,
        mutationToolchainSha256 = completedToolchain.identitySha256,
      )
      val changedInputs = before.differences(after)
      if (changedInputs.isNotEmpty()) {
        throw GradleException(
          "pitest '$suite': evidence inputs changed while PIT was running — refusing to commit " +
            "completed evidence; re-run against a stable checkout:\n" +
            changedInputs.joinToString("\n") { "  $it" }
        )
      }
      check(attempt.preRunToolchain == completedToolchain) {
        "pitest '$suite' mutation-toolchain record changed without changing its identity"
      }
      // The two captures agree, so the run saw one state; the stamp must name that
      // state, not only the one checked before the pre-run capture. An edit that landed
      // between the first check and the capture would otherwise bind the new sources to
      // the classes compiled from the old ones.
      requireRecompileVouchesForClasses()
      // The same files as sourceSha256 above, so this can disagree only when one of
      // them changed between the two reads; either way the run did not see one state.
      val uncompiledSources = uncompiledSourceFingerprint()
      if (uncompiledSources != attempt.preRunUncompiledSourceSha256) {
        throw GradleException(
          "pitest '$suite': evidence inputs changed while PIT was running — refusing to commit " +
            "completed evidence; re-run against a stable checkout:\n" +
            "  uncompiledSourceSha256: recorded=${attempt.preRunUncompiledSourceSha256} " +
            "current=$uncompiledSources"
        )
      }
      // Likewise a part of sourceSha256: the files under PIT's source roots, which
      // ArcMutate's filters read, so a verify can tell them from the test sources.
      val filterSources = filterSourceFingerprint()
      if (filterSources != attempt.preRunFilterSourceSha256) {
        throw GradleException(
          "pitest '$suite': evidence inputs changed while PIT was running — refusing to commit " +
            "completed evidence; re-run against a stable checkout:\n" +
            "  filterSourceSha256: recorded=${attempt.preRunFilterSourceSha256} " +
            "current=$filterSources"
        )
      }
      completedEvidence = before.copy(reportSha256 = PitestEvidence.sha256(report))
      completedUncompiledSources = UncompiledSourceRecord(before.invocationId, uncompiledSources)
      completedFilterSources = FilterSourceRecord(before.invocationId, filterSources)
    }

    if (scope == PitestEvidence.FULL_SCOPE) {
      Files.deleteIfExists(scopedMarker.toPath())
    } else {
      scopedMarker.writeText("$scope\n")
    }
    val historyMarker = reportDir.resolve(HISTORY_MARKER)
    if (historyActive) historyMarker.writeText("") else Files.deleteIfExists(historyMarker.toPath())

    completedEvidence?.let { evidence ->
      val invocationFile = reportDir.resolve(EVIDENCE_INVOCATION_FILE)
      check(invocationFile.readText().trim() == evidence.invocationId) {
        "pitest '$suite' invocation marker changed while PIT was running"
      }
      val completedToolchain = attempt.preRunToolchain
      check(completedToolchain.identitySha256 == evidence.mutationToolchainSha256) {
        "pitest '$suite' mutation-toolchain record disagrees with completed evidence"
      }
      BaselineFiles.writeAtomically(reportDir.resolve(TOOLCHAIN_FILE), completedToolchain.render())
      completedUncompiledSources?.let {
        BaselineFiles.writeAtomically(reportDir.resolve(UNCOMPILED_SOURCES_FILE), it.render())
      }
      completedFilterSources?.let {
        BaselineFiles.writeAtomically(reportDir.resolve(FILTER_SOURCES_FILE), it.render())
      }
      BaselineFiles.writeAtomically(reportDir.resolve(EVIDENCE_FILE), evidence.render())
      certificationSession.get().recordCompleted(certifyingProjectPath.get(), suite, evidence)
      Files.deleteIfExists(invocationFile.toPath())
    }

    // A report becomes consumable only after every completion marker and evidence
    // manifest are durable. Any failure above deliberately leaves this sentinel.
    Files.deleteIfExists(reportDir.resolve(RUNNING_MARKER).toPath())
  }

  private fun currentScope(): String =
    PitestReportDirectories.normalizedScope(mutateOnly.orNull) ?: PitestEvidence.FULL_SCOPE

  protected fun currentReportDirectory(): File = PitestReportDirectories.select(
    reportDirectory.get().asFile,
    scopedReportDirectory.get().asFile,
    mutateOnly.orNull,
  )

  protected fun currentCsvReport(): File = currentReportDirectory().resolve(REPORT_FILE)

  /** Direct PIT arguments/providers would bypass managed configuration and evidence identity. */
  private fun unmanagedPitArgumentsPresent(): Boolean =
    getArgs().isNotEmpty() || argumentProviders.any { it !== commandLineProvider }

  private fun evidenceSnapshot(
    invocationId: String,
    reportSha256: String,
    scope: String,
    historyAssisted: Boolean,
    mutationToolchainSha256: String,
  ): PitestEvidence {
    return PitestEvidenceSnapshot.capture(PitestEvidenceSnapshotInput(
      suite = suiteName.get(),
      invocationId = invocationId,
      pitestVersion = pitestVersion.get(),
      junitPluginVersion = junitPluginVersion.get(),
      javaVersion = javaLauncher.get().metadata.javaRuntimeVersion,
      projectDirectory = evidenceProjectDirectory.get().asFile,
      pluginCode = evidencePluginCode.singleFile,
      sourceFiles = evidenceSourceFiles.files,
      classFiles = evidenceClassFiles.files,
      runtimeClasspath = evidenceClasspath.files,
      toolClasspath = effectiveToolClasspath.files,
      mutationToolchainSha256 = mutationToolchainSha256,
      targetClasses = targetClasses.get(),
      excludedClasses = excludedClasses.get(),
      targetTests = targetTests.get(),
      mutators = mutators.get(),
      threads = threads.get(),
      timeoutFactor = timeoutFactor.get(),
      timeoutConst = timeoutConst.get(),
      mutationBytecodeRelease = mutationBytecodeRelease.get(),
      recompileExcludes = recompileExcludes.get(),
      reportSha256 = reportSha256,
      scope = scope,
      historyAssisted = historyAssisted,
    ), minionJvmArgs.get(), expectedPluginSha256.get(), mutationUnitSize.get(), verbosity.get(),
      excludedTestClasses.get(), mainClass.get())
  }

  private fun requirePluginCodeUnchanged(context: String) {
    val code = evidencePluginCode.singleFile
    try {
      HardeningPluginIdentityGuard.requireUnchanged(
        code,
        expectedPluginSha256.get(),
        localRepoArtifactPath.get(),
        expectedLocalRepoArtifactSha256.get(),
        context,
      )
    } catch (e: IllegalStateException) {
      throw GradleException(
        "${e.message}; refusing evidence from mixed plugin bytes", e)
    }
  }

  private data class PitestAttempt(
    val invocationId: String,
    val preRunEvidence: PitestEvidence?,
    val preRunToolchain: MutationToolchainRecord,
    val preRunUncompiledSourceSha256: String?,
    val preRunFilterSourceSha256: String?,
  )

  /** A PIT process that has ended, with what is needed to act on it. */
  private class AttemptRun(
    val attempt: PitestAttempt,
    val logs: PitestAttemptLogs,
    val outputSummary: PitestOutputSummary?,
    val exitValue: Int,
  )

  /** The first attempt, once set aside for a repeat; [notice] announces the repeat when it starts. */
  private class ReplacedAttempt(val death: EarlyMinionDeath, val directory: File, val notice: String)

  /** The suite's history file as the first attempt found it, so a repeat can be given the same. */
  private class HistorySnapshot private constructor(
    private val history: File,
    private val copy: File,
    private val existed: Boolean,
  ) {
    private var keepCopy = false

    fun restore() {
      try {
        if (!existed) {
          Files.deleteIfExists(history.toPath())
          return
        }
        val staged = File(history.parentFile, history.name + ".restore")
        Files.copy(copy.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING)
        Files.move(
          staged.toPath(),
          history.toPath(),
          StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE,
        )
      } catch (failure: IOException) {
        // The file holds the first attempt's results. No history is always safe, since
        // the next history-assisted run is then a full one; this file as it is, is not.
        val removed = try {
          Files.deleteIfExists(history.toPath())
          true
        } catch (_: IOException) {
          false
        }
        keepCopy = !removed
        throw IOException(
          "the history file could not be put back to what it was before the first attempt " +
            "($failure); " + if (removed) {
              "it was removed instead, so the next history-assisted run is a full one"
            } else {
              "it could not be removed either and still holds the first attempt's results: " +
                "delete $history before the next run; the earlier copy, if there was one, is $copy"
            },
          failure,
        )
      }
    }

    fun discard() {
      if (!keepCopy) Files.deleteIfExists(copy.toPath())
    }

    companion object {
      fun take(history: File, temporaryDirectory: File): HistorySnapshot {
        BaselineFiles.requireRegularFileOrMissing(history)
        val copy = File(temporaryDirectory, "history-before-first-attempt")
        val existed = history.isFile
        if (existed) {
          Files.copy(history.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } else {
          Files.deleteIfExists(copy.toPath())
        }
        return HistorySnapshot(history, copy, existed)
      }
    }
  }

  private enum class AttemptLogDisposition {
    FAILED,
    TOLERATED_NON_ZERO,
  }

  private data class PitestAttemptLogs(
    val standardOutput: File,
    val errorOutput: File,
  ) {
    constructor(reportDirectory: File) : this(
      reportDirectory.resolve(STANDARD_OUTPUT_LOG),
      reportDirectory.resolve(ERROR_OUTPUT_LOG),
    )
  }

  /**
   * Invalidates only leaves whose continued presence can be mistaken for this
   * attempt's decision-grade output. The report directory is a public JavaExec
   * customization surface, so unrelated/deep HTML content is never recursively
   * deleted here.
   */
  private fun prepareAttemptDirectory(reportDirectory: File) {
    BaselineFiles.requireDirectoryOrMissing(reportDirectory)
    if (!reportDirectory.isDirectory && !reportDirectory.mkdirs()) {
      throw GradleException("pitest '${suiteName.get()}': cannot create report directory $reportDirectory")
    }
    val staleLeaves = listOf(
      REPORT_FILE,
      XML_REPORT_FILE,
      HTML_INDEX_FILE,
      RUNNING_MARKER,
      SCOPED_MARKER,
      HISTORY_MARKER,
      EVIDENCE_FILE,
      TOOLCHAIN_FILE,
      UNCOMPILED_SOURCES_FILE,
      FILTER_SOURCES_FILE,
      EVIDENCE_INVOCATION_FILE,
      STANDARD_OUTPUT_LOG,
      ERROR_OUTPUT_LOG,
      AutomaticRerun.FILE_NAME,
    ).map(reportDirectory::resolve)
    // Validate the complete set before deleting any leaf so a linked/non-regular
    // artifact cannot produce a half-invalidated attempt directory.
    staleLeaves.forEach(BaselineFiles::requireRegularFileOrMissing)
    staleLeaves.forEach(BaselineFiles::deleteIfExists)
  }

  /**
   * A full-scope first attempt replaces the report that an older repeat's kept files
   * described, so they go with it. A scoped run leaves that report, and them, alone.
   */
  private fun clearKeptFirstAttempt() {
    val keepDirectory = firstAttemptKeepDirectory() ?: return
    if (currentScope() != PitestEvidence.FULL_SCOPE) return
    BaselineFiles.requireDirectoryOrMissing(keepDirectory)
    val leaves = listOf(REPORT_FILE, STANDARD_OUTPUT_LOG, ERROR_OUTPUT_LOG).map(keepDirectory::resolve)
    leaves.forEach(BaselineFiles::requireRegularFileOrMissing)
    leaves.forEach(BaselineFiles::deleteIfExists)
  }

  private fun mutationToolchainRecord(): MutationToolchainRecord {
    val projectDirectory = evidenceProjectDirectory.get().asFile
    val lookupStart = workingDir
    require(lookupStart.canonicalFile == projectDirectory.canonicalFile) {
      "pitest '${suiteName.get()}': hardening owns workingDir $projectDirectory so PIT project-base " +
          "and any ArcMutate certificate lookup remain provenance-bound; was $lookupStart"
    }
    return MutationToolchainRecord.capture(
      pitestVersion = pitestVersion.get(),
      junitPluginVersion = junitPluginVersion.get(),
      toolClasspath = effectiveToolClasspath.files,
      arcMutateBaseVersion = arcMutateBaseVersion.get(),
      arcMutateEnabled = historyLicensed.get(),
      reportDirectory = currentReportDirectory(),
      projectBaseDirectory = projectDirectory,
      lookupStartDirectory = lookupStart,
      observationDate = LocalDate.now(Clock.systemUTC()),
    )
  }

  private companion object {
    const val REPORT_FILE = "mutations.csv"
    const val XML_REPORT_FILE = "mutations.xml"
    const val HTML_INDEX_FILE = "index.html"
    const val RUNNING_MARKER = ".running"
    const val SCOPED_MARKER = ".scoped"
    const val HISTORY_MARKER = ".history-assisted"
    const val EVIDENCE_FILE = ".evidence.tsv"
    const val TOOLCHAIN_FILE = ".toolchain.tsv"
    const val UNCOMPILED_SOURCES_FILE = UncompiledSourceRecord.FILE_NAME
    const val FILTER_SOURCES_FILE = FilterSourceRecord.FILE_NAME
    const val EVIDENCE_INVOCATION_FILE = ".evidence-invocation"
    const val STANDARD_OUTPUT_LOG = "pitest.stdout.log"
    const val ERROR_OUTPUT_LOG = "pitest.stderr.log"
  }
}

/** Normal ratcheted PIT execution. */
@UntrackedTask(because = "Mutation testing must make a fresh attempt whenever selected")
abstract class PitestRunTask : PitestExecTask() {

  /** Root of the mutation recompile whose production classes are about to be scanned. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val adviceClassesDirectory: ConfigurableFileCollection

  /** Source roots used to distinguish production classes from recompiled test scaffolding. */
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val adviceTestSourceDirectories: ConfigurableFileCollection

  @get:Input
  abstract val adviceSiblingTargets: MapProperty<String, List<String>>

  @get:Input
  abstract val adviceSiblingExcludes: MapProperty<String, List<String>>

  @get:Input
  abstract val adviceDeclinedMutators: MapProperty<String, String>

  @get:Input
  abstract val adviceDeclinedExclusions: MapProperty<String, String>

  @get:Input
  abstract val adviceTrialTaskPath: Property<String>

  @get:Input
  abstract val adviceAdvisoryScope: Property<String>

  @get:ServiceReference("hardeningAdvisoryLog")
  abstract val advisoryLog: Property<HardeningAdvisoryLog>

  /**
   * Whether a full-scope first attempt that ended with a minion PIT never heard from is
   * repeated once. The plugin sets it from the host: true on macOS, where PIT 1.30.2 can
   * be given a port another program holds; no other PIT release is repeated. Not on the
   * hardening DSL and not evidence; it only decides how many PIT processes one execution
   * may start.
   */
  @get:Input
  abstract val rerunEarlyMinionDeath: Property<Boolean>

  /** Where a replaced first attempt's logs and report are kept, outside the report directory. */
  @get:Internal
  abstract val firstAttemptDirectory: DirectoryProperty

  init {
    rerunEarlyMinionDeath.convention(false)
    adviceSiblingTargets.convention(emptyMap())
    adviceSiblingExcludes.convention(emptyMap())
    adviceDeclinedMutators.convention(emptyMap())
    adviceDeclinedExclusions.convention(emptyMap())
  }

  @TaskAction
  override fun exec() {
    val started = System.nanoTime()
    var failed = true
    try {
      super.exec()
      failed = false
    } finally {
      advisoryLog.get().recordWallClock(
        path, System.nanoTime() - started, if (failed) " (failed)" else "")
    }
  }

  override fun rerunsEarlyMinionDeath(): Boolean = rerunEarlyMinionDeath.get()

  override fun firstAttemptKeepDirectory(): File? = firstAttemptDirectory.orNull?.asFile

  override fun onEarlyMinionDeathRepeat(summary: String) {
    advisoryLog.get().record(adviceAdvisoryScope.get(), summary)
  }

  override fun beforeAttempt() {
    super.beforeAttempt()
    val unitSize = mutationUnitSize.get()
    if (unitSize !in 0..1) {
      throw GradleException(
        "pitest '${suiteName.get()}': unsupported diagnostic mutation unit size $unitSize"
      )
    }
    if (unitSize == 1) {
      val scope = PitestReportDirectories.normalizedScope(mutateOnly.orNull)
        ?: throw GradleException(
          "pitest '${suiteName.get()}': -PisolateMutants requires " +
            "-PmutateOnly=<class-glob>; isolated execution is a scoped diagnostic, " +
            "not full-population evidence"
        )
      logger.lifecycle(
        "pitest '${suiteName.get()}': one-mutant-per-unit diagnostic for $scope — " +
          "history disabled; result is scoped and cannot support a record decision"
      )
    }
  }

  override fun afterAttemptStarted() {
    val classesDir = adviceClassesDirectory.singleFile
    // No recompiled classes means nothing was scanned. Treating that as a clean
    // scan would wrongly report every recorded decline as stale.
    if (!classesDir.isDirectory) return

    val suite = suiteName.get()
    val siblingExcludes = adviceSiblingExcludes.get()
    val siblingScopes = adviceSiblingTargets.get()
      .filterKeys { it != suite }
      .map { (sibling, targets) ->
        ExclusionAudit.SuiteScope(targets, siblingExcludes[sibling].orEmpty())
      }
    val swallowed = ExclusionAudit.swallowedProductionClasses(
      classesDir,
      targetClasses.get(),
      excludedClasses.get(),
      adviceTestSourceDirectories.files,
      siblingScopes,
    )
    val declined = ExclusionAudit.applyDeclines(swallowed, adviceDeclinedExclusions.get())
    val scope = adviceAdvisoryScope.get()

    ExclusionAudit.warning(suite, declined.reported)?.let { warning ->
      logger.warn(warning)
      advisoryLog.get().record(
        scope,
        "${declined.reported.size} production class(es) swallowed by excludedClasses",
      )
    }
    ExclusionAudit.staleDeclineWarning(suite, declined.staleGlobs)?.let { warning ->
      logger.warn(warning)
      advisoryLog.get().record(scope, "${declined.staleGlobs.size} stale exclusion decline(s)")
    }
    ExclusionAudit.blankDeclineWarning(suite, declined.blankGlobs)?.let { warning ->
      logger.warn(warning)
      advisoryLog.get().record(
        scope,
        "${declined.blankGlobs.size} exclusion decline(s) without a reason",
      )
    }

    val enabledMutators = mutators.get()
    val advice = MutatorAdvice.advise(
      MutatorAdvice.scan(
        classesDir,
        targetClasses.get(),
        excludedClasses.get(),
        enabledMutators,
      ),
      enabledMutators,
      adviceDeclinedMutators.get(),
    )
    advice.findings.forEach { finding ->
      logger.warn(
        "pitest '$suite': ${finding.classCount} mutated class(es) call ${finding.label} arithmetic " +
          "(${finding.callCount} call site(s)), which the enabled mutator set cannot mutate — " +
          "those computations are currently unmutated, not proven.\n" +
          "  measure it: ./gradlew ${adviceTrialTaskPath.get()} " +
          "-PtrialMutators=${finding.mutator}\n" +
          "  then enable what fires (mutators = \"...,${finding.mutator}\") and record the numbers, " +
          "or record the measured decision not to: " +
          "declineMutator(\"${finding.mutator}\", \"what the trial generated, and why it was not worth it\").",
      )
      advisoryLog.get().record(
        scope,
        "${finding.classCount} class(es) use unmutated ${finding.label} arithmetic",
      )
    }
    advice.staleDeclines.forEach { stale ->
      logger.warn(
        "pitest '$suite': the recorded decline of ${stale.mutator} is stale — ${stale.why}.",
      )
      advisoryLog.get().record(scope, "stale ${stale.mutator} mutator decline")
    }
  }

  override fun afterSuccessfulAttempt(
    slowestTestName: String?,
    slowestTestDurationMillis: Long?,
  ) {
    val name = slowestTestName ?: return
    val durationMillis = slowestTestDurationMillis ?: return
    if (!shouldAdvisePitestCoverageTestCost(durationMillis)) return

    val scope = adviceAdvisoryScope.get()
    val recordedKill = try {
      pitestSlowTestHasRecordedKill(name, currentCsvReport().readLines())
    } catch (_: IOException) {
      false
    }
    if (!recordedKill) {
      logger.info(
        "$scope: slowest PIT coverage-phase test '$name' took $durationMillis ms. " +
          "No matching killing-test identity was established in the current report; " +
          "this does not establish whether it covers mutated code. Retained as a runtime " +
          "diagnostic, without adding a hardening advisory."
      )
      return
    }
    logger.warn(
      "$scope: slowest PIT coverage-phase test '$name' took $durationMillis ms " +
          "(advisory threshold ${PITEST_COVERAGE_TEST_COST_ADVISORY_MILLIS} ms) — potential " +
          "repeated harness cost. The current report names this test as a target mutant's " +
          "killing test. Its coverage-phase duration does not diagnose a timeout cause or " +
          "prescribe a remedy; investigate unnecessary harness work on the covering path " +
          "and remeasure."
    )
    advisoryLog.get().record(
      scope,
      "slowest PIT coverage-phase test took $durationMillis ms",
    )
  }
}

/** Second convergence observation; never valid inside the certification graph. */
@UntrackedTask(because = "Convergence compares two fresh observations")
abstract class PitestConvergeTask : PitestExecTask() {
  override fun failedGeneratedReportGuidance(): String {
    val workflow = qualifiedHardeningTaskPath(certifyingProjectPath.get(), "pitestConverge")
    return generatedReportRetryGuidance(
      retryAction = "run $workflow from the start",
      workflowDescription = "convergence",
    )
  }

  override fun beforeAttempt() {
    PitestReportDirectories.normalizedScope(mutateOnly.orNull)?.let { scope ->
      throw GradleException(
        "pitestConverge cannot run with -PmutateOnly=$scope: convergence requires two " +
          "full-population observations. Run the scoped diagnostic and convergence in separate " +
          "Gradle invocations."
      )
    }
    if (certificationSession.get().isActive(certifyingProjectPath.get())) {
      throw GradleException(
        "pitestConverge cannot run inside hardeningCertify: convergence's unverified round two would " +
          "replace the strict-verified report the certification receipt must bind. Run the two " +
          "workflows in separate Gradle invocations."
      )
    }
  }
}

/** Verbose, history-free PIT diagnosis isolated from every decision-grade report. */
@UntrackedTask(because = "PIT diagnostics must execute whenever selected")
abstract class PitestDiagnosticTask : PitestExecTask() {
  init {
    historyRequested.convention(false)
    bindSuiteEvidence.convention(false)
    diagnosticMode.convention(true)
    verbosity.convention(HardeningCommandLines.PitestVerbosity.VERBOSE_NO_SPINNER)
  }

  override fun beforeAttempt() {
    val diagnosticVerbosity =
      HardeningCommandLines.PitestVerbosity.normalize(verbosity.get())
    val overriddenInvariants = buildList {
      if (historyRequested.get()) add("historyRequested must be false")
      if (bindSuiteEvidence.get()) add("bindSuiteEvidence must be false")
      if (!enforceExit.get()) add("enforceExit must be true")
      if (!diagnosticMode.get()) add("diagnosticMode must be true")
      if (diagnosticVerbosity != HardeningCommandLines.PitestVerbosity.VERBOSE_NO_SPINNER) {
        add("verbosity must be ${HardeningCommandLines.PitestVerbosity.VERBOSE_NO_SPINNER}")
      }
    }
    if (overriddenInvariants.isNotEmpty()) {
      throw GradleException(
        "pitest '${suiteName.get()}': diagnostic safety invariant(s) were overridden: " +
          overriddenInvariants.joinToString("; ")
      )
    }
    if (certificationSession.get().isActive(certifyingProjectPath.get())) {
      throw GradleException(
        "pitest '${suiteName.get()}': verbose diagnostics cannot run inside hardeningCertify; " +
          "run the diagnostic and certification in separate Gradle invocations"
      )
    }
    logger.lifecycle(
      "pitest '${suiteName.get()}': VERBOSE_NO_SPINNER diagnostic — history disabled; " +
        "isolated output cannot support baseline, timeout-audit, mode, or certification decisions"
    )
  }
}

/** Candidate-mutator measurement: isolated report, no history, and a tolerated zero-fire exit. */
@UntrackedTask(because = "A mutator trial must execute whenever selected")
abstract class PitestMutatorTrialTask : PitestExecTask() {
  init {
    historyRequested.convention(false)
    enforceExit.convention(false)
    bindSuiteEvidence.convention(false)
  }

  override fun beforeAttempt() {
    if (!mutators.isPresent || mutators.get().isBlank()) {
      throw GradleException(
        "pitestMutatorTrial needs -PtrialMutators=<MUTATOR[,...]> — candidates only " +
          "(e.g. EXPERIMENTAL_NAKED_RECEIVER), not the suite's existing set"
      )
    }
    // The common attempt lifecycle clears every known decision-grade leaf without
    // recursively deleting consumer-added report content.
  }

  override fun failedGeneratedReportGuidance(): String {
    val workflow = qualifiedHardeningTaskPath(certifyingProjectPath.get(), "pitestMutatorTrial")
    return generatedReportRetryGuidance(
      retryAction = "run $workflow again with -PtrialMutators=${mutators.get()}",
      workflowDescription = "trial",
    )
  }

  override fun toleratedNonZeroExitContext(): String =
    "for a mutator trial a candidate set that cannot fire is an expected cause"
}

private class PitestCommandLineProvider(
  private val applicationClasspath: ConfigurableFileCollection,
  private val targetClasses: ListProperty<String>,
  private val mutateOnly: Property<String>,
  private val excludedClasses: ListProperty<String>,
  private val targetTests: Property<String>,
  private val excludedTestClasses: ListProperty<String>,
  private val sourceDirectories: ConfigurableFileCollection,
  private val reportDirectory: DirectoryProperty,
  private val scopedReportDirectory: DirectoryProperty,
  private val projectBaseDirectory: DirectoryProperty,
  private val mutators: Property<String>,
  private val outputFormats: ListProperty<String>,
  private val timestampedReports: Property<Boolean>,
  private val verbosity: Property<String>,
  private val threads: Property<Int>,
  private val minionJvmArgs: ListProperty<String>,
  private val timeoutFactor: Property<Double>,
  private val timeoutConst: Property<Long>,
  private val mutationUnitSize: Property<Int>,
  private val historyFile: RegularFileProperty,
) : CommandLineArgumentProvider {

  private var historyActiveForExecution = false

  fun useHistory(active: Boolean) {
    historyActiveForExecution = active
  }

  override fun asArguments(): Iterable<String> {
    return HardeningCommandLines.pitest(
      HardeningCommandLines.Pitest(
        applicationClasspath = applicationClasspath.files.toList(),
        targetClasses = targetClasses.get(),
        mutateOnly = mutateOnly.orNull,
        excludedClasses = excludedClasses.get(),
        targetTests = targetTests.get(),
        excludedTestClasses = excludedTestClasses.get(),
        sourceDirectories = sourceDirectories.files.toList(),
        reportDirectory = PitestReportDirectories.select(
          reportDirectory.get().asFile,
          scopedReportDirectory.get().asFile,
          mutateOnly.orNull,
        ),
        projectBaseDirectory = projectBaseDirectory.get().asFile,
        mutators = mutators.get(),
        outputFormats = outputFormats.get(),
        timestampedReports = timestampedReports.get(),
        verbosity = verbosity.get(),
        threads = threads.get(),
        minionJvmArgs = minionJvmArgs.get(),
        timeoutFactor = timeoutFactor.get().toString(),
        timeoutConst = timeoutConst.get(),
        historyActive = historyActiveForExecution,
        historyFile = historyFile.get().asFile,
        mutationUnitSize = mutationUnitSize.get(),
      )
    )
  }
}

internal object PitestReportDirectories {
  fun normalizedScope(mutateOnly: String?): String? = mutateOnly?.trim()?.also { scope ->
    if (scope.isEmpty()) {
      throw GradleException(
        "-PmutateOnly requires a nonblank class glob; omit the property for a full-population run"
      )
    }
    // `scope` is the only field carrying mutateOnly into the evidence, and an
    // unscoped run records the sentinel below. Spelled as the sentinel, a run
    // narrowed to one glob records itself as a full-population run — and the
    // out-of-band `.scoped` marker, the only other discriminator, is decided by the
    // same string comparison, so it is removed too. Refused here because this is the
    // funnel the command line, the marker and the manifest all pass through.
    if (scope == PitestEvidence.FULL_SCOPE) {
      throw GradleException(
        "-PmutateOnly cannot be '${PitestEvidence.FULL_SCOPE}': that is the scope a " +
          "full-population run records, so a scoped run spelled this way would be " +
          "indistinguishable from one. Omit the property for a full-population run."
      )
    }
  }

  fun select(full: File, scoped: File, mutateOnly: String?): File =
    if (normalizedScope(mutateOnly) == null) full else scoped
}
