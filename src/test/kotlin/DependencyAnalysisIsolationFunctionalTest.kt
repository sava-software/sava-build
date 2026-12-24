import DependencyAnalysisFixture.Declaration
import groovy.json.JsonSlurper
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
 * sava-build does not ship the dependency-analysis plugin (com.autonomousapps): the published
 * module declares no dependency on it, only a constraint on its version, so a consumer that
 * declares nothing resolves nothing of it and has no module-directive scope check, and a consumer
 * that puts the README's version-free declarations, without their conditions, in its settings
 * script has the check on every module's 'check' again, with the plugin's root aggregate, at the
 * constrained version. The check is java-module-dependencies' task over the plugin's advice, and
 * its type extends a class of the plugin, so 'software.sava.build.check.dependencies' wires it by
 * name and the plugin has to sit on the class path sava-build loads from: a declaration in a
 * project's own build script does not reach it. The on-demand form and the project-script
 * spellings are DependencyAnalysisOnDemandFunctionalTest's.
 */
@Tag("guides")
class DependencyAnalysisIsolationFunctionalTest {

  @TempDir
  lateinit var fixtureDir: File

  private val fixture by lazy { DependencyAnalysisFixture(fixtureDir) }

  @Test
  fun `the published module constrains the dependency-analysis plugin's version and declares no dependency on it`() {
    val module = savaBuildTestArtifact("module").readText()
    val pom = savaBuildTestArtifact("pom").readText()
    // A dependency the module keeps, so an empty or differently shaped file cannot pass.
    assertTrue(module.contains("\"module\": \"java-module-dependencies\""), module)
    assertTrue(pom.contains("<artifactId>java-module-dependencies</artifactId>"), pom)

    val variants = (JsonSlurper().parseText(module) as Map<*, *>)["variants"] as List<*>
    fun Any?.entries(key: String) = ((this as Map<*, *>)[key] as List<*>?).orEmpty().map { it as Map<*, *> }
    for (variant in variants) {
      val dependency = variant.entries("dependencies").firstOrNull { it["group"] == "com.autonomousapps" }
      assertNull(dependency, "a variant of the module metadata depends on the dependency-analysis plugin:\n$module")
    }
    // The settings classpath resolves the runtime variant: its constraint is the one a
    // version-free declaration meets, and no other variant has one to differ from it. A required
    // version, not a strict one, so a build that names a newer plugin keeps it.
    val constraints = variants.flatMap { variant ->
      variant.entries("dependencyConstraints").filter { it["group"] == "com.autonomousapps" }.map {
        val version = it["version"] as Map<*, *>
        Triple((variant as Map<*, *>)["name"], it["module"], version.keys.associate { key -> "$key" to "${version[key]}" })
      }
    }
    assertEquals(
      listOf(Triple("runtimeElements", "dependency-analysis-gradle-plugin", mapOf("requires" to DependencyAnalysisFixture.version))),
      constraints,
      module,
    )
    // The POM carries the constraint as a managed version alone, never as a dependency.
    val managed = Regex("<dependencyManagement>[\\s\\S]*?</dependencyManagement>").findAll(pom).map { it.value }.toList()
    assertEquals(1, managed.size, pom)
    val managedEntry = "<groupId>com.autonomousapps</groupId>\\s*<artifactId>dependency-analysis-gradle-plugin</artifactId>\\s*" +
      "<version>${Regex.escape(DependencyAnalysisFixture.version)}</version>"
    assertTrue(Regex(managedEntry).containsMatchIn(managed.single()), pom)
    assertFalse(pom.replace(managed.single(), "").contains("autonomousapps"), "the POM depends on the dependency-analysis plugin:\n$pom")
  }

  @Test
  fun `a build that declares nothing resolves nothing of the plugin and has no scope check`() {
    // Module b's directive is the one the check refuses: nothing refuses it here.
    fixture.write(Declaration.NONE)
    val (cold, reused) = assertConfigurationCacheRoundTrip { fixture.runner(":b:check", "--warning-mode=fail").build() }
    assertEquals(TaskOutcome.SUCCESS, cold.task(":b:compileJava")?.outcome, cold.output)
    assertEquals(TaskOutcome.SUCCESS, cold.task(":b:check")?.outcome, cold.output)
    assertNull(cold.task(":b:checkModuleDirectivesScope"), cold.output)
    assertNull(reused.task(":b:checkModuleDirectivesScope"), reused.output)
    val classpath = settingsClasspath(cold.output)
    assertTrue("software.sava:sava-build:$savaBuildTestRepoVersion" in classpath, "$classpath")
    assertTrue(classpath.any { it.startsWith("org.gradlex:java-module-dependencies:") }, "$classpath")
    for (group in DependencyAnalysisFixture.PLUGIN_GROUPS) {
      assertFalse(resolvesGroup(classpath, group), "the settings classpath resolves $group: $classpath")
    }
    // None of the plugin's tasks, the root aggregate among them.
    val health = fixture.runner("buildHealth").buildAndFail()
    assertTrue(health.output.contains("Task 'buildHealth' not found"), health.output)
  }

