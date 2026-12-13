package software.sava.build.hardening.task

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import software.sava.build.hardening.HardeningAdvisoryLog
import software.sava.build.hardening.HardeningCertificationSession
import software.sava.build.hardening.HardeningCertificationAggregateSession
import software.sava.build.hardening.HardeningOperationSession
import software.sava.build.hardening.HardeningPluginIdentityGuard
import software.sava.build.hardening.BaselineFiles
import software.sava.build.hardening.FilterSourceRecord
import software.sava.build.hardening.CertificationGitIdentity
import software.sava.build.hardening.CertificationGitIdentityCapture
import software.sava.build.hardening.CertificationAggregateProjectRegistration
import software.sava.build.hardening.CommittedMutationProvenance
import software.sava.build.hardening.MutationToolchainRecord
import software.sava.build.hardening.PitestEvidence
import software.sava.build.hardening.PitestEvidenceSnapshot
import software.sava.build.hardening.PitestEvidenceSnapshotInput
import software.sava.build.hardening.ProjectWriteOperation
import software.sava.build.hardening.RecompileSourceStamp
import software.sava.build.hardening.UncompiledSourceRecord
import software.sava.build.hardening.qualifiedHardeningTaskPath
import java.io.File
import javax.inject.Inject
import java.time.Clock
import java.time.LocalDate

/** One installed authority for restarting an atomic, project-scoped certification receipt. */
internal fun certificationRetryGuidance(projectPath: String): String {
  val taskPath = if (projectPath == ":") ":hardeningCertify" else "$projectPath:hardeningCertify"
  return "\n  Retry: after resolving the condition above, run $taskPath in a new Gradle " +
    "invocation. Its receipt is project-atomic: every suite in this project re-executes in " +
    "that invocation; completed receipts from other projects remain independent."
}

/** The second field of a receipt-level `refused` record: one line, no field delimiter. */
internal fun certificationRefusalReason(failure: Throwable): String =
  (failure.message ?: failure::class.java.simpleName)
    .replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')

/** Retry contract for evidence covering only the projects registered by this Gradle root. */
internal fun certificationAggregateRetryGuidance(): String =
  "\n  Retry: after resolving the condition above, run :hardeningCertifyAll in a new " +
    "Gradle invocation without configuration-on-demand. The aggregate covers this Gradle " +
    "root only; it does not certify included builds or every project in the surrounding repository."

/** Establishes the root lock and durable invocation sentinel. */
@UntrackedTask(because = "Every aggregate invocation must establish fresh cross-process ownership")
abstract class HardeningCertifyAllSelectionTask : DefaultTask() {
  @get:Internal abstract val gradleRootDirectory: DirectoryProperty
  @get:Internal abstract val manifestFile: RegularFileProperty
  @get:Internal abstract val runningFile: RegularFileProperty
  @get:Internal abstract val lockFile: RegularFileProperty
  @get:Input abstract val excludedTaskNames: ListProperty<String>

  @get:ServiceReference("hardeningCertificationAggregateSession")
  abstract val aggregateSession: Property<HardeningCertificationAggregateSession>

  @TaskAction
  fun establishSelectedAggregateAttempt() {
    val root = gradleRootDirectory.get().asFile
    val manifest = manifestFile.get().asFile
    val running = runningFile.get().asFile
    val lock = lockFile.get().asFile
    val stateDirectory = manifest.parentFile ?: throw GradleException(
      "hardeningCertifyAll: aggregate manifest has no parent directory" +
        certificationAggregateRetryGuidance())
    val session = aggregateSession.get()
    try {
      prepareAggregateStateDirectoryAndLock(root, stateDirectory, lock)
      requireAggregateStateLayout(root, stateDirectory, manifest, running, lock)
      val sessionId = session.start(root, lock)
      BaselineFiles.preserveReceiptUnderIncompleteMarker(
        root,
        manifest,
        running,
        "session\t$sessionId\n",
      )
      val excluded = excludedTaskNames.get().sorted()
      check(excluded.isEmpty()) {
        "cannot certify the exact registered aggregate inventory with task exclusion(s): " +
          excluded.joinToString(", ") { "-x $it" }
      }
    } catch (failure: Exception) {
      session.reject(root)
      markAggregateIncomplete(session, root, manifest, running, failure)
      throw GradleException(
        "hardeningCertifyAll: ${failure.message}" + certificationAggregateRetryGuidance(),
        failure,
      )
    }
  }
}

/**
 * Dependency of the public aggregate anchor. Keeping every refusal here means a
 * failed root preflight prevents Gradle from entering the anchor's child finalizers.
 */
@UntrackedTask(because = "Every aggregate invocation validates its exact graph and transitions")
internal abstract class HardeningCertifyAllPreflightTask @Inject constructor(
  objects: org.gradle.api.model.ObjectFactory,
) : DefaultTask() {
  @get:Internal abstract val gradleRootDirectory: DirectoryProperty
  @get:Internal abstract val manifestFile: RegularFileProperty
  @get:Internal abstract val runningFile: RegularFileProperty
  @get:Input abstract val expectedPluginSha256: Property<String>
  @get:Input abstract val excludedTaskNames: ListProperty<String>
  @get:Input abstract val configureOnDemand: Property<Boolean>
  @get:Nested
  internal val projectInventory: NamedDomainObjectContainer<HardeningCertificationAggregateProjectSpec> =
    objects.domainObjectContainer(HardeningCertificationAggregateProjectSpec::class.java)
  @get:Nested
  internal val transitionInventory:
    NamedDomainObjectContainer<HardeningCertificationAggregateTransitionSpec> =
      objects.domainObjectContainer(HardeningCertificationAggregateTransitionSpec::class.java)

  @get:ServiceReference("hardeningCertificationAggregateSession")
  abstract val aggregateSession: Property<HardeningCertificationAggregateSession>

  @TaskAction
  fun requireCompleteAggregateGraphAndTransitions() {
    val root = gradleRootDirectory.get().asFile
    val manifest = manifestFile.get().asFile
    val running = runningFile.get().asFile
    val session = aggregateSession.get()
    try {
      val sessionId = session.sessionId(root) ?: error(
        "aggregate selection did not establish an invocation session")
      check(session.ownsAggregate(root) &&
          BaselineFiles.readRegularFileSnapshot(root, running)
            ?.contentEquals("session\t$sessionId\n".toByteArray(Charsets.UTF_8)) == true) {
        "aggregate selection does not own its durable invocation sentinel"
      }
      val excluded = excludedTaskNames.get().sorted()
      check(excluded.isEmpty()) {
        "cannot certify the exact registered aggregate inventory with task exclusion(s): " +
          excluded.joinToString(", ") { "-x $it" }
      }
      check(!configureOnDemand.get()) {
        "configuration-on-demand can omit hardening projects from the registered aggregate " +
          "inventory; rerun with --no-configure-on-demand"
      }
      val projects = projectInventory.map(HardeningCertificationAggregateProjectSpec::registration)
      // Validate physical Gradle-root containment before any suite path is read.
      // No child can execute during this task action; a later transition finding
      // immediately rejects this transient authorization in the catch below.
      session.activate(root, expectedPluginSha256.get(), projects)
      val expectedSuites = projects.flatMap { registration ->
        registration.suites.map { suite -> registration.projectPath to suite }
      }.sortedWith(compareBy<Pair<String, String>>({ it.first }, { it.second }))
      val transitionSpecs = transitionInventory.toList()
      val actualSuites = transitionSpecs.map { it.projectPath.get() to it.suiteName.get() }
        .sortedWith(compareBy<Pair<String, String>>({ it.first }, { it.second }))
      check(actualSuites.distinct().size == actualSuites.size) {
        "hardeningCertifyAll transition inventory contains duplicate project/suite entries"
      }
      check(actualSuites == expectedSuites) {
        "hardeningCertifyAll transition inventory differs from the registered suite inventory: " +
          "expected ${expectedSuites.joinToString()}, found ${actualSuites.joinToString()}"
      }
      val transitionFindings = transitionSpecs
        .sortedWith(compareBy({ it.projectPath.get() }, { it.suiteName.get() }))
        .mapNotNull(HardeningCertificationAggregateTransitionSpec::finding)
      check(transitionFindings.isEmpty()) {
        renderCertificationTransitionRefusal(transitionFindings)
      }
    } catch (failure: Exception) {
      session.reject(root)
      markAggregateIncomplete(session, root, manifest, running, failure)
      throw GradleException(
        "hardeningCertifyAll: ${failure.message}" + certificationAggregateRetryGuidance(),
        failure,
      )
    }
  }
}

/** Public no-op anchor whose finalizers run only after the dependency preflight succeeds. */
@UntrackedTask(because = "Always schedules the registered project certification finalizers")
internal abstract class HardeningCertifyAllTask : DefaultTask() {
  @TaskAction
  fun establishAuthorizedAggregateAnchor() = Unit
}

