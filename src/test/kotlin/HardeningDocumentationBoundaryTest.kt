import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("guides")
class HardeningDocumentationBoundaryTest {

  private val readme = savaBuildRootFile("README.md").readText()
  private val hardening = savaBuildRootFile("HARDENING.md").readText()

  @Test
  fun `selective prune is whole-key capacity retirement without weaker evidence or retagging`() {
    val compact = hardening.replace(Regex("\\s+"), " ")
    listOf(
        "-PpruneBaselineKeys=<file>",
        "Selecting a key selects **all** baseline rows at that key",
        "omit the whole key if the repository must retain any of its capacity",
        "preserved byte-for-byte; this mode performs no incidental retag",
        "**complete** candidate multiset must still match, including unselected candidates",
        "Failure leaves baseline and provenance unchanged",
        "./gradlew :module:qualityGate -PnoMutationHistory -PpruneBaselineKeys.ws=.pitest-history/ws-prune.keys",
        "continue one sequence and satisfy the same writer",
    ).forEach { assertTrue(compact.contains(it), it) }
  }

  @Test
  fun `release mechanics live in the sava-build README only`() {
    assertTrue(readme.contains("Releasing is Release Please plus the ordinary check"))
    assertTrue(readme.contains("optional diagnostic, not a tag or publication prerequisite"))
    assertFalse(readme.contains("tools/local-fuzz.sh --release --seconds"))
    assertFalse(hardening.contains("tools/local-fuzz.sh --release --seconds"))
    // The owner-attestation ceremony was removed deliberately (agents act as the owner,
    // so authorization-shaped gates gated nothing); provenance is GitHub's native
    // actions/attest at publish time. Nothing may reintroduce the ceremony by pointer.
    assertFalse(readme.contains("release-attestation"))
    assertFalse(hardening.contains("release-attestations/"))
    assertTrue(
      hardening.contains("README.md#local-adoption-and-releasing"),
      "portable policy must point release owners to the one operational contract",
    )
  }

  @Test
  fun `installed plugin owns mechanics and consumer docs own local evidence`() {
    assertTrue(
      hardening.contains("run `./gradlew :module:hardeningHelp` against the version") &&
          hardening.contains("`./gradlew :hardeningHelp` when the root project owns the plugin"),
    )
    assertTrue(
      hardening.contains("Consumer notes and `config/pitest/README.md` should") &&
          hardening.contains("Point to") &&
          hardening.contains("`hardeningHelp` when a detailed copy") &&
          hardening.contains("writing guidance, not a semantic property") &&
          hardening.contains("nothing checks that copy") &&
          hardening.replace(Regex("\\s+"), " ").contains("Nothing checks the copy") &&
          hardening.contains("./gradlew :module:hardeningAgentTemplate") &&
          hardening.contains("unqualified task name can select every hardening project"),
      "the agent block must be an unchecked copy that keeps local notes outside it",
    )
    assertFalse(hardening.contains("agentsTemplateInSync"), "the sync gate is gone")
    assertFalse(hardening.contains("hardeningAgentTemplateDiff"), "the diff task is gone")
    assertFalse(hardening.contains("hardening-template sha256:"), "no digest marker remains")
    val featureRow = readme.lineSequence()
      .single { it.startsWith("| `software.sava.build.feature.hardening`") }
    assertTrue(
      featureRow.contains("./gradlew :module:hardeningHelp") &&
          featureRow.contains("./gradlew :hardeningHelp"),
    )
    assertFalse(featureRow.contains("-PupdateMutationBaseline"))
    assertFalse(featureRow.contains("configuration cache"))
  }

  @Test
  fun `template upgrade prose routes to installed project-qualified task authority`() {
    val compactReadme = readme.replace(Regex("\\s+"), " ")
    assertTrue(
      compactReadme.contains("Treat the installed plugin as the task authority") &&
          compactReadme.contains("./gradlew :module:hardeningHelp") &&
          compactReadme.contains("re-copy the block printed by its project-qualified `hardeningAgentTemplate`") &&
          compactReadme.contains("Nothing gates `check` on that copy") &&
          compactReadme.contains("one chosen owner reports the installed version's guidance"),
      "template upgrades must defer to one installed, project-qualified task surface",
    )
    assertFalse(readme.contains("agentsTemplateInSync"))
    assertFalse(readme.contains("hardeningAgentTemplateDiff"))
    assertFalse(readme.contains("Recomputed per-tag"))
  }