  @Test
  fun `the always form puts the scope check on every module's check`() {
    fixture.write(Declaration.ALWAYS, unusedModule = true)
    val plain = fixture.runner(":b:check").buildAndFail()
    assertEquals(TaskOutcome.FAILED, plain.task(":b:checkModuleDirectivesScope")?.outcome, plain.output)
    assertTrue(plain.output.contains("Please add the following requires directives"), plain.output)
    assertTrue(plain.output.contains(DependencyAnalysisFixture.TRANSITIVE), plain.output)
    val classpath = settingsClasspath(plain.output)
    assertTrue("com.autonomousapps:dependency-analysis-gradle-plugin:${DependencyAnalysisFixture.version}" in classpath, "$classpath")

    val unused = fixture.runner(":c:check").buildAndFail()
    assertEquals(TaskOutcome.FAILED, unused.task(":c:checkModuleDirectivesScope")?.outcome, unused.output)
    assertTrue(unused.output.contains("Please remove the following requires directives"), unused.output)

    // A module with nothing to correct runs the check too, and passes it.
    val clean = fixture.runner(":a:check").build()
    assertEquals(TaskOutcome.SUCCESS, clean.task(":a:checkModuleDirectivesScope")?.outcome, clean.output)
    assertEquals(TaskOutcome.SUCCESS, clean.task(":a:check")?.outcome, clean.output)
  }

  @Test
  fun `a classpath line that still names an older plugin version is raised to the constrained one`() {
    val plugin = "com.autonomousapps:dependency-analysis-gradle-plugin"
    val older = "3.20.4"
    assertFalse(older == DependencyAnalysisFixture.version, "the constrained version is $older: name an older one")
    fixture.write(Declaration.ALWAYS)
    val settings = File(fixtureDir, "settings.gradle.kts")
    val versionFree = "classpath(\"$plugin\")"
    val text = settings.readText()
    assertEquals(1, text.split(versionFree).size - 1, text)
    settings.writeText(text.replace(versionFree, "classpath(\"$plugin:$older\")"))

    val result = fixture.runner(":a:check").build()
    assertEquals(TaskOutcome.SUCCESS, result.task(":a:checkModuleDirectivesScope")?.outcome, result.output)
    val classpath = settingsClasspath(result.output)
    assertTrue("$plugin:${DependencyAnalysisFixture.version}" in classpath, "$classpath")
    assertFalse("$plugin:$older" in classpath, "$classpath")
  }

  @Test
  fun `with the always form a corrected module passes and the root aggregate runs`() {
    fixture.write(Declaration.ALWAYS, bRequires = DependencyAnalysisFixture.TRANSITIVE)
    val (cold, reused) = assertConfigurationCacheRoundTrip { fixture.runner(":b:check", "--warning-mode=fail").build() }
    assertEquals(TaskOutcome.SUCCESS, cold.task(":b:checkModuleDirectivesScope")?.outcome, cold.output)
    assertEquals(TaskOutcome.SUCCESS, cold.task(":b:check")?.outcome, cold.output)
    assertEquals(TaskOutcome.SUCCESS, reused.task(":b:check")?.outcome, reused.output)

    val health = fixture.runner("buildHealth", "--warning-mode=fail").build()
    assertEquals(TaskOutcome.SUCCESS, health.task(":buildHealth")?.outcome, health.output)
    assertEquals(TaskOutcome.SUCCESS, health.task(":generateBuildHealth")?.outcome, health.output)
    // The aggregate takes every module's advice: module a's is computed here, module b's by the check above.
    assertEquals(TaskOutcome.SUCCESS, health.task(":a:filterAdvice")?.outcome, health.output)
    assertEquals(TaskOutcome.UP_TO_DATE, health.task(":b:filterAdvice")?.outcome, health.output)
  }

  @Test
  fun `check realizes neither a lazily registered task nor recommendModuleVersions, with or without the always form`() {
    // 21.8.8 and 21.8.9 wired the scope check by a name filter over the task container, which
    // realized every task of every module on check, recommendModuleVersions among them.
    for (declaration in listOf(Declaration.NONE, Declaration.ALWAYS)) {
      fixture.write(declaration, bRequires = DependencyAnalysisFixture.TRANSITIVE, bBuild = DependencyAnalysisFixture.REALIZATION_PROBE)
      val result = fixture.runner(":b:check", "--warning-mode=fail").build()
      assertEquals(TaskOutcome.SUCCESS, result.task(":b:check")?.outcome, result.output)
      if (declaration == Declaration.ALWAYS) {
        assertEquals(TaskOutcome.SUCCESS, result.task(":b:checkModuleDirectivesScope")?.outcome, result.output)
      } else {
        assertNull(result.task(":b:checkModuleDirectivesScope"), result.output)
      }
      assertFalse(result.output.contains(DependencyAnalysisFixture.SENTINEL_REALIZED), "$declaration: check realized a task it never runs:\n${result.output}")
      assertFalse(result.output.contains(DependencyAnalysisFixture.RECOMMEND_REALIZED), "$declaration: check realized recommendModuleVersions:\n${result.output}")
    }
  }

  @Test
  fun `a declaration in a project's own build script alone cannot reach the check`() {
    // Below the class path that loaded sava-build and java-module-dependencies, whose bridge
    // then cannot load the class its task extends. The README names this failure. A project's
    // buildscript block does not meet sava-build's constraint, nor, with no plugins block beside
    // it, the pluginManagement repositories, so it names a version and a repository itself.
    fixture.write(
      Declaration.NONE,
      bBuild = "buildscript {\n" +
        "  repositories { gradlePluginPortal() }\n" +
        "  dependencies { classpath(\"com.autonomousapps:dependency-analysis-gradle-plugin:${DependencyAnalysisFixture.version}\") }\n" +
        "}\n" +
        "apply(plugin = \"com.autonomousapps.dependency-analysis\")\n",
    )
    val result = fixture.runner(":b:check").buildAndFail()
    assertTrue(result.output.contains("NoClassDefFoundError: com/autonomousapps/AbstractPostProcessingTask"), result.output)
  }
}