/** One explicitly configured project/suite contribution; filesystem discovery is not used. */
abstract class HardeningCertificationAggregateProjectSpec @Inject constructor(
  private val specName: String,
) : Named {
  init {
    suiteNames.convention(emptyList())
  }

  @Internal
  override fun getName(): String = specName

  @get:Input abstract val projectPath: Property<String>
  @get:Internal abstract val projectDirectory: DirectoryProperty
  @get:Internal abstract val receiptFile: RegularFileProperty
  @get:Internal abstract val runningFile: RegularFileProperty
  @get:Input abstract val suiteNames: ListProperty<String>

  internal fun registration(): CertificationAggregateProjectRegistration =
    CertificationAggregateProjectRegistration(
      projectPath.get(),
      projectDirectory.get().asFile,
      receiptFile.get().asFile,
      runningFile.get().asFile,
      suiteNames.get().sorted(),
    )
}

/** One suite's committed provenance and configured transition metadata. */
abstract class HardeningCertificationAggregateTransitionSpec @Inject constructor(
  private val specName: String,
) : Named {
  @Internal
  override fun getName(): String = specName

  @get:Input abstract val projectPath: Property<String>
  @get:Input abstract val suiteName: Property<String>
  @get:Input abstract val pitestTaskPath: Property<String>
  @get:Input abstract val baselineRebaseTaskPath: Property<String>
  @get:Internal abstract val projectDirectory: DirectoryProperty
  @get:Input abstract val pitestVersion: Property<String>
  @get:Input abstract val junitPluginVersion: Property<String>
  @get:Input abstract val arcMutateBaseVersion: Property<String>
  @get:Input abstract val arcMutateLicensed: Property<Boolean>

  internal fun finding(): CertificationTransitionFinding? {
    val project = projectPath.get()
    val suite = suiteName.get()
    val projectRoot = projectDirectory.get().asFile
    val configDirectory = projectRoot.resolve("config/pitest")
    val baseline = configDirectory.resolve("$suite-accepted.csv")
    val timeouts = configDirectory.resolve("$suite-timeouts.csv")
    val pitVersionFile = configDirectory.resolve("$suite-pitest-version")
    val toolchainFile = configDirectory.resolve("$suite-pitest-toolchain.tsv")
    val files = listOf(baseline, timeouts, pitVersionFile, toolchainFile)
    val pathFailure = runCatching {
      files.forEach { BaselineFiles.requireRegularFileOrMissing(projectRoot, it) }
    }.exceptionOrNull()
    if (pathFailure != null) {
      return CertificationTransitionFinding(
        project,
        suite,
        CertificationPreflightFindingKind.BLOCKER,
        listOf("committed mutation provenance path is invalid: ${pathFailure.message}"),
        null,
        null,
      )
    }

    fun text(file: File): String? = BaselineFiles.readRegularFileSnapshot(projectRoot, file)
      ?.toString(Charsets.UTF_8)

    val baselineText = text(baseline)
    val timeoutText = text(timeouts)
    val provenance = CommittedMutationProvenance.classify(
      baselineText != null || timeoutText != null,
      text(pitVersionFile),
      text(toolchainFile),
    )
    val reasons = buildList {
      provenance.malformedPitVersion?.let {
        add("malformed committed PIT-version stamp: $it")
      }
      provenance.malformedToolchain?.let {
        add("malformed committed mutation-toolchain record: $it")
      }
      if (provenance.orphan) {
        add("mutation-provenance sidecar(s) exist without an accepted or timeout record")
      }
      if (provenance.torn) {
        add("committed mutation provenance is torn; exactly one required sidecar exists")
      }
      if (provenance.disagreement) {
        add(
          "committed provenance disagrees: PIT-version stamp says ${provenance.pitVersion}, " +
            "toolchain record says ${provenance.toolchain?.pitestVersion}",
        )
      }
      provenance.pitVersion?.let { recorded ->
        val current = pitestVersion.get()
        if (recorded != current) {
          add("committed PIT version $recorded differs from configured PIT $current")
        }
      }
    }.toMutableList()

    provenance.toolchain?.let { recorded ->
      val currentJunit = junitPluginVersion.get()
      if (recorded.junitPluginVersion != currentJunit) {
        reasons += "committed PIT JUnit plugin ${recorded.junitPluginVersion} differs from " +
          "configured plugin $currentJunit"
      }
      val currentArcMutate =
        if (arcMutateLicensed.get()) arcMutateBaseVersion.get() else null
      if (recorded.arcMutateBaseVersion != currentArcMutate) {
        reasons += "committed ArcMutate activation/base " +
          "${recorded.arcMutateBaseVersion ?: MutationToolchainRecord.ABSENT} differs from " +
          "configured ${currentArcMutate ?: MutationToolchainRecord.ABSENT}"
      }
    }
    return reasons.takeIf { it.isNotEmpty() }?.let {
      CertificationTransitionFinding(
        project,
        suite,
        CertificationPreflightFindingKind.TRANSITION,
        it,
        pitestTaskPath.get(),
        baselineRebaseTaskPath.get(),
      )
    }
  }
}

internal enum class CertificationPreflightFindingKind { TRANSITION, BLOCKER }

internal data class CertificationTransitionFinding(
  val projectPath: String,
  val suiteName: String,
  val kind: CertificationPreflightFindingKind,
  val reasons: List<String>,
  val pitestTaskPath: String?,
  val baselineRebaseTaskPath: String?,
) {
  init {
    require(reasons.isNotEmpty()) { "certification preflight finding has no reason" }
    when (kind) {
      CertificationPreflightFindingKind.TRANSITION -> {
        requireNotNull(pitestTaskPath) { "transition finding has no observation task" }
        requireNotNull(baselineRebaseTaskPath) { "transition finding has no Rebase writer" }
      }
      CertificationPreflightFindingKind.BLOCKER -> {
        require(pitestTaskPath == null && baselineRebaseTaskPath == null) {
          "configuration/path blocker must not authorize mutation tasks"
        }
      }
    }
  }
}

internal fun renderCertificationTransitionRefusal(
  findings: List<CertificationTransitionFinding>,
): String = buildString {
  val transitions = findings.filter { it.kind == CertificationPreflightFindingKind.TRANSITION }
  val blockers = findings.filter { it.kind == CertificationPreflightFindingKind.BLOCKER }
  if (blockers.isEmpty()) {
    val suiteNoun = if (transitions.size == 1) "suite" else "suites"
    appendLine(
      "mutation-transition preflight found ${transitions.size} $suiteNoun requiring a reviewed " +
        "BaselineRebase before certification; the aggregate did not start child PIT or invoke " +
        "a baseline writer",
    )
  } else {
    appendLine(
      "aggregate preflight found ${transitions.size} reviewed mutation transition(s) and " +
        "${blockers.size} configuration/path blocker(s); the aggregate did not start child PIT " +
        "or invoke a baseline writer",
    )
  }
  findings.forEach { finding ->
    appendLine("  ${finding.projectPath} :: ${finding.suiteName}")
    finding.reasons.forEach { appendLine("    reason: $it") }
    if (finding.kind == CertificationPreflightFindingKind.TRANSITION) {
      appendLine("    observe: ${finding.pitestTaskPath} -PnoMutationHistory")
      appendLine("    writer: ${finding.baselineRebaseTaskPath}")
    } else {
      appendLine("    remedy: fix the path/configuration error and rerun the aggregate; this " +
        "finding does not authorize a BaselineRebase writer")
    }
  }
  if (transitions.isNotEmpty()) {
    append(
      "This refusal is the expected adoption stopping point for a PIT or mutation-toolchain " +
        "transition. Review each fresh full history-free observation, run only the listed " +
        "BaselineRebase writers, review and commit their changes, then rerun " +
        ":hardeningCertifyAll. Budget two fresh full observations per transitioning suite: " +
        "the review run, then BaselineRebase's own write-boundary run. Final certification " +
        "observes every suite again.",
    )
  } else {
    append("Resolve every blocker above, then rerun :hardeningCertifyAll.")
  }
}

/** Publishes only receipts recorded by this invocation's successful child tasks. */
@UntrackedTask(because = "Root certification rehashes child receipts at publication time")
abstract class HardeningCertificationAggregatePublishTask : DefaultTask() {
  @get:Internal abstract val gradleRootDirectory: DirectoryProperty
  @get:Internal abstract val manifestFile: RegularFileProperty
  @get:Internal abstract val runningFile: RegularFileProperty

  @get:ServiceReference("hardeningCertificationAggregateSession")
  abstract val aggregateSession: Property<HardeningCertificationAggregateSession>

