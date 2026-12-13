package software.sava.build.verification

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.nio.file.Files
import java.util.Properties
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.SAXParserFactory

/**
 * The rules a repository's dependency verification policy keeps, as [VerificationPolicyTask]
 * checks them in every consumer build and this repository's own test suite checks them against
 * its own policy; sava-build's README (Verifying sava artifacts) says why each holds.
 */
object VerificationPolicyRules {

  const val METADATA = "gradle/verification-metadata.xml"
  const val KEYRING = "gradle/verification-keyring.keys"
  const val VERSION_SCOPED_KEYS = "gradle/verification/version-scoped-keys.txt"
  const val README = "sava-build's README, Verifying sava artifacts,"
  /**
   * Written after the fingerprint on a list line, it names a key that must not vouch which
   * [MustNotVouchKeys] does not carry yet; a line without it lists a key trusted at exact versions.
   */
  const val MUST_NOT_VOUCH = "must-not-vouch"
  private val MODE_PROPERTIES = listOf("org.gradle.dependency.verification", "systemProp.org.gradle.dependency.verification")
  /**
   * How the checksum of a file whose key must not vouch is marked as reviewed. A write run writes
   * the same ignored key and checksum, under reasons of its own, for a file whose signature did
   * not verify, so the shape alone does not show that anyone looked at the bytes.
   */
  private const val REVIEWED_REASON = "Signed by a key that must not vouch"
  /** What every message about a key that must not vouch ends with: the one form such a key takes. */
  private const val MUST_NOT_VOUCH_FORM = "A key that must not vouch (expired, revoked or superseded, DSA-1024, or a retired " +
    "release manager's) is trusted for nothing: it has no trusted-key rule, its block stays in $KEYRING, and each file it signed " +
    "has an <artifact> entry holding <ignored-keys><ignored-key id=\"the key's 40-digit fingerprint\"/></ignored-keys> and the " +
    "file's one <sha256>, whose reason begins \"$REVIEWED_REASON\" ($README Adopting and updating, step 2, says which files, " +
    "where each checksum comes from, and to enter them before the rule goes). sava-build carries the list of these keys, and a " +
    "repository names one more by writing $MUST_NOT_VOUCH after its fingerprint in $VERSION_SCOPED_KEYS."
  /**
   * The one `<trust>` a policy may carry, by the owner's decision of 2026-12-11: Gradle's documented
   * exemption of sources jars, which an IDE sync asks for, from dependency verification.
   */
  private const val SOURCES_EXEMPTION = "<trust file=\".*-sources[.]jar\" regex=\"true\"/>"
  private val SOURCES_EXEMPTION_ATTRIBUTES = mapOf("file" to ".*-sources[.]jar", "regex" to "true")
  private const val ONLY_EXEMPTION = "The one exemption a policy may carry is $SOURCES_EXEMPTION, once, with no other " +
    "attribute and nothing inside, directly in the <trusted-artifacts> of <configuration>; pin anything else, or trust it by key."
  /** Gradle refuses any other value when the build starts, before this guard runs. */
  private val MODES = setOf("strict", "lenient", "off")
  /** The settings Gradle reads from an element's text, in the order its reader asks which one is open. */
  private val TEXT_SETTINGS = listOf("verify-metadata", "verify-signatures", "keyring-format")

  /** A verification mode a committed gradle.properties sets: [file] in [build], "." for the root. */
  private data class ModeSetting(val build: String, val file: File, val key: String, val value: String) {
    private val mode = value.trim().lowercase()
    val strict = mode == "strict"
    val accepted = mode in MODES
  }

