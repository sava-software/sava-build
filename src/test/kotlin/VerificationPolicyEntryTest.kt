import org.gradle.api.internal.artifacts.verification.exceptions.DependencyVerificationException
import org.gradle.api.internal.artifacts.verification.model.ChecksumKind
import org.gradle.api.internal.artifacts.verification.serializer.DependencyVerificationsXmlReader
import org.gradle.api.internal.artifacts.verification.verifier.DependencyVerifier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertThrowsExactly
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import software.sava.build.verification.GradleKeyring
import software.sava.build.verification.KeyringKeys
import software.sava.build.verification.VerificationPolicyRules
import java.io.File
import java.io.IOException

/**
 * The form a file takes when its key must not vouch, taken apart one way per case, on a policy
 * of this test's own: a fixture key the list marks, its block in the keyring, one file ignored
 * and pinned. The rules are called directly, so a shape Gradle itself refuses to read is a case
 * too, and nothing here follows what this repository's policy holds for its own old keys, which
 * an upgrade and a trim change. What a case says Gradle makes of a shape is asked of Gradle's own
 * readers, the ones in the Gradle API jar these tests run against. VerificationPolicyFunctionalTest
 * holds this repository's policy to the same rules through the task.
 */
class VerificationPolicyEntryTest {

  @TempDir
  lateinit var dir: File

  /** INDEX.txt beside the fixture keys names them: `revoked` is the key this policy marks, `current` a second one. */
  private val key = "BAC3875ACB834F9A779A52B2FC3980D3CB8388A0"
  private val second = "7196217169F374EC409D4FDCDDC438C19242DE33"
  /** Gradle Inc.'s revoked publishing key, one of the keys sava-build's own list names. */
  private val builtIn = "1BD97A6A154E7810EE0BC832E2F38302C8075E3D"

  private fun block(name: String): String = javaClass.getResource("/verification/keys/$name.asc")!!.readText()

  private val file = "org.example:old:1 old-1.jar"
  private val digest = "ab".repeat(32)
  private val zeros = "0".repeat(64)
  private val checksum = "<sha256 value=\"$digest\" origin=\"test\" reason=\"Signed by a key that must not vouch\"/>"
  private val ignored = "<ignored-keys><ignored-key id=\"$key\"/></ignored-keys>"
  private val artifact = "<artifact name=\"old-1.jar\">$ignored$checksum</artifact>"
  private val open = "<component group=\"org.example\" name=\"old\" version=\"1\">"
  private val component = "$open$artifact</component>"
  private val marked = "$key must-not-vouch revoked fixture key\n"

  private fun problems(
    components: String = component,
    configuration: String = "",
    trustedKeys: String = "",
    list: String = marked,
    keyring: String = block("revoked"),
    gradleKeyring: ((File) -> KeyringKeys?)? = null,
    unchecked: MutableList<String> = mutableListOf(),
  ): List<String> {
    File(dir, "gradle/verification").mkdirs()
    File(dir, "gradle.properties").writeText("org.gradle.dependency.verification=strict\n")
    File(dir, VerificationPolicyRules.METADATA).writeText(
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
        "<verification-metadata xmlns=\"https://schema.gradle.org/dependency-verification\">\n" +
        "<configuration>\n<verify-metadata>true</verify-metadata>\n<verify-signatures>true</verify-signatures>\n" +
        "<keyring-format>armored</keyring-format>\n<key-servers enabled=\"false\"/>\n$configuration\n" +
        "<trusted-keys>$trustedKeys</trusted-keys>\n</configuration>\n" +
        "<components>$components</components>\n</verification-metadata>\n"
    )
    File(dir, VerificationPolicyRules.KEYRING).writeText(keyring)
    File(dir, VerificationPolicyRules.VERSION_SCOPED_KEYS).writeText(list)
    return gradleKeyring?.let { VerificationPolicyRules.problems(dir, emptyList(), it, unchecked::add) } ?: VerificationPolicyRules.problems(dir, emptyList())
  }