  @TaskAction
  fun publishAggregateCertification() {
    val root = gradleRootDirectory.get().asFile
    val manifest = manifestFile.get().asFile
    val running = runningFile.get().asFile
    val session = aggregateSession.get()
    var previousManifest: ByteArray? = null
    var replacementAttempted = false

    if (!session.aggregateMayPublish(root)) {
      if (!session.aggregateWasRejected(root)) {
        throw GradleException(
          "hardeningCertifyAllComplete is an internal completion task and has no authorized " +
            "aggregate attempt; run :hardeningCertifyAll instead" +
            certificationAggregateRetryGuidance()
        )
      }
      logger.lifecycle(
        if (session.aggregateAnchorFailed()) {
          "hardeningCertifyAll: aggregate publication skipped because the root anchor failed"
        } else {
          "hardeningCertifyAll: aggregate publication skipped because root preflight was refused"
        }
      )
      return
    }
    try {
      session.awaitPublicationEvidence { wait -> logger.lifecycle(wait.diagnostic()) }
      if (!session.aggregateMayPublish(root)) {
        logger.lifecycle(
          if (session.aggregateAnchorFailed()) {
            "hardeningCertifyAll: aggregate publication skipped because the root anchor failed"
          } else {
            "hardeningCertifyAll: aggregate publication skipped because root preflight was refused"
          }
        )
        return
      }
      if (!session.aggregateAnchorCompletedSuccessfully()) {
        val failure = IllegalStateException(
          "aggregate anchor did not complete successfully after authorization")
        session.reject(root)
        markAggregateIncomplete(session, root, manifest, running, failure)
        logger.lifecycle(
          "hardeningCertifyAll: aggregate publication skipped because the root anchor failed")
        return
      }
      val unsuccessfulProjects = session.unsuccessfulProjectTaskPaths(root)
      if (unsuccessfulProjects.isNotEmpty()) {
        val failure = IllegalStateException(
          "project certification task(s) did not complete successfully: " +
            unsuccessfulProjects.joinToString())
        session.reject(root)
        markAggregateIncomplete(session, root, manifest, running, failure)
        logger.lifecycle(
          "hardeningCertifyAll: aggregate publication skipped because project certification " +
            "task(s) failed or were skipped: ${unsuccessfulProjects.joinToString()}")
        return
      }
      val sessionId = session.sessionId(root) ?: error(
        "aggregate preflight did not activate a root certification session")
      val expectedSentinel = "session\t$sessionId\n".toByteArray(Charsets.UTF_8)
      check(session.ownsAggregate(root) &&
          BaselineFiles.readRegularFileSnapshot(root, running)
            ?.contentEquals(expectedSentinel) == true) {
        "aggregate preflight does not own the exact durable session sentinel"
      }
      val prepared = session.prepareManifest(root)
      check(prepared.sessionId == sessionId) {
        "aggregate session changed before manifest publication"
      }

      previousManifest = BaselineFiles.readRegularFileSnapshot(root, manifest)
      replacementAttempted = true
      BaselineFiles.writeAtomically(root, manifest, prepared.manifest.render())

      session.requireReceiptsUnchanged(prepared)
      check(BaselineFiles.readRegularFileSnapshot(root, running)
          ?.contentEquals(expectedSentinel) == true) {
        "aggregate ownership sentinel changed during manifest publication"
      }
      BaselineFiles.requireRegularFileOrMissing(root, running)
      check(BaselineFiles.deleteIfExists(running)) {
        "aggregate ownership sentinel disappeared during completion"
      }
      logger.lifecycle(
        "hardeningCertifyAll: ${prepared.manifest.projects.size} project(s) and " +
          "${prepared.manifest.suiteCount} suite(s) certified for this Gradle root; " +
          "aggregate manifest: ${manifest.absoluteFile.normalize().path}"
      )
    } catch (failure: Exception) {
      if (session.ownsAggregate(root)) {
        try {
          val reason = aggregateFailureReason(failure)
          if (replacementAttempted) {
            BaselineFiles.restoreReceiptSnapshotUnderIncompleteMarker(
              root,
              manifest,
              running,
              "refused\t$reason\n",
              previousManifest,
            )
          } else {
            BaselineFiles.preserveReceiptUnderIncompleteMarker(
              root,
              manifest,
              running,
              "refused\t$reason\n",
            )
          }
        } catch (stateFailure: Exception) {
          failure.addSuppressed(stateFailure)
        }
      }
      session.reject(root)
      throw GradleException(
        "hardeningCertifyAll: ${failure.message}" + certificationAggregateRetryGuidance(),
        failure,
      )
    }
  }
}

private fun requireAggregateStateLayout(
  root: File,
  stateDirectory: File,
  manifest: File,
  running: File,
  lock: File,
) {
  val stateRoot = stateDirectory.toPath().toAbsolutePath().normalize()
  val stateFiles = listOf(manifest, running, lock)
  check(stateFiles.map { it.toPath().toAbsolutePath().normalize() }.distinct().size == 3) {
    "aggregate manifest, running sentinel, and lock must use distinct paths"
  }
  check(stateFiles.all { it.toPath().toAbsolutePath().normalize().parent == stateRoot }) {
    "aggregate manifest, running sentinel, and lock must be siblings"
  }
  BaselineFiles.requireDirectoryOrMissing(root, stateDirectory)
  stateFiles.forEach { BaselineFiles.requireRegularFileOrMissing(root, it) }
}

private fun prepareAggregateStateDirectoryAndLock(
  root: File,
  stateDirectory: File,
  lock: File,
) {
  try {
    java.nio.file.Files.createDirectory(stateDirectory.toPath())
  } catch (_: java.nio.file.FileAlreadyExistsException) {
    // Validated below before creating or opening a child.
  }
  BaselineFiles.requireDirectoryOrMissing(root, stateDirectory)
  check(stateDirectory.isDirectory) {
    "cannot create aggregate certification state directory $stateDirectory"
  }
  try {
    java.nio.file.Files.createFile(lock.toPath())
  } catch (_: java.nio.file.FileAlreadyExistsException) {
    // A regular, non-link ownership file is valid and checked below.
  }
  BaselineFiles.requireRegularFileOrMissing(root, lock)
  check(lock.isFile) { "cannot create aggregate certification ownership lock $lock" }
}

private fun markAggregateIncomplete(
  session: HardeningCertificationAggregateSession,
  root: File,
  manifest: File,
  running: File,
  failure: Exception,
) {
  if (!session.ownsAggregate(root)) return
  try {
    BaselineFiles.preserveReceiptUnderIncompleteMarker(
      root,
      manifest,
      running,
      "refused\t${aggregateFailureReason(failure)}\n",
    )
  } catch (stateFailure: Exception) {
    failure.addSuppressed(stateFailure)
  }
}

private fun aggregateFailureReason(failure: Throwable): String =
  (failure.message ?: failure::class.java.simpleName)
    .replace('\t', ' ')
    .replace('\r', ' ')
    .replace('\n', ' ')
/** Owns durable certification state and marks the new attempt before expensive PIT runs. */
@UntrackedTask(because = "Certification must mark every invocation as incomplete until publication")
abstract class HardeningCertificationPreflightTask : DefaultTask() {
  @get:Internal abstract val certificationProjectDirectory: DirectoryProperty
  @get:Internal abstract val receiptFile: RegularFileProperty
  @get:Internal abstract val runningFile: RegularFileProperty
  @get:Internal abstract val lockFile: RegularFileProperty
  @get:Internal abstract val legacyBuildDirectory: DirectoryProperty
  @get:Internal abstract val legacyReceiptFile: RegularFileProperty
  @get:Internal abstract val legacyRunningFile: RegularFileProperty
  @get:Classpath abstract val certificationPluginCode: ConfigurableFileCollection
  @get:Input abstract val expectedPluginSha256: Property<String>
  @get:Input abstract val localRepoArtifactPath: Property<String>
  @get:Input abstract val expectedLocalRepoArtifactSha256: Property<String>
  @get:Input abstract val hardeningProjectPath: Property<String>
  @get:Input abstract val presentForbiddenProperties: ListProperty<String>
  @get:Input abstract val excludedTaskNames: ListProperty<String>
  /** The suites this attempt must verify; names what an unfinished attempt lacked. */
  @get:Internal abstract val certifiedSuites: ListProperty<String>
  /**
   * Every suite's evidence sources and committed records, read here only to refuse
   * early what the final clean-tree boundary would refuse after PIT. Internal: the
   * preflight runs before anything that produces them and fingerprints nothing.
   */
  @get:Internal abstract val certificationSourceFiles: ConfigurableFileCollection
  @get:Internal abstract val certificationRecordFiles: ConfigurableFileCollection
  /** Generated outputs under here are exempt from the clean-tree source-input refusal. */
  @get:Internal abstract val certificationBuildDirectory: DirectoryProperty

  @get:ServiceReference("hardeningCertificationSession")
  abstract val certificationSession: Property<HardeningCertificationSession>

  @get:Inject
  protected abstract val execOperations: ExecOperations

