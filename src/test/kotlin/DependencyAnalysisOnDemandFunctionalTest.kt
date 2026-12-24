import DependencyAnalysisFixture.Declaration
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The README's on-demand form of the dependency analysis: a conditional settings buildscript
 * block and a conditional application, so the plugin is on the settings classpath only for an
 * invocation that passes -PdependencyAudit. An ordinary build resolves nothing of the plugin and
 * has no scope check; an audit build has the check and fails module b's plain requires; neither
 * reuses the other's configuration. A project script that configures the analysis has to compile
 * in both, which the typed block does not and the README's withPlugin spelling does.
 */
@Tag("guides")
class DependencyAnalysisOnDemandFunctionalTest {

  @TempDir
  lateinit var fixtureDir: File

  private val fixture by lazy { DependencyAnalysisFixture(fixtureDir) }

  private fun reusedConfiguration(result: BuildResult) = result.output.contains("Reusing configuration cache")

  /** The tasks a dry run lists for module b's scratch source set: the analysis names each after it. */
  private fun scratchAnalysisTasks(result: BuildResult): List<String> =
    result.output.lineSequence().map { it.trim() }
      .filter { Regex(":b:\\w+Scratch SKIPPED").matches(it) }.toList()

  private fun assertOrdinary(result: BuildResult, reused: Boolean) {
    assertEquals(TaskOutcome.SUCCESS, result.task(":b:check")?.outcome, result.output)
    assertNull(result.task(":b:checkModuleDirectivesScope"), result.output)
    assertEquals(reused, reusedConfiguration(result), result.output)
    if (!reused) {
      val classpath = settingsClasspath(result.output)
      assertTrue(classpath.any { it.startsWith("org.gradlex:java-module-dependencies:") }, "$classpath")
      for (group in DependencyAnalysisFixture.PLUGIN_GROUPS) {
        assertFalse(resolvesGroup(classpath, group), "an ordinary build resolves $group: $classpath")
      }
    }
  }

  private fun assertAuditRefusesPlainRequires(result: BuildResult, reused: Boolean) {
    assertEquals(TaskOutcome.FAILED, result.task(":b:checkModuleDirectivesScope")?.outcome, result.output)
    assertTrue(result.output.contains(DependencyAnalysisFixture.TRANSITIVE), result.output)
    assertFalse(result.output.contains("NoClassDefFoundError"), result.output)
    assertEquals(reused, reusedConfiguration(result), result.output)
    if (!reused) {
      val classpath = settingsClasspath(result.output)
      assertTrue("com.autonomousapps:dependency-analysis-gradle-plugin:${DependencyAnalysisFixture.version}" in classpath, "$classpath")
    }
  }

  @Test
  fun `the plugin is resolved and the check runs only for an invocation that asks`() {
    fixture.write(Declaration.ON_DEMAND)
    assertOrdinary(fixture.runner(":b:check", "--warning-mode=fail").build(), reused = false)
    assertOrdinary(fixture.runner(":b:check", "--warning-mode=fail").build(), reused = true)
    val audit = arrayOf(DependencyAnalysisFixture.AUDIT, ":b:check")
    assertAuditRefusesPlainRequires(fixture.runner(*audit).buildAndFail(), reused = false)
    assertAuditRefusesPlainRequires(fixture.runner(*audit).buildAndFail(), reused = true)
    assertOrdinary(fixture.runner(":b:check", "--warning-mode=fail").build(), reused = false)
  }

  @Test
  fun `neither an ordinary nor an audit check realizes a lazily registered task or recommendModuleVersions`() {
    fixture.write(Declaration.ON_DEMAND, bRequires = DependencyAnalysisFixture.TRANSITIVE, bBuild = DependencyAnalysisFixture.REALIZATION_PROBE)
    val ordinary = fixture.runner(":b:check", "--warning-mode=fail").build()
    assertOrdinary(ordinary, reused = false)
    val audit = fixture.runner(DependencyAnalysisFixture.AUDIT, ":b:check", "--warning-mode=fail").build()
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:checkModuleDirectivesScope")?.outcome, audit.output)
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:check")?.outcome, audit.output)
    for ((name, result) in listOf("ordinary" to ordinary, "audit" to audit)) {
      assertFalse(result.output.contains(DependencyAnalysisFixture.SENTINEL_REALIZED), "$name: check realized a task it never runs:\n${result.output}")
      assertFalse(result.output.contains(DependencyAnalysisFixture.RECOMMEND_REALIZED), "$name: check realized recommendModuleVersions:\n${result.output}")
    }
  }

  @Test
  fun `an audit passes a corrected module and runs the root aggregate`() {
    fixture.write(Declaration.ON_DEMAND, bRequires = DependencyAnalysisFixture.TRANSITIVE, unusedModule = true)
    val corrected = fixture.runner(DependencyAnalysisFixture.AUDIT, ":b:check", "--warning-mode=fail").build()
    assertEquals(TaskOutcome.SUCCESS, corrected.task(":b:checkModuleDirectivesScope")?.outcome, corrected.output)
    assertEquals(TaskOutcome.SUCCESS, corrected.task(":b:check")?.outcome, corrected.output)
    val unused = fixture.runner(DependencyAnalysisFixture.AUDIT, ":c:check").buildAndFail()
    assertEquals(TaskOutcome.FAILED, unused.task(":c:checkModuleDirectivesScope")?.outcome, unused.output)
    // The root aggregate exists under an audit; at the plugin's default severity it reports
    // module c's advice without failing. The report is read, since the task succeeds as well
    // over an aggregate that left a module out.
    val health = fixture.runner(DependencyAnalysisFixture.AUDIT, "buildHealth").build()
    assertEquals(TaskOutcome.SUCCESS, health.task(":buildHealth")?.outcome, health.output)
    val report = File(fixtureDir, "build/reports/dependency-analysis/build-health-report.txt").readText()
    assertTrue(report.contains("Advice for :c"), report)
  }