  /** The policy [problems] last wrote, as Gradle's own reader takes it; null where Gradle refuses to read the file. */
  private fun gradle(): DependencyVerifier? = try {
    File(dir, VerificationPolicyRules.METADATA).inputStream().use { DependencyVerificationsXmlReader.readFromXml(it) }
  } catch (e: DependencyVerificationException) {
    null
  }

  /** The entries Gradle holds for [name] in the component org.example:old:1, the one every fixture here is about. */
  private fun DependencyVerifier.entries(name: String) = verificationMetadata
    .filter { it.componentId.run { group == "org.example" && module == "old" && version == "1" } }
    .flatMap { it.artifactVerifications }.filter { it.artifactName == name }

  /** Each SHA-256 value Gradle admits old-1.jar under; a checksum of another kind is one more it requires, not one more way in. */
  private fun DependencyVerifier.admits() = entries("old-1.jar").flatMap { it.checksums }.filter { it.kind == ChecksumKind.sha256 }
    .flatMap { listOf(it.value) + it.alternatives.orEmpty() }.toSet()

  private fun DependencyVerifier.ignoresOn(name: String) = entries(name).flatMap { it.ignoredPgpKeys }.map { it.keyId }.toSet()

  private fun DependencyVerifier.ignoresForEveryFile() = configuration.ignoredKeys.map { it.keyId }.toSet()

  private fun assertNone(problems: List<String>) = assertEquals(emptyList<String>(), problems)

  private fun assertOne(problems: List<String>, fragment: String) {
    assertEquals(1, problems.size, problems.joinToString("\n"))
    assertTrue(fragment in problems.single(), "expected '$fragment' in:\n${problems.single()}")
  }

  private fun assertAmong(problems: List<String>, fragment: String) =
    assertTrue(problems.any { fragment in it }, "expected '$fragment' among:\n${problems.joinToString("\n")}")

  @Test
  fun `the form passes, with a lower-case id, a reason on the key, and two such keys on one file`() {
    assertNone(problems())
    assertNone(problems(component.replace(key, key.lowercase())))
    assertNone(problems(component.replace("<ignored-key id=\"$key\"/>", "<ignored-key id=\"$key\" reason=\"revoked\"/>")))
    assertNone(
      problems(
        component.replace("<ignored-key id=\"$key\"/>", "<ignored-key id=\"$key\"/><ignored-key id=\"$second\"/>"),
        list = marked + "$second must-not-vouch second fixture key\n",
        keyring = block("revoked") + "\n" + block("current"),
      )
    )
  }

  @Test
  fun `the entry holds one checksum, of 64 lower-case hex digits, under the reviewed reason`() {
    val one = "<ignored-key id=\"$key\"> skips that key's signature on $file, which needs one <sha256> of 64 lower-case hex digits"
    assertOne(problems(component.replace(checksum, "")), one)
    assertOne(problems(component.replace(checksum, "$checksum<sha256 value=\"${"0".repeat(64)}\"/>")), one)
    assertOne(problems(component.replace(digest, "abab")), one)
    // Gradle compares the value with the lower-case digest it computes
    assertOne(problems(component.replace(digest, digest.uppercase())), one)
    // what a write run writes for a file whose signature did not verify: the same shape, under its own reason
    assertOne(
      problems(component.replace("Signed by a key that must not vouch", "PGP signature verification failed!")),
      "the <sha256> of $file, whose key must not vouch, has the reason \"PGP signature verification failed!\": a reviewed entry's reason begins \"Signed by a key that must not vouch\""
    )
  }