  @TaskAction
  fun startCertification() {
    val projectDirectory = certificationProjectDirectory.get().asFile
    val receipt = receiptFile.get().asFile
    val running = runningFile.get().asFile
    val lock = lockFile.get().asFile
    val historyDirectory = receipt.parentFile
    val projectPath = hardeningProjectPath.get()

    try {
      BaselineFiles.requireDirectoryOrMissing(projectDirectory, historyDirectory)
      listOf(receipt, running, lock).forEach {
        BaselineFiles.requireRegularFileOrMissing(projectDirectory, it)
      }
      val stateFindings = CertificationGitIdentityCapture.machineLocalStateFindings(
        projectDirectory,
        listOf(receipt, running, lock),
        execOperations,
      )
      if (stateFindings.isNotEmpty()) {
        throw IllegalStateException(
          "durable certification state must be machine-local before PIT runs:\n" +
            stateFindings.joinToString("\n") { "  $it" } +
            "\nRun ${qualifiedHardeningTaskPath(projectPath, "hardeningInit")} or add " +
            ".pitest-history/ to the worktree's Git ignore rules."
        )
      }
      historyDirectory.mkdirs()
      BaselineFiles.requireDirectoryOrMissing(projectDirectory, historyDirectory)
      listOf(receipt, running, lock).forEach {
        BaselineFiles.requireRegularFileOrMissing(projectDirectory, it)
      }

      val expectedPlugin = expectedPluginSha256.get()
      val session = certificationSession.get()
      val sessionId = session.activate(
        projectPath, expectedPlugin, lock, projectDirectory, running, certifiedSuites.get())

      // Ownership comes first. A competing process must not overwrite the sentinel
      // belonging to the process that holds the lock. Keep the previous successful
      // receipt as last-known-success evidence; the sentinel makes it ineligible as
      // proof that this newer attempt completed.
      BaselineFiles.writeAtomically(projectDirectory, running, "session\t$sessionId\n")

      // Remove the one-generation build-output location. buildDirectory is
      // configurable and may intentionally be outside the checkout, so confine this
      // cleanup to the exact configured root rather than projectDirectory.
      val legacyRoot = legacyBuildDirectory.get().asFile
      val legacyReceipt = legacyReceiptFile.get().asFile
      val legacyRunning = legacyRunningFile.get().asFile
      BaselineFiles.requireDirectoryOrMissing(legacyRoot)
      listOf(legacyReceipt, legacyRunning).forEach {
        BaselineFiles.requireRegularFileOrMissing(legacyRoot, it)
      }
      val removedLegacyState = buildList {
        if (BaselineFiles.deleteIfExists(legacyReceipt)) add(legacyReceipt)
        if (BaselineFiles.deleteIfExists(legacyRunning)) add(legacyRunning)
      }
      if (removedLegacyState.isNotEmpty()) {
        logger.lifecycle(
          "hardeningCertify: removed superseded legacy build-output certification state; " +
            "replacement evidence is published only after success at " +
            "${receipt.relativeTo(projectDirectory).invariantSeparatorsPath}:\n" +
            removedLegacyState.joinToString("\n") { "  removed ${it.absolutePath}" } +
            "\n  Migration notice; not an advisory finding."
        )
      }

      val forbidden = presentForbiddenProperties.get().sorted()
      val excluded = excludedTaskNames.get().sorted()
      if (forbidden.isNotEmpty() || excluded.isNotEmpty()) {
        throw IllegalStateException(
          "hardeningCertify is observation-only and full-population; remove " +
            buildList {
              if (forbidden.isNotEmpty()) {
                add("incompatible flag(s): " + forbidden.joinToString(", ") { "-P$it" })
              }
              if (excluded.isNotEmpty()) {
                add("task exclusion(s): " + excluded.joinToString(", ") { "-x $it" })
              }
            }.joinToString("; ")
        )
      }
      try {
        HardeningPluginIdentityGuard.requireUnchanged(
          certificationPluginCode.singleFile,
          expectedPlugin,
          localRepoArtifactPath.get(),
          expectedLocalRepoArtifactSha256.get(),
          "hardeningCertify: project '$projectPath' before preflight",
        )
      } catch (failure: IllegalStateException) {
        throw IllegalStateException(
          "${failure.message}; refusing mixed plugin bytes before PIT", failure)
      }
      // The final boundary (HardeningCertificationTask) decides, because a file can
      // appear while PIT runs; asking the same question here first refuses before this
      // project's tests and PIT spend their minutes on a receipt that cannot publish,
      // on a fail-fast invocation; under --continue they still run and nothing publishes.
      val git = CertificationGitIdentityCapture.capture(projectDirectory, execOperations)
      if (git.state == CertificationGitIdentity.State.CLEAN) {
        CertificationGitIdentityCapture.requireRecordFilesMatchTree(
          projectDirectory, git, certificationRecordFiles.files, execOperations)
        CertificationGitIdentityCapture.requireSourceInputsInTree(
          projectDirectory,
          git,
          certificationSourceFiles.files,
          certificationBuildDirectory.get().asFile,
          execOperations,
          "certification",
        )
      }
    } catch (failure: Exception) {
      val session = certificationSession.get()
      if (session.ownsCertification(projectPath)) {
        try {
          val reason = (failure.message ?: failure::class.java.simpleName)
            .replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')
          BaselineFiles.preserveReceiptUnderIncompleteMarker(
            projectDirectory,
            receipt,
            running,
            "refused\t$reason\n",
          )
        } catch (stateFailure: Exception) {
          failure.addSuppressed(stateFailure)
        }
      }
      throw GradleException(
        "hardeningCertify: ${failure.message}" + certificationRetryGuidance(projectPath),
        failure,
      )
    }
  }
}

/** Managed inputs for execution-time revalidation of one mutation suite. */
abstract class PitestEvidenceSpec @Inject constructor(private val specName: String) : Named {
  @Internal
  override fun getName(): String = specName

  @get:Input abstract val suiteName: Property<String>
  @get:Internal abstract val projectPath: Property<String>
  @get:Internal abstract val projectDirectory: DirectoryProperty
  @get:Internal abstract val reportDirectory: DirectoryProperty
  @get:Internal abstract val scopedReportDirectory: DirectoryProperty
  @get:Input @get:Optional abstract val mutateOnly: Property<String>
  // These collections intentionally are not task inputs. The task is untracked and
  // must inspect the manifest before realizing any of them; marking them @Classpath
  // would resolve PIT before the action and break the N-1 no-manifest path.
  @get:Internal abstract val pluginCode: ConfigurableFileCollection
  @get:Input abstract val expectedPluginSha256: Property<String>
  @get:Input abstract val localRepoArtifactPath: Property<String>
  @get:Input abstract val expectedLocalRepoArtifactSha256: Property<String>
  @get:Internal abstract val sourceFiles: ConfigurableFileCollection
  @get:Internal abstract val classFiles: ConfigurableFileCollection
  @get:Internal abstract val runtimeClasspath: ConfigurableFileCollection
  @get:Internal abstract val toolClasspath: ConfigurableFileCollection
  @get:Nested abstract val javaLauncher: Property<JavaLauncher>

  @get:Input abstract val pitestVersion: Property<String>
  @get:Input abstract val junitPluginVersion: Property<String>
  @get:Input abstract val arcMutateBaseVersion: Property<String>
  @get:Input abstract val arcMutateLicensed: Property<Boolean>
  @get:Input abstract val targetClasses: ListProperty<String>
  @get:Input abstract val excludedClasses: ListProperty<String>
  @get:Input abstract val targetTests: Property<String>
  @get:Input abstract val excludedTestClasses: ListProperty<String>
  @get:Input abstract val mainClass: Property<String>
  @get:Input abstract val mutators: Property<String>
  @get:Input abstract val threads: Property<Int>
  @get:Input abstract val minionJvmArgs: ListProperty<String>
  @get:Input abstract val timeoutFactor: Property<Double>
  @get:Input abstract val timeoutConst: Property<Long>
  @get:Input abstract val mutationUnitSize: Property<Int>
  @get:Input abstract val verbosity: Property<String>
  @get:Input abstract val mutationBytecodeRelease: Property<Int>
  @get:Input abstract val recompileExcludes: ListProperty<String>

  init {
    mutationUnitSize.convention(0)
    mainClass.convention(PitestEvidenceSnapshot.DEFAULT_MAIN_CLASS)
    verbosity.convention(HardeningCommandLines.PitestVerbosity.DEFAULT)
  }

  fun capture(recorded: PitestEvidence, useRecordedReportHash: Boolean): PitestEvidence {
    val reportDir = selectedReportDirectory()
    val report = reportDir.resolve("mutations.csv")
    val scope = reportDir.resolve(".scoped").takeIf { it.isFile }
      ?.readText()?.trim().orEmpty().ifEmpty { PitestEvidence.FULL_SCOPE }
    return capture(recorded, report, useRecordedReportHash, scope,
      reportDir.resolve(".history-assisted").isFile)
  }

