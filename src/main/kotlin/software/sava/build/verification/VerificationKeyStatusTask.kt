package software.sava.build.verification

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.time.Instant

/**
 * Asks the key servers what they hold today for every key the dependency verification policy
 * trusts, and fails when one of them has been revoked. Gradle checks neither revocation nor
 * expiry, and the committed keyring cannot carry a revocation certificate, so nothing else in a
 * build can notice either; the policy's reviewer learns it here and answers with the README's
 * revocation case: the key trusted for nothing, the files it signed admitted by SHA-256, and a
 * rule for the publisher's new key.
 *
 * Network-bound, so outside `check`: the release checklist runs it beside `hardeningCertify`,
 * and a policy edit runs it beside `check resolveVerificationTools`. An expired key warns rather
 * than fails, since publishers do sign with expired keys and Gradle accepts those signatures; a
 * key no server holds warns, since the policy then authenticated it from a publisher's own file.
 * A key a server left undecided, by not answering or answering with something other than a key
 * or a 404, fails the task: a question not answered is not a pass. The keys the list's header
 * names as trusted on gradle/gradle's corroboration alone are checked against gradle/gradle's
 * current policy too, and warn when it no longer carries the key or names only other groups,
 * since that trust rests on their continued judgement. That policy not fetched, or an answer
 * that is not one, leaves those keys unchecked and fails the task as an undecided key does.
 * The receipt is `build/reports/verification/key-status.tsv`.
 */
@UntrackedTask(because = "Queries key servers; their answer is not a function of any input")
abstract class VerificationKeyStatusTask : DefaultTask() {

  /** The settings directory, which holds the policy. */
  @get:Internal
  abstract val rootDirectory: DirectoryProperty

  /** Key server base URLs; the Gradle property `savaBuildKeyServers` (comma-separated) overrides the two defaults, for a test or a mirror. */
  @get:Internal
  abstract val servers: ListProperty<String>

  /** Where gradle/gradle's policy is read from; the Gradle property `savaBuildCorroborationSource` overrides the default, for a test or a mirror. */
  @get:Internal
  abstract val corroborationSource: Property<String>

  @get:OutputFile
  abstract val receipt: RegularFileProperty

  @TaskAction
  fun check() {
    val metadata = rootDirectory.get().asFile.resolve(VerificationPolicyRules.METADATA)
    if (!metadata.isFile) {
      logger.lifecycle("verificationKeyStatus: no ${VerificationPolicyRules.METADATA}, nothing to check")
      receipt.get().asFile.apply { parentFile.mkdirs(); writeText("") }
      return
    }
    if (servers.get().isEmpty()) throw GradleException("savaBuildKeyServers names no key server; leave the property unset for the two defaults")
    val now = Instant.now()
    val keys = KeyStatus.trustedKeys(metadata)
    val findings = KeyStatus.findings(keys, servers.get(), KeyStatus.HttpFetcher(), now)
    // The keys trusted on gradle/gradle's corroboration alone, against gradle/gradle's policy as it is today.
    val noted = KeyStatus.corroborationKeys(rootDirectory.get().asFile.resolve(VerificationPolicyRules.VERSION_SCOPED_KEYS))
    val corroboration = mutableMapOf<String, String>()
    val corroborationWarnings = mutableListOf<String>()
    var notChecked: String? = null
    if (noted.isNotEmpty()) {
      val upstream = runCatching { KeyStatus.upstreamScopes(KeyStatus.fetchText(corroborationSource.get())) }
      upstream.onFailure {
        val text = "corroboration not checked: ${corroborationSource.get()}: ${it.message ?: it.javaClass.simpleName}"
        val trusted = keys.filter { key -> key.id in noted && key.scopes.any { "version=" !in it } }
        // A note that names no key the policy trusts without a version leaves nothing unchecked.
        if (trusted.isEmpty()) corroborationWarnings += text else notChecked = text
        trusted.forEach { key -> corroboration[key.id] = "not checked" }
      }
      upstream.onSuccess { scopes ->
        keys.filter { it.id in noted }.forEach { key ->
          val (state, text) = KeyStatus.corroboration(key, scopes)
          corroboration[key.id] = text
          if (state != KeyStatus.Corroboration.VOUCHED) corroborationWarnings += "${key.id} $text; trusted for every version of ${key.scopes.joinToString(", ")}" +
            (if (state == KeyStatus.Corroboration.ABSENT) ": find a publisher source, or move the key to exact versions and the list" else "")
        }
        val vouched = corroboration.count { it.value.startsWith("vouched") }
        logger.lifecycle("verificationKeyStatus: ${noted.size} key(s) the list's header names as trusted on gradle/gradle's corroboration: $vouched vouched by its policy today, ${corroboration.size - vouched} not")
      }
    }
    receipt.get().asFile.apply { parentFile.mkdirs(); writeText(KeyStatus.receipt(findings, now, corroboration)) }
    val failing = findings.filter { it.fails }
    val warning = findings.filter { it.warns }
    logger.lifecycle(
      "verificationKeyStatus: ${findings.size} trusted key(s) checked on ${servers.get().joinToString(" and ")}: " +
        "${findings.count { it.state == KeyStatus.State.CURRENT }} current, ${findings.count { it.state == KeyStatus.State.EXPIRED }} expired, " +
        "${findings.count { it.state == KeyStatus.State.REVOKED }} revoked, ${findings.count { it.state == KeyStatus.State.ABSENT }} on no server, " +
        "${findings.count { it.state == KeyStatus.State.UNDECIDED }} undecided; receipt ${receipt.get().asFile}"
    )
    warning.forEach { logger.warn("verificationKeyStatus: ${KeyStatus.describe(it)}") }
    corroborationWarnings.forEach { logger.warn("verificationKeyStatus: $it") }
    if (failing.isNotEmpty() || notChecked != null) {
      val revoked = failing.filter { it.state == KeyStatus.State.REVOKED }
      val undecided = failing.filter { it.state == KeyStatus.State.UNDECIDED }
      throw GradleException(
        listOfNotNull(
          revoked.takeIf { it.isNotEmpty() }?.let {
            "Revoked key(s) the policy still trusts (${VerificationPolicyRules.README} Key status, says what to do):\n" + it.joinToString("\n") { f -> "  - ${KeyStatus.describe(f)}" }
          },
          undecided.takeIf { it.isNotEmpty() }?.let {
            "Key(s) whose status a key server left undecided (run again when the servers answer; -PsavaBuildKeyServers names others):\n" + it.joinToString("\n") { f -> "  - ${KeyStatus.describe(f)}" }
          },
          notChecked?.let {
            "Key(s) trusted on gradle/gradle's corroboration not checked: its policy could not be fetched or read (run again when it answers; -PsavaBuildCorroborationSource names another copy):\n  - $it"
          },
        ).joinToString("\n")
      )
    }
  }

  companion object {
    const val TASK_NAME = "verificationKeyStatus"
  }
}