  @Test
  fun `the entry holds nothing else at any depth, since Gradle takes a checksum or an entry from wherever it meets one`() {
    val holds = "the entry of $file, whose key must not vouch, holds"
    assertOne(
      problems(component.replace(checksum, checksum.removeSuffix("/>") + "><also-trust value=\"$zeros\"/></sha256>")),
      "$holds <also-trust>: it holds one <ignored-keys> with its keys and one <sha256>, each directly in the entry and with nothing inside"
    )
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    assertOne(problems(component.replace(checksum, "$checksum<also-trust value=\"$zeros\"/>")), "$holds <also-trust>:")
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    assertOne(problems(component.replace(checksum, "$checksum<sha512 value=\"${"0".repeat(128)}\"/>")), "$holds <sha512>:")
    // a checksum inside the ignored key is one more value to Gradle
    assertOne(
      problems(component.replace("<ignored-key id=\"$key\"/>", "<ignored-key id=\"$key\"><sha256 value=\"$zeros\"/></ignored-key>")),
      "$holds <sha256>:"
    )
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    // an <artifact> met inside the entry closes it for Gradle, so the key after it is ignored for every file
    assertOne(
      problems(
        component.replace("<ignored-key id=\"$key\"/>", "<ignored-key id=\"$key\"><artifact name=\"other.jar\"/></ignored-key><ignored-key id=\"$key\"/>")
      ),
      "$holds <artifact>:"
    )
    assertEquals(setOf(key), gradle()!!.ignoresForEveryFile())
    assertOne(problems(component.replace(ignored, ignored + ignored)), "$holds a second <ignored-keys>:")
  }

  @Test
  fun `a file has one entry, counted as Gradle assigns an artifact to the component it has open`() {
    val two = "$file has 2 <artifact> entries; a file whose key must not vouch has one"
    val another = "<artifact name=\"old-1.jar\"><sha256 value=\"$zeros\"/></artifact>"
    assertOne(problems("$component$open$another</component>"), two)
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    // whatever stands between the two
    assertOne(problems("$component$open<wrapper>$another</wrapper></component>"), two)
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    // outside an entry an element under a prefix is nothing to Gradle, so an <artifact> inside one belongs to the component around it
    assertOne(
      problems("$open$artifact<x:component xmlns:x=\"urn:x\" group=\"org.example\" name=\"other\" version=\"1\">$another</x:component></component>"),
      two
    )
    assertEquals(setOf(digest, zeros), gradle()!!.admits())
    assertEquals(listOf("old"), gradle()!!.verificationMetadata.map { it.componentId.module })
    // Gradle refuses to read an entry without its coordinates, so no build reaches the guard with one
    assertOne(problems(component.replace(" version=\"1\"", "")), "whose key must not vouch, lacks the component's version, which Gradle requires")
    assertNull(gradle())
  }

  @Test
  fun `such a key is ignored in the entry of a file and nowhere else, by its fingerprint`() {
    val everyFile = "<ignored-key id=\"$key\"> ignores $key, which must not vouch, outside an <artifact> entry, so for every file: " +
      "write it in the <artifact> entry of each file the key signed, beside that file's <sha256>."
    assertOne(problems(configuration = ignored), everyFile)
    assertEquals(setOf(key), gradle()!!.ignoresForEveryFile())
    // Gradle matches element names with their prefix, so these wrappers are no entry to it, and an <ignored-keys> it meets
    // in neither an entry nor the configuration it refuses to read; the guard, which no build then reaches, says where the key belongs
    assertAmong(
      problems(
        "<x:component xmlns:x=\"urn:x\" group=\"org.example\" name=\"old\" version=\"1\"><x:artifact name=\"old-1.jar\">$ignored$checksum</x:artifact></x:component>"
      ),
      everyFile
    )
    assertNull(gradle())
    assertOne(
      problems(component.replace(key, key.takeLast(16))),
      "<ignored-key id=\"${key.takeLast(16)}\"> on $file names $key by its last 16 digits: write the fingerprint"
    )
    // a key that may vouch is never ignored: a write run writes this for a key it could not find
    assertOne(
      problems(component.replace(key, second)),
      "<ignored-key id=\"$second\"> skips that key's signatures on $file; a write run writes it for a key it cannot find"
    )
  }