  fun captureSnapshot(recorded: PitestEvidence, report: File): PitestEvidence =
    capture(recorded, report, false, recorded.scope, recorded.historyAssisted)

  /** Recaptures every input while binding the exact report bytes the caller parsed. */
  fun captureFinal(
    recorded: PitestEvidence,
    reportSha256: String,
    scope: String,
    historyAssisted: Boolean,
  ): PitestEvidence = capture(
    recorded,
    reportSha256,
    scope,
    historyAssisted,
  )

  /** Captures only the effective mutation engine/licence identity for read-only Debt. */
  internal fun captureMutationToolchain(): MutationToolchainRecord = MutationToolchainRecord.capture(
    pitestVersion = pitestVersion.get(),
    junitPluginVersion = junitPluginVersion.get(),
    toolClasspath = toolClasspath.files,
    arcMutateBaseVersion = arcMutateBaseVersion.get(),
    arcMutateEnabled = arcMutateLicensed.get(),
    reportDirectory = selectedReportDirectory(),
    projectBaseDirectory = projectDirectory.get().asFile,
    lookupStartDirectory = projectDirectory.get().asFile,
    observationDate = LocalDate.now(Clock.systemUTC()),
  )

  internal fun selectedReportDirectory(): File = PitestReportDirectories.select(
    reportDirectory.get().asFile,
    scopedReportDirectory.get().asFile,
    mutateOnly.orNull,
  )

  private fun capture(
    recorded: PitestEvidence,
    report: File,
    useRecordedReportHash: Boolean,
    scope: String,
    historyAssisted: Boolean,
  ): PitestEvidence = capture(
    recorded,
    if (useRecordedReportHash) recorded.reportSha256 else PitestEvidence.sha256(report),
    scope,
    historyAssisted,
  )

  private fun capture(
    recorded: PitestEvidence,
    reportSha256: String,
    scope: String,
    historyAssisted: Boolean,
  ): PitestEvidence = capture(
    recorded.invocationId,
    reportSha256,
    scope,
    historyAssisted,
  )

