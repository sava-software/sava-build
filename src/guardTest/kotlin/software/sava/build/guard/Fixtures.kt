package software.sava.build.guard

import java.io.File
import java.nio.file.Path
import org.junit.jupiter.api.Assumptions.assumeFalse

data class Run(val code: Int, val out: String)

/** How many times [needle] occurs in [text]. */
fun count(text: String, needle: String): Int = text.split(needle).size - 1

/**
 * Runs a bash script with [args], stderr folded into stdout, from [dir] (the test JVM's working
 * directory by default) under [env], where a null value unsets the variable: the one runner of
 * the action scripts under test, and the one place that skips them where there is no bash.
 */
fun bash(script: Path, args: List<String> = emptyList(), dir: File? = null, env: Map<String, String?> = emptyMap()): Run {
  assumeFalse(System.getProperty("os.name").startsWith("Windows"), "the actions run bash")
  val builder = ProcessBuilder(listOf("bash", script.toString()) + args).redirectErrorStream(true)
  if (dir != null) builder.directory(dir)
  // The launcher reads all three and announces each ("Picked up ..."), so one a shell sets, to
  // point java at its own trust store (a corporate TLS proxy's) or for anything else, would reach
  // every script that runs java and land in its output; [env] sets one back on purpose.
  for (name in listOf("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")) builder.environment().remove(name)
  env.forEach { (name, value) -> if (value == null) builder.environment().remove(name) else builder.environment()[name] = value }
  val process = builder.start()
  val out = process.inputStream.use { it.readAllBytes().toString(Charsets.UTF_8) }
  return Run(process.waitFor(), out)
}

/**
 * A repository file, or a directory read whole, that a guard test reads, by its path from the
 * checkout, resolved under the root the guardTest task passes with the paths it declares in
 * 'savaBuild.guardFiles' as inputs (guardFilesReadByTests in build.gradle.kts), so an edit under
 * one re-runs the tests and the file read is the file declared, whatever the working directory. A
 * path that is neither declared nor under a declared directory is refused here rather than read,
 * since the task would stay up to date after the very edit such a read checks for.
 * GuardFileReadsTest holds every read to this function.
 */
fun guardFile(path: String): Path {
  fun property(name: String): String = System.getProperty(name)
    ?: error("System property '$name' is not set; run the tests through Gradle (./gradlew guardTest).")
  val declared = property("savaBuild.guardFiles").split(',')
  require(declared.any { it == path || path.startsWith("$it/") }) {
    "$path is not among the files build.gradle.kts declares the guard tests read (guardFilesReadByTests, " +
      "declared: $declared): add it there, or guardTest stays up to date when it changes"
  }
  return Path.of(property("savaBuild.root"), path)
}