  @Test
  fun `a checksum under the reviewed reason sits in an entry that ignores a key`() {
    // The wrapper cut from an entry, as an edit could leave a sources jar's: no command-line run asks for that file.
    val lost = "the <sha256> of $file has the reason \"Signed by a key that must not vouch\" but its entry ignores no key: "
    assertOne(problems(component.replace(ignored, "")), lost)
    assertEquals(setOf(digest) to emptySet<String>(), gradle()!!.let { it.admits() to it.ignoresOn("old-1.jar") })
    assertOne(problems(component.replace(ignored, "<ignored-keys/>")), lost)
    // whatever follows the reason's first words, and once for an entry however many such checksums it holds
    assertOne(problems(component.replace(ignored, "").replace("must not vouch\"", "must not vouch; only resolved by IDE sync\"")), lost)
    assertOne(problems(component.replace(ignored, "").replace(checksum, checksum + checksum)), lost)
    // a checksum under a prefix that Gradle reads past, an entry nested in this one having closed before it, is none
    // (while an entry is open Gradle refuses the file for such an element)
    assertNone(
      problems(
        "$open<artifact name=\"old-1.jar\"><artifact name=\"inner.jar\"/>" +
          "<x:sha256 xmlns:x=\"urn:x\" value=\"$digest\" reason=\"Signed by a key that must not vouch\"/></artifact></component>"
      )
    )
    assertEquals(emptySet<String>(), gradle()!!.admits())
    // an ignored key in an entry nested inside this one is that entry's, and misplaced there
    val nested = problems("$open<artifact name=\"old-1.jar\">$checksum<artifact name=\"inner.jar\">$ignored</artifact></artifact></component>")
    assertAmong(nested, lost)
    assertAmong(nested, "<ignored-key id=\"$key\"> ignores $key, which must not vouch, in an <artifact> that is no entry of a <component>")
    assertEquals(setOf(key) to emptySet<String>(), gradle()!!.let { it.ignoresOn("inner.jar") to it.ignoresOn("old-1.jar") })
    // A key ignored for every file excuses no such entry, be it the file's own signer, another key that must not vouch
    // or a key a write run could not find: which key signed the file the entry no longer says. Both are named.
    val unlisted = "ABCDEF0123456789ABCDEF0123456789ABCDEF01"
    for (everywhere in listOf(key, second, unlisted)) {
      val both = problems(
        components = component.replace(ignored, ""),
        configuration = ignored.replace(key, everywhere),
        list = marked + "$second must-not-vouch second fixture key\n",
      )
      assertEquals(2, both.size, both.joinToString("\n"))
      assertAmong(both, "<ignored-key id=\"$everywhere\"> " + if (everywhere == unlisted) "skips that key's signatures outside" else "ignores $everywhere, which must not vouch, outside")
      assertAmong(both, lost)
      assertEquals(setOf(everywhere) to emptySet<String>(), gradle()!!.let { it.ignoresForEveryFile() to it.ignoresOn("old-1.jar") })
    }
  }

  @Test
  fun `the keyring gives each ignored key as Gradle reads the file`() {
    fun none(read: Int) = "gradle/verification-keyring.keys gives a build no key $key, which <ignored-key> entries name ($read read from the file)"
    assertOne(problems(keyring = block("current")), none(1))
    // the label Gradle's export writes above a block is not the key
    assertOne(problems(keyring = "pub    ${key.takeLast(16)}\n\n" + block("current")), none(1))
    // Text around the blocks is Gradle's to judge. Lines that begin with spaces it reads past, dashes after them included,
    // above the first block, between two and after the last.
    val notes = "  - the fixtures' keys\n  - reviewed by hand,\n    not for release\n"
    assertNone(problems(keyring = notes + "\n" + block("revoked")))
    assertNone(problems(keyring = block("current") + "\n" + notes + "\n" + block("revoked") + "\n" + notes))
    // A block whose first line is indented is none to Gradle, though this plugin's own reader takes its key.
    val indented = block("revoked").replaceFirst("-----BEGIN", "  -----BEGIN")
    assertOne(problems(keyring = block("current") + "\n" + indented), none(1))
    // A file Gradle fails on is reported as that, by Gradle's own word: here a character changed in the first block's armor.
    val lines = block("current").lines()
    val body = lines.indexOfFirst { it.isBlank() } + 1
    val flipped = lines.toMutableList().also { it[body] = (if (it[body][0] == 'A') 'B' else 'A') + it[body].drop(1) }.joinToString("\n")
    assertOne(problems(keyring = flipped + "\n" + block("revoked")), "Gradle cannot read gradle/verification-keyring.keys (")
    // and a policy that ignores no key makes no claim about the keyring, so its damage is Gradle's to report
    assertNone(problems(components = "", list = "", keyring = flipped + "\n" + block("revoked")))
  }