  /**
   * The standalone builds of a checkout: direct child directories with a settings script of
   * their own, each relative to [root], included by the root build or not. Gradle reads only
   * the invoking build's `gradle/` directory, and a child invoked directly (`-p jmh`) is
   * verified by nothing else, so these must hold symlinks to the root policy. A child holding
   * a `.git` entry is another checkout, a clone or a worktree, not a build of this one.
   */
  fun standaloneBuilds(root: File): List<String> =
    (root.listFiles() ?: emptyArray())
      .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "build" && it.name != "buildSrc" }
      .filter { candidate -> listOf("settings.gradle.kts", "settings.gradle").any { candidate.resolve(it).isFile } }
      .filterNot { it.resolve(".git").exists() }
      .map { it.name }
      .sorted()

  /**
   * The problems with the policy under [root]: none for a policy that keeps the rules, its
   * declaration in the root gradle.properties included, none for a repository with no policy and
   * nothing of one, which the CI notice warns about, and none for a symlinked one, which is a
   * standalone build's view of its parent's policy. A keyring, a version-scoped list or the
   * declaration without the policy file is a policy deleted or never committed, not a repository
   * yet to adopt one, and a problem. [standaloneBuilds] are the builds [standaloneBuilds]
   * discovered, relative to the root.
   */
  fun problems(root: File, standaloneBuilds: List<String>): List<String> = problems(root, standaloneBuilds, { GradleKeyring.read(it) }) {}

  /**
   * [gradleKeyring] is how Gradle is asked what a keyring file gives a build, null where it cannot be asked
   * ([GradleKeyring]); [unchecked] is told what was then left unchecked, which is no problem of the policy's.
   */
  internal fun problems(
    root: File,
    standaloneBuilds: List<String>,
    gradleKeyring: (File) -> KeyringKeys?,
    unchecked: (String) -> Unit,
  ): List<String> {
    val metadata = root.resolve(METADATA)
    val metadataPath = metadata.toPath()
    if (Files.isSymbolicLink(metadataPath)) {
      // A standalone build that applies the settings plugin itself links its policy to an
      // enclosing build's; its guard follows the link and runs the rules there, where the link
      // is checked back. Any other target is a policy in disguise, and a dangling link leaves
      // Gradle verifying nothing.
      val target = runCatching { metadataPath.toRealPath() }.getOrNull()
        ?: return listOf("$METADATA is a symlink to a missing target, so Gradle verifies nothing: restore the shared policy it points at.")
      val policyRoot = target.parent?.parent
      val thisRoot = root.toPath().toRealPath()
      if (policyRoot == null || target.parent.fileName.toString() != "gradle" || target.fileName.toString() != metadata.name ||
        thisRoot.parent != policyRoot
      ) {
        return listOf("$METADATA is a symlink to $target; a standalone build links to its parent directory's $METADATA, and a repository's own policy is a plain file.")
      }
      // The parent's rules check this build back, its keyring link and its gradle.properties,
      // only when they discover it among the parent's standalone builds.
      val enclosing = policyRoot.toFile()
      val siblings = standaloneBuilds(enclosing)
      if (thisRoot.fileName.toString() !in siblings) {
        return listOf("$METADATA links to the parent directory's policy, but that build's guard never checks this one back: a standalone build is a direct child with a settings script and no .git entry of its own.")
      }
      // Named as the parent's problems: this build's own gradle.properties declares nothing,
      // and a path in a message is relative to the parent.
      return problems(enclosing, siblings, gradleKeyring, unchecked).map { "in the parent build at ../: $it" }
    }
    val keyring = root.resolve(KEYRING)
    val versionScopedKeys = root.resolve(VERSION_SCOPED_KEYS)
    val builds = listOf(".") + standaloneBuilds
    // The mode each committed gradle.properties sets, in either spelling Gradle reads. Strict in
    // the root's is the policy's declaration: Gradle's default while the file is present and
    // nothing without it, so the line changes nothing for Gradle and tells this guard a policy
    // belongs here. Any other value, in any build's, relaxes that build.
    val modes = builds.flatMap { build ->
      val file = root.resolve(build).resolve("gradle.properties").normalize()
      val properties = Properties().apply { if (file.isFile) file.reader().use { load(it) } }
      MODE_PROPERTIES.mapNotNull { key -> properties.getProperty(key)?.let { ModeSetting(build, file, key, it) } }
    }
    fun setting(it: ModeSetting) = "${it.file.relativeTo(root)} sets ${it.key}=${it.value}"
    val invalid = modes.filterNot { it.accepted }.map {
      "${setting(it)}, which is not a mode Gradle accepts (strict, lenient or off); the committed value is strict."
    }
    val relaxed = modes.filter { it.accepted && !it.strict }
    if (!metadata.isFile) {
      // No policy. With no keyring, no list, no standalone build's link and no declaration either,
      // the repository has not adopted one and the CI notice warns. Any of them without the file
      // is a policy deleted or never committed: a keyring or a link verifies nothing on its own,
      // and without the file Gradle verifies nothing whatever mode gradle.properties sets.
      val remnants = listOf(keyring, versionScopedKeys).filter { it.isFile } +
        standaloneBuilds.flatMap { build -> listOf(metadata, keyring).map { root.resolve(build).resolve("gradle").resolve(it.name) } }
          .filter { Files.isSymbolicLink(it.toPath()) || it.exists() }
      return remnants.map {
        val left = if (Files.isSymbolicLink(it.toPath())) "is a link left behind" else "is present"
        "$METADATA is missing while ${it.relativeTo(root)} $left: a policy was deleted or never committed " +
          "(a deny-by-default .gitignore needs allow-rules for all three files and the gradle/verification/ directory). " +
          "Restore it, or remove what is left of it."
      } + modes.filter { it.build == "." && it.strict }.map {
        "${setting(it)}, the declaration of a policy, but $METADATA is missing, so Gradle verifies nothing: " +
          "restore the policy, or remove the property when the repository stops verifying."
      } + relaxed.map {
        "${setting(it)}, a committed verification setting with no policy to apply it to: remove the line, or adopt a policy; " +
          "a committed gradle.properties never relaxes the mode."
      } + invalid
    }
    val problems = mutableListOf<String>()
    listOf(keyring, versionScopedKeys).filterNot { it.isFile }.forEach {
      problems += "${it.relativeTo(root)} is missing; $README describes the files the policy needs" +
        if (it == versionScopedKeys) " (comments alone, when no key is version-scoped)." else "."
    }
    if (problems.isNotEmpty()) {
      return problems
    }
    val document = runCatching {
      DocumentBuilderFactory.newInstance().run {
        isNamespaceAware = true
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        // without it the parser prints each error to standard error as well as throwing it
        newDocumentBuilder().apply { setErrorHandler(null) }.parse(metadata)
      }
    }.getOrElse { return listOf("$METADATA cannot be read as XML, so nothing in it can be checked: ${it.message}") }
    fun elements(name: String) = document.getElementsByTagNameNS("*", name).let { nodes ->
      (0 until nodes.length).map { nodes.item(it) as Element }
    }
    fun Element.attributesText() = (0 until attributes.length).map { attributes.item(it) }
      .filter { it.nodeName != "id" }
      .joinToString(" ") { "${it.nodeName}=\"${it.nodeValue}\"" }

    // Gradle reads these settings from the raw element text without trimming, a later element
    // overrides an earlier one, and a commented-out element leaves Gradle's default in force.
    // So each must be one active <configuration> child, checked on the parsed document, and
    // appear in the file only as the exact expected text, checked on the raw text with its
    // comments removed, where neither padding nor an entity can hide a value Gradle would read
    // differently, and a comment naming an element counts for nothing, as it does for Gradle.
    // A comment inside the text is another matter: Gradle takes a setting's text in the pieces
    // its parser hands over and keeps the last, so "tr<!-- -->ue" reads as false while the text
    // with its comments removed reads true. The element therefore holds text and nothing else.
    val raw = runCatching { metadata.readText() }
      .getOrElse { return listOf("$METADATA cannot be read, so nothing in it can be checked: ${it.message}") }
      .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
    // What Gradle ends up with for the four settings. Its reader is a
    // SAX handler with namespaces off that takes the text in the pieces the parser hands over
    // and keeps the last, so the same is done here with the same parser: no reading of the
    // file's text or of its tree can stand in for that where a comment, a character reference
    // or a CDATA section splits the text, or where another part of the file holds the words.
    val read = mutableMapOf<String, String>()
    val reading = runCatching {
      SAXParserFactory.newDefaultInstance().apply {
        setFeature("http://xml.org/sax/features/namespaces", false)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
      }.newSAXParser().parse(metadata, object : DefaultHandler() {
        private val open = mutableSetOf<String>()
        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
          if (qName in TEXT_SETTINGS) open += qName
          // the one setting Gradle reads from an attribute, when the element carries it
          if (qName == "key-servers") attributes?.getValue("enabled")?.let { read[qName] = it.toBoolean().toString() }
        }
        override fun endElement(uri: String?, localName: String?, qName: String) {
          open -= qName
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
          // in the order Gradle's reader asks: one setting's text is never taken for another's
          val setting = TEXT_SETTINGS.firstOrNull { it in open } ?: return
          val text = String(ch, start, length)
          read[setting] = if (setting == "keyring-format") text else text.toBoolean().toString()
        }
      })
    }
    if (reading.isFailure) {
      return listOf("$METADATA cannot be read as Gradle reads it, so nothing in it can be checked: ${reading.exceptionOrNull()?.message}")
    }
    fun requireExactly(element: String, exact: String, why: String) {
      // Gradle matches an element by its name as written, so one under a prefix is nothing to it.
      val named = elements(element)
      val active = named.singleOrNull()?.takeIf { it.nodeName == element && (it.parentNode as? Element)?.nodeName == "configuration" }
      val whole = active != null && (0 until active.childNodes.length).all { active.childNodes.item(it).nodeType == Node.TEXT_NODE }
      val tags = Regex("<$element[\\s/>]").findAll(raw).toList()
      val expected = if (element == "key-servers") "false" else exact.substringAfter('>').substringBefore('<')
      val asGradleReadsIt = read[element] == expected
      if (!whole || !asGradleReadsIt || tags.size != 1 || !raw.startsWith(exact, tags[0].range.first)) {
        problems += "$exact must appear once, as an active <configuration> setting written exactly so: $why"
      }
    }
    requireExactly("verify-metadata", "<verify-metadata>true</verify-metadata>", "otherwise POM and module metadata go unverified.")
    requireExactly("verify-signatures", "<verify-signatures>true</verify-signatures>",
      "a checksum alone cannot tell a publisher's artifact from a substitute.")
    requireExactly("keyring-format", "<keyring-format>armored</keyring-format>", "the reviewed keyring is $KEYRING.")
    requireExactly("key-servers", "<key-servers enabled=\"false\"/>", "keys come from the committed keyring, never from a key server.")
    // Gradle reads an entry wherever a <trusted-artifacts> is open, by the names its element and
    // attributes are written with, and its regex flag in any case. So the exemption is held to one
    // shape here: the element's qualified name, its place, and every attribute by qualified name
    // and decoded value.
    fun Element.written() = (0 until attributes.length).map { attributes.item(it) }
      .joinToString("", "<$nodeName", if (hasChildNodes()) ">...</$nodeName>" else "/>") { " ${it.nodeName}=\"${it.nodeValue}\"" }
    val (exemptions, others) = elements("trust").partition { trust ->
      val container = trust.parentNode as? Element
      val configuration = container?.parentNode as? Element
      trust.nodeName == "trust" && !trust.hasChildNodes() &&
        (0 until trust.attributes.length).map { trust.attributes.item(it) }.associate { it.nodeName to it.nodeValue } == SOURCES_EXEMPTION_ATTRIBUTES &&
        container?.nodeName == "trusted-artifacts" && configuration?.nodeName == "configuration" &&
        configuration.parentNode === document.documentElement && document.documentElement.nodeName == "verification-metadata"
    }
    others.forEach { trust ->
      val path = generateSequence(trust.parentNode) { it.parentNode }.filterIsInstance<Element>().map { it.nodeName }.toList().asReversed()
      problems += "${trust.written()} in ${path.joinToString("/")} exempts what it matches from dependency verification. $ONLY_EXEMPTION"
    }
    if (exemptions.size > 1) {
      problems += "$SOURCES_EXEMPTION appears ${exemptions.size} times. $ONLY_EXEMPTION"
    }
    // A regeneration run with -PsavaBuildLocalRepo pins the unsigned local test publication.
    // (Key ids need no rule: Gradle refuses to read a trusted-key id shorter than 160 bits.)
    elements("component").filter { it.getAttribute("version") == "0.0.0-test" }.forEach {
      problems += "component ${it.getAttribute("group")}:${it.getAttribute("name")}:0.0.0-test pins the unsigned local test publication, " +
        "which a regeneration run with -PsavaBuildLocalRepo writes: remove it, and regenerate without the property."
    }
    listOf("md5", "sha1").forEach { digest ->
      elements(digest).forEach { element ->
        val artifact = element.parentNode as? Element
        val component = artifact?.parentNode as? Element
        problems += "<$digest> on ${component?.getAttribute("group")}:${component?.getAttribute("name")}:${component?.getAttribute("version")} " +
          "${artifact?.getAttribute("name")} pins a digest with known collisions; a file is pinned by <sha256> only."
      }
    }

    // Gradle compares key ids without regard to case, and reads regex like Boolean.parseBoolean.
    // A line names a key by its 40-digit fingerprint: a shorter id, or one behind a byte-order
    // mark, names no key a rule is written for, so the line would restrict nothing.
    val fingerprint = Regex("[0-9A-Fa-f]{40}")
    val listText = runCatching { versionScopedKeys.readText() }
      .getOrElse { return problems + "$VERSION_SCOPED_KEYS cannot be read, so no key can be held to it: ${it.message}" }
    val (lines, malformed) = listText.removePrefix("\uFEFF").lines().map(String::trim)
      .filter { it.isNotEmpty() && !it.startsWith("#") }
      .map { it.split(Regex("\\s+"), limit = 3) }
      .partition { fingerprint.matches(it[0]) }
    malformed.forEach {
      problems += "$VERSION_SCOPED_KEYS has a line that does not begin with a key's 40-digit fingerprint (${it.joinToString(" ")}): " +
        "write the full fingerprint, the id a rule and an ignored key are written with."
    }
    lines.groupBy { it[0].uppercase() }.filterValues { it.size > 1 }.keys.forEach {
      problems += "$VERSION_SCOPED_KEYS lists $it more than once: keep one line, so that one reason and one kind stand."
    }
    class Listed(val mustNotVouch: Boolean, val reason: String)
    val listed = lines.associate { fields ->
      val marked = fields.getOrNull(1).equals(MUST_NOT_VOUCH, ignoreCase = true)
      fields[0].uppercase() to Listed(marked, fields.drop(if (marked) 2 else 1).joinToString(" ").trim())
    }
    listed.filterValues { it.mustNotVouch && it.reason.isEmpty() }.keys.forEach {
      problems += "$VERSION_SCOPED_KEYS marks $it $MUST_NOT_VOUCH without saying why: write the reason after the word " +
        "(expired, revoked or superseded and when, DSA-1024, a retired release manager's)."
    }
    lines.filter { fields -> fields.getOrNull(1).orEmpty().let { it.startsWith(MUST_NOT_VOUCH, ignoreCase = true) && it.length != MUST_NOT_VOUCH.length } }
      .forEach {
        problems += "$VERSION_SCOPED_KEYS has \"${it[1]}\" after ${it[0].uppercase()}: the word that marks a key is $MUST_NOT_VOUCH alone, " +
          "set off by a space, and anything else leaves the line listing a key trusted at exact versions."
      }
    // The keys that must not vouch: sava-build's own list, which no edit to a repository's files
    // can shorten, and the lines a repository marks.
    val mustNotVouch = listed.filterValues { it.mustNotVouch }.mapValues { it.value.reason } + MustNotVouchKeys.reasons
    fun Element.module() = "${getAttribute("group")}:${getAttribute("name")}:${getAttribute("version")}"

    elements("pgp").forEach { pgp ->
      val component = pgp.parentNode?.parentNode as? Element
      val id = pgp.getAttribute("value").uppercase()
      problems += "<pgp value=\"${pgp.getAttribute("value")}\"> trusts a key for ${component?.module() ?: "one file"} only. " +
        if (id in mustNotVouch) {
          "That key must not vouch (${mustNotVouch.getValue(id)}): delete the entry, a write run's draft of it included. $MUST_NOT_VOUCH_FORM"
        } else {
          "A key that no source authenticates belongs in an exact-version rule for a key listed in $VERSION_SCOPED_KEYS with the " +
            "reason, and when a trim once dropped that rule, restore the rule, the line and the keyring block from git history, " +
            "not from a write run. Any other key gets a trusted-key scoped to the publisher's group or module once the publisher " +
            "confirms it or gradle/gradle's policy trusts it within the same group, the latter named in the list's header as " +
            "trusted on that. $MUST_NOT_VOUCH_FORM"
        }
    }

    // An ignored key's signature is never checked, so its file is admitted by the checksum
    // alone. That is the form for a key that must not vouch and for nothing else: a write run
    // also writes an ignored key, by its 16-digit id, for a key it could not find. Gradle reads
    // this file by element names alone: an entry is whatever <artifact> is open, any <sha256>
    // seen while it is open is one accepted value, an <also-trust> after it is one more,
    // a second entry for the same file adds its values to the first, and an <ignored-key> met
    // while no <artifact> is open is ignored for every file. So the form is held to its exact
    // shape, in elements named as Gradle matches them, where the guard and Gradle cannot read
    // it differently.
    val ignoring = mutableSetOf<String>()
    val artifacts = elements("artifact")
    val reviewed = mutableMapOf<Element, Boolean>()
    fun Element.named(name: String) = nodeName == name
    fun Element.childElements() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    fun Element.descendants() = getElementsByTagNameNS("*", "*").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
    // the component Gradle has open when it meets an element: the nearest one named so, prefix and all
    fun Element.openComponent() = generateSequence(parentNode) { it.parentNode }.filterIsInstance<Element>().firstOrNull { it.named("component") }
    elements("ignored-key").forEach { ignored ->
      val written = ignored.getAttribute("id")
      val id = written.uppercase()
      val key = mustNotVouch.keys.firstOrNull { (fingerprint.matches(written) && it == id) || (Regex("[0-9A-Fa-f]{16}").matches(written) && it.endsWith(id)) }
      val wrapper = ignored.parentNode as? Element
      val artifact = wrapper?.parentNode as? Element
      val component = artifact?.parentNode as? Element
      val container = component?.parentNode as? Element
      val entry = ignored.named("ignored-key") && wrapper != null && wrapper.named("ignored-keys") &&
        artifact != null && artifact.named("artifact") && component != null && component.named("component") &&
        container != null && container.named("components") && container.parentNode === document.documentElement &&
        document.documentElement.named("verification-metadata")
      // Gradle ignores a key for every file when no <artifact> is open where it meets it.
      val everyFile = generateSequence(ignored.parentNode) { it.parentNode }.filterIsInstance<Element>().none { it.named("artifact") }
      val where = when {
        entry -> "on ${component!!.module()} ${artifact!!.getAttribute("name")}"
        everyFile -> "outside an <artifact> entry, so for every file"
        else -> "in an <artifact> that is no entry of a <component>"
      }
      when {
        key == null ->
          problems += "<ignored-key id=\"$written\"> skips that key's signatures $where; a write run writes it for a " +
            "key it cannot find. Authenticate the key and add it to $KEYRING instead. Only a key that must not vouch is ignored, on " +
            "each file it signed, by its 40-digit fingerprint. $MUST_NOT_VOUCH_FORM"
        !entry ->
          problems += "<ignored-key id=\"$written\"> ignores $key, which must not vouch, $where: write it in the " +
            "<artifact> entry of each file the key signed, beside that file's <sha256>. $MUST_NOT_VOUCH_FORM"
        id != key ->
          problems += "<ignored-key id=\"$written\"> $where names $key by its last 16 digits: write the fingerprint, " +
            "which names one key and is what Gradle matches through the keyring block this policy keeps."
        reviewed.getOrPut(artifact!!) {
          val file = "${component!!.module()} ${artifact.getAttribute("name")}"
          val wrappers = artifact.childElements().filter { it.named("ignored-keys") }
          val checksums = artifact.childElements().filter { it.named("sha256") }
          // Under the entry there is the one wrapper with its keys and the one checksum, each a
          // leaf: Gradle takes a checksum, an alternative or another entry from any depth, and
          // an <artifact> met inside the entry closes it, which turns later keys into global ones.
          val stray = artifact.descendants().filterNot { element ->
            val parent = element.parentNode
            (element.named("ignored-keys") && parent === artifact) ||
              (element.named("ignored-key") && parent is Element && parent.named("ignored-keys") && parent.parentNode === artifact) ||
              (element.named("sha256") && parent === artifact)
          }.map { "<${it.nodeName}>" } + (if (wrappers.size > 1) listOf("a second <ignored-keys>") else emptyList())
          val missing = listOf("group", "name", "version").filterNot(component::hasAttribute).map { "the component's $it" } +
            (if (artifact.hasAttribute("name")) emptyList() else listOf("the artifact's name"))
          val entries = artifacts.count { candidate ->
            candidate.named("artifact") && candidate.getAttribute("name") == artifact.getAttribute("name") &&
              candidate.openComponent()?.module() == component.module()
          }
          val problem = when {
            missing.isNotEmpty() ->
              "the entry of $file, whose key must not vouch, lacks ${missing.joinToString(" and ")}, which Gradle requires."
            stray.isNotEmpty() ->
              "the entry of $file, whose key must not vouch, holds ${stray.distinct().joinToString(", ")}: it holds one <ignored-keys> " +
                "with its keys and one <sha256>, each directly in the entry and with nothing inside, since Gradle admits the file " +
                "under any <sha256> value it meets while the entry is open."
            checksums.size != 1 || !Regex("[0-9a-f]{64}").matches(checksums[0].getAttribute("value")) ->
              "<ignored-key id=\"$id\"> skips that key's signature on $file, which needs one <sha256> of 64 lower-case hex " +
                "digits: the checksum is all that admits a file whose key must not vouch."
            !checksums[0].getAttribute("reason").startsWith(REVIEWED_REASON) ->
              "the <sha256> of $file, whose key must not vouch, has the reason \"${checksums[0].getAttribute("reason")}\": a " +
                "reviewed entry's reason begins \"$REVIEWED_REASON\". A write run writes this shape itself for a file whose signature " +
                "did not verify, so check where the bytes came from before the reason is written."
            entries != 1 ->
              "$file has $entries <artifact> entries; a file whose key must not vouch has one, so that one checksum admits it."
            else -> null
          }
          problem?.let { problems += it }
          problem == null
        } -> ignoring += id
      }
    }
    // An entry that kept its reviewed checksum and lost its ignored key is, as a rule, a file
    // Gradle refuses, as signed by a key the policy does not trust. (An entry whose ignored keys
    // were each found wanting is
    // reported above.) The entry is the one Gradle has open when it meets the checksum, in
    // elements named as Gradle matches them, and it ignores a key when its own <ignored-keys>
    // holds one. Which key signed the file the entry no longer says, so a key ignored for every
    // file excuses none of them; and since Gradle does admit that one key's own files
    // meanwhile, the message states the rule and predicts nothing.
    elements("sha256").filter { it.named("sha256") && it.getAttribute("reason").startsWith(REVIEWED_REASON) }.mapNotNull { checksum ->
      generateSequence(checksum.parentNode) { it.parentNode }.filterIsInstance<Element>().firstOrNull { it.named("artifact") }
    }.distinct().forEach { artifact ->
      val ignores = artifact.childElements().filter { it.named("ignored-keys") }.any { wrapper -> wrapper.childElements().any { it.named("ignored-key") } }
      if (artifact in reviewed || ignores) return@forEach
      val file = listOfNotNull(artifact.openComponent()?.module(), artifact.getAttribute("name")).joinToString(" ")
      problems += "the <sha256> of $file has the reason \"$REVIEWED_REASON\" but its entry ignores no key: Gradle admits a " +
        "file that a key with no rule signed only where the key is ignored, which this policy allows in the file's own entry " +
        "and nowhere else. Restore the <ignored-keys> with the key's 40-digit fingerprint. $MUST_NOT_VOUCH_FORM"
    }
    // Which keys the keyring gives a build is Gradle's to say ([GradleKeyring]); a label line that
    // its export wrote above a block says nothing once the block is cut.
    if (ignoring.isNotEmpty()) {
      val keys = gradleKeyring(keyring)
      if (keys == null) {
        unchecked(
          "$KEYRING was not checked for the keys that <ignored-key> entries name: this Gradle did not let sava-build ask its " +
            "keyring reader (${GradleKeyring.READER}.loadKeyRingFile), and nothing else is taken for Gradle's reading of the " +
            "file. A build from an empty Gradle home shows whether Gradle finds each key."
        )
      } else if (keys.failure != null) {
        problems += "Gradle cannot read $KEYRING (${keys.failure}), so a build that starts from an empty Gradle home fails on it. " +
          "Restore what the file held from git history."
      } else {
        (ignoring - keys.fingerprints).forEach { id ->
          problems += "$KEYRING gives a build no key $id, which <ignored-key> entries name (${keys.read} read from the file): Gradle " +
            "matches that fingerprint only through the keyring, and takes no key from a block it cannot read. Restore the key's " +
            "block from git history; a block that only ignored keys name stays through a trim."
        }
      }
    }

    // A trusted-key's own attributes are a scope too, even when it also has <trusting> children.
    val coordinates = listOf("group", "name", "version", "file", "regex")
    val scopes = elements("trusted-key").flatMap { key ->
      val id = key.getAttribute("id").uppercase()
      val trusting = key.getElementsByTagNameNS("*", "trusting")
      val own = if (trusting.length == 0 || coordinates.any(key::hasAttribute)) listOf(id to key) else emptyList()
      own + (0 until trusting.length).map { id to trusting.item(it) as Element }
    }
    // The one regex shape allowed is the one Gradle writes: a literal group and its subgroups,
    // the group of at least two segments, since one would trust a whole top-level namespace.
    val groupAndSubgroups = Regex("""\^[A-Za-z0-9_-]+(\[\.\][A-Za-z0-9_-]+)+\(\$\|\(\[\.\]\.\*\)\)""")
    scopes.forEach { (id, scope) ->
      val version = scope.getAttribute("version")
      val regex = scope.getAttribute("regex").toBoolean()
      when {
        id in mustNotVouch ->
          problems += "trusted-key $id trusts ${scope.attributesText().ifEmpty { "nothing it names" }}, but that key must not vouch " +
            "(${mustNotVouch.getValue(id)}): delete the rule, a write run's draft of it included" +
            (if (listed[id]?.mustNotVouch == false) ", and its line in $VERSION_SCOPED_KEYS, since sava-build's own list names the key" else "") +
            ". $MUST_NOT_VOUCH_FORM"
        scope.getAttribute("group").isEmpty() ->
          problems += "trusted-key $id has a rule without a group${scope.attributesText().let { if (it.isEmpty()) "" else " ($it)" }}: " +
            "Gradle trusts a key for nothing without a group, name, version or file, and this policy wants a group. " +
            "Scope it to the publisher's group or module."
        regex && (!groupAndSubgroups.matches(scope.getAttribute("group")) || listOf("name", "version", "file").any(scope::hasAttribute)) ->
          problems += "trusted-key $id has a regex rule (${scope.attributesText()}) other than a literal group and its subgroups, " +
            "such as group=\"^com[.]example($|([.].*))\": write it without a regex, or in that form."
        scope.hasAttribute("file") ->
          problems += "trusted-key $id trusts ${scope.attributesText()} by file name; trust whole modules, and pin single files with a component entry."
        id in listed && (version.isEmpty() || regex) ->
          problems += "trusted-key $id trusts ${scope.attributesText()} beyond exact versions, but $VERSION_SCOPED_KEYS " +
            "lists it (${listed.getValue(id).reason}). Pin the exact version(s) it signed, without a regex."
        id !in listed && version.isNotEmpty() ->
          problems += "trusted-key $id trusts ${scope.attributesText()} only at that version. Publisher keys stay version-free " +
            "so a bump signed by the same key needs no edit. A key that no source authenticates stays at exact versions: list it in " +
            "$VERSION_SCOPED_KEYS with the reason, and when a trim once dropped that line, restore the line, the rule and the " +
            "keyring block from git history, not from a write run. Any other key loses its version once the publisher confirms it " +
            "or gradle/gradle's policy trusts it within the same group, the latter named in the list's header as trusted on that. " +
            MUST_NOT_VOUCH_FORM
      }
    }
    // A line for a key that must not vouch may stay with nothing left to ignore: it keeps a later
    // write run from bringing the key back as a rule.
    (listed.filterValues { !it.mustNotVouch }.keys - scopes.map { it.first }.toSet()).forEach {
      problems += "$VERSION_SCOPED_KEYS lists $it, which no trusted-key uses any more: remove the line" +
        (if (it in MustNotVouchKeys.reasons) ", since sava-build's own list names it as a key that must not vouch." else ".")
    }

    // The declaration; a root value that is not strict is reported as such below.
    if (modes.none { it.build == "." }) {
      problems += "gradle.properties does not set org.gradle.dependency.verification=strict, the policy's declaration: add the line, " +
        "which changes nothing for Gradle (strict is its default while $METADATA is present, and it verifies nothing without it) " +
        "and makes this guard fail check should the file go missing."
    }
    problems += relaxed.map {
      "${setting(it)}; verification stays strict for every committed build. " +
        "Only a -PsavaBuildLocalRepo run, or one that includes a sibling repository the policy refuses, " +
        "passes --dependency-verification lenient, on its own command line."
    }
    problems += invalid

    standaloneBuilds.forEach { build ->
      listOf(metadata, keyring).forEach { shared ->
        val copy = root.resolve(build).resolve("gradle").resolve(shared.name)
        val path = copy.toPath()
        // a relative link, which a clone at another path keeps; an absolute one dangles there
        val link = if (Files.isSymbolicLink(path)) Files.readSymbolicLink(path) else null
        if (link == null || link.isAbsolute || !Files.exists(path) || path.toRealPath() != shared.toPath().toRealPath()) {
          problems += "${copy.relativeTo(root)} must be a relative symlink to ${shared.relativeTo(copy.parentFile)}, so the standalone build " +
            "$build enforces the one policy. Merge anything written into it into ${shared.relativeTo(root)}, then re-create the link."
        }
      }
    }

    return problems
  }
}