  private fun capture(
    invocationId: String,
    reportSha256: String,
    scope: String,
    historyAssisted: Boolean,
  ): PitestEvidence {
    requirePluginCodeUnchanged()
    val toolchain = captureMutationToolchain()
    return PitestEvidenceSnapshot.capture(PitestEvidenceSnapshotInput(
      suite = suiteName.get(),
      invocationId = invocationId,
      pitestVersion = pitestVersion.get(),
      junitPluginVersion = junitPluginVersion.get(),
      javaVersion = javaLauncher.get().metadata.javaRuntimeVersion,
      projectDirectory = projectDirectory.get().asFile,
      pluginCode = pluginCode.singleFile,
      sourceFiles = sourceFiles.files,
      classFiles = classFiles.files,
      runtimeClasspath = runtimeClasspath.files,
      toolClasspath = toolClasspath.files,
      mutationToolchainSha256 = toolchain.identitySha256,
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

  internal fun requirePluginCodeUnchanged() {
    val code = pluginCode.singleFile
    try {
      HardeningPluginIdentityGuard.requireUnchanged(
        code,
        expectedPluginSha256.get(),
        localRepoArtifactPath.get(),
        expectedLocalRepoArtifactSha256.get(),
        "mutation evidence validation",
      )
    } catch (e: IllegalStateException) {
      throw GradleException(
        "${e.message}; refusing evidence from mixed plugin bytes", e)
    }
  }
}

/**
 * Verify remains script-wired, but its final write boundary owns a managed evidence
 * specification so it can recapture the same inputs as the standalone validator.
 */
@UntrackedTask(because = "Mutation verification and record writes must inspect current evidence on every run")
abstract class PitestVerifyTask @Inject constructor(
  objects: org.gradle.api.model.ObjectFactory,
) : DefaultTask() {
  @get:Nested
  val finalEvidence: PitestEvidenceSpec =
    objects.newInstance(PitestEvidenceSpec::class.java, "suite")

  @get:Inject
  protected abstract val execOperations: ExecOperations

  internal fun ignoredUntrackedRecordFiles(
    projectDirectory: File,
    recordFiles: Iterable<File>,
  ): List<String> = CertificationGitIdentityCapture.ignoredUntrackedRecordFiles(
      projectDirectory,
      recordFiles,
      execOperations,
  )
}

/** Read-only committed-debt surface with current mutation-toolchain comparison. */
@UntrackedTask(because = "Debt must compare committed provenance with the current toolchain on every run")
abstract class PitestDebtTask @Inject constructor(
  objects: org.gradle.api.model.ObjectFactory,
) : DefaultTask() {
  @get:Nested
  val currentEvidence: PitestEvidenceSpec =
    objects.newInstance(PitestEvidenceSpec::class.java, "suite")

  /** Escalates committed-file timeout findings without turning Debt into a PIT run. */
  @get:Input
  abstract val strictTimeoutAudit: Property<Boolean>
}

/**
 * Current-evidence revalidation. An N-1 snapshot reaches the action but returns before
 * reading any collection, so its compatibility path never resolves PIT. A PIT task
 * created in the same invocation is independently bound before/after execution and
 * records the same proof in the shared session.
 */
@UntrackedTask(because = "Evidence freshness must be observed whenever a current report is reused")
abstract class PitestEvidenceValidationTask @Inject constructor(objects: org.gradle.api.model.ObjectFactory) : DefaultTask() {
  @get:Nested val evidence: PitestEvidenceSpec = objects.newInstance(PitestEvidenceSpec::class.java, "suite")
  @get:Input abstract val diagnosticPrefix: Property<String>
  @get:Input abstract val standaloneRetry: Property<String>
  @get:Input abstract val fullEvidenceOnly: Property<Boolean>

  /**
   * Set for the verify validator alone. With it, a report left by an earlier invocation
   * is kept when Java source text is the only thing that changed and every recompiled
   * class is byte-identical; see [keepRefusal] for each condition. The mode validator
   * leaves it off: a mode snapshot is the first of three exact boundaries, and a report
   * kept here would be stashed only to be refused at the third.
   */
  @get:Input abstract val keepOnIdenticalClasses: Property<Boolean>

  // Internal for the same reason as the spec's collections: a missing stamp must leave
  // the rule strict, not fail input validation ahead of the no-manifest return.
  /** The files 'compileForPitest' compiles, the same tree the PIT task partitions by. */
  @get:Internal abstract val recompiledSourceFiles: ConfigurableFileCollection
  /** What that recompile published about the sources it read. */
  @get:Internal abstract val recompileStamp: RegularFileProperty
  /**
   * The roots PIT is given as `--sourceDirs`, which ArcMutate's source-reading filters
   * read: the PIT task records their fingerprint beside the report, and a kept report
   * under ArcMutate needs it unchanged.
   */
  @get:Internal abstract val filterSourceDirectories: ConfigurableFileCollection
  @get:Input abstract val excludedTaskNames: ListProperty<String>

  @get:ServiceReference("hardeningCertificationSession")
  abstract val certificationSession: Property<HardeningCertificationSession>

  init {
    fullEvidenceOnly.convention(false)
    keepOnIdenticalClasses.convention(false)
    excludedTaskNames.convention(emptyList())
  }

  private fun retryGuidance(): String =
    if (certificationSession.get().isActive(evidence.projectPath.get())) {
      certificationRetryGuidance(evidence.projectPath.get())
    } else {
      "\n  Retry: ${standaloneRetry.get()}"
    }

  @TaskAction
  fun validate() {
    val reportDir = evidence.selectedReportDirectory()
    val report = reportDir.resolve("mutations.csv")
    val manifest = reportDir.resolve(".evidence.tsv")
    if (!report.isFile || !manifest.isFile || reportDir.resolve(".running").isFile) return
    if (fullEvidenceOnly.get() &&
      (reportDir.resolve(".scoped").isFile || reportDir.resolve(".history-assisted").isFile)) return
    val recorded = try {
      PitestEvidence.parse(manifest.readText())
    } catch (_: IllegalArgumentException) {
      return // The consuming task owns the public malformed-manifest diagnostic.
    }
    if (fullEvidenceOnly.get() &&
      (recorded.scope != PitestEvidence.FULL_SCOPE || recorded.historyAssisted)) return
    val toolchainFile = reportDir.resolve(".toolchain.tsv")
    val toolchain = if (recorded.mutationToolchainSha256 == PitestEvidence.LEGACY_MUTATION_TOOLCHAIN) {
      null
    } else {
      val parsed = try {
        MutationToolchainRecord.parse(toolchainFile.readText())
      } catch (e: Exception) {
        throw GradleException(
          diagnosticPrefix.get() + "  completed mutation-toolchain record is missing or malformed: " +
            "${e.message}" + retryGuidance(), e)
      }
      if (parsed.identitySha256 != recorded.mutationToolchainSha256) {
        throw GradleException(
          diagnosticPrefix.get() + "  completed mutation-toolchain record differs from evidence" +
            retryGuidance()
        )
      }
      parsed
    }
    // Read on both sides of the capture. Another build writing this directory could
    // otherwise publish a new stamp beside classes it has not rewritten yet.
    val stampBeforeCapture = if (keepOnIdenticalClasses.get()) {
      RecompileSourceStamp.read(recompileStamp.get().asFile)
    } else {
      null
    }
    val expected = evidence.capture(recorded, useRecordedReportHash = false)
    val differences = recorded.differences(expected)
    val projectPath = evidence.projectPath.get()
    val suite = evidence.suiteName.get()
    // Without a PIT run in this invocation the class tree is vouched for only by a
    // recompile Gradle asked about its inputs; a compile a consumer switch skips or
    // disables, or one excluded, leaves the tree unchecked against the compile classpath
    // and compiler settings, which no recorded field covers. Exact and kept alike.
    if (!certificationSession.get().attemptedThisInvocation(projectPath, suite) &&
      !certificationSession.get().mutationRecompileChecked(projectPath)) {
      // Only the verify validator has a Verify twin to name; the others keep their own retry.
      val retry = if (keepOnIdenticalClasses.get()) {
        "\n  Retry: run ${path.removeSuffix("EvidenceValidate")}Verify with compileForPitest " +
          "in the graph and enabled."
      } else {
        retryGuidance()
      }
      throw GradleException(
        diagnosticPrefix.get() + differences.joinToString("") { "  $it\n" } +
          "  compileForPitest neither ran nor checked its inputs in this invocation (skipped " +
          "by an onlyIf, disabled, or excluded), so nothing compared the class tree with the " +
          "compile classpath and compiler settings." + retry
      )
    }
    if (differences.isEmpty()) {
      certificationSession.get().recordRevalidated(projectPath, suite, recorded)
      return
    }
    val refusal = keepRefusal(recorded, expected, toolchain, reportDir, stampBeforeCapture)
    if (refusal != null) {
      throw GradleException(
        diagnosticPrefix.get() + differences.joinToString("\n") { "  $it" } + refusal.hint +
          (refusal.retry ?: retryGuidance())
      )
    }
    // Lifecycle, not an advisory: nothing is owed. The manifest keeps its recorded
    // source fingerprint, so this repeats on every direct verify until a fresh run.
    logger.lifecycle(
      "pitest '$suite': only recompiled Java sources changed and every recompiled class is " +
        "byte-identical to the recorded run: report retained (not an advisory finding)")
    certificationSession.get().recordRetained(projectPath, suite, recorded)
  }

  /** The line printed under the differences, and the retry line when the standalone one would mislead. */
  private data class KeepRefusal(val hint: String, val retry: String? = null)

  /**
   * Null when a report whose manifest no longer matches may still stand for the read-only
   * check; otherwise what to print under the differences (an empty hint where today's
   * message already says everything).
   *
   * The report is kept only when all of this holds, and each condition closes a way for
   * equal class fingerprints to mean less than they appear to:
   *  - the source fingerprint is the only field that moved, so classes, classpath, tools,
   *    configuration and report bytes are the recorded ones;
   *  - PIT did not run in this invocation, where a difference means an input changed
   *    under a build that is supposed to be observing it;
   *  - when ArcMutate is part of the toolchain, every source-set file under the source
   *    roots PIT is given is byte-identical to what the run recorded: its `@Generated` filter reads
   *    that text, so there identical classes imply an identical population only while
   *    it stands, and the test sources outside the roots stay the recompile's business;
   *  - every evidence source the recompile does not compile is byte-identical to what the
   *    run recorded, leaving the recompiled Java sources as the only thing that can have
   *    changed;
   *  - no task was excluded, so every producer of those inputs had its chance to run;
   *  - the recompile's own stamp says the class tree on disk was compiled from the Java
   *    sources on disk, which is what makes the class fingerprint a statement about them.
   *
   * The causes that no re-run of the verify can clear come first, so the first hint
   * printed is the one that decides.
   */
  private fun keepRefusal(
    recorded: PitestEvidence,
    expected: PitestEvidence,
    toolchain: MutationToolchainRecord?,
    reportDir: File,
    stampBeforeCapture: RecompileSourceStamp.Stamp?,
  ): KeepRefusal? {
    if (!keepOnIdenticalClasses.get()) return KeepRefusal("")
    val projectPath = evidence.projectPath.get()
    val suite = evidence.suiteName.get()
    val attempted = certificationSession.get().attemptedThisInvocation(projectPath, suite)
    val pitestTask = path.removeSuffix("EvidenceValidate")
    val verifyTask = pitestTask + "Verify"
    // A refusal is not a finding that a run is owed: this verify cannot tell a code change
    // from a comment that moved a line, and the reachability rule decides. Inside the
    // run's own invocation, or a certification, the standard retry stands.
    val ruleRetry = if (attempted || certificationSession.get().isActive(projectPath)) null else
      "\n  Retry: a fresh run of $pitestTask in a new Gradle invocation replaces this report; " +
        "whether this range owes one is the reachability rule's question (HARDENING.md, " +
        "Lifecycle): a doc or comment edit owes none; code, and any other input PIT is " +
        "given, owes the suites it can reach at the next gate: a release, or the push of a " +
        "plugin upgrade that can move what PIT is given. No other push waits on a run."
    if (!recorded.differsOnlyInSource(expected)) {
      val classesMoved = recorded.classesSha256 != expected.classesSha256
      val sourcesMoved = recorded.sourceSha256 != expected.sourceSha256
      return when {
        classesMoved && sourcesMoved -> KeepRefusal(
          hint(
            "The recompiled classes differ from the recorded run, so the report no longer " +
              "describes this code. A moved line is enough: class files carry line tables."),
          ruleRetry,
        )
        sourcesMoved -> KeepRefusal(
          hint(
            "Beside the sources, another recorded input moved (a resource, a dependency, " +
              "the tools or the suite's configuration): the report describes other inputs, " +
              "and only recompiled Java sources may change under a kept report."),
          ruleRetry,
        )
        else -> KeepRefusal("")
      }
    }
    if (attempted) return KeepRefusal("")
    val projectDirectory = evidence.projectDirectory.get().asFile
    // A legacy manifest differs in its toolchain field too, so it never reaches here.
    if (toolchain == null || toolchain.arcMutateBaseVersion != null) {
      val roots = filterSourceDirectories.files
      val recordedFilterSources = try {
        FilterSourceRecord.parse(reportDir.resolve(FilterSourceRecord.FILE_NAME).readText())
      } catch (_: Exception) {
        null
      }
      if (recordedFilterSources == null ||
        recordedFilterSources.invocationId != recorded.invocationId ||
        recordedFilterSources.filterSourceSha256 !=
        FilterSourceRecord.fingerprint(projectDirectory, roots, evidence.sourceFiles.files)) {
        val rootNames = roots.joinToString { root ->
          runCatching { root.relativeTo(projectDirectory).invariantSeparatorsPath }.getOrElse { root.path }
        }
        return KeepRefusal(
          hint(
            "Only source text changed, but ArcMutate is active for this suite and its " +
              "@Generated filter reads $rootNames, where a file changed since the recorded " +
              "run (or this report carries no record of that tree), so identical classes do " +
              "not show an identical population here; under ArcMutate only Java sources " +
              "outside that tree may change under a kept report."),
          ruleRetry,
        )
      }
    }
    val recompiledSources = recompiledSourceFiles.files
    val recordedUncompiled = try {
      UncompiledSourceRecord.parse(reportDir.resolve(UncompiledSourceRecord.FILE_NAME).readText())
    } catch (_: Exception) {
      null
    }
    if (recordedUncompiled == null ||
      recordedUncompiled.invocationId != recorded.invocationId ||
      recordedUncompiled.uncompiledSourceSha256 != UncompiledSourceRecord.fingerprint(
        projectDirectory, evidence.sourceFiles.files, recompiledSources)) {
      return KeepRefusal(
        hint(
          "A source the recompile does not compile changed (a build script, a resource, a " +
            "prune selection, module-info.java or a recompile-excluded file), or this report " +
            "carries no record of them; only the recompiled Java sources may change under a " +
            "kept report."),
        ruleRetry,
      )
    }
    val excluded = excludedTaskNames.get()
    if (excluded.isNotEmpty()) {
      return KeepRefusal(
        hint(
          "Only the recompiled Java sources changed, but tasks are excluded (" +
            excluded.joinToString { "-x $it" } + "), so nothing shows that every producer " +
            "of this report's inputs ran; a report is kept only in a complete task graph."),
        "\n  Retry: run $verifyTask without -x; that verify decides whether the report can " +
          "be kept.",
      )
    }
    val sourcesNow = RecompileSourceStamp.fingerprint(projectDirectory, recompiledSources)
    val stampAfterCapture = RecompileSourceStamp.read(recompileStamp.get().asFile)
    val vouched = listOf(stampBeforeCapture, stampAfterCapture).all {
      it != null && it.sourcesSha256 == sourcesNow && it.classesSha256 == expected.classesSha256
    }
    if (!vouched) {
      return KeepRefusal(
        hint(
          "Only the recompiled Java sources changed, but compileForPitest has published no " +
            "stamp naming these source bytes and this class tree (its last complete run read " +
            "other bytes, or a source or class changed during this build), so the class tree " +
            "is not shown to come from these sources."),
        "\n  Retry: run $verifyTask again once nothing else is editing or building this " +
          "checkout; if it refuses the same way, check that compileForPitest executed.",
      )
    }
    return null
  }

  private fun hint(text: String): String = "\n  $text"
}

/** Final current-checkout validation and commit for a prepared mode-insurance write. */
@UntrackedTask(because = "Mode insurance must revalidate stored observations at the final write boundary")
abstract class PitestModeCommitTask @Inject constructor(
  objects: org.gradle.api.model.ObjectFactory,
) : DefaultTask() {
  @get:Nested
  val suiteEvidence: NamedDomainObjectContainer<PitestEvidenceSpec> =
    objects.domainObjectContainer(PitestEvidenceSpec::class.java)
  @get:Internal abstract val snapshotRoot: DirectoryProperty
  @get:Internal abstract val projectDirectory: DirectoryProperty
  @get:Input abstract val hardeningProjectPath: Property<String>

  @get:ServiceReference("hardeningOperationSession")
  abstract val operationSession: Property<HardeningOperationSession>

  @TaskAction
  fun validateAndCommit() {
    val projectPath = hardeningProjectPath.get()
    val prepared = try {
      operationSession.get().requirePreparedProjectWrites(
          projectPath, ProjectWriteOperation.MODE_FLIP_INSURANCE)
    } catch (e: IllegalArgumentException) {
      throw GradleException("pitestModeCompare: ${e.message}", e)
    }
    val trustedProject = projectDirectory.get().asFile
    prepared.writes.forEach {
      BaselineFiles.requireRegularFileOrMissing(trustedProject, File(it.targetPath))
    }
    prepared.readTrees.forEach { snapshot ->
      val root = File(snapshot.rootPath).toPath().toAbsolutePath().normalize()
      val trusted = trustedProject.toPath().toAbsolutePath().normalize()
      if (root.startsWith(trusted)) {
        BaselineFiles.requireNoSymbolicLinkComponents(trustedProject, File(snapshot.rootPath))
      }
      val differences = BaselineFiles.treeDifferences(snapshot)
      if (differences.isNotEmpty()) {
        throw GradleException(
          "pitestModeCompare: inputs changed after comparison — refusing to commit stale " +
            "mode insurance from ${snapshot.rootPath}:\n" +
            differences.joinToString("\n") { "  $it" }
        )
      }
    }
    suiteEvidence.sortedBy { it.name }.forEach(::validateSuite)
    BaselineFiles.writeAllAtomically(trustedProject, prepared.writes.map {
      BaselineFiles.Write(File(it.targetPath), it.content)
    })
    operationSession.get().recordProjectConsumed(
        projectPath, ProjectWriteOperation.MODE_FLIP_INSURANCE)
    if (prepared.writes.isNotEmpty()) {
      logger.lifecycle(
          "pitestModeCompare: flip insurance written to ${prepared.writes.size} " +
              "baseline/provenance file(s) after final current-checkout validation")
    }
  }

  private fun validateSuite(evidence: PitestEvidenceSpec) {
    val suite = evidence.suiteName.get()
    val modes = snapshotRoot.get().asFile.listFiles()
      ?.filter(File::isDirectory)?.sortedBy(File::getName).orEmpty()
    modes.forEach { mode ->
      val report = mode.resolve("$suite.csv")
      if (!report.isFile) {
        throw GradleException(
          "pitestModeCompare: snapshot '${mode.name}' lost '$suite.csv' after comparison")
      }
      val manifest = mode.resolve("$suite.evidence.tsv")
      if (!manifest.isFile) {
        throw GradleException(
          "pitestModeCompare: refusing a mode-insurance write for legacy '$suite' snapshot " +
            "'${mode.name}' without completed-run provenance; capture every mode again"
        )
      }
      val recorded = try {
        PitestEvidence.parse(manifest.readText())
      } catch (e: IllegalArgumentException) {
        throw GradleException(
          "pitestModeCompare: invalid '$suite' evidence in snapshot '${mode.name}': ${e.message}", e)
      }
      if (recorded.scope != PitestEvidence.FULL_SCOPE || recorded.historyAssisted) {
        throw GradleException(
          "pitestModeCompare: '$suite' snapshot '${mode.name}' is not fresh full evidence"
        )
      }
      val toolchainFile = mode.resolve("$suite.toolchain.tsv")
      val toolchain = if (!toolchainFile.isFile) {
        throw GradleException(
          "pitestModeCompare: '$suite' snapshot '${mode.name}' has no mutation-toolchain record"
        )
      } else try {
        MutationToolchainRecord.parse(toolchainFile.readText())
      } catch (e: IllegalArgumentException) {
        throw GradleException(
          "pitestModeCompare: invalid '$suite' mutation-toolchain record in snapshot " +
            "'${mode.name}': ${e.message}", e)
      }
      if (toolchain.identitySha256 != recorded.mutationToolchainSha256) {
        throw GradleException(
          "pitestModeCompare: '$suite' snapshot '${mode.name}' mutation-toolchain record " +
            "does not match its evidence"
        )
      }
      val current = evidence.captureSnapshot(recorded, report)
      val differences = recorded.differences(current)
      if (differences.isNotEmpty()) {
        throw GradleException(
          "pitestModeCompare: refusing to write '$suite' mode insurance from snapshot " +
            "'${mode.name}' because it no longer matches the current checkout:\n" +
            differences.joinToString("\n") { "  $it" }
        )
      }
    }
  }
}

/** Public certification task's final, task-owned freshness action. */
@UntrackedTask(because = "Certification must fingerprint the final dependency outputs on every invocation")
abstract class HardeningCertificationTask @Inject constructor(objects: org.gradle.api.model.ObjectFactory) : DefaultTask() {
  @get:Nested
  val suiteEvidence: NamedDomainObjectContainer<PitestEvidenceSpec> =
    objects.domainObjectContainer(PitestEvidenceSpec::class.java)
  @get:Internal abstract val certificationProjectDirectory: DirectoryProperty
  /** Generated outputs under here are exempt from the clean-tree source-input refusal. */
  @get:Internal abstract val certificationBuildDirectory: DirectoryProperty
  @get:Classpath abstract val certificationPluginCode: ConfigurableFileCollection
  // PitestEvidenceSpec keeps these collections @Internal so legacy/no-manifest
  // validators can return without resolving external tools. Certification always
  // recaptures completed evidence, so aggregate every suite's runtime/tool classpath
  // here. This declares artifact-transform outputs before the task action queries the
  // individual specs; Gradle 10 forbids discovering those outputs from the action.
  @get:Classpath abstract val certificationEvidenceClasspaths: ConfigurableFileCollection
  @get:Input abstract val expectedPluginSha256: Property<String>
  @get:Input abstract val localRepoArtifactPath: Property<String>
  @get:Input abstract val expectedLocalRepoArtifactSha256: Property<String>
  @get:Internal abstract val certificationRecordFiles: ConfigurableFileCollection
  @get:Input abstract val hardeningProjectPath: Property<String>
  /** The durable receipt and state record this attempt owns (`.pitest-history/`). */
  @get:Internal abstract val durableReceiptFile: RegularFileProperty
  @get:Internal abstract val durableRunningFile: RegularFileProperty

  @get:ServiceReference("hardeningCertificationSession")
  abstract val certificationSession: Property<HardeningCertificationSession>

  @get:ServiceReference("hardeningAdvisoryLog")
  abstract val advisoryLog: Property<HardeningAdvisoryLog>

  @get:Inject
  protected abstract val execOperations: ExecOperations

  private fun retryGuidance(): String =
    certificationRetryGuidance(hardeningProjectPath.get())

  /**
   * This task's own actions only check and assemble the receipt; what a reader waits for is the
   * whole certification, from the preflight that activates the session, so that span is the time.
   */
  internal fun recordWallClock(failed: Boolean) {
    val projectPath = hardeningProjectPath.get()
    val elapsed = certificationSession.get().nanosSinceActivation(projectPath) ?: return
    advisoryLog.get().recordWallClock(
      path, elapsed,
      " since ${qualifiedHardeningTaskPath(projectPath, "hardeningCertifyPreflight")}" + if (failed) " (failed)" else "",
    )
  }

  /**
   * The final boundary refuses after every suite ran; its refusal is recorded like the
   * doFirst/doLast refusals around it, so the state record says why rather than
   * reading `session` as if the attempt were still live or had been interrupted.
   */
  @TaskAction
  fun validateFinalInputs() {
    try {
      validateFinalInputsOrRefuse()
    } catch (failure: Exception) {
      try {
        if (certificationSession.get().ownsCertification(hardeningProjectPath.get())) {
          BaselineFiles.preserveReceiptUnderIncompleteMarker(
            certificationProjectDirectory.get().asFile,
            durableReceiptFile.get().asFile,
            durableRunningFile.get().asFile,
            "refused\t${certificationRefusalReason(failure)}\n",
          )
        }
      } catch (stateFailure: Exception) {
        failure.addSuppressed(stateFailure)
      }
      recordWallClock(failed = true)
      throw failure
    }
  }

  private fun validateFinalInputsOrRefuse() {
    val projectDirectory = certificationProjectDirectory.get().asFile
    val gitBefore = CertificationGitIdentityCapture.capture(projectDirectory, execOperations)
    if (gitBefore.state == CertificationGitIdentity.State.CLEAN) {
      try {
        CertificationGitIdentityCapture.requireRecordFilesMatchTree(
          projectDirectory,
          gitBefore,
          certificationRecordFiles.files,
          execOperations,
        )
        CertificationGitIdentityCapture.requireSourceInputsInTree(
          projectDirectory,
          gitBefore,
          suiteEvidence.flatMap { it.sourceFiles.files },
          certificationBuildDirectory.get().asFile,
          execOperations,
          "certification",
        )
      } catch (e: IllegalStateException) {
        throw GradleException("hardeningCertify: ${e.message}" + retryGuidance(), e)
      }
    }
    val pluginBeforeSha256 = currentPluginSha256("before final certification validation")
    val completedProjectSnapshots = mutableListOf<NamedProjectEvidence>()
    val currentProjectSnapshots = mutableListOf<NamedProjectEvidence>()
    suiteEvidence.sortedBy { it.name }.forEach { evidence ->
      val reportDir = evidence.selectedReportDirectory()
      val report = reportDir.resolve("mutations.csv")
      val manifest = reportDir.resolve(".evidence.tsv")
      if (!report.isFile || !manifest.isFile || reportDir.resolve(".running").isFile ||
        reportDir.resolve(".scoped").isFile || reportDir.resolve(".history-assisted").isFile) return@forEach
      val recorded = try {
        PitestEvidence.parse(manifest.readText())
      } catch (_: IllegalArgumentException) {
        return@forEach // The receipt action owns the specific malformed-evidence error.
      }
      if (recorded.scope != PitestEvidence.FULL_SCOPE || recorded.historyAssisted) return@forEach
      val toolchainFile = reportDir.resolve(".toolchain.tsv")
      if (recorded.mutationToolchainSha256 != PitestEvidence.LEGACY_MUTATION_TOOLCHAIN) {
        val toolchain = try {
          MutationToolchainRecord.parse(toolchainFile.readText())
        } catch (e: Exception) {
          throw GradleException(
            "hardeningCertify: '${evidence.suiteName.get()}' completed mutation-toolchain " +
              "record is missing or malformed: ${e.message}" + retryGuidance(), e)
        }
        if (toolchain.identitySha256 != recorded.mutationToolchainSha256) {
          throw GradleException(
            "hardeningCertify: '${evidence.suiteName.get()}' completed mutation-toolchain " +
              "record differs from evidence" + retryGuidance()
          )
        }
      }
      val current = evidence.capture(recorded, useRecordedReportHash = true)
      val differences = recorded.differences(current)
      if (differences.isNotEmpty()) {
        throw GradleException(
          "hardeningCertify: '${evidence.suiteName.get()}' inputs changed after verification — refusing to " +
            "commit a stale receipt:\n" + differences.joinToString("\n") { "  $it" } +
            retryGuidance()
        )
      }
      val suite = evidence.suiteName.get()
      completedProjectSnapshots += NamedProjectEvidence(suite, ProjectEvidence.from(recorded))
      currentProjectSnapshots += NamedProjectEvidence(suite, ProjectEvidence.from(current))
    }
    requireOneProjectTree("completed evidence", completedProjectSnapshots)
    requireOneProjectTree("current inputs", currentProjectSnapshots)
    val gitAfter = CertificationGitIdentityCapture.capture(projectDirectory, execOperations)
    if (gitAfter.state == CertificationGitIdentity.State.CLEAN) {
      try {
        CertificationGitIdentityCapture.requireRecordFilesMatchTree(
          projectDirectory,
          gitAfter,
          certificationRecordFiles.files,
          execOperations,
        )
      } catch (e: IllegalStateException) {
        throw GradleException("hardeningCertify: ${e.message}" + retryGuidance(), e)
      }
    }
    val pluginAfterSha256 = currentPluginSha256("after final certification validation")
    requirePluginIdentity("completed evidence", completedProjectSnapshots, pluginBeforeSha256)
    requirePluginIdentity("current inputs", currentProjectSnapshots, pluginAfterSha256)
    try {
      certificationSession.get().recordFinalProjectIdentity(
        hardeningProjectPath.get(),
        gitBefore,
        gitAfter,
        pluginBeforeSha256,
        pluginAfterSha256,
      )
    } catch (e: IllegalStateException) {
      throw GradleException("hardeningCertify: ${e.message}" + retryGuidance(), e)
    }
  }

  private fun currentPluginSha256(context: String): String {
    val code = certificationPluginCode.singleFile
    val expected = expectedPluginSha256.get()
    try {
      HardeningPluginIdentityGuard.requireUnchanged(
        code,
        expected,
        localRepoArtifactPath.get(),
        expectedLocalRepoArtifactSha256.get(),
        "hardeningCertify: $context",
      )
    } catch (e: IllegalStateException) {
      throw GradleException(
        "${e.message}; refusing mixed plugin bytes" + retryGuidance(), e)
    }
    return expected
  }

  /**
   * Fields whose inputs are project-wide even though PIT persists them once per suite.
   * Suite targeting and report identity deliberately remain outside this projection.
   */
  internal data class ProjectEvidence(
    val sourceSha256: String,
    val classesSha256: String,
    val javaVersion: String,
    val pitestVersion: String,
    val pluginSha256: String,
    val toolClasspathSha256: String,
    val mutationToolchainSha256: String,
  ) {
    fun differences(reference: ProjectEvidence): List<String> = buildList {
      if (sourceSha256 != reference.sourceSha256) add("sourceSha256")
      if (classesSha256 != reference.classesSha256) add("classesSha256")
      if (javaVersion != reference.javaVersion) add("javaVersion")
      if (pitestVersion != reference.pitestVersion) add("pitestVersion")
      if (pluginSha256 != reference.pluginSha256) add("pluginSha256")
      if (toolClasspathSha256 != reference.toolClasspathSha256) add("toolClasspathSha256")
      if (mutationToolchainSha256 != reference.mutationToolchainSha256) {
        add("mutationToolchainSha256")
      }
    }

    companion object {
      fun from(evidence: PitestEvidence) = ProjectEvidence(
        sourceSha256 = evidence.sourceSha256,
        classesSha256 = evidence.classesSha256,
        javaVersion = evidence.javaVersion,
        pitestVersion = evidence.pitestVersion,
        pluginSha256 = evidence.pluginSha256,
        toolClasspathSha256 = evidence.toolClasspathSha256,
        mutationToolchainSha256 = evidence.mutationToolchainSha256,
      )
    }
  }

  private data class NamedProjectEvidence(val suite: String, val evidence: ProjectEvidence)

  private fun requireOneProjectTree(label: String, snapshots: List<NamedProjectEvidence>) {
    val reference = snapshots.firstOrNull() ?: return
    val conflicts = snapshots.drop(1).mapNotNull { candidate ->
      candidate.evidence.differences(reference.evidence).takeIf(List<String>::isNotEmpty)?.let {
        "'${candidate.suite}' differs from '${reference.suite}' in ${it.joinToString(", ")}"
      }
    }
    if (conflicts.isNotEmpty()) {
      throw GradleException(
        "hardeningCertify: suites do not describe one project-wide tree in $label — " +
          "refusing to commit a mixed-observation receipt:\n" +
          conflicts.joinToString("\n") { "  $it" } + retryGuidance()
      )
    }
  }

  private fun requirePluginIdentity(
    label: String,
    snapshots: List<NamedProjectEvidence>,
    pluginSha256: String,
  ) {
    val mismatches = snapshots.filter { it.evidence.pluginSha256 != pluginSha256 }.map { it.suite }
    if (mismatches.isNotEmpty()) {
      throw GradleException(
        "hardeningCertify: $label for suite(s) ${mismatches.joinToString(", ") { "'$it'" }} " +
          "does not match the project-wide hardening plugin code — refusing to commit a " +
          "mixed-plugin receipt" + retryGuidance()
      )
    }
  }
}