  @Test
  fun `where Gradle's reader cannot be asked the keyring is left unchecked, and the guard says so`() {
    val file = File(dir, "one.keys").apply { writeText(block("revoked")) }
    assertEquals(setOf(key), GradleKeyring.read(file)!!.fingerprints)
    // no such class, a class that does not load, no such method, a failure that is not the file's, and a result that
    // holds no keys of the kind expected
    assertNull(GradleKeyring.read(file, "org.gradle.security.internal.NoSuchReader"))
    assertNull(GradleKeyring.read(file, "BrokenKeyringReader"))
    assertNull(GradleKeyring.read(file, String::class.java.name))
    assertNull(GradleKeyring.read(file, FailingKeyringReader::class.java.name))
    assertNull(GradleKeyring.read(file, OddKeyringReader::class.java.name))
    // the file's own failure is the one thing reported
    assertEquals("IOException: no such armor", GradleKeyring.read(file, UnreadableKeyringReader::class.java.name)!!.failure)
    assertTrue(GradleKeyring.read(File(dir, "none.keys"))!!.failure!!.startsWith("FileNotFoundException: "))
    // An error the method ended in says nothing of whether Gradle can be asked, so it is thrown as it is from each
    // call that is made by name, where the reflection wraps it: the JVM's own failure, or an assertion that failed in
    // a reader which was found and ran. A linkage error is a Gradle that cannot be asked, in the reader and in what
    // the reader gave.
    listOf("reader", "ring", "key").forEach { at ->
      val failing = File(dir, "$at.keys").apply { writeText(at) }
      assertEquals(at, assertThrows(InternalError::class.java, { GradleKeyring.read(failing, ErringKeyringReader::class.java.name) }, at).message)
    }
    val erring = { at: String -> GradleKeyring.read(File(dir, "$at.keys").apply { writeText(at) }, ErringKeyringReader::class.java.name) }
    assertEquals("assertion", assertThrowsExactly(AssertionError::class.java) { erring("assertion") }.message)
    listOf("moved", "ring moved").forEach { at -> assertNull(erring(at), at) }

    // No reader of this plugin's own stands in: the one it has misses keys Gradle reads. So the key's block may be
    // gone and the guard has no problem to report, only that it could not look.
    val unchecked = mutableListOf<String>()
    assertNone(problems(keyring = block("current"), gradleKeyring = { null }, unchecked = unchecked))
    assertEquals(1, unchecked.size, unchecked.toString())
    assertTrue(unchecked.single().startsWith("gradle/verification-keyring.keys was not checked for the keys that <ignored-key> entries name"), unchecked.single())
    // and nothing is said where the policy ignores no key, where Gradle answers, or where the JVM fails: that
    // failure leaves the rules as it is
    assertNone(problems(components = "", list = "", gradleKeyring = { null }, unchecked = unchecked))
    assertNone(problems(gradleKeyring = { GradleKeyring.read(it) }, unchecked = unchecked))
    assertThrows(InternalError::class.java) { problems(gradleKeyring = { GradleKeyring.read(it, ErringKeyringReader::class.java.name) }, unchecked = unchecked) }
    assertEquals(1, unchecked.size, unchecked.toString())
  }