  @Test
  fun `the withPlugin spelling ignores a source set under an audit and compiles without the plugin`() {
    val scratch = DependencyAnalysisFixture.SCRATCH_SUITE
    fixture.write(
      Declaration.ON_DEMAND,
      bRequires = DependencyAnalysisFixture.TRANSITIVE,
      bBuild = scratch + "\n" + DependencyAnalysisFixture.ignoreScratch,
      scratchSource = true,
    )
    // Without the plugin nothing analyses the scratch source set, so check does not compile it.
    val ordinary = fixture.runner(":b:check", "--warning-mode=fail").build()
    assertEquals(TaskOutcome.SUCCESS, ordinary.task(":b:check")?.outcome, ordinary.output)
    assertNull(ordinary.task(":b:checkModuleDirectivesScope"), ordinary.output)
    assertNull(ordinary.task(":b:compileScratchJava"), ordinary.output)

    val audit = fixture.runner(DependencyAnalysisFixture.AUDIT, ":b:check", "--warning-mode=fail").build()
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:checkModuleDirectivesScope")?.outcome, audit.output)
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:check")?.outcome, audit.output)
    assertNull(audit.task(":b:compileScratchJava"), audit.output)
    // How the README has a build see that the block took effect, since a wrong plugin id or a
    // source-set name that matches none is silent: an audit's dry run lists no analysis task of
    // the ignored source set.
    val dryRun = fixture.runner(DependencyAnalysisFixture.AUDIT, "--dry-run", ":b:check").build()
    assertTrue(scratchAnalysisTasks(dryRun).isEmpty(), dryRun.output)
    assertTrue(dryRun.output.lineSequence().any { it.trim() == ":b:checkModuleDirectivesScope SKIPPED" }, dryRun.output)

    // The control: the same audit without the block analyses the source set and refuses the
    // suite's own dependencies, so the block is what the pass above rests on. Its dry run lists
    // the source set's analysis tasks.
    fixture.source("b/build.gradle.kts", scratch)
    val controlDryRun = fixture.runner(DependencyAnalysisFixture.AUDIT, "--dry-run", ":b:check").build()
    assertTrue(scratchAnalysisTasks(controlDryRun).isNotEmpty(), controlDryRun.output)
    // The task the README names as an example.
    assertTrue(":b:explodeJarScratch" in scratchAnalysisTasks(controlDryRun).map { it.removeSuffix(" SKIPPED") }, controlDryRun.output)
    val control = fixture.runner(DependencyAnalysisFixture.AUDIT, ":b:check").buildAndFail()
    assertEquals(TaskOutcome.FAILED, control.task(":b:checkModuleDirectivesScope")?.outcome, control.output)
    assertTrue(control.output.contains("scratchModuleInfo {"), control.output)
  }

  @Test
  fun `the typed block compiles only where the plugin is present`() {
    val script = DependencyAnalysisFixture.SCRATCH_SUITE + "\n" + DependencyAnalysisFixture.TYPED_IGNORE_SCRATCH
    fixture.write(Declaration.ON_DEMAND, bRequires = DependencyAnalysisFixture.TRANSITIVE, bBuild = script, scratchSource = true)
    // What a consumer that keeps the typed block sees once the plugin is no longer always there.
    val ordinary = fixture.runner(":b:check").buildAndFail()
    assertTrue(ordinary.output.contains("Unresolved reference 'dependencyAnalysis'"), ordinary.output)
    assertNull(ordinary.task(":b:check"), ordinary.output)

    val audit = fixture.runner(DependencyAnalysisFixture.AUDIT, ":b:check").build()
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:checkModuleDirectivesScope")?.outcome, audit.output)
    assertEquals(TaskOutcome.SUCCESS, audit.task(":b:check")?.outcome, audit.output)

    // The always form is where the plugin is always present, and where a consumer script that
    // keeps its typed block goes on compiling. It puts on the settings classpath what the audit
    // above did, so the scope check may be up to date from that run.
    fixture.write(Declaration.ALWAYS, bRequires = DependencyAnalysisFixture.TRANSITIVE, bBuild = script, scratchSource = true)
    val always = fixture.runner(":b:check").build()
    assertEquals(settingsClasspath(audit.output), settingsClasspath(always.output))
    val scope = always.task(":b:checkModuleDirectivesScope")?.outcome
    assertTrue(scope == TaskOutcome.SUCCESS || scope == TaskOutcome.UP_TO_DATE, always.output)
    assertEquals(TaskOutcome.SUCCESS, always.task(":b:check")?.outcome, always.output)
  }
}