  @Test
  fun `new acceptance prose prefers stable source locators without gating old prose`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains(
        "New or edited `config/pitest/README.md` arguments should name the class, method, and semantic branch instead of copying source line numbers"
      ) && compactHardening.contains(
        "This applies to acceptance and timeout arguments, retired-incident prose, tables, and inline or fenced coordinate rosters"
      ) && compactHardening.contains(
        "A roster is narrative evidence, not protected membership"
      ) && compactHardening.contains(
        "retain line-less class/method/mutator evidence and meaningful multiplicity as `xN` " +
            "(typographic `×N` is equivalent)"
      ) && compactHardening.contains(
        "The current PIT report and the row's `# line` tag are the sole transient"
      ) && compactHardening.contains(
        "Existing prose is not a plugin-upgrade gate"
      ),
      "new README arguments should avoid a second source-line index without gating old prose",
    )
  }

  @Test
  fun `rebase provenance does not claim every retained row came from the current toolchain`() {
    val compactHardening = hardening.lineSequence()
      .joinToString(" ") { it.removePrefix("> ") }
      .replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains(
        "provenance binds Rebase's fresh current observation and transition, not a claim " +
            "that every preserved row was generated by that toolchain"
      ),
      "safe-superset provenance must not be presented as per-row generation evidence",
    )
  }

  @Test
  fun `the mutation suites gate a release and a plugin upgrade but no other push and a kept report is keyed to compiled code`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains("Unless it is a plugin upgrade's (two rows down), a push owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and a suite that is already red does not hold it") &&
          compactHardening.contains("what a range owes is paid at the next gate") &&
          compactHardening.contains("A release owes every suite's, through `hardeningCertify`") &&
          compactHardening.contains("owes every hardened project's suites once, on the range's final content, before the bump is pushed") &&
          compactHardening.contains("A suite the upgrade's run finds red is fixed before the bump is pushed, whichever change left it red") &&
          compactHardening.contains("| every `pitest<Suite>` of every hardened project, once, with `-PnoMutationHistory` |") &&
          compactHardening.contains("When the affected suites are unclear, run `./gradlew qualityGate -PnoMutationHistory` from the Gradle root") &&
          compactHardening.contains("That run is made with `-PnoMutationHistory`: an assisted run can reuse statuses it did not observe, so its pass does not show that every status was observed under the new plugin") &&
          compactHardening.contains("A build-file hunk whose only effect on a consumer is to add or move a version constraint that the published module carries touches neither in a repository whose mutation runs do not resolve the constrained module") &&
          compactHardening.contains("it skips the ratchet, so its listing also holds the mutants the record already accepts, marked by key, and it supports no record decision") &&
          compactHardening.contains("marks each row by whether the suite's record (`config/pitest/<suite>-accepted.csv`) accepts its key. A key carries no line, so a mark settles nothing about a mutant on a line just written or fixed") &&
          compactHardening.contains("where the listing holds a key more times than the record does it says how many of them are not in the record and cannot say which: compare the lines the row names with that key's `# line` tags in the record") &&
          compactHardening.contains("the plugin's summary line (`N/M detected`) counts it") &&
          compactHardening.contains("No other push owes a mutation run, a `qualityGate` or a record update, or waits on a suite that is already red") &&
          compactHardening.contains("No suite is owed per commit, per amend or per review round") &&
          compactHardening.contains("It is expected after writing or rewriting logic whose wrong answer is silent, and after a bug fix. A wrong answer is silent when") &&
          compactHardening.contains("The run therefore cannot show that the new test pins the fix; the regression test that failed against the unfixed code shows that") &&
          compactHardening.contains("A wrong answer is silent when it is a wrong value or a wrong decision that raises nothing") &&
          compactHardening.contains("After a bug fix read the unkilled mutants the run lists on the fixed lines: each is a change that none of that suite's tests caught in that run, and a test the suite does not select was never asked") &&
          compactHardening.contains("For a killed mutant PIT's report names only the first test that caught it in that run") &&
          compactHardening.contains("| Before a release. Only `hardeningCertify` may be left until after the release") &&
          compactHardening.contains("`hardeningCertify` on every module, run locally; `verificationKeyStatus` from the root") &&
          compactHardening.contains("Elsewhere it is optional. No push waits for the run. A mutant it listed on a line the change wrote or fixed is answered in that change: killed, refactored away, or named to the reviewer with the reason it stays.") &&
          compactHardening.contains("Name each new acceptance reason, and the rows it covers, to the change's reviewer") &&
          compactHardening.contains("No test caught the mutant, so passing tests do not show that the behaviour stayed the same. Name to the change's reviewer what could now behave differently, and how you checked.") &&
          compactHardening.contains("Both gates are local runs, and no workflow runs a mutation suite, to gate or only to report: CI on a push stays on `check`") &&
          compactHardening.contains("the release waits for the gate to pass, a suite it finds red being fixed first, unless the repository's notes say that only its owner consumes what it releases") &&
          compactHardening.contains("There the owner decides at each release whether it waits, and a failure the gate finds after the release is fixed in a patch release") &&
          compactHardening.contains("Notes that say nothing leave the release waiting") &&
          compactHardening.contains("The evidence is keyed to the compiled code and to every other input PIT is given; when Java source text is the only one that moved and every class came out byte-identical, no run is owed") &&
          compactHardening.contains("The dedicated fork options (heap sizes, assertions, debugging, the bootstrap classpath) reach the master alone") &&
          compactHardening.contains("a kept report proves the range owes that suite nothing, a refusal proves nothing by itself") &&
          compactHardening.contains("a comment that moves a code line is a changed class it cannot keep, though the edit owes no suite") &&
          compactHardening.contains("the refusal names the field, or the kind of input, that moved") &&
          compactHardening.contains("a test that opens a Java source file by path reads text no field binds once the classes match") &&
          compactHardening.contains("A suite that runs ArcMutate keeps the source-text rule") &&
          compactHardening.contains("Writers, mode snapshots, convergence and certification never stand on a kept report") &&
          compactHardening.contains("A tag is part of its row") &&
          compactHardening.contains("(casebook: the gate that ran on every amend)") &&
          compactHardening.contains("Verification is tiered by cost and by stage"),
      "the two gates and the kept-report rule must be stated with their limits",
    )
    val template = hardening.substringAfter("## Agent instructions template")
      .lineSequence().filter { it.startsWith(">") }.joinToString(" ") { it.removePrefix("> ").trim() }
    assertTrue(
      template.contains("a push needs `check`. Unless it bumps sava-build (next bullet) it owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and an already-red suite does not hold it") &&
          template.contains("No suite is owed per commit, amend or review round") &&
          template.contains("No CI workflow runs a mutation suite, even to report. The suites are a gate twice, both local") &&
          template.contains("which must pass first unless this repo's notes say only its owner consumes its releases; the owner may then release first, and a failure gets a patch release") &&
          template.contains("every `pitest<Suite>` once with `-PnoMutationHistory` before the push of a sava-build bump, unless the reachability rule in sava-build's HARDENING.md (Lifecycle) says the bump owes none; a suite that run finds red is fixed before the push, whichever change left it red") &&
          template.contains("A change a gate forced goes back through review as a delta and owes the gate again for the suites it can reach") &&
          template.contains("shows what that suite's tests miss in the code just written or fixed") &&
          template.contains("accept it with a written reason in `config/pitest/README.md` and a family label on the row. Name each new reason, and the rows it covers, to the reviewer.") &&
          template.contains("No test caught the mutant, so after a refactor also name what could behave differently and how you checked.") &&
          template.contains("A record change needs an unscoped `-PnoMutationHistory` run") &&
          template.contains("locates sava-build's HARDENING.md, which argues every rule above and lists what a release owes") &&
          template.contains("It is expected after writing or rewriting logic whose wrong answer is silent, and after a bug fix; elsewhere it is optional. No push waits for it, but a mutant it listed on a line the change wrote or fixed is answered in that change: killed, refactored away, or named to the reviewer with the reason it stays.") &&
          template.contains("it keeps its report while only recompiled Java sources changed") &&
          template.contains("proves that suite is owed nothing") &&
          template.contains("`# line` tags are review metadata that belong to their row"),
      "the agent template must carry the gate rule:\n$template",
    )
    val casebook = savaBuildRootFile("HARDENING_CASEBOOK.md").readText()
    assertTrue(
      casebook.contains("## The gate that ran on every amend") &&
          casebook.contains("*no mutation suite is owed per commit, amend or review round*"),
      "the cited casebook entry must exist and state the rule as the guide does",
    )
  }

  @Test
  fun `certification retry policy is project-atomic`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains("A later clean, history-free, full unscoped run") &&
          compactHardening.contains("sufficient closure for a non-recurring invalid execution") &&
          compactHardening.contains("creates no accepted-baseline, timeout-set, provenance, or mutation-record debt") &&
          compactHardening.contains("all suites in that project intentionally re-run") &&
          compactHardening.contains("Receipts from other projects are independent"),
      "invalid-outcome closure and project-atomic certification retry must be explicit",
    )
  }

  @Test
  fun `running markers distinguish active ownership from retained refusal records`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains(
        "Receipt-level `.running` files are structured state records"
      ) && compactHardening.contains(
        "`session` (or fuzz bootstrap state `starting`) records that an invocation established ownership"
      ) && compactHardening.contains(
        "it can be live or interrupted and is not a process-liveness probe"
      ) && compactHardening.contains(
        "`refused` denotes a terminal refusal"
      ) && compactHardening.contains(
        "does not mean a process is still running or was abandoned"
      ) && compactHardening.contains(
        "This empty report-directory marker is distinct from the structured receipt-level"
      ),
      "receipt refusal records must not look like abandoned active processes",
    )
  }

  @Test
  fun `aggregate adoption guidance authorizes reviewed transitions before certification retry`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    val compactReadme = readme.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains(
        "Before scheduling any child PIT task, its root-level, read-only transition preflight"
      ) && compactHardening.contains(
        "reports all affected project/suite pairs together"
      ) && compactHardening.contains(
        "toolchain upgrade making this preflight refuse is the expected adoption stopping point"
      ) && compactHardening.contains(
        "run only the listed Rebase writers, review and commit those changes"
      ) && compactHardening.contains(
        "does not build suite outputs merely to predict an artifact-content identity"
      ) && compactHardening.contains("`hardeningCertifyAllPreflight`") &&
        compactReadme.contains(
          "Its single report is an expected candidate-adoption stop"
        ),
      "aggregate adoption must stop cheaply and explicitly authorize its reviewed rebase phase",
    )
  }

  @Test
  fun `local validation distinguishes dependency refresh from cache reuse`() {
    val compactReadme = readme.replace(Regex("\\s+"), " ")
    assertTrue(
      compactReadme.contains(
        "treat that invocation as a transport refresh, not a configuration-cache reuse probe"
      ) && compactReadme.contains("repeat the same task graph without it twice") &&
          compactReadme.contains("second no-refresh run must report"),
      "local validation must not ask one --refresh-dependencies invocation to prove cache reuse",
    )
  }

  @Test
  fun `licensed diagnostic explains PITs ArcMutate promotion flag`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains("captured toolchain is its activation identity") &&
          compactHardening.contains("audited default PIT 1.31.1") &&
          compactHardening.contains("`arcmutateMissing` value controls only the HTML promotion"),
      "diagnostic doctrine must distinguish PIT's promotion flag from validated tool identity",
    )
  }

  @Test
  fun `ArcMutate 1_8_0 audit keeps opt-in Groovy, the enhanced HTML report and assisted history outside fresh evidence`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains("Base 1.8.0 also registers Groovy support") &&
          compactHardening.contains("`groovy` feature is off by default") &&
          compactHardening.contains("`arcmutate_html` feature is off by default") &&
          compactHardening.contains("neither enables it nor names `ARCMUTATE_HTML`") &&
          compactHardening.contains("historic `EQUIVALENT` result") &&
          compactHardening.contains("assisted output remains check-only") &&
          compactHardening.contains("fresh history-free evidence is required"),
      "the audited ArcMutate boundary must distinguish opt-in and assisted-only behavior",
    )
  }

  @Test
  fun `PIT 1_30_2 audit names the JSpecify filter beside subsumption as a cause of absence`() {
    val compactHardening = hardening.replace(Regex("\\s+"), " ")
    assertTrue(
      compactHardening.contains("PIT 1.30.2 can remove mutants without any edit to their method") &&
          compactHardening.contains("its JSpecify filter drops each `NULL_RETURNS` mutant") &&
          compactHardening.contains("leaves the reports instead of receiving a status") &&
          compactHardening.contains("any JSpecify annotation in scope, and the toolchain before pruning it"),
      "an unmatched row under a JSpecify default must read as absence, not as a kill",
    )
  }
}