  @Test
  fun `a list line marks its key with the word alone, after the 40-digit fingerprint, and says why`() {
    val rule = "<trusted-key id=\"$key\" group=\"org.example\"/>"
    val refused = "trusted-key $key trusts group=\"org.example\", but that key must not vouch (revoked 2026-12-01, key compromised): delete the rule"
    // whatever whitespace separates the fields, whatever the case of the word, and behind a byte-order mark
    assertOne(problems(trustedKeys = rule, list = "$key\tmust-not-vouch\trevoked 2026-12-01, key compromised\n"), refused)
    assertOne(problems(trustedKeys = rule, list = "﻿${key.lowercase()} Must-Not-Vouch revoked 2026-12-01, key compromised\n"), refused)
    // the line may stay with nothing left to ignore: it keeps a write run from bringing the rule back
    assertNone(problems(components = ""))
    assertOne(problems(list = "$key must-not-vouch\n"), "gradle/verification/version-scoped-keys.txt marks $key must-not-vouch without saying why")
    assertOne(
      problems(list = marked + "${key.takeLast(16)} must-not-vouch revoked\n"),
      "gradle/verification/version-scoped-keys.txt has a line that does not begin with a key's 40-digit fingerprint (${key.takeLast(16)} must-not-vouch revoked)"
    )
    assertOne(problems(list = marked + marked.lowercase()), "gradle/verification/version-scoped-keys.txt lists $key more than once")
    // glued to a colon the word marks nothing, and the key would stay trusted at its exact version
    assertAmong(
      problems(list = "$key must-not-vouch: revoked\n"),
      "gradle/verification/version-scoped-keys.txt has \"must-not-vouch:\" after $key: the word that marks a key is must-not-vouch alone"
    )
    // unmarked, the line lists a key trusted at exact versions, which is never ignored
    assertOne(
      problems(trustedKeys = rule.replace("/>", " version=\"1\"/>"), list = "$key signer no source authenticates\n"),
      "<ignored-key id=\"$key\"> skips that key's signatures on $file"
    )
    // a mark on a key sava-build's own list names changes nothing, and that list's reason stands
    assertAmong(
      problems(
        trustedKeys = "<trusted-key id=\"$builtIn\" group=\"org.gradle.toolchains\" name=\"foojay-resolver\" version=\"1.0.0\"/>",
        list = marked + "$builtIn must-not-vouch words of this repository\n",
      ),
      "version=\"1.0.0\", but that key must not vouch (Gradle Inc. publishing key, revoked 2026-08-08 as superseded (gradle.org/keys)): delete the rule, a write run's draft of it included. A key that must not vouch"
    )
  }

  @Test
  fun `a policy file that is not XML is a problem, not an exception`() {
    problems()
    File(dir, VerificationPolicyRules.METADATA).writeText("<verification-metadata><x:note/></verification-metadata>\n")
    val found = VerificationPolicyRules.problems(dir, emptyList())
    assertEquals(1, found.size, found.toString())
    assertTrue(found.single().startsWith("gradle/verification-metadata.xml cannot be read"), found.single())
  }
}

/** Stand-ins for a Gradle whose keyring reader answers otherwise than with key rings: [GradleKeyring] reaches the method by name. */
class FailingKeyringReader {
  companion object {
    @JvmStatic
    fun loadKeyRingFile(@Suppress("UNUSED_PARAMETER") file: File): List<Any> = throw IllegalStateException("not the file's failure")
  }
}

class BrokenKeyringReader {
  companion object {
    init {
      error("this class does not load")
    }

    @JvmStatic
    fun loadKeyRingFile(@Suppress("UNUSED_PARAMETER") file: File): List<Any> = emptyList()
  }
}

class OddKeyringReader {
  companion object {
    @JvmStatic
    fun loadKeyRingFile(@Suppress("UNUSED_PARAMETER") file: File): List<Any> = listOf("no key ring")
  }
}

class UnreadableKeyringReader {
  companion object {
    @JvmStatic
    fun loadKeyRingFile(@Suppress("UNUSED_PARAMETER") file: File): List<Any> = throw IOException("no such armor")
  }
}

/** Ends in the [Error] the file's text names, at the place it names: in the reader, in a key ring it gave, or in a key of that ring. */
class ErringKeyringReader {
  companion object {
    @JvmStatic
    fun loadKeyRingFile(file: File): List<Any> = when (val at = file.readText()) {
      "reader" -> throw InternalError(at)
      "assertion" -> throw AssertionError(at)
      "moved" -> throw NoSuchMethodError(at)
      else -> listOf(ErringKeyRing(at))
    }
  }
}

class ErringKeyRing(private val at: String) {
  fun getPublicKeys(): Iterator<Any> = when (at) {
    "ring" -> throw InternalError(at)
    "ring moved" -> throw NoSuchMethodError(at)
    else -> listOf(ErringKey()).iterator()
  }
}

class ErringKey {
  fun getFingerprint(): ByteArray = throw InternalError("key")
}
