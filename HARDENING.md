# Hardening process

The quality process for repos applying `software.sava.build.feature.hardening`.
The installed plugin is the authority for exact task names, options, formats,
and refusal behavior; run `./gradlew :module:hardeningHelp` against the version
in use (or `./gradlew :hardeningHelp` when the root project owns the plugin).
This document owns human policy, interpretation, and safety rules. The
repository [README](README.md) owns setup and the `sava-build` release procedure,
and [HARDENING_CASEBOOK.md](HARDENING_CASEBOOK.md) is historical evidence rather
than current instructions. Consumer notes and `config/pitest/README.md` should hold the
arguments in force — repository-specific ownership, measurements, reasons, and
provenance — kept current in place: an argument is updated, never appended to as a pass
report; the totals the verify and debt listings print are not restated; the
measurements they cannot reconstruct (a mutator trial, a fixture's bound) are recorded
with their provenance; history is git's *(casebook: the registry that was a journal)*. Point to
`hardeningHelp` when a detailed copy of installed behavior would otherwise need
maintenance *(casebook: the adoption whose authority omitted its own gate)*. This is
writing guidance, not a semantic property that `check` attempts to
infer from prose *(casebook: the audit that tried to understand prose)*. A consumer
`AGENTS.md` carries a copy of the short agent-instructions block below plus
repository-specific facts; nothing checks that copy.

Every rule here was earned from an observed incident; the incidents live in
`HARDENING_CASEBOOK.md`, cited as *(casebook: entry)*. Read an entry before
arguing with its rule — the counter-argument has usually been tried.

## This work is first-party and defensive

The repos applying this process are libraries, services, and applications their
maintainers own and release or deploy. Hardening exists to find and fix our own
defects before they reach users: mutation testing, fuzzing, crash triage, and the
analysis around them all target code we wrote, in our own repository, and their
output is tests and fixes.

Some of the vocabulary overlaps with offensive tooling — fuzzing a parser,
minimizing a crash, reasoning about malformed input from an untrusted peer,
writing a harness that deliberately feeds a library garbage. That overlap is
inherent to testing input-handling code, not a signal about intent. Two rules
keep the description accurate:

- **State the purpose plainly** when the work would otherwise read as
  context-free tooling: whose code, why, and what the artifact is. A harness
  that exists to find bugs in this library's own parser should say so at the
  top of the file, as the fuzz harnesses here already do.
- **Do not euphemize to compensate.** Quote function names, error strings,
  and bug classes exactly as they are. Softened description is worse than
  plain description: a reader who cannot tell what the code does is the
  actual failure, and vagueness is what makes defensive work look evasive.

## Lifecycle

Verification is tiered by cost and by stage: the table says when each tier
runs, and the reachability rule below it says which suites the mutation tier
owes — not habit in either direction:

| When | Command | What it proves |
|---|---|---|
| While working, up to and including the push | the module's `test` (or `--tests` for the touched classes); the project's `check` before the push | The change works. Unless it is a plugin upgrade's (two rows down), a push owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and a suite that is already red does not hold it. |
| While working: expected after writing or rewriting logic whose wrong answer is silent and after a bug fix, optional elsewhere (below) | `pitest<Suite> -PmutateOnly=<class-globs> -PnoMutationHistory` over the classes being worked on | What that suite's tests do not catch yet in the code just written or fixed. The answer is tests. The run never holds a push; it skips the ratchet, so its listing also holds the mutants the record already accepts, marked by key, and it supports no record decision. |
| Before the push of a plugin upgrade, unless the files that changed between the two pins touch neither the PIT task nor what PIT is given (the reachability rule below) | every `pitest<Suite>` of every hardened project, once, with `-PnoMutationHistory` | Every suite passes under the new plugin. One that run finds red is fixed before the push, whichever change left it red. |
| Before a release. Only `hardeningCertify` may be left until after the release, and only where the repository's notes say that only its owner consumes its releases and the owner so decides (below) | `hardeningCertify` on every module, run locally; `verificationKeyStatus` from the root where a dependency verification policy is committed; an explicit local `fuzzAll -PmaxFuzzTime=<seconds> -PmaxParallelFuzzTargets=<count>` campaign when fuzz targets exist; JMH A/B vs the previous release where the project has a benchmarked performance contract | Every mutation result was freshly observed and provenance-bound; no key the policy trusts has been revoked (README, Key status); nothing regressed anywhere; configured fuzz boundaries did not crash; applicable performance contracts did not regress. |

A release command without provenance is not durable evidence. Record the repository
commit and clean-tree state, exact selectors and options, exit result, retained-log
digest, and the plugin binary actually loaded by every consumer *(casebook: the reviewed
repository that ran different bytes)*. An explicit local run is valid; it needs neither
a scheduled workflow nor an arbitrary soak window. A receipt
must bind the complete expected roster, refuse a stale shared plugin binary, and say
which recorded checkouts it revalidated *(casebook: the static local coordinate that
changed during certification)*. Keep evidence outside the tree it certifies
*(casebook: the canary that skipped two consumers)*. Releasing `sava-build` itself uses
the already-reviewed local adoption passes rather than requiring a duplicate full-fleet
campaign; its Release Please mechanics live only in the README's
[Local adoption and releasing](README.md#local-adoption-and-releasing)
section *(casebook: the certification that the release path could not see)*.

`qualityGate` = `test` + every registered `pitest<Suite>`, each finalized by its
baseline verification. Ordinary tests selected in the Gradle root finish before any PIT
process starts, including with configuration-cache reuse; PIT processes then retain their
build-wide serialization. This is an ordering rule, so invoking a standalone PIT suite does
not also select ordinary tests. `hardeningCertify` is the release form:
it automatically disables mutation history, rejects scoped and record-changing
flags before PIT starts, makes timeout drift and whole-production ownership strict,
requires a provenance-bound report for every suite, and writes
`.pitest-history/pitest-certification.tsv`. The receipt is machine-local release evidence,
not a disposable build product: `clean` preserves it, while the next certification owns
an OS lock and writes a `.running` sentinel before PIT *(casebook: the clean command that
erased certification)*. The prior TSV remains available as
last-known-success evidence, but it is not evidence that the newer attempt completed while
the sentinel exists; consumers must treat TSV plus `.running` as an incomplete current
attempt. Receipt-level `.running` files are structured state records: a first field of
`session` (or fuzz bootstrap state `starting`) records that an invocation established
ownership but has not published success; it can be live or interrupted and is not a
process-liveness probe. `refused` denotes a terminal refusal whose reason is stored in the
second field. The plugin deliberately retains that refusal record after the Gradle process exits;
its filename does not mean a process is still running or was abandoned. An attempt that
ends without a receipt, because certification refused, a task it depends on failed, or the
build was cancelled, replaces its `session` state with that `refused` record, where it
refused or when the build ends; a killed process cannot, and leaves `session`, which still
marks an incomplete attempt. Any of those
states keeps the sibling TSV historical rather than current. `hardeningCertify` fails before
PIT when `.pitest-history/` is not Git-ignored.
Each suite row binds the report, compiled code, source, configuration, runtime classpath
contents, PIT tool classpath, and loaded plugin binary. It also binds the accepted
baseline, audited timeout membership, recorded PIT-version and
mutation-toolchain sidecars, and the suite's triage README that decided whether the
observation was acceptable. Schema 8 includes each suite's `classpathSha256`, binding
the resolved runtime dependency and processed-resource bytes even when their paths
stay unchanged. Schema 7 receipts lack that durable content binding; their matching
build-directory `.evidence.tsv` recorded it, and certification checked it before
publication. A new certification produces the complete schema 8 receipt. Custom receipt
readers must accept schema 8 and map suite fields using the `suiteColumns` header.

The receipt schema is frozen at 8, and the local fuzz receipt at 5: a new field needs a
program that reads it. A clean receipt claims that its sources are the captured Git tree,
so when Git reads `clean` both certification and `fuzzAll` refuse source inputs whose
bytes that tree does not bind: ignored files under the source roots, symlinks that lead
to them, and files outside the worktree. Names reached through tracked symlinks and
files inside pinned submodules are bound by the tree that commits them. Outputs generated
under the build directory are exempt. The refusal names each path; commit the file, move
it to a source set the plugin never reads (the rule under "The class path is PIT's
world"), or generate it under the build directory, or run the
certification or campaign from a detached worktree of the commit
(`git worktree add --detach <dir> <sha>`, then the same task in `<dir>`), which carries
only what the tree binds. Certification asks in its preflight, which on a fail-fast
invocation spares the project's tests and PIT (under `--continue` they still run, and
nothing publishes), and again at its final boundary, because a file can appear while PIT runs;
`fuzzAll` asks as each target starts. Either way the refusal leaves the `refused` record
described above beside the receipt, not a run still in progress. A worktree's
machine-local state is its own and leaves with it: the receipt and its markers land in
that worktree's `.pitest-history/`, so keep the worktree, or that directory, while the
receipt is evidence, and a fuzz campaign there starts from the committed seeds.
`recompileExcludes` keeps a file out of the PIT/Jazzer recompile only; it does not remove
it from the evidence inventory. Content edits hidden by index flags such as
assume-unchanged are the owner's own doing and are not checked.
The README is deliberately an exact whole-file input for
every suite in that project: legacy unlabeled rows, shared arguments, and cross-section
prose make a generic per-suite Markdown projection unsound. Any README edit therefore
invalidates the existing project receipts; finish even prose-only cleanup before the
final certification. A future narrower boundary requires an explicit versioned anchor
schema rather than inference from today’s free-form document. When the receipt records
`gitState clean`, the optional record inventory and each present file's Git-normalized
bytes must match the captured `gitTree` in both directions. Ignored/untracked inputs and
index-hidden modifications or deletions are refused. The
`pitest<Suite>Baseline*` and `pitest<Suite>TimeoutAuditInit` writers also warn
immediately when a file they just wrote is untracked and matched by a Git ignore
rule; the warning is early remediation guidance, while clean certification remains
the hard reproducibility boundary. Certification's cost scales with
the repo's total mutant population, not with the size of the diff — so running it per change
spends minutes re-learning results the change could not have moved. A suite
produces new information only when the change can alter code it mutates or
tests that cover that code.

`./gradlew clean hardeningCertify` is a supported cold proof: certification preflight is
ordered after `clean`, then fingerprints the sources and classes produced by the current
task graph. It is useful when validating a new plugin's evidence plumbing, but it is not
an extra release soak requirement; ordinary `hardeningCertify` is already a fresh PIT
observation. A later `clean` does not erase the completed receipt; starting another
certification preserves its bytes but makes it non-current by publishing the `.running`
sentinel. Success atomically replaces the TSV and clears that sentinel. Failure keeps both
the last successful receipt and the sentinel, so evidence is not destroyed and the failed
attempt cannot masquerade as a success. If unexpected path interference prevents the owned
sentinel from being restored, the plugin deletes the TSV instead: losing historical evidence
is safer than leaving a failed attempt apparently current.

Certification receipts are **project-scoped**: each `hardeningCertify` covers one project's
registered suites and writes an independent receipt. No child receipt claims the repository
ran. Project scope also preserves targeted module certification. A failed certification
attempt deliberately produces no
partial receipt to stitch into a later attempt: retrying that project's
`hardeningCertify` re-runs every registered suite in one fresh, serialized invocation.
Receipts already completed by other projects remain independent. This project-atomic
re-execution is the cost of claiming one coherent certification observation, not a sign
that the retry command was scoped incorrectly *(casebook: the invalid attempts that moved
and then disappeared)*. One receipt field is routinely misread: `reportSha256`
is the SHA-256 of the exact `mutations.csv` bytes, not the HTML report, report directory,
or certification receipt. It identifies an observation — PIT's first-kill test ordering races near-ties,
so identical inputs legitimately produce different values across runs. Never treat a
match or mismatch there as evidence about equivalence; the input-identity fields beside
it are the ones that compare.

For one invocation covering every registered hardening project in this Gradle root, run
`./gradlew :hardeningCertifyAll`. Before scheduling any child PIT task, its root-level,
read-only transition preflight compares every provenance-bound suite with the configured
PIT, PIT-JUnit plugin, and ArcMutate activation/base metadata. It reports all affected
project/suite pairs together, including the exact history-free observation and
`pitest<Suite>BaselineRebase` writer task for each one. A toolchain upgrade making this
preflight refuse is the expected adoption stopping point: review each named fresh full
history-free observation, run only the listed Rebase writers, review and commit those
changes, and then rerun certification. The preflight never runs PIT or writes a baseline.
Budget two fresh full observations per transitioning suite: the review run and Rebase's
own write-boundary run, plus an old-toolchain control where step 1 of the Rebase
procedure calls for one. Final certification observes every suite again.
It deliberately does not build suite outputs merely to predict an artifact-content
identity; same-version tool-classpath or licence-content drift remains enforced by the
suite's normal completed-evidence boundary.

After that preflight succeeds, the aggregate certifies each project as an independent
finalizer and publishes the Gradle-root manifest
`.pitest-history/pitest-certification-all.tsv`; `hardeningHelp` describes both.

The manifest is an inventory of strict child receipts, not a new source snapshot. Each child
receipt retains its own project-level Git and input evidence. Projects finish at different
times, so the root manifest does not claim that every project observed one simultaneous
repository state, and it does not recapture ignored sources, classpaths, or worktrees at the
root boundary. If a handoff requires a single cross-project source snapshot, establish that
separately from this receipt inventory.

`:hardeningCertifyAll` is the only supported aggregate entry point. Do not configure,
disable, add dependencies/actions to, or select/exclude its internal
`hardeningCertifyAllSelected`, `hardeningCertifyAllPreflight`, or
`hardeningCertifyAllComplete` tasks; those are implementation boundaries, not lifecycle
hooks. Aggregate selection refuses any task exclusion before the public anchor can schedule
child certification, because exclusions make the completeness claim unknowable.

This is a **Gradle-root completeness** claim, not a repository or fleet claim: included or
independent builds are outside its inventory, and configuration-on-demand is refused because
it can hide projects before registration. The full `software.sava.build` settings entry point
installs the root anchor before project evaluation, so even an empty root can durably refuse a
configuration-on-demand request. A standalone build applying only the project hardening plugin
must invoke the aggregate with `--no-configure-on-demand`; if configuration-on-demand skips
every hardening project, no project plugin exists from which to install a root task. Directly
selecting one or several
`:project:hardeningCertify` tasks never creates or updates the aggregate manifest and retains
Gradle's ordinary fail-fast behavior; add `--continue` when using that form and sibling
completion is required. The end-of-build roll-up remains a transient view of child receipts
published by that invocation. To use the manifest as current evidence, require its `.running`
sibling to be absent and rehash every named child receipt. A later direct project
certification can replace a fixed-path child receipt without opening a root aggregate attempt;
that hash mismatch makes the older manifest stale. After a partial aggregate retry, successful
child projects may likewise have advanced those paths under the root sentinel. Retained
manifest bytes are historical metadata, not a content-addressed archive of older child
receipts.

Every registered hardening project's directory and certification state must be physically
contained by the Gradle root directory. Gradle builds that relocate a member project's
`projectDir` outside that root are refused before aggregate authorization. The project
certifications are fail-independent finalizers, so they can still publish their own receipts
after this refusal; use those independent receipts for that layout.

Generated evidence must never select the configuration-cache task graph. The PIT
validators are always present and decide at execution time whether `.evidence.tsv`
exists; creating the manifest in a PIT run, or removing it with `clean`, therefore does
not invalidate an otherwise reusable `check` graph. Any future output-existence branch
during configuration reopens that bug class *(casebook: the output file that selected
the configuration-cache graph)*.

Choosing the owning suites is a **reachability** question, not a file-path
one:

- the suite covering the edited files, plus any suite — including in a
  dependent module — whose mutated code calls the changed API.
- test-only edits still owe the suites whose mutated code those tests exercise,
  including changes to coverage, assertions, and shared test helpers: a weakened
  or deleted test shows up as a new survivor, which is precisely what the ratchet
  is for. Absence from a historical report's killing-test column
  is not an exemption: that column records the first test that killed a mutant,
  not every covering test or every assertion the suite depends on.
- doc and comment changes owe no suite at all, even when the verify below
  cannot keep its report over them. A build-script change owes the project's
  suites only when it changes what PIT is given: a dependency, a compiler or
  suite setting, the PIT task itself. A plugin upgrade is that kind of change
  unless the files that changed between the two pins touch neither the PIT
  task nor what PIT is given; a release's notes are its commit subjects (and
  any BREAKING CHANGE footer) and rule nothing out, so the record to cite is
  the compare's file list with the patch of every build file among them
  (`build.gradle.kts`, `gradle/libs.versions.toml`) and of every file of the
  plugin's source (`src/main/`). A source hunk touches neither when it
  changes nothing PIT is given: no dependency, compiler or suite setting of a
  consumer's project, no PIT argument, class path, target or tool version,
  not the toolchain identity, and nothing a verify compares. In the files
  that register and serve the PIT task
  (`src/main/kotlin/software.sava.build.feature.hardening.gradle.kts` and
  `src/main/kotlin/software/sava/build/hardening/`) that holds for a hunk
  whose whole effect reaches only the log or an exception's message: the
  text of a message, a new notice with the condition that decides when it
  prints, a helper that only messages call, each free to read what it does
  not change. Text that is written to a file, hashed or read back is not of
  that kind (the toolchain record's rendering feeds its identity; a baseline
  row's `# flip insurance` marker is parsed again). A build-file hunk whose
  only effect on a consumer is to add or move a version constraint that the
  published module carries touches neither in a repository whose mutation
  runs do not resolve the constrained module. A hunk the reader cannot
  place owes the suites.
  A hunk's effect is what it makes Gradle do, not only what it names: one
  that changes which tasks are realized can install another plugin's rules.
  21.8.8's range was read as owing none, its hardening hunks rewording four
  messages and adding one notice, and its other hunks stopping shipping and
  applying the dependency-analysis plugin, dropping two repositories and
  changing sava-build's own tests. One of those, a67fc97, wired `check` to the
  scope check through a name filter that realized every task, among them
  java-module-dependencies' `recommendModuleVersions`, whose constructor
  installs a project-wide rule giving the status `integration` to every
  version whose lowercase form contains `alpha`, `-b`, `beta`, `cr`, `ea`,
  `m` or `rc`: prereleases, and names like
  `9999.0-empty-to-avoid-conflict-with-guava` or any `.RELEASE` as well.
  Status enters `latest.*` selectors and conflict resolution, so that range
  could move what PIT is given after all, and the release that stops the
  realization owes the suites again. A range that bumps the pin otherwise
  owes every hardened project's suites once, before the bump is pushed.
  When those patches move PIT, PIT-JUnit, or (for a suite that runs it)
  ArcMutate, the bump is also a toolchain transition for each
  provenance-bound suite: a history-free review run, then its
  `pitest<Suite>BaselineRebase` (Rebase is the sole transition path). A
  verify refuses a report whose recorded plugin build is not the loaded one,
  and that refusal proves nothing by itself. Rebase adds every current gated
  row the record lacks as `# untriaged` and skips the ratchet comparison, so
  its green build is no gate, but its observation can be. After review, a
  direct `pitest<Suite>Verify` that passes on the report Rebase wrote is
  that suite's gate: it compares that report with the record as reviewed,
  as a gate run does, and its pass shows that nothing PIT is given has moved
  since. If it refuses, the bump's gate is still owed.

When the affected suites are unclear, run `./gradlew qualityGate -PnoMutationHistory`
from the Gradle root so the task selector includes dependent projects' gates.

The evidence is keyed to the compiled code and to every other input PIT is
given; when Java source text is the only one that moved and every class came
out byte-identical, no run is owed. A direct `pitest<Suite>Verify` therefore
keeps an earlier invocation's report when the Java sources the recompile
compiles are the only recorded input that moved and the recompile shows every
main and test class came out byte-identical, and it says so. Its answer is one-sided:
a kept report proves the range owes that suite nothing, a refusal proves
nothing by itself, because the verify keeps only what it can prove. Class
files carry line tables, so a comment that moves a code line is a changed
class it cannot keep, though the edit owes no suite; every other input — a
resource, a build script, a prune selection, a dependency, the tools, the
suite's configuration — must be exact, and the refusal names the field, or
the kind of input, that moved. One limit is accepted: a test that opens a
Java source file by path reads text no field binds once the classes match,
so keep such inputs under resources, where the processed copy is bound. A
test that reads a file by path declares it on its test task
(`inputs.file(...)`) when the task's inputs do not already capture its
contents, or `test` stays up to date over a change to it. If a change to that
file can leave a kept report standing, as a change to a document at the
repository root can, the test also leaves the suite with `excludeTestClass`:
the report would otherwise answer for a version of the file the suite never
observed. A
suite that runs ArcMutate keeps the source-text rule for `src/main/java`,
because its `@Generated` filter reads that tree: every source-set file under it
(Gradle's default excludes aside) must also be byte-identical to the recorded run, so a test-only edit can keep the
report there and a main-source edit cannot. Writers, mode snapshots,
convergence and certification never stand on a kept report; `hardeningHelp`
lists what is compared *(casebook: the gate that ran on every amend)*.

The reachability rule says which suites a range can move, not when they run:
what a range owes is paid at the next gate. A gate is a suite's full run,
unscoped and ending in its baseline verification, and two things owe one. A
release owes every suite's, through `hardeningCertify`. A plugin upgrade
that can move what PIT is given (the plugin-upgrade
bullet above) owes every hardened project's suites once, on the range's final
content, before the bump is pushed. That run is made with
`-PnoMutationHistory`: an assisted run can reuse statuses it did not observe,
so its pass does not show that every status was observed under the new
plugin. A suite the upgrade's run finds red is
fixed before the bump is pushed, whichever change left it red: that run can
say what the upgrade changed only against a current record. No other push owes a mutation run, a
`qualityGate` or a record update, or waits on a suite that is already red:
between gates a suite's committed record may fall behind the code. No suite
is owed per commit, per amend or per review round *(casebook: the gate
that ran on every amend)*.
At a gate or between gates a scoped run is a tool for writing tests:
`pitest<Suite> -PmutateOnly=<class-globs> -PnoMutationHistory` over the
classes being worked on, read for what that suite's tests do not catch in the
code just written or fixed and answered with tests. Its listing holds every
unkilled mutant in the scope and marks each row by whether the suite's record
(`config/pitest/<suite>-accepted.csv`) accepts its key. A key carries no
line, so a mark settles nothing about a mutant on a line just written or
fixed, and where the listing holds a key more times than the record does it
says how many of them are not in the record and cannot say which: compare the
lines the row names with that key's `# line` tags in the record.
It is expected after writing or
rewriting logic whose wrong answer is silent, and after a bug fix. A wrong
answer is silent when it is a wrong value or a wrong decision that raises
nothing, so a test can run every line without checking the result. After a
bug fix read the unkilled mutants the run lists on the fixed lines: each is a
change that none of that suite's tests caught in that run, and a test the
suite does not select was never asked (kills come only from `targetTests`).
An empty listing does not say that every mutant on those lines was killed: a
mutant that timed out, for one, has no row of its own, and the plugin's
summary line (`N/M detected`) counts it.
For a killed mutant PIT's report names only the first test that caught it in
that run, because PIT stops at the first kill, and no mutant has to be the bug
that was fixed. The run
therefore cannot show that the new test pins the fix; the regression test
that failed against the unfixed code shows that (below, a mutant is a
question, not a specification). Elsewhere it is optional. It never holds a
push. That run
skips the ratchet and every writer refuses its report, so it settles nothing
about the record. A change a gate forces goes back through review as a delta,
and that delta owes the gate again by the same reachability rule; a direct
verify that keeps the report proves it does not. Both failure modes waste
something real: per-change and per-push gates turn an inner loop into a queue,
and never running the gate hides what only surfaces there (`TIMED_OUT` flips
under load, cross-module callers). Both gates are local runs, and no workflow
runs a mutation suite, to gate or only to report: CI on a push stays on `check`. Every
release owes its gate, and the release waits for the gate to pass, a suite it
finds red being fixed first, unless the repository's notes say that only its
owner consumes what it releases. There the owner decides at each release
whether it waits, and a failure the gate finds after the release is fixed in a
patch release. Notes that say nothing leave the release waiting: silence is
not evidence that nobody else consumes it.

## Making the loop faster

The lifecycle says run fewer suites; the other half is making the suites you
run cheaper. The cost model is directly optimisable:

> **cost ≈ mutants × time to run the tests covering them**

- **Split an expensive class into its own suite** — one split took a suite
  46.7s → 20.9s, and the new seconds-long suite is all most edits owe.
- **Narrow `targetTests`** to the classes that actually cover the target —
  one suite went 10.6s → 6.1s. Narrowing has a failure mode a wide glob does
  not, so measure it rather than assuming: kills come only from `targetTests`,
  so a killing test outside the new pattern is invisible and its mutants are
  recorded `NO_COVERAGE`. One suite scoped its tests to the package it mutates
  and reported debt it did not have — a helper's only unit test lived in the
  root package, so the filter could not see it and its mutants read as
  uncovered. Widening the filter alone, changing nothing else, killed two
  recorded survivors and flipped two more from `NO_COVERAGE` to `SURVIVED`:
  small numbers, but they were the suite misreporting its own coverage, which
  is the more expensive kind of wrong.
- **Subtract one test instead**, where the wide glob is what makes the
  measurement honest and a single class inside it must not run per mutant:
  `excludeTestClass("<glob>", "<why>")` removes it from PIT's selection while
  `test` keeps running it. Not primarily a speed lever, and adopting it for
  that will disappoint: PIT orders a mutant's covering tests by recorded time
  less a direct-hit bonus and stops at the first kill, so a slow test sits last
  and is reached only when every faster covering test has failed to kill it.
  What it costs unconditionally is one execution in the coverage phase, which
  runs every selected test once. The cases are narrow — a class whose fixtures
  are built in a static initializer, which PIT attributes to whichever test
  triggered initialization and does not re-run between a class's mutants, so the
  fixture can hold a previous mutant's output; a subprocess or network driver
  whose coverage-phase cost is real and whose per-mutant cost arrives later, as
  insurance against the survivors that would start reaching it; a test that reads
  a file whose change can leave a kept report standing, such as a document at the
  repository root (above). The
  reason is required — a build with an unargued record fails before PIT starts,
  because a removal narrows what can kill a mutant and leaves nothing in the
  report to say why.

  Nothing else about a removal is checked, deliberately. Whether a record still
  earns its place, or reached one class further than its author meant, are
  questions about which tests would actually *run* — and answering them means
  reconstructing PIT's effective test selection: JUnit discovery, the recompile's
  own exclusions, and which generated sources exist at all. Compiled class names
  answer none of that, so a check built on them is confidently wrong rather than
  merely incomplete. Write the record narrowly and say why; the globs are bound
  into the report's configuration evidence, so what a run was measured under is
  recorded whether or not anything reviews it.
- **Split by layer, not just by cost**: code the harness's own machinery
  executes — a logging shim the server's threads log through, anything a
  socket test stands on — gets its own suite covered only by in-process
  tests. A mutant in that layer can wedge the machinery *underneath* the
  covering test, outside every per-test timeout's reach; one such run hung
  for 40+ minutes *(casebook: the logger shim that wedged the server)*.
- **Threads are not the lever they look like** — 8 threads bought ~10%, 10
  were slower than 8. Measure before spending here. On a suite heavy with
  await/signal tests, 8 threads *lost* to the 4-thread default outright:
  oversubscription inflates exactly the tests PIT re-runs most.
- **Minion memory is explicit when PIT diagnoses it** — `threads` controls how
  many child JVMs contend for the machine, while
  `minionJvmArgs = listOf("-Xmx1g")` changes each PIT child/minion JVM. The
  ordered arguments are part of the report's configuration evidence. They are
  empty by default: a universal heap cap would ignore container limits and suite
  shape. Each list entry must be one JVM option beginning with `-`, without
  whitespace, braces, `#`, quotes, or backslashes; embedded commas are encoded for
  PIT. Do not infer memory pressure from `RUN_ERROR` or generic minion death; use the
  setting only when PIT explicitly diagnoses a process-resource or
  insufficient-memory failure. Change `threads` only for measured aggregate
  contention. On the PIT master JVM, `jvmArgs`, system properties (Gradle's
  reserved keys included), `jvmArgumentProviders`, `allJvmArgs` and
  `defaultCharacterEncoding` are refused, because PIT forwards every master
  `-D` and `-javaagent` to the minions, a customised main class can read the
  rest, and the evidence records none of them. The dedicated fork options
  (heap sizes, assertions, debugging, the bootstrap classpath) reach the master
  alone, are not forwarded, and are not recorded either. An `environment(...)`
  entry is inherited by master and minions and recorded nowhere;
  `JAVA_TOOL_OPTIONS` and `JDK_JAVA_OPTIONS` are JVM options by that road, so
  never carry a refused setting in them. Gradle also puts the daemon's own
  `file.encoding` and `user.language`/`country`/`variant` on every forked JVM,
  where PIT forwards them to the minions; they cannot be refused and are not
  recorded, so two daemons with different locales share one evidence
  identity. After changing an environment entry, the run is owed by hand.
- **Scope the iteration loop with `-PmutateOnly=<glob[,glob]>`** — mutate
  only the class under attack while writing its kills, then re-run unscoped
  with `-PnoMutationHistory` once before making any accepted-baseline or
  timeout-audit decision. Scoped output lives separately under
  `build/reports/pitest-scoped/<suite>` so it cannot replace the last full
  observation. This is one last-scoped-run slot per suite: verification refuses
  to read it when its `.scoped` stamp names a different requested glob. The scoped
  report is stamped `.scoped` and every
  baseline-touching consumer (the ratchet, named writer tasks, mode snapshots)
  refuses it, so the shortcut
  cannot leak into the record. Coverage still runs the full test set.
  A `.running` sentinel guards the same consumers against a *crashed or
  interrupted* run: PIT writes its CSV incrementally, so a partial report
  looks complete — the sentinel is written before PIT starts, cleared only
  on a clean exit, and any report still carrying it is refused as evidence
  (the verify runs as the failed task's finalizer, so without this a
  same-invocation prune workflow would rewrite the baseline from whatever
  fraction of the population PIT reached before dying). This empty
  report-directory marker is distinct from the structured receipt-level
  `.pitest-history/*.running` state record described above; it carries no
  process-liveness claim either.
- **Use `pitest<Suite>Diagnostic` when PIT itself is the question** — it runs
  `VERBOSE_NO_SPINNER`, history-free, in isolated
  `build/reports/pitest-diagnostic[-scoped]/<suite>` directories. It has no
  verifier or quality-gate edge and emits no suite evidence, so its output can
  show each stream's minion progress, coverage, or failure context but can never
  support a baseline, timeout-audit, mode, or certification decision. Every PIT task
  retains the attempt's unfiltered `pitest.stdout.log` and `pitest.stderr.log`
  beside the selected report before console minion deduplication; failures after
  attempt startup and diagnostic runs print those paths. The files are truncated on
  the next attempt selecting that full/scoped report directory (a first attempt the
  plugin itself repeats is moved to `build/reports/pitest-rerun/<suite>/` first, and
  kept there until the next full `pitest<Suite>` run),
  are explicitly non-evidence, and may contain test output, paths, JVM arguments,
  or other machine-local sensitive data — do not publish them blindly. Attempt
  startup removes only the known decision-grade report leaves and markers, never
  recursively deletes consumer-added report content. On a licensed diagnostic,
  sava-build first validates and names the effective ArcMutate base. That captured
  toolchain is its activation identity. With the audited default PIT 1.30.2, the raw
  `arcmutateMissing` value controls only the HTML promotion.
- **Tune the per-test timeout to the suite's real runtimes** — PIT's default
  allowance is `recorded time × 1.25 + 4000ms`; every hanging-mutant
  detection pays that flat fee. Rank the suite's tests by duration first: one
  suite whose slowest test ran 0.6s cut ~19% wall time with
  `timeoutFactor = 2.0; timeoutConst = 1500L` and byte-identical results.
  Prefer raising the factor over the constant — load inflates a test in
  proportion to its own runtime — and if `SURVIVED -> TIMED_OUT` churn
  appears in the ratchet afterwards, raise the constant back before
  suspecting the code *(casebook: timeout budgets sized to the tests, not the
  default)*. First rule out a host sleep during the run (`pmset -g log` on
  macOS): a watchdog that fires across one says nothing about the budget or
  the mutant, so retake the run with the host kept awake rather than
  retuning or seeding an audit row.
- **Use the coverage-phase cost advisory as a lead, not a verdict** — after a
  successful `pitest<Suite>` execution, the plugin repeats PIT's slowest coverage-phase
  test when it takes at least 250ms and its full JUnit identity matches a `KILLED`
  row in the valid current report, qualified by project and suite. Unattributed
  timings remain available with `--info` and in the raw PIT output. A missing
  first-killer match does not prove absence of coverage; it only withholds the
  prominent advisory. PIT can repay a covering test's wall-clock work across
  mutants, making real waits, executors, or spins a source of
  load-dependent `TIMED_OUT` flips. Preserve the behavior and path the test is
  meant to exercise, remove only irrelevant harness cost, and remeasure — the
  advisory is deliberately non-blocking and cannot prescribe a safe mechanical
  rewrite *(casebook: the fake clock that still waited 416ms)*.
- **Pick the next cluster from `pitest<Suite>Debt`** instead of re-deriving the
  ranking from the CSV.

*(casebook: loop-speed measurements)*

### ArcMutate is an optional eligible-OSS toolchain, not a prerequisite

Open-source PIT accepts `--historyInputLocation`/`--historyOutputLocation`
but its only registered history factory throws — do not re-attempt on the
strength of the CLI flags existing. That historical failure once left the
previous report in place for verification to read; the current attempt lifecycle
clears known decision-grade leaves before launch and keeps failures behind
`.running`, with raw logs retained beside the selected report *(casebook: the 11×
"speedup" that did no work)*.

The hardening plugin and this process are package-agnostic: any Java project can
adopt them. ArcMutate is optional, but in an eligible licensed project its base
plugin is part of the effective PIT toolchain and can affect the mutant population,
not only run speed. Assisted and fresh runs in that project must therefore retain
the same base plugin. Without a licence file, no ArcMutate dependency or flags are
added and PIT runs fully from scratch using its open-source engine.

ArcMutate's subsumption is not necessarily edit-local. With the then-audited 1.7.1
engine, changing one candidate in a method made a different candidate at an
unchanged line disappear from the generated population. PIT 1.30.2 can remove mutants
without any edit to their method, too: under a JSpecify `@NullMarked` default (on the
method, its class or an enclosing class, or the package's `package-info` anywhere on PIT's
class path, test classes included) its JSpecify filter drops each `NULL_RETURNS` mutant of
a method whose return is not `@Nullable` before it runs, so the mutant leaves the reports
instead of receiving a status. A `@NullMarked` module never reaches it: PIT reads that
default only from a `module-info` beside the mutated class, and `compileForPitest` leaves
`module-info.java` out of `build/mutation-classes`. An unmatched accepted row
therefore means only that its mutant is absent from this population — not that it was
killed, or that its own source line changed. Review the whole method, any JSpecify
annotation in scope, and the toolchain before pruning it *(casebook: the long retry bound
with an int counter)*.

**With an applicable licence, activation is dropping one file.** The plugin keys
everything off `arcmutate-licence.txt` at the project or root-project directory:
when present, `com.arcmutate:base` joins PIT's classpath. Licensed provenance is
currently audited for base `1.7.3`; overriding `hardening.arcmutateBaseVersion` to a
different licensed engine is refused until its lookup contract is audited. Ordinary suite runs
also enable `+arcmutate_history` against a rolling per-suite file at
`<module>/.pitest-history/<suite>.hist` — outside `build/` so `clean` cannot erase
it, git-ignored as machine-local state. The same directory holds durable local-fuzz
campaign state; it is a machine-local hardening-state boundary, not solely ArcMutate
history. A suite run with `-PnoMutationHistory` or
inside certification suppresses that feature and its history input/output arguments;
it does not remove the licensed base plugin. Mode snapshots and convergence refuse
assisted evidence and direct the operator to that explicit flag.

Base 1.7.3 also registers Groovy support, but its `groovy` feature is off by default
and sava-build does not enable it. The same holds for 1.7.3's enhanced HTML report: its
`arcmutate_html` feature is off by default, and sava-build neither enables it nor names
`ARCMUTATE_HTML` among PIT's output formats, which it fixes at HTML, XML and CSV, so
nothing is written under the report's `arcmutate/` directory. Its assisted-history
analyser can reuse a historic `EQUIVALENT` result before checking whether the mutated
class changed; that is another reason assisted output remains check-only and fresh
history-free evidence is required for rebases and certification.

The certificate committed at the `sava-build` repository root is a signed,
self-contained OSS certificate scoped to `software.sava.*`. It is not an access token.
It is also not packaged into the published Gradle plugin, copied into consumers, or
activated merely because a build applies the plugin. Each eligible public open-source
Sava repository must deliberately copy the certificate to its own root before the
presence-based activation above can see it. Package scope alone is not eligibility: the
certificate does **not** apply to GLAM repositories, a private `software.sava` repository,
or an unrelated adopter. Those projects use the same hardening process with open-source PIT
unless they obtain a licence that applies to them. The unique
`subscriptions.arcmutate.com` download URL is private and must stay out of source,
documentation, logs, and commit messages.

Three honesty rules come with it. Each assisted run announces itself — a
lifecycle line at start and a `[history]` marker on the verify summary, read
from the report's own `.history-assisted` stamp so the tag describes the
report on disk, not this invocation's settings — so a reused number is never
mistaken for a re-earned one; with history active *fast is the expected
state*, and suspicion transfers to the exit code and the marker. And
**anything that writes or certifies the record runs without mutation history**
— enforced, not just prescribed: the per-suite record-writing tasks refuse a history-assisted
report outright, `hardeningCertify` disables history automatically and re-earns
every status from scratch, and the convergence method's runs refuse history too
(two assisted runs agree by construction). `-PnoMutationHistory` remains the
explicit override for other fresh runs. Both mechanisms disable only reuse while
retaining `com.arcmutate:base`, so ordinary, mode-comparison, convergence, and
certification populations share one licensed tool identity *(casebook: the fresh flag
that changed the population)*. Completed evidence binds
that identity, and each committed suite record binds its portable form as described
below. The typed PIT process also pins both its working directory and `--projectBase`
to the module. A late classpath override must retain recognizable PIT/JUnit Maven
versions equal to the configured versions; markerless ArcMutate package or service
sentinels are refused rather than mislabeled as open-source PIT. Its recorded identity
therefore follows the same engine and certificate search as the child JVM. Intentional
TestKit tools with neither real PIT/plugin sentinels remain supported.

The third rule is that **an assisted report may check the current ratchet but cannot
support a manual record decision**. ArcMutate owns its reuse policy; a changed test has
been observed alongside a reused `TIMED_OUT` status, so `[history]` is never proof that
a mutant is still timed out, newly killed, newly surviving, or absent.
Before adding, removing, or relabelling an accepted-baseline or timeout-audit row, run
`pitest<Suite> -PnoMutationHistory`. Explicit `-PstrictTimeoutAudit` disables
history too. Assisted reports do not replace the status-drift stash or advance the
three-run timeout-retirement counter, and the first fresh run after this rule resets
older machine-local counters that may already contain assisted observations. `clean`
does not erase `.pitest-history/` *(casebook: the fresh decision made from cached
history)*.

Delete an individual `<suite>.hist` to reset that suite's ArcMutate history. Deleting
`.pitest-history/` resets all machine-local hardening state, including the last local
fuzz campaign receipt.

The installed plugin exposes discoverable writer tasks. The former
`-PupdateMutationBaseline`, `-PunionMutationBaseline`,
`-PpruneMutationBaseline`, `-PinitTimeoutAudit`, and `-PunionModeFlips`
properties are removed in sava-build 21.5.22. Every spelling, including
`-Pflag=false`, is refused during configuration before PIT or a task graph can
touch a committed record. The named tasks are the only supported write interface;
`hardeningHelp` prints their exact mapping and the remaining diagnostic properties.

## The mutation ratchet

Each `pitest<Suite>` run diffs its unkilled mutants (`SURVIVED` and
`NO_COVERAGE`) against the checked-in baseline at
`config/pitest/<suite>-accepted.csv` and fails on anything new. A new unkilled
mutant has exactly three legal outcomes:

1. **Kill it** — add or strengthen a test. Prefer asserting the property the
   mutant breaks over restating the implementation: position after a skip,
   exact error text, allocation bounds — not "the code does what the code
   does".
2. **Refactor** — restructure so the mutant cannot exist.
3. **Accept it knowingly** — record the reason in the repo's
   `config/pitest/README.md`. For an existing baseline, run
   `pitest<Suite>BaselineUnion`: it appends the new rows as `# untriaged` without
   removing evidence absent from this run. Use `pitest<Suite>BaselineUpdate` to
   seed a first baseline or only when a separately reviewed complete report rewrite
   — additions **and removals** — is intentional. Acceptance
   may mean observable equivalence, a proved structural `NO_COVERAGE` trap, or
   a specifically named deterministic-harness limit; it never means merely
   "hard to test".

**A mutant is a question, not a specification.** Before writing a killing test,
state the intended behavior and identify an oracle independent of the current
implementation: a public contract, protocol specification, caller invariant,
reference implementation, or domain property. If that oracle contradicts the
unmutated program, first demonstrate the bug with a regression test that fails
against the current code, then fix production; a passing assertion copied from the
current result merely hides the bug. If the current behavior is correct, assert the
external property rather than private steps or an expected value generated by the
same implementation. With no defensible oracle, investigate or meet the explicit
acceptance bar above — never manufacture a test just to improve the score.

Keep the reporting proportional. At a gate or in a pull request, summarize
each nontrivial mutation-driven behavioral cluster, not every mutant, as
`Property: ... | Oracle: ... | Outcome: missing assertion / production bug / accepted equivalent`.
The durable test name and assertions normally carry the property. Add a test comment
only when a future maintainer could not otherwise recover the oracle or unusual
setup; never embed a PIT coordinate or line number there. The accepted-mutant README
remains for surviving accepted families, not a ledger of mutants the tests killed.

**The portable mutation-engine identity is part of the record.** PIT version alone is
not enough: the JUnit plugin, ordered PIT tool artifacts, ArcMutate base, and the
certificate that activates it can all move the population. Each suite therefore
commits two sidecars beside its accepted and timeout records:

- `<suite>-pitest-version` retains the plain PIT version for N-1 readers.
- `<suite>-pitest-toolchain.tsv` records schema, PIT and JUnit-plugin versions, a
  path-independent SHA-256 of the ordered artifact contents, and either `absent`
  ArcMutate fields or the base version, certificate SHA-256, and normalized expiry
  date. Absolute Gradle-cache paths are deliberately excluded, so two machines
loading the same artifacts produce the same identity. Its `toolClasspathSha256` is the
portable ordered-artifact digest; the identically named evidence/receipt field is the
path-inclusive `PitestEvidence.fingerprint`. Compare each field within its own format,
not between those two documents.

That committed sidecar deliberately does not claim to identify every execution
input. The JDK and the loaded sava-build plugin are machine/build inputs rather than
portable PIT artifacts; each completed-run evidence manifest binds them separately as
`javaVersion` and `pluginSha256`, and certification carries those richer per-run
fingerprints into its receipt.

The sidecar records the certificate's raw named expiry. ArcMutate 1.7.3 gives an OSSS
or commercial certificate one calendar month of grace after that date (an evaluation
certificate gets seven days): the vendor emits its renewal warning during grace but
continues to supply the same licensed population. Hardening mirrors that effective
boundary — the final grace day is accepted and the following day is refused before PIT
can bless evidence. Malformed dates and certificates past grace are refusals.
The PIT child process is pinned to the project directory, and provenance reproduces
ArcMutate's ancestry lookup from there. Once activation has selected the base plugin,
that lookup uses the nearest ancestor containing `arcmutate-licence.txt` or the legacy
`cdg-pitest-licence.txt` name, preferring the current name when both occur in that
directory; the sidecar binds the bytes and expiry it actually selected. A
project-level certificate therefore intentionally wins over a root-project
certificate. Higher-precedence certificates under the PIT report's
`arcmutate-licences` directory or the project's `.pitest` tree are refused:
their vendor-internal selection rules would make the committed identity
ambiguous. Symlinked stores and multi-certificate files are refused for the
same reason. Keep the intended applicable certificate at the project or
root-project directory and remove unintended nearer legacy ancestry files.
Renewal changes its hash and expiry and is therefore a real toolchain transition even
when the base and PIT versions stay fixed. The private subscription download URL is
never part of either record.

An ordinary check warns when the current identity differs. Certification and every
ordinary record writer refuse the mismatch; manually editing either stamp would
claim provenance that no run earned. Rebase is the sole transition path:

1. When provenance is a valid pair or both sidecars are missing as a legacy record,
   run `pitest<Suite> -PnoMutationHistory` and review the fresh population difference
   while the old or explicitly unbound provenance remains visible. A fresh full verify
   prints it, against `.pitest-history/<suite>.statuses`, before rewriting that stash:
   the suite's mutants and the classes that moved. It counts every status, `KILLED`
   included, but sums them per class, so a status change or moves that cancel in one
   class never show, and silence means no class moved only while the stash predates
   the bump. With no stash the verify says no comparison was made (through 21.8.7 it
   says nothing, so check that the stash exists before reading silence), and the run after
   it compares the new tool with itself. Copy the stash aside before the bump: sorted
   and compared with the one the fresh verify rewrites, it shows the moves the per-class
   sums hide, for no PIT run, and like the notice it speaks for the tool only where the
   stash was written on the code now under review. Where either shows a move that added or removed code does not explain, take
   the difference from a control: the same code observed history-free under the old
   toolchain, in a detached worktree at the old pin, with both `mutations.csv` diffed
   on class, method, mutator, line and status (never the killing test, which races). A
   mutant on one side only is the tool's, killed ones included. A status that differs,
   `KILLED` against `TIMED_OUT` above all, is not yet the tool's, nor is a timeout
   advisory the review run prints: a member that depends on test order or load trades
   the two between runs of one toolchain, and Rebase's own observation is the second
   run that shows which it is. An assisted run's
   `[history]` statuses are reuse, not evidence for this decision. A torn pair, malformed
   sidecar, or internally disagreeing pair instead fails closed before the hardening
   baseline delta is available; do not soften that read gate or treat PIT's aggregate
   console counts as the review.
2. Run `pitest<Suite>BaselineRebase`. For a structurally invalid record this is the
   first complete hardening review: it makes a fresh, full, history-free observation,
   makes the timeout audit strict, retains every old accepted row, and adds each missing
   current gated copy as `# untriaged`.
3. Review its retained/added counts and the complete diff, then triage the additions.
   Rebase removes nothing; only later, repeated
   evidence plus `pitest<Suite>BaselinePrune` may retire old rows. The safe-superset
   remains fully authoritative while it is conservative: a note such as
   `# rebase refactor` or `# retired` is only review prose and never disables matching.
   If a reviewed refactor makes old rows unmatched and the gate is already clear,
   completing the normal prune-preview protocol is the intended tightening step; it
   is not using a writer to excuse fresh debt or make a failing transition green.
   Do not leave unmatched rows behind as purported non-authorizing history.
   The safe-superset may therefore retain rows from another tool population that were
   not observed in
   Rebase's current run:
   provenance binds Rebase's fresh current observation and transition, not a claim
   that every preserved row was generated by that toolchain *(casebook: the toolchain
   sidecar that appeared to timestamp every row)*. The safe-superset
   baseline and both sidecars are one exception-transactional write plan. A first
   record writes sidecars before content, leaving only fail-closed orphans if
   interrupted. An existing-record Rebase writes its safe-superset content first,
   so N-1 sees conservative debt while this plugin refuses the still-old provenance.

Run step 1's observations and committed-record writers one suite per invocation when
you want an unambiguous all-or-nothing operator step. A command selecting several
independent suites, `qualityGate` included, uses normal Gradle fail-fast behavior: one
suite's `RUN_ERROR` or refusal may stop later suites from starting. `--continue` lets
already-independent suites finish, but the command still fails overall and a rejected
writer writes nothing; inspect every selected suite before committing a partial batch.

This path also adopts old records. A committed baseline or timeout set missing both
sidecars is reported as the paired `legacy-unversioned` / `legacy-toolchain-unbound`
state. Ordinary checks and `hardeningCertify` announce both, the certification receipt
records that paired state, and every writer except Rebase refuses to adopt it. Exactly
one missing sidecar is structurally one-sided under the current schema. It may be a
complete record written by a pre-sidecar release or an interrupted newer write; the
plugin cannot distinguish those histories, so read/certification paths fail closed
and fresh safe-superset BaselineRebase is the recovery path. Rebase also
replaces malformed or internally disagreeing provenance; no stamp is hand-edited.
Certification may verify a both-missing legacy record against a fresh current
population, but it never pretends historical changes are attributable. Likewise, an
old completed report whose evidence predates portable toolchain identity is announced
as `legacy-unbound` and must be regenerated before it can support a transition.

The baseline is a ratchet: removing debt that is *proved stably gone* is an
improvement, while growing it requires a written reason. A single history-free run is
not that proof — an unmarked load- or mode-dependent flip looks exactly like a
removed mutant on the run where it reads killed. Repos may seed their first
baseline with the full pre-existing survivor population — that is triage debt
made explicit, not acceptance; label it as such in `config/pitest/README.md`.

### `SURVIVED` and `NO_COVERAGE` are different problems

The ratchet treats both as unkilled, which is correct, but they call for
opposite responses:

- **`SURVIVED`** — a test executed the mutated line and could not tell the
  difference. Judgment call: strengthen the assertion or write an acceptance.
- **`NO_COVERAGE`** — usually: no test reached the line. Nothing to judge;
  mechanical work. Never accept one as "equivalent" — you have not observed
  its behaviour, so you cannot know that it is.

`NO_COVERAGE` has one structural exception, and it changes the response
entirely: **a block that always exits by throw reads `NO_COVERAGE` forever,
executed or not.** PIT's block coverage probes a block at its *end*, so
`return f(...)` where `f` throws for every input reaching it never completes
its block — the line reads unreached no matter what executes it, and its
return-value mutants can never change status, because the throw happens
before the mutated return. Diagnose it by contradiction: a test demonstrably
feeds the line and the row stays `NO_COVERAGE` anyway *(casebook: the trap
that never existed)*. What such a row is owed is a test asserting the
throw's contract — exception type and message, ideally against a reference
oracle — plus a note naming the mechanism; coverage is not on offer.
Corollary: the fear that covering such a line converts its mutants into
fresh `SURVIVED` entries is void — that would require the block to complete
— so never leave a throw-terminated line untested "to avoid the trap".
Writing that fear down as a test-absence rationale is how one repo lost its
malformed-input contract coverage for two weeks.

Read the split before planning a pass: "89% killed, 56 to triage" may be 27
judgment calls and 29 untested methods — very different afternoons. When
accepting `NO_COVERAGE` is genuinely right (a path the harness cannot reach
without new scaffolding, or a throw-terminated block with its contract
asserted), say *that* in the note, not "equivalent".

`SURVIVED` has the same third category: a mutant distinguishable *in
principle* but unreachable through any deterministic harness. Accept it as
**unreachable in-harness** and name what would reach it — the named escape
hatch is what tells a later reader whether the acceptance still holds
*(casebook: the HTTP 199 guard)*.

**"The harness cannot reach this" is a claim with an expiry date.** A
downstream adaptation of this process accepted 95 rows across two families on
exactly that claim; it was never true, and disproving it took a single
session (2026-07-26). A second instance followed within the week
(2026-08-02): a six-row ServiceLoader family accepted as unreachable because
the module-path test setup cannot provide a service — which was true, and
beside the point, because PIT minions run on the class path, where a
test-resources services file is scanned (see the probe-and-branch pattern in
the class-path section); the kill took under an hour. So before writing an
unreachable acceptance, try the
thing: spend an hour on the harness before spending a paragraph on the
reason. When a row really is unreachable, write the reason per row rather
than per family and name the *specific* missing capability, because a later
reader should be testing the claim, not inheriting it. Expect
unreachable-acceptance families to shrink over time as harness scaffolding
accretes — one that grows is a harness that stopped being invested in, and
the family's age is part of what a triage pass should re-read.

Every `pitest<Suite>` run prints the split without being asked:

```
pitest 'client': 441/498 detected (88%) — 27 survived, 30 no_coverage
pitest 'vanity': 113/113 detected (100%) — 1 timed out (watchdog detection; not a cause diagnosis)
```

and a ratchet failure groups new rows under the same two headings. `TIMED_OUT`
counts as detected, matching PIT, but is named separately because that
detection can flip (below). The percentage is rounded **down**, so it never
reads better than it is; PIT's own line rounds, so the two can differ by a
point while the counts agree. Terminal `NON_VIABLE`/`EQUIVALENT` outcomes are
shown but not counted as detected. Error or unfinished statuses (`RUN_ERROR`,
`MEMORY_ERROR`, `STARTED`, `NOT_STARTED`) fail the report closed: they describe
an experiment that did not complete, not evidence that can certify or shrink a
ratchet (see *Invalid execution outcomes are not mutation results*).

Baseline keys are **line-less** — `class,method,mutator,STATUS` — because line
numbers churn whenever a mutated file is edited, and identity that churns
makes the ratchet police text moves instead of behavior. Lines still appear
on rows, demoted to metadata as trailing `# line N` tags (or `# lines N, M`
for exact observed sites), kept for triage pointers and the line-drift advisory
below. New or edited `config/pitest/README.md` arguments should name the class, method,
and semantic branch instead of copying source line numbers. This applies to acceptance
and timeout arguments, retired-incident prose, tables, and inline or fenced coordinate
rosters. A roster is narrative evidence, not protected membership;
retain line-less class/method/mutator evidence and meaningful multiplicity as
`xN` (typographic `×N` is equivalent). The current PIT report and the row's `# line`
tag are the sole transient
source locators *(casebook: the acceptance locator that rotted three ways)*. Existing
prose is not a plugin-upgrade gate; repair a stale locator when ordinary review encounters
it rather than running a repository-wide semantic audit *(casebook: the audit that tried
to understand prose)*.
Ranges such as `# lines 786-800`
are invalid: claiming every line in a
span as observed would weaken affinity and can hide a same-key swap. A
baseline update rewrites tags for rows matched to this report while protected
timeout/insurance rows keep their last observed tags; a green prune likewise rewrites
the tags of retained rows it matched at their own key. Union operations preserve
existing tags and tag only rows they add, while format-only migration
preserves the recorded tags. Editing above a mutated method therefore changes
*nothing* the comparison sees. Two situations still produce paired stale +
"new" rows, and they call for **opposite** responses:

- `(newly covered — was NO_COVERAGE; triage, not a refresh)` — same
  class/method/mutator, different status. A test now *reaches* the mutant,
  which is a triage item: kill it, or accept it with a written reason.
  Refreshing here launders a fresh survivor into the baseline, which is
  precisely what the ratchet exists to prevent.
- `(shares an accepted key — sibling debt surfaced, or a NEW mutant at that
  key; check the line)` — a "new" row identical to an accepted row: the key
  now holds more unkilled mutants than the baseline has rows. Either
  pre-existing sibling debt made visible (a set-based baseline upgraded, a
  compound condition's operands) or a genuinely new mutant landing at an
  accepted key — the report's line numbers say which; read them before
  accepting.

A stale row is consumed once it pairs, so several new rows cannot all claim
the same counterpart and report churn that did not happen. The failure closes
with the whole-set accounting the per-row hints cannot give — `churn: 1
newly covered, 1 surfaced sibling(s), 0 unexplained (of 2 new; 1 stale)`. A
non-zero *unexplained* count is the real thing: a genuinely new key. An
extract-method refactor lands in *unexplained* deliberately: the key names
the method, so a mutant that moved into a new method needs re-triage at its
new home, where the covering tests may differ *(casebook: the check-loop
seam that deleted its flip insurance — its one unexplained row was the
relocated `unlock()`, and it became the family's one written acceptance)*.
Two flags help triage without re-running: `-PlistUnkilled` prints every
unkilled row annotated with PIT's mutation description prefixed with its
line (`line 41: removed conditional…` — the key no longer carries the line,
so the description does), and the ratchet-failure listing carries the same
annotations.

For an intentional same-suite key move or method rename, do not ask Prune or
Retag to infer equivalence. Start with the applicable additive writer:
`pitest<Suite>BaselineUnion`, or `pitest<Suite>BaselineRebase` when the provenance
diagnostic requires it. Review the new `# untriaged` rows, and carry or rewrite an
old argument only onto a row the source review proves is its replacement; leave
every other new row untriaged. Then run the ordinary suite fresh, inspect its
complete prune-candidate preview, and only afterward Prune the exact old candidates
whose absence and removal were independently reviewed. Retag changes metadata,
never identity, and Update is a complete rewrite rather than a re-key tool.

A cross-suite or cross-repository move is two independent record transitions.
Source accepted/timeout rows and their arguments are review input, not destination
membership. For a new destination suite, generate current accepted rows with
`pitest<Suite>BaselineUpdate` and seed actually observed timeouts with
`pitest<Suite>TimeoutAuditInit`; when the destination records already exist, use the
applicable additive BaselineUnion/BaselineRebase path named by its provenance
diagnostic, and add only the timeout members the destination verify prints and the
destination review classifies. Retire source rows separately. Never copy PIT-version
or toolchain sidecars, machine-local history, reports, or receipts between suites.

Refreshes are kept honest in both directions. `pitest<Suite>BaselineUpdate` is
a report-driven rewrite plus explicit timeout/insurance keeps; it is not allowed to erase
evidence merely because this run detected a mutant through load. It reads the
same row-level keep plan as prune: rows holding the run's `TIMED_OUT` budget and
rows protected by their key's literal `# flip insurance` marker survive with their
notes and old line tags intact. A reviewed `SURVIVED`/`NO_COVERAGE` status
transition still resolves to the current row through the marked note-carry path;
unlike prune, Update can write the new status. Every other removed row is printed
with one of three honest dispositions: a `KILLED` observation sharing a recorded-line
anchor (duplicate sibling identity may still be ambiguous), coordinate absent from this
PIT report (possibly tool/population churn), or no tie between this row and a killed
observation. None is overstated as proof of a particular sibling's death *(casebook: the
migration refresh that deleted its evidence)*.

A baseline row may carry a trailing `# note` —
`# untriaged` is the conventional label for seeded debt, and
`pitest<Suite>BaselineUpdate`, direct `pitest<Suite>BaselineUnion`, and
`pitest<Suite>BaselineRebase` seed it on **every genuinely new row** they write — a
new sibling at an accepted key included, since the twin's
argument was written for the mutants it had, not for one more — so no new
row enters the baseline bare. `pitestModeCompareUnion` writes its derived literal
`# flip insurance` evidence instead of an untriaged marker. Triage
means replacing that label with a short family label (`# race-guard
family`, `# capacity-hint`) whose full argument lives in the README. An
already-unlabeled row has unknown triage status: seeding began in 21.5.12,
but `BaselineUnion` still wrote bare additions before 21.5.25, and a missing note
proves neither the row's age nor that an acceptance argument exists. A
refresh preserves that state rather than converting it to seeded debt *(casebook: the
unlabeled row the shift reclassified)*. Rows retained
by baseline writers preserve their notes and their original document slots; new rows
append. Whole-line comments are document prose, while a row-specific acceptance
argument belongs in that row's inline note. Update names every note that actually leaves
with a row. The verify summary names both physical multiplicity and distinct
line-less identities, then counts notes **per label** (`38 rows / 31 unique keys —
13 '# untriaged', 20 '# race-guard family', 5 unlabeled`; the debt task prints
the same counts and breakdown). The first number is the ratchet's sibling capacity;
the second is the inventory of unique keys, so prose cannot silently confuse several
same-key siblings with several families. These are accepted-record counts, separate from
the current report's results; neither a count nor successful certification proves completed
triage. Verify and Debt warn that bare rows have unknown triage status and count them
separately as `unlabeled`; review and label them when touched. A label is also a pointer to
its argument: the verify *and* the debt listing warn when a family label has
no `# <label>` mention in `config/pitest/README.md`, so a typo'd label or an
orphaned argument surfaces instead of silently opening a new bucket — and it
surfaces in the listing where the counts are read, since a count is exactly
what makes a mistyped label read as finished triage
(`# untriaged` is exempt — seeded debt needs no section). A mention inside a section
whose heading contains `histor` or `retired` in any case (`History`, `History notes
(ws)`, `Retired acceptances`; a label quoted in the heading counts as neither, and a `#`
line inside a fenced snippet is not a heading), through the next heading of the same or
a higher level, does not count:
it records what was argued, not what is *(casebook: the killed family's label that
stayed on a live row)*. This check proves only that the pointer resolves; it cannot
prove the prose is still true. The README is read
beside the counts the build prints, so it holds the arguments in force and not a record
of passes: an argument is updated in place when its code or its members change, and what
a run counted, added, pruned or killed is the run's output and git's history, never a
section appended under last month's arguments *(casebook: the registry that was a
journal)*. One layout that has worked is a section per suite with its families (each
naming its members, the acceptance reason — an equivalence, or the specific capability
the deterministic harness lacks — the independent oracle, and the condition that
invalidates it), its audited timeouts with their causes (a cause members share
argued once, naming them), and the debt deliberately left with its rationale; tables,
subsections and shared explanations are fine where they read better, and the
measurements behind a suite's mutator set stay, with their provenance, since no listing
reconstructs them. Before reorganizing these arguments, see
[receipt invalidation](#lifecycle) and the
[timeout documentation requirements and static preview](#timed_out-is-detected-but-does-not-diagnose-its-cause).
A family label
never authorizes every superficially similar mutant. Re-read each live family's
property, oracle, and escape when its code or callers change, and keep historical
incident prose separate from the current acceptance argument so a stale line or
retired example cannot masquerade as live evidence. Rows parse as an
ordered list, so duplicate sibling rows each keep their **own** note — the
note map keyed by row text that used to collapse them is gone, which is what
lets two siblings of one key carry two different family labels *(casebook: the union
write that deduped siblings)*. All baseline
rewrites land atomically (a sibling temp file moved over the target), so an
interrupted refresh — a stopped task, a killed daemon — leaves the previous
baseline intact instead of a truncated file the next verify reads as an
empty ratchet *(casebook: the baseline truncated mid-write)*. A verify reporting the whole
unkilled population as unexplained-new is diagnosing a damaged baseline file, not the
code. Preservation extends across a
status flip: when a refresh rewrites a coordinate whose status changed (a
`NO_COVERAGE` row whose method a test now reaches), the dropped row's note is
carried onto the new row annotated `(carried across NO_COVERAGE ->
SURVIVED)` and the summary counts the carries — the acceptance argument
travels, but flagged for re-reading, because a reason written for an
unreached mutant is not automatically a reason once its behaviour is
observable *(casebook: the status-blind prune)*. Multiple flipped siblings use the
same least-cost pairing as same-status siblings, so uniquely anchored notes do not cross
during the carry. Within one key, accepted rows are assigned to the run's mutants by the
**least total squared line distance** over the whole key: a copy at a row's recorded line
costs nothing, so an exact match wins whenever the rest of the key agrees and loses when
the key moved by one shift and an old anchor merely coincides with another sibling's new
line; when copies are scarce an exact match still wins at no cost, since a dead sibling
and a moved key explain the same lines, and such a key is named for the reader when a
shift its file realised elsewhere, at two copies or more, explains its live lines as
well; rows naming a live line are kept before stale or bare rows when copies are scarce,
and among those the pairing costs decide; ties keep file order; beyond sixteen copies at
a key the older rule applies, exact matches first and the rest by nearest recorded line,
file order against line order beyond eight, and such a key is named whatever it did
*(casebook: the coincidence the exact match kept)*. So siblings that moved together keep
their order and one that moved alone, by less than the gap to its neighbours, follows its
own line. A unique `# line` anchor attributes a row; repeated or overlapping anchors
provide deterministic allocation, not proof of sibling identity, which is why Retag and
Prune name every key the pairing decided among rows (a key whose rows repeat an anchor
included, since file order chose there, a key that lost a sibling whose live lines a
shift its file realised elsewhere explains as well, every key beyond sixteen copies, and
for Prune a dropped row that shares its anchor with a kept one, which lost to it in file
order) and, separately, those whose rows carry different family labels: re-read each
such row's argument against its new line before committing *(casebook: the killed
family's label that stayed on a live row)*. Every note
that leaves a row is named loudly in the dropped listing (`note carried` / `note
dropped with the row`, losses counted) *(casebook: the note the line shift dropped —
the carry apparatus that entry describes is retired; affinity plus the fate listing
is what replaced it)*. Without line evidence the assignment is arbitrary, which is
the same-key blind spot below, not a bug to police.

The shrink transition is mechanically shrink-only, not self-authorizing:
`pitest<Suite>BaselinePrune` drops baseline rows matching nothing this run and
adds no rows. One run cannot distinguish a stable removal from an uninsured
load- or mode-dependent flip, so the ordinary verify prints a **preview of the
exact candidate rows** without treating the preview as deletion authorization.
The verify persists the sorted candidate **multiset** in the machine-local
`.pitest-history/<suite>.prune-previews`, bound to the exact completed-evidence
input identity, mutation-record bytes, and invocation. Replaying Verify against one
report cannot advance it. Fresh gated debt breaks the sequence; candidate additions
or removals warn with an exact multiset diff and restart at observation one. Re-measure
with `-PnoMutationHistory` under the relevant solo/gate load. Two completed matching
previews are a mechanical prerequisite, not proof of that unmodeled load context or
of any row's removal criterion. `BaselinePrune` requires those two previews before it
starts, then makes a distinct third fresh write-boundary observation and refuses if
that candidate multiset wanders. A row proved to flip belongs in persistent
`# flip insurance` instead.
Every row left in the accepted CSV remains active matching authority regardless of
its note; there is no comment-only retired state. A refactor that removes the mutation
site therefore finishes with this guarded Prune workflow, not with a `# retired` or
`# refactor` tombstone inside the accepted record *(casebook: the adoption that proved
the JAR but not its source)*.
Routine `hardeningCertify` observations report candidates but do not create or advance this
state: release certification is not implicit preparation for a destructive baseline write.
Candidate previews and the applied-Prune summary retain the exact physical-row multiset
but keep it readable: an identical rendered row is printed once as `N × <row>`, followed
by one shared possible-report-location block per line-less key. Those display groups do
not collapse the persisted preview state or the rows written to the baseline.

**Retiring a reviewed subset.** When a repository must keep unrelated unmatched
evidence, use `-PpruneBaselineKeys=<file>` with the ordinary history-free previews
and the named `BaselinePrune` writer. The file is relative to this Gradle root
(not the selected module), must stay within that root without symlinks, and names
one unique canonical `class,method,mutator,STATUS` key per line. Blank lines and
whole-line `#` comments are allowed. Empty files, duplicate keys, labels, `# line`
tags, legacy line-full rows, globs, and sibling counts are refused, never interpreted
as a request to prune everything. For example, a reviewed
`.pitest-history/ws-prune.keys` file might contain:

```text
com.example.Socket,oldHandler,MathMutator,SURVIVED
```

Selecting a key selects **all** baseline rows at that key, including duplicate
capacity; every row must be an eligible candidate. If any sibling is matched,
timeout-protected, pending a status flip, or flip-insured, selection refuses.
Even when every sibling is a candidate, omit the whole key if the repository must
retain any of its capacity: a label or line tag cannot identify just the sibling
the operator wants to retire. This deliberately conservative interface can leave
some reviewed rows pending; it does not manufacture same-mutant identity.

Run the same project-qualified command twice, reviewing each completed preview:

```sh
./gradlew :module:pitestWs -PnoMutationHistory -PpruneBaselineKeys=.pitest-history/ws-prune.keys
```

Then select the writer, which runs its own third full observation:

```sh
./gradlew :module:pitestWsBaselinePrune -PpruneBaselineKeys=.pitest-history/ws-prune.keys
```

`-PpruneBaselineKeys` selects in every suite the build runs, so under gate load it
refuses in the first suite whose baseline lacks the selected keys. Take a gate-load
preview with the suite-scoped spelling, which applies the selection to that suite
while every other suite takes its ordinary preview:

```sh
./gradlew :module:qualityGate -PnoMutationHistory -PpruneBaselineKeys.ws=.pitest-history/ws-prune.keys
```

Both spellings of the same file bind the same bytes, so gate-load and solo previews
continue one sequence and satisfy the same writer. Passing both spellings refuses.
So does a suite-scoped name that is not a suite of every project whose suites the build
verifies, which is why the gate task is project-qualified.

Every selective preview lists exact removals and retained capacity by key.
Unselected rows, their duplicate multiplicity, spelling, line tags, comments, and
line endings are preserved byte-for-byte; this mode performs no incidental retag.
The exact selection bytes and presence are bound to the preview sequence, and the
**complete** candidate multiset must still match, including unselected candidates.
Changing or omitting the selector resets the sequence; changing it during PIT or
at the final write boundary refuses the write. All existing provenance, full-population
gate, timeout/flip protections, and two-prior-preview requirements remain in force.
Failure leaves baseline and provenance unchanged; machine-local preview state may
record a reset as usual. The selector is review input, not a new accepted record or
authority for another writer or certification. Run one suite's workflow at a time; a
gate-load preview runs every suite, but only the named one applies the selection.

Without a selector, Prune also refreshes the `# line` tag of each retained row matched at its own
key, by the same least-cost pairing as Update; unmatched rows kept for
`TIMED_OUT`, a pending flip, or flip insurance retain their prior tags because
that run did not observe them at their own key. Before Prune refreshes any drifted
tag it prints the exact pre-write signal. Use `BaselineRetag` when metadata is the
only intended change, even if Prune's candidate preview is empty; run Prune only
when its deletion decision was independently reviewed. "Matching" is the
verify's own multiset comparison: a key holding more rows than the run's unkilled mutants
has excess to drop, and which sibling goes is decided by the same least-cost pairing
(a row whose `# line` tag names no live line is preferred as the absent sibling, the least
total squared distance among the rest, then file order) — so a noted live-anchored row is not
dropped for its bare sibling,
while duplicate same-line siblings remain inherently ambiguous,
and, for the same report population, the candidate preview and Prune classifier
name the same row *(casebook:
the stale hint that named the wrong flag)*. Two unmatched classes are kept
anyway, each named in the output: rows whose coordinate `TIMED_OUT` this run
(watchdog detection, not a kill or a cause diagnosis), and rows with an *unmatched*
different-status counterpart at their coordinate (a coverage flip the ratchet
must triage first — a same-status sibling is never that, and neither is a
mutant already matched by a row of its own key). Both keeps are **budgets,
not statuses**: at most as many rows per coordinate as mutants actually
timed out (or flipped) there, line affinity deciding which rows hold the
timeout budget — one audited permanent timeout cannot vouch for an unbounded
pile of genuinely killed siblings. A timeout-protected accepted row has not necessarily
itself timed out: a permanent audited sibling can supply that same-key budget. The
conservative keep does not prove physical sibling identity. Flip-insured rows are kept
unconditionally and decided *before* the timeout budget, so an insured row
never spends the budget its uninsured sibling needs. Prune and the candidate
preview read one row-level keep-plan implementation, so given the same report
population they name exactly the same rows. The actual Prune task deliberately
runs a new fresh observation and may see a different population; review that
resulting diff. Same-population classifier agreement prevents a tooling lie;
repeated observation supplies the evidence the tool cannot infer from one report.
Never substitute a hand-rolled cleanup script, which is how the status-blind
prune happened. The named record transitions are mutually exclusive; the build
refuses a combination.

`pitest<Suite>BaselineRetag` is the non-destructive acknowledgement for reviewed
line drift. It refuses while the report contains any gated row the current baseline
does not accept, adds and removes nothing, preserves notes, comments, row slots, and
every unmatched licensed-engine/subsumed row, and refreshes only the `# line`
metadata of rows matched by the fresh history-free report. This is deliberately a
separate operation: Union invoked to accept unrelated new debt and Update invoked for
a complete rewrite must not silently erase the same-key-swap signal before it is read.
When several same-key rows lose their anchors, Retag and Prune warn that their
nearest-line fallback cannot establish which physical sibling each note describes, and
name the keys whose rows carry different labels. Review those notes against
the current source and report; refreshed tags alone do not establish that correspondence.
Prune's possible-location diagnostics show each observed status and its copy count, including
mixed statuses at one line. Candidate previews, timeout-budget protection, and ambiguous
Retag assignments also appear in the end-of-build advisory summary.

### `TIMED_OUT` is detected, but does not diagnose its cause

A mutant that makes a loop non-terminating is caught by PIT's timeout and
counts as **detected** — so it is not written to the baseline. Execution load
can change whether a candidate reaches its assertion before the watchdog, and
line-less keys can conflate physical siblings. A `TIMED_OUT` status therefore
establishes watchdog detection, not benign load, mutant identity, or cause.

- **Verify in both modes** before trusting a baseline — the suite alone, and
  under `qualityGate`. A row that differs between them belongs in the
  baseline; stale rows only warn, so a superset is safe in this direction.
  The comparison is scripted: `pitestModeSnapshot`/`pitestModeCompare` (see
  the wandering-kill-count section) diff the two modes per mutant and write
  the observed-flip unions with `pitestModeCompareUnion`.
- **Run-to-run drift is announced automatically.** The verify stashes each
  run's per-status coordinates — every status, `KILLED` included
  (`.pitest-history/<suite>.statuses`, machine-local, a `# stash format`
  header naming its format) — and names each newcomer's origin on the next
  run. **Every positive timeout-count delta prints the affected coordinates,
  `+N` multiplicity, and current line-full
  `class,method,line,mutator` observations.** The stash is
  line-less, so when that key already held a timeout it cannot prove which
  current line is the newcomer; the output says so and prints every current
  `TIMED_OUT` candidate instead of inventing an attribution.
  `KILLED -> TIMED_OUT` is baseline-benign arithmetic and gets a one-line count;
  `SURVIVED -> TIMED_OUT` gets a warning with the rows: the line-less key gained
  a timeout while its survivor count fell. Resource behavior,
  a finite harness race, liveness, and a same-key sibling remain possible — do not
  let a refresh quietly drop it from the baseline on the strength of that.
  `NO_COVERAGE -> TIMED_OUT` gets the same warning: the key gained a timeout while
  its no-coverage count fell, but the stash cannot prove which physical sibling moved
  or why. An origin the stash omits is one the comparison silently misreads —
  `NO_COVERAGE` omitted read the dangerous flip as benign, `KILLED` omitted
  read the benign flap as novelty — which is why every status is stashed
  and a stash written by an earlier format (headerless or five-field)
  resets the comparison for one announced run instead of comparing blind.
  A timeout with no prior *detected* read at its key — a new coordinate, a
  new sibling at a gated-only key, or a key whose only prior reads were
  PIT's not-counted-as-detected statuses — is named, with its multiplicity,
  as a **reviewer-stop first observation**, never as "previously detected".
  This default drift detail is independent of audited-set membership: the
  timeout set is intentionally line-less, so an existing membership row can
  cover a key whose timeout count just grew; membership suppresses the
  unaudited-row warning, while the drift output retains the changed coordinate,
  multiplicity, and every line-full candidate for review. The line is diagnostic
  metadata, not an authorization boundary: ordinary formatting, inserted methods,
  and line reflow must not warn, fail, or require a record edit. The two
  runs are compared as per-coordinate
  **counts**, not as sets of coordinates: the coordinate is line-less, so one
  key routinely holds an accepted survivor *and* an audited timeout at the
  same time, and asking a set "is this key timed out now and was it survived
  before" answers yes on every run including the ones where nothing moved. A
  flip is a key whose timeout count rose *and* whose unkilled count fell
  *(casebook: the flip that fired forever)*. The verify's candidate preview honours this: a
  baseline row whose coordinate read `TIMED_OUT` this run is reported as protected
  by the timeout budget (not as proof of benign load), never included
  among rows prune would remove. A stale-looking
  row at a *flip-insured key* — any row of the key carrying a
  `# flip insurance` note, machine-written by `pitestModeCompareUnion` or riding
  in a hand annotation's parenthetical — gets the same honour: it is
  reported as the flap its insurance records (or, when its coordinate is
  alive at another status, as the newly-covered move the failure detail
  names), excluded from the candidate preview, and kept by prune and Update, so the
  explicit action cannot drop a row whose
  absence would fail the next solo run with an unexplained survivor. Both
  the keep and the hint are key-level, because a line-less key cannot identify which
  member moved and execution conditions can change the observed status; the row
  leaves by the union's written removal criterion, never by refresh.

  "Benign" is a boundary claim, not a shrug: `KILLED` and `TIMED_OUT` are
  both *detected*, neither is ever written to a baseline, so this flip is
  two clocks racing — the covering test reaching a failure versus the
  watchdog — over the same dead mutant, and no outcome of the race can move
  a verify or hide debt. The claim is earned per suite by the mode
  comparison above, which is what separates it from `SURVIVED -> TIMED_OUT`,
  where the race is between detection and *no detection*. **Benign here is
  only a statement about accepted-baseline arithmetic.** It does not make a
  finite `KILLED`↔`TIMED_OUT` flapper admissible timeout evidence or make its
  harness certifiable. If load decides whether a finite mutant reaches its
  killing assertion before the watchdog, repair or retime the covering path
  and re-observe it fresh under the relevant load; `pitestModeCompareUnion`
  has nothing sound to write because neither status crosses the unkilled
  boundary.
- **A changed population is announced too.** From the same stash, a fresh full run
  in which any class's mutant count moved prints the suite's total against the
  stashed one and the five classes that moved most, as `before -> after`. The date
  it gives is when a verify last wrote the stash, which a re-verify of an unchanged
  report also moves, so it is not necessarily the last PIT run. A stash holding only
  its header counts as a population of zero. Every status counts, `KILLED` included,
  because nothing else sees a narrowing that took only killed mutants: `Debt` and the
  prune previews read unkilled rows, the ownership audit whole classes, and the drift
  above timeouts. Removed code explains a drop; a drop it does not explain is a
  method exclusion, an `avoidCallsTo`, or a mutator or filter change narrowing the
  suite, the input "faster without getting narrower" needs. The line is
  lifecycle-level and stays out of the advisory summary, because ordinary code
  changes move it; a scoped, history-assisted or kept report neither prints it nor
  moves the stash.
- **Use Union for reviewed incremental acceptance; use the mode union for measured
  flips.** `pitest<Suite>BaselineUnion` appends the current unkilled rows in canonical
  form without dropping accepted rows absent from this run. That makes it the safe
  transition after killing or documenting the fresh rows reported by an existing
  baseline's gate. It seeds every added row `# untriaged`; replace that marker with
  the reviewed family label and evidence before treating the row as finished.
  For a witnessed solo-vs-gate flip, prefer `pitestModeCompareUnion`, which writes
  the observation *into* the row as a
  `# flip insurance (<per-mode statuses>)` note a later reader can re-measure.
  Update now protects current timeout budgets and literal insurance too, but an
  *uninsured* mode flip is still indistinguishable from a stable removal in one
  report and can start refresh ping-pong. Bulk-adding every `TIMED_OUT` row "to be safe"
  accepts mutants that are reliably detected today and silently stops the
  ratchet noticing if a later edit makes them genuinely survive.
- **Inspect the named coverage-phase cost before classifying a load flip.** A
  high duration is neither a timeout cause nor record evidence, but it is a
  cheap way to find harness work that can lose the race against the watchdog.
  Fixing that cost may turn the mutant into an ordinary deterministic kill;
  classification should follow the fresh result, not substitute for it.
- **Prefer removing the cause**: a fake collaborator that turns a would-be
  infinite loop into a deterministic assertion failure — a call budget, a
  bounded queue — beats leaning on the timeout. A background wait-loop whose
  interior only racing threads can reach has the loop itself as the cause:
  extract the body into a package-private **single-cycle seam**
  (`checkCycle(long awaitNanos)`, where `awaitNanos <= 0` never parks) and
  drive one cycle inline — zero threads, zero waits, and the interior's
  mutants become ordinary assertion kills instead of a flip family. The one
  mutant no seam converts is the loop condition forced always-true:
  nontermination is PIT-timeout territory by construction, so it stays
  `TIMED_OUT` — detected, stable once the interior coverage is
  deterministic, and not a missing baseline row to hunt for *(casebook: the
  check-loop seam that deleted its flip insurance)*.

  What a timeout-detected mutant costs, name it rather than absorb it: the
  watchdog observed slowness, not wrongness, so for that one mutant the
  ratchet can no longer see a **weakened covering assertion** — soften the
  test to uselessness and the timeout keeps "detecting" regardless. The
  compensating control is the audited set: one `class,method,mutator` row
  per member in `config/pitest/<suite>-timeouts.csv` (line-less so drift
  cannot churn membership; `#` comments allowed, and spacing around fields
  is normalized away, so rows may be aligned for reading), with a required
  machine-readable comment category, optional `# line` diagnostic metadata,
  and the full structural cause written per member in
  `config/pitest/README.md`:

  - `cause:liveness` is the only admissible watchdog detection: the mutated
    path has no path-owned finite completion guarantee (removed loop exit,
    reversed progress, leaked unlock, deadlock, completion contingent on an
    unbounded external event) after deterministic seams, call budgets, or
    injected clocks have been exhausted. A fixture's emergency exit — a stub
    process that eventually terminates or a harness watchdog — does not turn
    that production liveness loss into resource work; record the fixture bound
    in the README so the frame is reviewable *(casebook: the liveness label that could
    swallow a finite timeout)*. When that fixture bound is offered
    as the deterministic oracle, first compare it with PIT's effective watchdog
    (`covering-test duration × timeoutFactor + timeoutConst`). If the claimed
    oracle cannot fail first, it contributes no cause evidence: shorten it and
    re-observe history-free. A later emergency ceiling may still coexist with a
    genuine production liveness loss, but cannot prove one. A straight-line mutated
    path with no loop, retry, lock, wait,
    blocking call, or external completion dependency has no credible liveness
    mechanism; investigate test attribution, harness, and configuration instead
    of assigning `cause:liveness` *(casebook: the fixture bound that lost the race to
    PIT)*.
    A liveness defect is not thereby
    watchdog-only: first look for a synchronous reader of the mutated state —
    lock ownership or hold count, latch count, executor shutdown, closed state.
    For a reentrant lock, `tryLock()` is not an ownership probe because the owner
    can acquire it again; use `isLocked()`/hold count or another direct state reader
    *(casebook: the leaked lock with a synchronous oracle)*.
  - `cause:resource` says the mutant still completes but does too much work.
    It is a reviewer-stop, not detection. If allocation/complexity is a contract,
    assert it with a deterministic resource oracle; if that oracle also fails on
    unmutated production, demonstrate and fix the production bug rather than
    weakening the bound. If the difference is incidental, shrink or retime the
    covering input until the mutant reads reliably `SURVIVED` and argue ordinary
    accepted equivalence.
    It may remain labelled only as explicit non-certifying work while that
    disposition is in progress; it is not an admissible final timeout member
    *(casebook: the timeout whose cause still terminated)*.
  - `cause:harness` says the mutated path is finite and normally reaches a killing
    assertion, but a reviewed covering test or fixture costs enough wall-clock time
    to race PIT's watchdog under load. It is an honest non-certifying holding state,
    not a third kind of detection. Repair or retime every covering path, then prove
    the timeout gone with repeated fresh history-free observations under the relevant
    solo/gate load before removing the row.
  - `cause:untriaged` is what the seeder writes and is deliberately unfinished.
    Missing, unknown, conflicting, `resource`, `harness`, and `untriaged` categories
    warn, and strict certification refuses them. Unexplained infrastructure noise is
    not `cause:harness`; leave it untriaged until a specific finite covering-path race
    has been demonstrated. A newcomer warning's paste-ready `cause:untriaged` row is
    likewise a fail-closed draft, not a committable disposition: classify it and
    replace the placeholder before certification, or keep the finite mutant out of
    the audited set while its contract-first repair or acceptance is completed.

  Cause class and report status are separate claims. `cause:liveness` explains why
  a valid `TIMED_OUT` result can detect that mutant; it never turns `MEMORY_ERROR`
  or another incomplete experiment into evidence. If a non-advancing loop also
  allocates until the heap fails, whichever machine limit wins is not a stable
  result to bless. Make every covering path fail deterministically without relying
  on PIT's test order, or use the process's behavior-preserving **refactor it out of
  existence** outcome
  (for example, replace manual set-bit cursor arithmetic with the JDK's ordered
  traversal abstraction), then prove the old mutant is absent with a history-free
  run and remove its membership line by hand (the stale-row rule below). Refactoring
  away a mutation site does not require inventing a production bug;
  it must preserve the independently tested contract.
  *(casebook: the liveness loop that raced the heap)*

  The category makes the disposition explicit; the README still carries the
  evidence and cannot be replaced by the token. Membership and cause are key-level
  for timeout evidence: every `TIMED_OUT` observation at a listed
  `class,method,mutator` key is evaluated under that row's category. A finite
  same-key sibling observed `KILLED` or another valid non-timeout result does not by
  itself create mixed timeout causes; that result is not relying on watchdog
  detection. The key becomes unrepresentable while trustworthy fresh evidence under
  the current inputs shows distinct same-key siblings actually producing `TIMED_OUT`
  under different cause categories — for example, liveness at one site and a finite
  harness race or resource cause at another. One later `KILLED` sample does not erase
  that conflict. Repair/retime the finite covering path and establish repeated fresh
  history-free non-timeout observations under the relevant solo/gate load, or
  split/refactor/eliminate the ambiguous site. PIT's
  CSV supplies no formatting-stable discriminator with which this record can
  separate simultaneous timeout causes. `KILLED`↔`TIMED_OUT` movement alone does not
  prove the conflict. Review positive multiplicity drift and its
  line-full candidates carefully, but do not pretend a source-line number closes the
  hole. Routine population context expands full line/status detail only for keys with two
  or more current `TIMED_OUT` copies; keys with one timeout plus non-timeout siblings are
  collapsed to a count because those siblings cannot establish mixed timeout causes. This
  output compaction does not weaken positive timeout-count drift: a changed count still
  prints every current `TIMED_OUT` candidate because the line-less stash cannot identify
  the newcomer. `# line` remains a triage pointer only and changing it never authorizes or
  invalidates evidence. After their cause classification, timeout comments use the
  exact-list spelling `line N` or `lines N, M`; a range is not observed-line evidence.
  Adoption is seeded, not
  transcribed: a suite whose summary reports timeouts with no set on disk is
  pointed at `pitest<Suite>TimeoutAuditInit`, which writes the membership rows from the
  run's report (observed lines riding in `#` comments) and leaves category
  disposition plus the full cause to a person. Its output is intentionally not
  certifiable: every seeded `cause:untriaged` row must become a documented
  `cause:liveness` row or leave the set through a contract-first
  disposition. The nudge also prints the would-be member rows
  paste-ready alongside the task hint: timeout observations may change with execution
  conditions, so the run that prompted the nudge may be the only one holding them — a later
  seeding run against a clean report is rightly refused, and without the
  printed rows the coordinate that timed out is recoverable only from the
  daemon log. The seeder refuses to reseed an existing file, refuses a
  `-PmutateOnly` report like every other baseline-touching writer, refuses a
  report with nothing timed out (an empty seed would activate the audit
  with zero members to write causes for; the observation may not reproduce, so
  re-run under the conditions whose summary reported them), and, like
  every other writer workflow, combines with none of them. Seeding is not
  the only way in: a suite that has never produced a timeout can *arm* the
  audit by committing a comments-only membership file — zero members is a
  legitimate audited set, and the suite's first timeout then warns as the
  unaudited-newcomer reviewer-stop instead of surfacing as the softer
  adoption hint; the seeder's empty-seed refusal is about refusing to
  fabricate evidence, not about forbidding empty sets. With the
  file present, the verify warns on any timed-out mutant missing from the
  set — a *new* member is a reviewer-stop, not load noise; the printed row
  is paste-ready, with the line riding in a `#` comment — warns on rows
  that do not parse as three fields (named malformed, never misdiagnosed as
  a member matching no mutant), and warns on members matching no mutant at
  all (retirement hygiene) as well as members whose class-and-method appear
  together in no single README section, each matched as a whole word (a
  cause that was never written; the same soft pointer rule family labels
  follow — the method name alone was trivially satisfied, since most
  dispatch members are named `handle`, and whole-file substring matching
  stayed trivial: `run` sits inside "rerun", and a sibling member's cause
  already names the class. The unit is a markdown-heading block, not a
  blank-line paragraph — measured against the fleet's 172 audited members,
  paragraphs false-flagged 41 documented causes in the house style that
  names the class in a section's intro and argues each method in its own
  paragraph below, while sections resolved all 172).
  Admissible liveness membership must also keep earning itself: a documented
  `cause:liveness` member is validated against *all* mutants, so a key that
  exists but never times out — pasted from the wrong report, or a timeout the
  tests since learned to kill outright — would otherwise sit accepted forever.
  The verify keeps a per-member quiet counter only for those documented
  `cause:liveness` rows in `.pitest-history/`, keyed to the completed evidence
  invocation so standalone verify re-runs of one report are one observation,
  and bound to the stable completed-evidence fields that describe the observation,
  including source/classes, runtime and tool classpaths, suite configuration, Java,
  PIT/JUnit/mutation toolchain, and evidence/identity schemas. Changing any of those
  inputs restarts the streak. The loaded sava-build `pluginSha256` remains bound to
  completed evidence and certification, but not this advisory counter. If verifier or
  PIT invocation semantics change without a captured input changing, advance the
  timeout-quiet format and reset prior streaks. `cause:resource`, `cause:harness`,
  `cause:untriaged`, and undocumented rows are already non-certifying findings
  and never enter that retirement counter. It notices admissible liveness
  members with no timeout in 3+ consecutive fresh full mutation runs over
  identical inputs (the flip-family retirement criterion); a single quiet run
  is inconclusive, and a gate-load-only member is reset by gate runs, so the
  notice presumes nothing. A stale coordinate is an
  absence, never a quiet observation: it does not advance, preserve, or create a
  quiet counter. A stale interlude drops the counter rather than freezing it —
  staleness means the code moved, so quietness is re-measured from zero if the
  coordinate returns instead of argued from the old method body. The
  line-less key is also the membership check's resolution: a *new* timed-out
  mutant in an already-audited method+mutator draws no **unaudited-member**
  warning. The `# line` comments remain diagnostic pointers only; a moved line
  does not warn or fail, and no re-anchoring is required after formatting or an
  inserted method. The same-key sibling limitation is real, so positive
  multiplicity drift prints all current line-full candidates for human review
  instead of claiming a positional gate can identify the newcomer.
  Run-to-run multiplicity
  drift still prints every current line-full candidate, because the stash
  cannot identify which copy is new. Advisory only, never a failure, by
  default: any one observed timeout can be load-dependent, so classification may be
  completed between ordinary runs. For certifying runs, `-PstrictTimeoutAudit` escalates
  exactly the findings that mean the audit is not being kept — an
  unaudited newcomer, a malformed row, a missing/inadmissible/unfinished cause
  category, or a member
  whose cause was never written (the doctrine admits a newcomer only with its cause written, so a
  cause-less member is an unfinished admission, not hygiene — row-then-cause
  is a legitimate sequence *between* certifications, not during one), or a
  timeout-carrying suite with no
  set at all — to failures; hygiene
  findings (stale members and quiet streaks) stay advisory
  even there. An escalated finding is the failure, not an advisory — it is
  left out of the end-of-build summary, whose "none failed the build"
  framing must stay true. Both certification paths refuse a `-PmutateOnly`
  report outright, as the refresh flavours do: their checks are skipped
  entirely on a scoped report, so a green run would certify nothing while
  reading as a certification of the suite. Because every audit finding is advisory in the default modes,
  the build ends with a one-line-per-scope summary of the advisory findings
  it printed — a reviewer-stop nobody scrolls back to is not a stop. Self-clearing
  compatibility or input-identity resets are labeled as state-reset notices at their source
  and are deliberately excluded from that finding count.
  The audit's static half — row shape, cause category, and README
  presence — reads committed files only. `hardeningCertify`,
  `pitest<Suite>BaselineRebase`, and explicit `-PstrictTimeoutAudit` run that
  preflight before PIT; a fleet migration therefore fails in seconds rather
  than after the first full suite. `pitest<Suite>Debt -PstrictTimeoutAudit` runs
  the same committed-file check manually (one `TimeoutAudit` implementation, so
  the tasks cannot disagree): paste a row or write a cause and confirm the tool
  agrees without a mutation run. It does not evaluate report-dependent findings.
  Static validation knows no staleness, so it asks every well-formed
  committed member for its cause. For an otherwise admissible `cause:liveness`
  member, never remove it on one observation. Wait until the tool emits its **3+
  distinct fresh full-run quiet** notice for identical evidence inputs, then confirm
  the absence under the relevant solo/gate load before editing the record. That
  retirement protocol is not a grace period that makes a finite resource or harness
  flapper admissible: keep the latter as an explicit non-certifying finding while
  repairing or retiming its covering path, and remove it only after fresh
  history-free observations under the relevant modes show that the timeout is gone.
  The streak is an intentionally
  machine-local nomination, not portable evidence: never copy or merge its stash. If
  the same-input gate confirmation cannot be retained separately or run on
  that machine, keep the harmless row until a later natural gate. History-assisted
  reports are read-only previews:
  they neither replace the run-to-run status stash nor advance the three-run quiet
  counter, because cached `TIMED_OUT`/`KILLED` statuses cannot retire evidence.
  A stale row — one whose line-less coordinate no longer appears in a fresh full
  history-free report with valid committed provenance — is different: absence is not
  quiet, and no writer retires it. Remove that membership line from
  `config/pitest/<suite>-timeouts.csv` by hand and record the refactor in
  `config/pitest/README.md`; if the mutant returns and times out, it reads as
  unaudited. Timeout membership lines are hand-maintained records; the never-hand-edit
  rule covers baseline rows and provenance stamps. While provenance is invalid, the
  tool previews the absence and withholds retirement until provenance is repaired or
  rebased.
- **Flip families do not settle while their cause remains — and "the cause
  remains" is a claim to re-measure, not a fact to record once.** Mutants
  equivalent on the wire but timing-dependent in detection (socket suites
  are the breeding ground) can hold a steady state where the baseline is
  deliberately the union of observed survivals and quiet runs emit
  *permanent* stale-entry warnings. While the cause is live that is correct,
  not cleanup debt: refreshing an **uninsured** family from any single run
  bakes in that run's coin-flips and starts ping-pong; once the literal
  `# flip insurance` marker exists, Update preserves that key instead
  *(casebook: the handled-flag family that never settles)*. But the steady
  state is a holding pattern, not a destination, and the trade is asymmetric:
  a wrongly-removed union costs
  one red build and one `pitestModeCompareUnion` to restore, evidence note
  included, while a wrongly-kept union **blinds the ratchet at that key** —
  a row accepted in both statuses can never fail again, so a later edit that
  makes the mutant genuinely survive passes silently. Write each union's
  removal criterion when the union is written (N quiet `pitestModeCompare`
  cycles, or the cause removed) — and prefer removing the cause outright,
  which deletes the insurance *for* something instead of waiting it out
  *(casebook: flip insurance that outlived its cause; the check-loop seam
  that deleted its flip insurance)*.

### Three baseline-format traps

- **Status is part of the row.** A `NO_COVERAGE -> SURVIVED` flip is two
  different rows at one coordinate. A script that matches baseline rows by
  `class,method,mutator` alone — say, to remove entries absent from one run —
  lets the stale row sitting earlier in the file consume the surviving
  mutant's match and deletes the acceptance instead, leaving a baseline the
  verify rightly fails one command after it was correct. Match on the full
  row, and prefer the named writer tasks over hand-rolled scripts *(casebook: the
  status-blind prune)*.
- **Duplicate rows are sibling mutants, not noise.** A compound condition
  (`a == null || b == null`) yields several mutants with identical
  `class,method,mutator,STATUS` keys — one per operand, branch direction, or
  occurrence in the method — and the baseline keeps one row per mutant, so
  identical keys legitimately repeat (their `# line` tags telling them
  apart for a reader). The comparison is a *multiset* comparison: if two
  siblings are accepted and a third appears (or a killed sibling regresses),
  the count mismatch is flagged even though the row text already exists.
  Never hand-dedupe the file *(casebook: the sibling absorbed by its accepted
  twin)*. The verify names each extra copy `(shares an
  accepted key — sibling debt surfaced, or a NEW mutant at that key; check
  the line)` and counts it in the churn tally.
- **Hand-edited rows can silently never match.** The canonical mutator name
  strips the `org.pitest.…gregor.mutators.` package *and* the `returns.`
  sub-package; a row spelled `returns.NullReturnValsMutator` matches nothing
  and reports new forever. For an existing baseline, use the named
  `pitest<Suite>BaselineUnion` after reviewing the new rows; it appends without
  deleting unmatched evidence. Reserve `pitest<Suite>BaselineUpdate` for the first
  seed or an intentionally reviewed complete report-driven rewrite. Prefer
  `pitestModeCompareUnion` for measured flips; do not hand-roll a union.

### Line numbers are metadata, and the one hole that buys

Lines left baseline identity entirely (they had already left the audited
timeout sets, for the same reason): editing above a mutated method changes
nothing the ratchet sees, so the drift classifier, the pure-drift tolerated
pass, the pairing-outlier scan and `-PnoDriftTolerance` are all retired —
there is no drift left to tolerate. What remains of lines is metadata and one
advisory: a key unkilled *only* at lines its tags do not name draws a
**line-drift advisory** — the code the acceptance argues about has moved, or
a new mutant sits under an old acceptance. Re-read the line-free README argument
against the coordinates printed by the advisory. If the argument still applies,
run `pitest<Suite>BaselineRetag`: it refuses fresh debt, preserves every
accepted row (including unrelated unmatched ArcMutate evidence), and refreshes only
matched tags. A green `pitest<Suite>BaselinePrune` also refreshes matched tags, but
its purpose is deletion and it must not be used merely to clear this advisory when
its candidate preview is non-empty. The report-driven BaselineUpdate also refreshes
tags and carries its normal full-rewrite risk. Unions preserve existing tags and attach observed
tags to rows they add; the mode-flip union also preserves an existing row's
tag when it annotates that row. `migrateMutationBaselines` preserves recorded
tags because it has no current mutation report. The check is row-level where
the data supports it: when every row of a key carries a tag and the observed count
matches the row count, *any* unrecorded line is reported — the baseline's
multiset already fails a genuinely new sibling as a count change, so unlike
the audited timeout sets there is no new-sibling quiet case to preserve.
Partial tags or skewed counts fall back to the audit's key-level disjointness
(the skew is already failing the build or printing the candidate preview).
A tag is part of its row: the writers refresh it, and a hand-edited tag is a
hand-edited row *(casebook: the gate that ran on every amend)*.

Accepted-baseline documents have an explicit schema. Schema 1 begins with
`!sava-hardening-baseline-schema,1`; the non-comment marker makes a legacy
reader at least diagnose the row as malformed instead of silently treating an
unknown schema as a comment. From this schema-aware release onward, an unknown
version is a hard refusal on every reading path. This release also reads the one N-1 form: an unversioned
file containing current line-less rows or legacy five-field rows
(`class,method,<line>,mutator,STATUS`). Legacy line fields demote to `# line`
metadata. Unknown, malformed, duplicate, or misplaced schema markers fail
loudly on every reading path.

That marker is deliberately scoped to `*-accepted.csv`. Audited timeout sets
were introduced with their present line-less `class,method,mutator` identity;
their `# line` tags have always been ignored metadata, so there is no older
representation for this migration to guard against. They remain an unversioned,
stable membership format. A future incompatible timeout-set change needs its own
marker, N-1 reader, migration, and rollback rather than borrowing the accepted
baseline's schema name.

Normal writer tasks preserve an existing document's schema state, while a newly
created baseline starts at schema 1; merely bumping the plugin therefore does
not stamp every checkout. `migrateMutationBaselines`
deliberately canonicalizes rows and adds the schema-1 marker without a
mutation run; run it only after every root, composite, and benchmark-build pin
that may read the committed files has moved to a schema-aware release.
Whitespace-only accepted-baseline placeholders canonicalize to absence during
migration and ordinary writes: they accept no mutant and carry no review
evidence, so a schema marker would protect nothing. A comment-only document is
not empty; its local evidence, layout, and marker remain. Schema 1's
`downgradeMutationBaselines` removes only the marker from substantive documents,
preserving row spelling, comments, blanks, order, and duplicates; an empty
placeholder likewise becomes absence. Downgrade is allowlisted per schema and
refuses malformed or newly structured content, so a future schema cannot become
silently lossy merely because its version becomes current. Run downgrade and
commit the result before rolling a consumer back to the N-1 plugin. Those two
tasks are the fleet migration and rollback plan. A migration can surface old
line drift as a review prompt, but it never changes baseline identity.
Rollback is representation-preserving for substantive documents, not a
byte-for-byte inverse of migration: empty placeholders removed during migration
remain absent, which N-1 reads identically to an empty baseline.

The price, named because it is paid deliberately: **a same-key swap is
invisible.** Kill one mutant and introduce a new one at the same
`class,method,mutator,STATUS` in one change and the multiset is unchanged —
the new mutant inherits the old row's acceptance, and the only trace is the
line-drift advisory — which, being row-level under matched counts, fires
whenever the new mutant sits at any line no tag names, not only when every
anchor moved. The line-full
design did not close this hole either; it covered it with a dominant-delta
heuristic (`PAIRING OUTLIER`) that produced its own false alarms *(casebook:
the killed row recycled onto new debt at the same key — the scan that entry
motivated is retired with the churn it policed)*. A documented hole that an
advisory sometimes lights up beats a heuristic that must be argued with:
when the advisory names a key whose argument you cannot re-derive from the
current code, treat it as the swap until shown otherwise.

### When a mutant won't die — a decision tree

Step zero, for `NO_COVERAGE` rows only: confirm the block can complete. A
mutant in a throw-terminated block (see the `SURVIVED`/`NO_COVERAGE` section)
cannot be covered *or* killed by any test — assert the throw's contract,
accept with the mechanism named, and skip the tree.

Worked in this order, each step cheaper than the one after it:

1. **Strengthen the assertion toward the property, not the implementation.**
   Content equality cannot tell a reuse from a reparse — assert identity.
   A log call is only pinned by asserting the *rendered* message (parameters
   included), a lock only by asserting it is free afterwards.
2. **Identify which sibling survived.** For `RemoveConditional` pairs on
   compound conditions, one bytecode direction is usually killed and its
   same-coordinate sibling survives; the verify prints
   `[detected sibling at this line: KILLED by <test>]` on such rows — in the
   ratchet-failure listing, scoped runs, and `-PlistUnkilled` alike.
   The survivor is the *opposite* branch of whatever that test pinned —
   often an in-lock recheck or short-circuit leg that only a concurrent
   interleaving could observe. Triage it as its own mutant; do not assume it
   is the one the test was aimed at *(casebook: the sibling guessed wrong three
   times)*.
   For any `SURVIVED` mutant that an existing assertion appears to kill, do
   not infer the covering test from `numberOfTestsRun`: open PIT's HTML
   report and expand **Covering tests**. If the expected test is listed,
   compare two runs over the same scope with history disabled: first
   `-PmutateOnly=<class> -PnoMutationHistory`, then
   `-PmutateOnly=<class> -PisolateMutants`. The second command changes only the
   mutation-unit size and runs one mutant per unit. A mutant killed only in isolation points to inter-mutant test
   contamination, commonly a thread, executor, handler, or static fixture
   leaked when an earlier mutant makes an assertion fail before cleanup.
   Put teardown in `finally`/`try`-with-resources and re-run normally; do not
   accept the row or add a redundant assertion around leaked state *(casebook: the
   leaked runner that manufactured a survivor)*.
3. **Suspect the code before declaring equivalence.** A survivor that looks
   unkillable is a claim that the guarded behaviour cannot be observed —
   sometimes true, sometimes the observation *path* is broken. The campaigns
   this process comes from found double-digit real defects exactly here:
   starved dispatches, corrupted invariants, crash-on-empty edge paths —
   all wearing "equivalent mutant" as camouflage. Ask what user-visible
   promise the mutated line serves; if there is one and no test can reach
   it, the code (or its API) is the problem.
4. **Accept with a named escape.** If it is genuinely equivalent, say *why*
   in the family note and name the condition under which it would become
   killable — a fixture that does not exist yet, a concurrency harness, a
   multi-row caller. The escape is what keeps the acceptance honest when
   the code changes underneath it.

**Before step 4, ask whether the mutated line can still execute.** PIT reuses
minion JVMs across mutants, so process-lifetime state set up by an *earlier*
mutant's run of the same test is still there. Memoizing factories are the
common shape: a `computeIfAbsent` over a static cache, keyed by a constant the
test hard-codes, is populated on first use and never re-invokes the mutated
lambda again — the mutant is unreachable by construction, and looks exactly
like an equivalent one. The tell is that the mutated code is a cache-miss path
whose key the test does not vary. The fix is a fixture change, not an
acceptance: mint a fresh key per invocation so every run takes the miss path
*(casebook: the memoizing factory that could not be killed)*.

### The recurring equivalence families

Most accepted mutants fall into a handful of shapes; group the baseline by
family rather than listing rows:

- **Allocation-size only** — equivalent only when the change is an incidental
  **constant factor** and no resource contract observes it. Removing a growth
  guard, capacity check, or doubling/amortisation condition can leave returned
  bytes identical while changing the complexity class (`O(log N)` growths to
  `O(N)`, or bounded allocation to explosive allocation); that is a resource
  regression, not this family *(see “Turning equivalent mutants into killable
  ones” below; casebook: the growth guard called allocation routing)*.
- **Fast-path / alternate-path routing** — both branches reach the same
  result; a guard subsumed by a later branch is the common case
  (`if (a.feePayer()) return a;` above a `signer()` branch returning the same
  object).
- **Error-funnel redundancy** — removal reaches code that *fails* into the
  identical observable: a removed null guard NPEs into the catch that maps to
  the same error code; a removed `setStatus(500)` still answers 500 through
  `callback.failed`. Accept only after observing the funnel produce the
  identical response, and name the funnel in the note — "probably the same
  error" is the claim that rots *(casebook: the error funnel)*.
- **Equal but not identical** — a fresh instance instead of the argument;
  killable only by asserting reference identity the API does not promise.
- **Identity short-circuits** — `this == o ||` atop `equals`; removal falls
  through to a field comparison with the same answer.
- **Copy-on-write routing — accepted per-direction, never per-pattern** —
  `size() > 1 ? unmodifiableCopy : as-is` clusters split by branch
  direction: swapping one immutable collection for an equal one is
  equivalent, but the direction that lets a mutable multi-entry collection
  escape an API promising unmodifiable views is a kill — one
  `assertThrows(UnsupportedOperationException, ...)` per size converts it
  *(casebook: the copy-on-write family that split)*.
- **Defensive code unreachable in context** — note *why* it is unreachable;
  that claim is the part that rots.
- **Log emission only after contract review** — removing an incidental diagnostic
  beside independently observable behavior can be equivalent, but `# log-removal`
  is not a blanket family. A log that is the whole body of a branch may still be
  intentionally diagnostic-only, or it may be the branch's last observable effect.
  A handler installed by the application can also suppress a library's fallback log,
  making the application's emission the only remaining failure signal. Decide which
  contract applies before accepting. When the promise is “failures are never silent,”
  capture the record and assert its presence, level, and throwable — not exact wording
  *(casebook: the family label that made a real log contract disappear)*.

A cluster fitting none of these deserves a second look before accepting.

### When equivalence is cheap to verify, verify it

An acceptance note is an argument, and arguments rot with the code around
them. When the claimed equivalence spans a sweepable domain, reimplement both
variants outside the codebase, diff them over the range, and record the range
in the note — "verified equivalent over ⟨inputs⟩" survives refactors that
silently invalidate prose, and the sweep is usually minutes *(casebook: the
Newton's-method sqrt sweep)*. The sweep's other outcome is the stronger
argument: on one adoption it falsified an accepted family outright and led to
two real bugs, including a constructor hang — and showed that a fuzz harness
asserting the right properties over too small an input domain protects
nothing outside that domain *(casebook: the sweep that falsified an
acceptance)*. When a sweep is not feasible, the note says
what argument stands in for it — that is what a later reader must re-check.

### When a cluster of unkillable mutants means the design is wrong

Several unkillable mutants in one place is a signal. If they sit on logging
or output calls, the side effect is usually in the wrong layer: extract the
*construction* (a pure, assertable function — the table as a string, the log
message as a `static String`) from the *emission*, and the cluster becomes
ordinary testable code, usually leaving one genuinely equivalent
`VoidMethodCallMutator` *(casebook: System.out in a library factory; logEpoch: twelve
entries, one real equivalent)*.

Watch for a fake justification: a method that returns *its own argument* is a
`void` method with a convenience return, not "not purely an output method".
Check whether the useful-looking return value is derived from the work. Ask
what the mutants have in common before accepting them as a group.

### Turning "equivalent" mutants into killable ones

A mutant that survives because tests cannot observe the difference hints that
a *property you care about* is unasserted — grow/trim mutants in sized array
readers are invisible to result assertions but visible to
`com.sun.management.ThreadMXBean#getCurrentThreadAllocatedBytes`. If
allocation, ordering, or laziness is the point of the code, assert it.

**Content-identical does not mean complexity-equivalent.** A mutant that removes
a growth guard, reverses a capacity shift, or defeats amortisation has two common
presentations if only result values are asserted: it survives as a falsely
accepted “allocation-size” equivalent, or a bulk-input test kills it by exhausting
the heap. The latter races PIT's watchdog and reappears as a random single-coordinate
`TIMED_OUT`, not a deterministic assertion. An asymptotic gap in code whose purpose
is bounded growth satisfies “the point of the code” gate by itself. Assert it with
an input that makes the ratio orders of magnitude while remaining small in absolute
terms — for example, grow a two-character buffer to decode a short value — so the
bound fails before the heap does. Make sure the vehicle reaches the mutated path;
a sound allocation oracle around a different overload proves nothing *(casebook:
the growth guard called allocation routing)*.

**"The point of the code" is the whole gate, and it is easy to read past.**
Is the property a design goal you would defend in review — a documented
zero-allocation contract, a laziness guarantee callers rely on — or an
incidental micro-optimisation that happens to be the only observable
difference? Only the first earns the machinery; the second is an acceptance
whose reason is already written ("this branch is allocation routing only").

For incidental constant-factor routing, the harness remains a last resort and the
costs are real *(casebook: the allocation harness that flapped)*:

- PIT re-runs covering tests once per mutant, so a measurement harness
  multiplies like a sleep does.
- A discarded result can be scalar-replaced by escape analysis, erasing the
  allocation under test nondeterministically — every result needs a
  `static volatile Object` sink.
- Bounds are per-method and margins can be single-digit bytes. A thin-margin
  allocation bound is a flaky harness with extra steps, and the determinism
  section is unambiguous about which of those is worse than recorded debt.

### A suite's percentage is not a target

An accepted mutant with a written reason is a **finished outcome**, not debt.
A suite at 81% because four mutants are documented equivalents is reporting
an accurate number; driving it to 100% buys nothing — the four were closed by
outcome 3. Read a low percentage as a question: *which* mutants, `SURVIVED`
or `NO_COVERAGE`? Uncovered lines are real work; documented equivalents are
done. The suites worth attention are those whose baseline is growing, or
whose entries say "hard to test" instead of why the mutant cannot change
behaviour *(casebook: the allocation harness that flapped)*.

## Targeting policy

Target mutation suites by **package wildcard with explicit exclusions**,
never by allowlist. An allowlist silently exempts every class added after it
was written; a wildcard mutates a new class by default, and a forgotten
exclusion costs a slower run, not a blind spot. Exclude: test/fuzz/fixture
sources sharing the recompiled root, classes owned by another suite, and
deliberate opt-outs. Comments keep the local configuration readable, but a production
opt-out is certification evidence only when it is recorded through
`declineExclusionAudit(glob, reason)` as described below.

**Give exclusions a trailing wildcard** (`*Tests*`, not `*Tests`): test
classes hold nested helpers, and `*Tests` does not match
`FooTests$StubService`. **Then stop trusting the naming convention**:
top-level test-source classes are routinely named for their role —
`RecordingWebSocket`, `StubHttpResponse` — and match no `*Test*` pattern;
extracting a shared fake out of a test class is exactly the refactor that
silently adds it to the mutated population.

Exclusions must cover the **test source set**, not a naming convention. The
plugin checks: `pitest<Suite>Verify` cross-references mutated classes against
test source directories and warns, naming the classes to exclude. It warns
rather than fails because an upgrading repo already has those mutants in an
accepted baseline — fix the exclusions and re-seed; the baseline should
shrink. It is a check and not a paragraph because the trap caught its own
documenter *(casebook: scaffolding mutated by its documenter)*.

Converting an existing allowlist to a wildcard is worth doing, but size it
first: it surfaces every class the allowlist exempted, which can be an order
of magnitude more unkilled mutants — pre-existing debt becoming visible, not
new debt. Seed it, label it untriaged, work it down. Cheap lie-detector for
an allowlist: list the module's main classes, subtract what any suite's
patterns match, read what is left.

`mutationOwnershipAudit` makes that inventory executable: it enumerates compiled
production classes and fails when a class is effectively owned by no suite, when an
ownership decline has no reason, or when a decline has gone stale. A deliberate opt-out
must first sit inside a suite's target universe, be excluded there, and carry
`declineExclusionAudit(glob, reason)` naming what owns correctness instead. This audit is
available directly as `./gradlew mutationOwnershipAudit` and is mandatory under
`hardeningCertify`; ordinary `qualityGate` stays compatible with repos while they
complete whole-population adoption.

## What the ratchet cannot see

The mutant population bounds what a clean ratchet proves, and the bound has
several independent edges. Keeping them in one named inventory — rather than
scattered where each was learned — is what stops a green run from being read
as more than it is. The generic edges:

- **The mutator set** — a mutant that is never generated cannot survive; the
  next section is this entry in detail, and the mutator-blindness advice is
  its machine check.
- **The class path** — PIT's world diverges from the module path's; the
  "class path is PIT's world" section below is this entry in detail.
- **Kills come only from `targetTests`.** Integration suites, live drift
  checks, localnet-style harnesses, and anything else outside the suite's
  test pattern are invisible: code exercised only through them reads as
  `NO_COVERAGE` even when thoroughly tested. That is useful information — it
  maps which logic is verifiable in seconds versus minutes — but read such a
  row accordingly before writing a unit test that merely restates wiring.
  `excludeTestClass` removes a class from that selection deliberately, and is
  the same edge sharpened to one class: what it takes out can no longer kill
  anything here. Unlike the accidental version it must be argued at the call
  site — an unargued record fails the build — and the globs are bound into the
  report's configuration evidence, so the population bound is a written decision
  rather than a property of how the glob happened to be spelled.
- **Excluded classes never enter the population.** Every `excludedClasses`
  glob and every auto-excluded fuzz harness is a deliberate hole; the
  excluded-production-class advisory names main-source classes a glob
  swallows so the hole stays deliberate. Suite-partition handoffs are not
  findings: a class some sibling suite actually mutates — its targets match,
  its own exclusions do not — is owned, and the advisory subtracts it; a
  class every suite excludes has no owner and is named in each suite that
  swallows it *(casebook: the partition the audit called a hole)*. The check
  runs inside each real `pitest<Suite>` execution and, statically, in
  `pitest<Suite>Debt` whenever a prior run left recompiled classes behind —
  the Debt half is the quick read-only diagnostic surface.

  The targeting policy endorses a third exclusion category the scan cannot
  derive: **deliberate opt-outs** — generated bindings, vendored code, a main
  that needs live credentials. "Generated" is a judgment about what the
  classes *are*, indistinguishable from a forgotten glob by inspecting globs,
  so it is written down instead:

  ```kotlin
  mutation.register("clients") {
    excludedClasses = listOf("com.example.clients.*.gen.*", …)
    declineExclusionAudit(
        "com.example.clients.*.gen.*",
        "generated IDL bindings; correctness rides on the generator's own suites",
    )
  }
  ```

  The record is keyed by the glob exactly as written, so a glob swallowing
  fifty classes is one decision rather than fifty rows, and it keeps earning
  itself on the `declineMutator` terms: a blank reason suppresses nothing and
  is itself reported, and a record whose glob stops swallowing anything is
  reported as deletable rather than fossilising. Reach for it only when the
  exclusion is genuinely a category the ratchet should not cover — a hole you
  have not argued is still a hole, and the advisory is how you find it *(casebook: the
  advisory that named two thousand deliberate exclusions)*.
- **Generated and reflective code.** Annotation-processor output, generated
  sources, and behavior reached only reflectively carry their correctness on
  their own tests, not on the ratchet.

Each consuming repo should keep its own instance of this inventory (in
`HARDENING_NOTES.md`), naming the repo-specific edges — the suites whose
kills depend on background-thread ceilings, the feature-gated paths, the
temporary package gaps that still prevent certification, and the argued declines for
code whose correctness lives elsewhere — because the generic list above cannot know
them. The notes are supplemental context: they do not waive
`mutationOwnershipAudit`, and a package deliberately outside mutation still needs to
be targeted, excluded, and recorded with `declineExclusionAudit` before certification.

## The mutator set bounds what the ratchet can see

Targeting chooses which classes are mutated; the mutator set chooses which
*defects are expressible*. The standard groups have a blind spot landing
exactly on money-handling code: `MathMutator` rewrites primitive bytecode
arithmetic, while `BigInteger`/`BigDecimal` arithmetic is method calls those
opcodes never touch. A fee computation on `BigInteger` is invisible to
`STRONGER` — the suite is blind by construction, not undertested, and no
ratchet failure can say so, because a mutant that is never generated cannot
survive.

Since the blind spot cannot announce itself through the ratchet, each
`pitest<Suite>` run looks for it directly: the classes about to be mutated are
scanned for arithmetic calls on `BigDecimal`/`BigInteger`, and when the
matching mutator is not enabled the run warns with the trial command and the
call-site count. The scan reads the constant pool of the recompiled classes,
counts only the operations these mutators rewrite (`add`, `multiply`, `and`,
`shiftLeft`, …) so that merely formatting or comparing a Big value does not
trip it, and never fails a build. It goes quiet as soon as the mutator is
enabled — or when the decision not to is recorded on the suite:

```kotlin
mutation.register("decimal") {
  declineMutator(
      "EXPERIMENTAL_BIG_DECIMAL",
      "trialed 2026-07-21: generated 0. It rewrites only (BigDecimal)BigDecimal " +
          "arithmetic, and this package's math is movePointLeft/Right(int).",
  )
}
```

The reason is not decoration. A suppression is worth exactly the argument
attached to it, and an empty one cannot be told apart later from an oversight —
so a blank reason suppresses nothing and is itself reported. Only decline what
was *measured*: a decline recorded to quiet a warning nobody investigated is the
failure this mechanism exists to surface, and it will read as settled to
everyone who comes after.

Declines expire the way baseline rows do. Enable the mutator, or delete the
arithmetic it argued about, and the run reports the decline as deletable rather
than letting it fossilise. `NAKED_RECEIVER` is
deliberately not advised this way: fluent APIs are near-universal, so it would
fire on almost every suite, and advice that always fires stops being read.

The remedy is `EXPERIMENTAL_BIG_INTEGER` / `EXPERIMENTAL_BIG_DECIMAL`, named
per suite (they belong to no group). Before enabling: pitest ≥ 1.25.8 on
current JDKs; **trial each suite and enable only what fires** — a mutator
that cannot fire costs baseline churn and buys nothing; **record the trial
numbers with the override** in `config/pitest/README.md` so the omission
reads as measured, not forgotten. Property-asserting tests already kill
96–98% of newly expressible mutants; implementation-restating ones do not
*(casebook: EXPERIMENTAL_BIG_INTEGER trials)*.

`pitestMutatorTrial -PtrialMutators=<CANDIDATE[,...]>` scripts that trial, and
`hardeningHelp` describes its reports, its per-module tally, and its zero-fire
semantics; recording the numbers in `config/pitest/README.md` is still yours.

The launcher, tool-classpath, main-class, and managed-verbosity properties are
the supported late `JavaExec` compatibility surface for typed PIT tasks. Direct
`args(...)` and extra `argumentProviders` are refused: they can override the
plugin-owned command line without entering its evidence identity. If a needed PIT
option is missing, add it as a first-class typed, validated, evidence-bound option
instead of bypassing the model.

The same blindness has a structural sibling: **fluent APIs**. A call whose
return type is its receiver type is an expression, so `VoidMethodCallMutator`
never fires on it — a builder-style header write, a `StringBuilder.append`
chain, `String` slicing. `EXPERIMENTAL_NAKED_RECEIVER` (replace a call with
its receiver) makes the dropped call expressible; the same trial-and-record
protocol applies, and in three suites it fired 22 times at zero baseline
cost, twice exposing genuinely untested response headers *(casebook:
EXPERIMENTAL_NAKED_RECEIVER trials)*. When auditing a suite's blind spots,
ask what the mutated code's statements *return*, not only what they compute.

## The class path is PIT's world

PIT minions run tests on the class path. A repo whose tasks otherwise run on
the module path therefore hardens code in a world where `module-info`
services, exports and readability do not exist, and the divergence cuts both
ways: a module-descriptor `provides` clause is invisible to a minion's
`ServiceLoader` (tests that discover implementations that way fail under PIT
with a misleading "did not pass without mutation"), while a test-resources
`META-INF/services` file is honored by the minion but ignored by the
module-path `test` task — a harness whose *pass/fail* depends on which task
ran it, which is never committed *(casebook: PIT's world is the class path)*.

For real (main-source) services the resolution is the standard dual
declaration — `module-info` *and* `META-INF/services` — which is also just
correct packaging for a library classpath consumers can load. For test-only
providers, **probe and branch**: register fixture providers in a
test-resources `META-INF/services` file, then have the test probe
`ServiceLoader` once and assert the correct behavior for whichever world it
woke up in — providers found (the class path, so PIT: resolution, filtering,
and the wrong-provider rejection all execute and their mutants are killable)
or none found (the module path: the no-provider error, message included).
Pass/fail stays deterministic in both worlds, which is what the
never-committed rule actually forbids — environment-dependent *results*, not
environment-branched assertions. Nest the fixture providers inside the test
class itself: a top-level fixture matches no `Test*` exclusion and silently
joins the mutated population. The first consumer to try this killed a
six-row family that had sat accepted as unreachable in-harness for three
weeks, its named escape ("a blackbox test module with its own descriptor")
one capability larger than what the kill needed — the second such acceptance
disproven by just trying the harness, which is what the expiry-date rule in
the triage section is about.

That world is built by recompiling **every** main and test source into one
class-path root, which makes a git-ignored source file a parity hazard: it is
compiled on the machine that has it and absent everywhere else, so the tools
see a different class path per checkout, and a clean certification refuses it
outright, because the captured tree does not bind its bytes (Lifecycle). The
rule is about location, not exclusion: git-ignored scratch sources, the
`Integ.java` drivers written to try something quickly, never sit in a
hardened project's `main` or `test` source set. The plugin reads nothing
else: the evidence inventory and the PIT and Jazzer recompiles take those two
source sets alone, so a third source set in the same project is invisible to
every suite and certification. Register one per hardened project as a
`scratch` JvmTestSuite at `src/scratch/java`, git-ignore the tree, disable
its test task, and, in a build that declares the dependency analysis (README,
Dependency analysis), tell it to ignore the source set so `check` never
compiles it; the programs keep their package and with it
package-private access to what they try out, which a separate project cannot
give them under JPMS (a module cannot share a package with another), and the
IDE runs them from there as before. A hardened project then carries no
`recompileExcludes` entry and no class exclusion for them.
`hardening.recompileExcludes = listOf("Integ.java")` remains the narrow patch
for a file that has not moved yet: it drops such files from the recompile by
file name (a suite's `excludedClasses` only keeps them out of the *mutant
population* — the class is still on the path, still loadable, still able to
drag a dependency in), and it leaves them in the evidence inventory, so a
clean certification still refuses them. Anything a build contract depends on
belongs in the repo instead.

## Test conventions for new or changed API

- **Value, null/empty, and wrong-type cases** for every reader; type-guarded
  reads need the mismatch path exercised in both directions.
- **Position-after assertions**: any method that skips or consumes input gets
  a test that reads a known value *after* it — correct results at a wrong
  position are the iterator bug class tests most often miss.
- **Both case-fold directions and exact-length boundaries** for string/span
  matching (upper-vs-lower and lower-vs-upper are different code paths;
  `ǅ`-class titlecase chars break naive folds).
- **Parameterize across input sources** (byte- and char-backed iterators):
  behavior can legitimately diverge per source; pin both or document why
  either is accepted.
- **Allocation bounds** where zero-alloc is the contract (see above).
- **Assert the guard's own message when its fallback throws the same type.**
  A bare `assertThrows(ArithmeticException.class, ..)` cannot tell an
  explicit overflow guard from its absence when the unguarded path ends in
  `longValueExact()` — pin the message or give the guard its own type.
- **Drive both branches of every sentinel substitution.** For
  `x == null ? sentinel : x`, the absent case alone passes even if the method
  ignores its argument; the present case alone misses a dropped substitution.
  Assert both — and that the *other* positions did not move.
- **Records with array components compare by identity.** `assertEquals` on
  such a record is an identity check dressed as a value assertion. Compare
  scalar fields and `assertArrayEquals` the arrays.
- **Stubs return distinguishable, non-default values.** A fixture method
  returning null, 0, `""`, `true`, or an empty collection makes the
  corresponding return-value mutant equivalent by accident wherever that
  value flows — the rule already named for clocks (non-zero origin)
  generalized to every stubbed return *(casebook: the stub that returned
  the mutant's value)*.
- **"Wire-invisible" configuration is usually observable through an injected
  recording collaborator.** An executor preference, a thread-pool binding — a
  recording wrapper that delegates and counts turns "no test can see this"
  into an assertion; three such acceptances became kills that way. For
  trivial log emissions, capturing the log stream (a JUL handler) is the
  cheap alternative to the extract-construction refactor and pins a real
  contract: failures are never silent. In a modular repo the unlock is one
  line — `testModuleInfo { requires("java.logging") }` — and it applies to
  `System.Logger` emissions too, whose default backend is JUL: attach a
  handler to `java.util.logging.Logger.getLogger(<same name>)` and assert
  the record (its `getThrown()` pins *which* failure was reported).
- **Build the client under test inside the test body, not in a field.** With
  `PER_CLASS` lifecycle a field-initialized client is constructed once, so
  PIT attributes the builder's and constructor's coverage to whichever test
  happens to run first — which can never pair a URL-wiring or configuration
  mutant with the test that drives that URL, *even when the harness asserts
  every path*. The mutants read `SURVIVED` with a test count that never
  includes the right test. It is the unstable-field-initializer coverage
  problem (see the wandering-kill-count section) wearing a REST-client
  costume: one `urlWiringIsCoveredFromInsideTheTest`-style test that builds
  the client in the test method restores the pairing *(casebook: the client
  built in a field initializer)*.
- **Reach for package-private, not reflection, when a test needs an
  internal.** Same-package tests see it, a rename fails at compile time
  instead of runtime, and reflective indirection is exactly what makes a
  mutant's effect unobservable.
- **When a test you believe in will not go green, suspect the code before you
  soften the assertion.** This is where the practice pays: real bugs surface
  as assertions that cannot hold, not as mutant kills *(casebook: six bugs
  from unsoftened assertions)*.

## Fuzzing

Fuzz targets are smoke tests at the default 60s; real exploration is longer
runs via `-PmaxFuzzTime`. Every finding becomes two artifacts: a minimized
input committed to the seed corpus, and a named regression unit test. A crash
fixed without both is a crash that can return.

**A finding that cannot be fixed yet still gets its regression test — a
failing one, committed `@Disabled`.** The test asserts the *correct*
behavior, so it fails while the bug lives; disable it with the finding's
identifier as the reason and un-ignore it when the fix lands. The opposite
pattern — asserting the buggy value so the suite stays green — makes the bug
look intended and is exactly how findings rot. Keep a findings record with
the same lifecycle rule the Rust adaptation proved out: a finding leaves the
record only when it is fixed (delete the `@Disabled`, keep the test) or
argued not-a-bug in writing.

**Silence operator diagnostics by the logger's declaration site, not the
class that logs.** A parser that logs each failure at ERROR with the full
document floods a campaign into gigabytes, so harnesses silence it through
the JUL backend — but the name that matters is where the `System.Logger`
field is *declared*: a logger inherited from an interface carries the
interface's name, while JUL's formatter prints the *source class*, so a
silence keyed to the class you see in the output compiles, looks right
against the very lines it fails to suppress, and silences nothing. Verify a
silence by running the harness and seeing zero lines — never by reading the
log format *(casebook: the silence that named the wrong logger)*.

**A long campaign writes to a file, and a fuzzer that stops printing may be
frozen, not finished.** Each installed fuzz task writes byte-exact, separate child
streams to a fresh
`build/reports/fuzz/<target>/attempt-<unique>/{jazzer.stdout,jazzer.stderr}.log`
directory and retains partial logs on failure. A run starts by removing what its own task
wrote in earlier attempt directories that no running task holds: the logs, the record and
the lock of each attempt whose `attempt.owner` names the task's project directory, its task
path and that directory's path, and the directory itself once it is empty. Anything else in
the log directory stays as it is, and an attempt from an earlier plugin version carries no
record, so it stays until the build directory is cleaned. Nothing reads a raw log after its run,
and a target that logs a warning per input can leave tens of gigabytes a run. This is
diagnostic output under a trusted Gradle build-output directory, not a hostile-filesystem
security boundary. A
retained-log I/O failure is
remembered while the child pipe keeps draining, then fails the task instead of allowing a
successful receipt to advertise a partial file. SHA-256 and byte counts are accumulated
as each raw stream is retained, avoiding a second read of potentially very large logs
when the receipt is written. Once a stream reaches 1 GiB (1,073,741,824 bytes), the task
prints one large-log advisory with its path and byte count and continues retaining every
byte. Configure suppression of expected fuzz-input warnings in the consumer's fuzz
harness or logging configuration; the plugin does not filter retained evidence. Either
captured stream may be empty when the target writes its console output to the other stream;
an empty file is recorded as zero bytes with SHA-256
`e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`.
libFuzzer prints progress to the launching pipeline;
when the consumer dies, the next progress write blocks forever inside native
code and the JVM parks `RUNNABLE` in `startLibFuzzer` — by thread state
alone, indistinguishable from a healthy quiet stretch. The tell is the CPU
delta: a fuzzing JVM accumulates CPU continuously, a frozen one stops cold.
Use those direct task-owned files rather than routing the only copy through a consumer
that can die mid-run. And a killed campaign dumps each in-flight input as a
`crash-<hash>` artifact — one per parallel target, all stamped the kill
moment, reproducing nothing: dump-on-death, not findings; replay against the
harness before treating them as crashes *(casebook: the fuzzer frozen by its
own stdout)*.

**Replay the corpus inside `check`.** A committed corpus that only runs when
someone remembers to fuzz is a directory of files, not a regression suite;
feeding every seed through the harness costs milliseconds per build. The
plugin generates the replay: every fuzz target with a `seedCorpus` gets a
`<Harness>SeedReplayTest` in the test source set, so the corpus runs inside
`test` — and under PIT, where the replay participates as a killer. The
generated test resolves a corpus under the test resources as a classpath
resource (hermetic under any working directory; anything else falls back to
its configured path), replays only regular files, and **fails on an empty
corpus** — deleting every seed is exactly the rot the replay exists to
catch, so it cannot pass silently. Repos carrying hand-written replay
classes can delete them once nothing in them exceeds that. Where a seed came
from is said in the commit that adds it, and what a seed is meant to prove is
pinned by a test. Notes stay out of the corpus directory, where a file would
itself be fed to the harness as a seed.

A target that declares **no** `seedCorpus` gets none of that, and used to get
it silently: no replay test, nothing re-run by `check`, and a
`fuzz<Target>Minimize` that fails only when someone happens to reach for it.
Since a fuzz target whose findings are never replayed is the exact rot the
replay mechanism exists to prevent, a project with a target that has neither a
`seedCorpus` nor a reasoned decline fails `test`, `check`, every task that
compiles the generated replay tests, every `fuzz<Target>` and
`fuzz<Target>Minimize`, and `fuzzAll` as a refused campaign, naming every such
target with the one-line fix.

**Landing a fuzz target in a mutated package changes the suite in the same
build, in two directions.** The harness class itself leaves the mutant
population automatically: every registered target's class (plus its nested
classes) is appended to every suite's `excludedClasses`, because a mutated
harness weakens the fuzzer and can never be product risk — no hand-written
`*Fuzz*` exclusion row needed, and no silent gap when a suite registration
predates the module's first harness. The generated `<Harness>SeedReplayTest`,
though, matches the usual `*Test*` targetTests and joins the suite as a
killer immediately — seeds reach code no hand-written test covers, so expect
`NO_COVERAGE` rows to flip to `SURVIVED` and surface as new-unexplained churn
on the next verify. That is the replay doing its job: the flipped rows were
never-observed behavior, now observed and undetected. Kill or triage them
before refreshing — the flips are precisely where a targeted test is
cheapest to justify.

**A corpus does two independent jobs, and only the first is about the input
format.** A *bootstrap* corpus buys coverage a mutator would take too long to
reach alone — a transaction whose header, offsets, and lengths must all agree
before any body-walking code runs. A *regression* corpus is where a finding
lands: a committed reproducer replayed by `check` is how a fixed crash stays
fixed, and that holds whatever the format looks like. So "a mutator reaches this
format from scratch" is a sound answer to the first question and no answer at
all to the second — a target with nowhere to put a finding cannot satisfy the
seed-plus-named-test rule above. Expect a regression corpus to change no
mutation score; that is not what it is for. Where neither job applies, record it
with `declineSeedCorpus("...")`, under the same terms as a declined mutator: a
blank reason suppresses nothing, and a decline on a target that later declares a
corpus is reported as stale.

**Minimize the corpus with the tool, not by hand.** `fuzz<Target>Minimize`
wraps libFuzzer's `-merge=1`: it keeps only the inputs that add coverage,
smallest first. By default the only source is the committed seed corpus —
pure dedup, a no-op on a corpus whose every seed earns its place.
`-PadoptLocalCorpus` adds what the local `fuzz<Target>` runs accumulated
under `build/` as a second source, folding locally found interesting inputs
into the committed set — deliberately opt-in, because a long local campaign
can contribute megabytes of hash-named files, and because smaller local
inputs can displace a *named* seed whose coverage they replicate. The merge
writes to a staging directory and the seed corpus is replaced only from a
non-empty result, so a failed merge cannot wipe a committed corpus; seeds
whose content survives keep their committed file names (corpora name seeds
meaningfully — an account address, a minimized finding), and only genuinely
new inputs arrive under libFuzzer's hash names. Review the diff before
committing: that review is what catches a hand-made seed being dropped, and a
removed seed whose purpose no test pins is lost silently.

That name-keeping guarantee has one hole libFuzzer digs itself: any input
longer than `max_len` is silently truncated on load, so a committed seed
larger than the target's `maxLen` reaches the merge as a clipped copy with a
new hash — which would be adopted hash-named while the named original is
deleted, degrading exactly what the seed pins (a depth-bound probe fell below
the bound it probes). The same truncation applies on every `fuzz<Target>`
run: the campaign explores the clip, not the seed. Both tasks therefore
refuse up front when a committed seed exceeds `maxLen` — raise the cap to
cover the largest committed seed, or re-minimize the seed deliberately
*(casebook: the seed clipped by its own max_len)*.

**When a reference implementation would re-derive the same bugs, generate
the oracle instead.** For a parser whose natural differential partner is
just the same scanner written twice, build the *input* from fuzz-chosen
tokens and construct the expected output alongside from each token's
documented meaning — ground truth by construction. The design obligation is
token independence: no token may change the meaning of its neighbor (end
every token on a character that cannot open an escape or pair with a
following delimiter). One such harness ran 154M executions against a
placeholder formatter with the substitution semantics as the oracle.

**When one thing has two representations, fuzz the differential** — two
parsers for one config, an encode/decode round trip, a fast path beside a
reference path: require the two to *agree* (or both to reject). Crash-only
fuzzing cannot see a wrong answer *(casebook: the config differential
harness)*.

### Local fuzz campaigns

Fuzzing is an explicit local campaign, not a scheduled-workflow obligation. Run every
target registered in a project with:

```shell
./gradlew --continue fuzzAll -PmaxFuzzTime=900 -PmaxParallelFuzzTargets=4 \
  --parallel --configuration-cache
```

`fuzzAll` derives its dependencies directly from the `hardening.fuzz` registrations,
so adding a target cannot leave a hand-maintained task list stale. It writes
`.pitest-history/local-fuzz.tsv` after all selected targets succeed. That machine-local
receipt deliberately survives `clean`, including a later `clean hardeningCertify`
*(casebook: the clean proof that erased the fuzz proof)*.
Starting the next campaign creates `.pitest-history/local-fuzz.running` before any target
runs and preserves the prior TSV as last-known-success evidence. When a campaign ends without
a receipt, because a target failed or the build was cancelled, the end of the build replaces
its active `starting`/`session` state with a retained `refused` reason; that is a terminal
campaign record, not evidence of a still-running or abandoned process. A killed process
cannot, and leaves `session`, which still marks an incomplete attempt. Receipt plus
marker is not a completed current campaign. Success
publishes the new receipt before clearing the sentinel. Consumers, including the release
runner, must require the receipt and the absence of the sentinel. If the owned sentinel
cannot be restored after path interference, the plugin deletes the TSV fail-closed.
An OS file lock held for the full aggregate invocation rejects a second `fuzzAll` before it
can overwrite the first campaign's sentinel or receipt; parallelism belongs inside one
owned campaign through `-PmaxParallelFuzzTargets`, not through competing Gradle processes.
The release runner requires the receipt without the sentinel and copies it into its
immutable bundle. `--continue` lets independent targets finish after one finds a failure;
Gradle still exits non-zero.
Run one `fuzz<Target>` directly for focused iteration.

Schema 5 retains the existing `target` execution-count rows and adds two rows per target:

| Row | Fields after the target task name |
| --- | --- |
| `targetObservation` | Elapsed milliseconds, absolute attempt directory, stdout bytes, stdout SHA-256, stderr bytes, stderr SHA-256 |
| `targetSource` | Source SHA-256, Git state, Git commit, Git tree, Git status SHA-256, Git-relative project directory |

Source identity hashes the names and bytes of main/test source-set files (including
resources), the configured committed seed corpus, project/root build scripts and
`gradle.properties`, root settings scripts, and the conventional root
`gradle/libs.versions.toml`, `gradle/sava.properties`, and `gradle/modules.properties`.
The content fingerprint uses `PitestEvidence.fingerprint`
with paths relative to the applying project. It includes dirty file contents; Git status
SHA-256 hashes porcelain status only. Git state may be `clean`, `dirty`, or `unavailable`;
the latter uses `unavailable` for all four remaining Git fields. When Git reads `clean`,
a target refuses source inputs absent from the captured tree, exactly as certification
does; outputs under the build directory are exempt. Each target checks its
source identity before and after execution and refuses a receipt when those observations
differ. Targets carry separate identities because generated sources can change between
targets. This inventory is not a complete snapshot of dependency jars, compiler inputs,
custom build logic or the evolving local corpus, and endpoint checks do not prove files
stayed unchanged throughout a run. Git status is repository-wide, including non-ignored
writes outside the applying project. A change that remains at a target's ending check
can refuse its receipt; for example, a Jazzer `slow-unit-*` artifact written to the project
working directory. Configure the consumer's artifact paths or ignore rules before a long
campaign. Writes that occur and revert between the two checks are not detected by these
endpoint comparisons.

Raw-log hashes identify bytes retained during capture. The files remain mutable diagnostic
outputs and may be removed by `clean` even though the receipt survives. Receipt publication
does not reread them or claim they are immutable. A later independent verification of
retained files must hash their current bytes. The local campaign wrapper accepts schemas
4 and 5 so existing bundles remain verifiable, and copies the receipt without copying or
rehashing these per-target files. The wrapper still retains and hashes its own full
console log separately. Older wrappers that accept only schema 4 need the updated parser
for new campaigns.

`-PmaxFuzzTime` is a budget **for each target**, not for the aggregate.
`-PmaxParallelFuzzTargets` explicitly bounds concurrent fuzz children across all selected
projects (default `1`). Choose a value the machine can sustain; `4` is a reasonable review
starting point on a machine with at least four genuinely available cores. The configured
width is part of the receipt beside every achieved execution count, so a faster parallel
campaign is not mistaken for a serialized one. In a multi-project build, each project's
start line reports its target count; the displayed concurrency limit is shared across the
selected projects. Do not combine mutation certification and fuzzing in the same invocation:
PIT and corpus rewrites retain their exclusive slot because CPU saturation can turn mutation
timeouts into load evidence *(casebook: eight per-target minutes compressed into one)*.

A passing aggregate receipt proves work, not merely task completion. Each campaign target
must emit exactly one positive libFuzzer terminal `Done N runs in S second(s)` observation.
The typed task parses that count directly from the live child stdout/stderr while teeing
the bytes unchanged to separate per-target logs; it does not recover evidence from those
mutable diagnostic files. A standalone `fuzz<Target>` still streams every byte to the
console. `fuzzAll` defaults to task-qualified start, `INITED`/`pulse`/`DONE`, completion,
failure, and log-path lines so parallel target progress remains useful without thousands of
`NEW`/`REDUCE` updates. `-PfullFuzzOutput` restores raw aggregate console streaming for an
outer runner that already redirects it to an immutable file. The ignored inner TSV and the
release runner's immutable outer bundle bind every target's achieved
execution count and their exact total. Missing, duplicate, zero, inexact, or cross-layer
inconsistent counts or a mismatched parallelism declaration refuse the receipt. A standalone `fuzz<Target>` remains useful for
iteration but creates no aggregate proof.

A consumer's own fuzz certification must run every registered target against the exact
candidate plugin binary, mark the current attempt incomplete before execution, and retain
immutable, commit-bound evidence. A local campaign is sufficient; no soak window or scheduled
workflow is required. The `sava-build` owner instead relies on the relevant local adoption
passes already performed during development; its release mechanics live in the
[sava-build README](README.md#local-adoption-and-releasing), rather than being
copied into consumer or policy documentation.

`fuzzWorkflowInSync` remains only as a compatibility no-op for older consumer scripts.
It is not part of `check`, and the plugin neither requires nor validates a GitHub fuzz
workflow. A project may still schedule extra campaigns on its own terms, but that
schedule is not certification. Every finding still becomes both a committed seed and
a named regression test before the fix is considered complete.

## Determinism requirement

The ratchet compares runs, so kills must be deterministic. **Fixed seeds
always** — an unseeded random test kills a different fringe of mutants each
run and flaps the baseline. **No real waits** — PIT re-runs covering tests
per mutant, so one sleep is multiplied by the mutant count, and waits are
also what makes kills non-reproducible; if `qualityGate` gets slower, look
for a reintroduced wait first *(casebook: unseeded floats and real waits)*.

**Prefer a clock seam to a prohibition.** A `NanoClock`-style interface with
`nanoTime()` and `sleep(millis)`, injected through every factory (clockless
overload defaulting to the system clock), lets a test clock advance time
*only when the code under test sleeps* — pacing and backoff become an exact
function of the delays requested, and timing assertions become equalities.
Two mutation-specific details:

- **Give test clocks a non-zero origin.** A clock starting at 0 makes every
  "start timestamp mutated to 0" mutant equivalent by accident of the
  fixture. One literal fixes it.
- **Carry both readings.** If the interface derives wall-clock millis from
  monotonic nanos by default (system implementation overriding with the real
  epoch clock), a test clock implementing `nanoTime()` alone advances both
  coherently, and no mutant hides in a mixed-source comparison.
- **Trace the seam into the subject.** A `TestClock` observes only calls routed
  through that instance. Injecting it into a collaborator while constructing the
  subject through a clockless overload that defaults to `NanoClock.SYSTEM` makes
  `clock.sleeps` assertions vacuous. Before interpreting one, prove the mutated
  path receives the clock or budget the test observes *(casebook: the clock the subject
  never received)*.

**Socket harnesses add their own determinism rules.** Test clients name
`127.0.0.1`, never `localhost`: a client resolving `localhost` may try `::1`
first and reach a *different JVM's* wildcard bind on the same port number —
no bind conflict, just wrong answers that only reproduce under parallel
module runs *(casebook: cross-talk on ::1)*. A failure that appears only in
parallel runs is an isolation bug to chase before it is a regression.

**A flaky harness is worse than recorded debt.** A sleep-ordered or
spin-waiting test that kills a mutant *most of the time* puts the ratchet
back into the state this document exists to prevent. If the interleaving
cannot be made deterministic, record the mutant and say why.

### A wandering kill count is a defect to chase, not re-ratchet past

An unkilled count that differs between invocations with no code change is
broken somewhere, and refreshing the baseline bakes in whichever run wrote
it. `TIMED_OUT` flips (above) are one mechanism; two more:

- **`@Execution`/`@TestInstance` on an abstract base not reaching concrete
  subclasses** — version-dependent: JUnit 6 marks both `@Inherited`, older
  lines did not, and `@Execution` is moot without parallel execution. One
  `javap` of the resolved jar settles it before any test restructuring
  *(casebook: @Inherited is version-dependent)*.
- **Coverage attributed to a field or static initializer is unstable.** A
  factory reached only through a `static final` initializer flaps between
  killed and survived. Call it from inside a `@Test` — which usually yields
  a real assertion for free.

An implausibly *quiet* run is the same defect from the other side: after a source edit,
treat zero baseline drift as suspect until the log shows the PIT recompile executed
rather than UP-TO-DATE, and never edit sources while a build that will certify them is
running *(casebook: the green run against stale classes)*. The recompile is now never
UP-TO-DATE against source bytes other than the ones it compiled, and a PIT run refuses
to start on a class tree the recompile has not vouched for, or with the recompile
excluded from its graph — the states a failed or skipped recompile leaves — so that
tell is caught before PIT runs; the rule about editing during a build stands.

Convergence is checkable, and the plugin scripts it: `pitestConverge` runs
every suite twice in one invocation — snapshotting and clearing the reports
between rounds, so that round two cannot read anything round one left behind:
`pitest<Suite>` is `@UntrackedTask` and always makes a fresh attempt, but an
attempt that fails partway leaves its files in place, and a round diffed
against those is diffed against a corpse — and diffs per-mutant statuses,
failing on flips that cross the
unkilled boundary. Both rounds follow the normal suite's effective launcher,
tool classpath, main class, and verbosity; otherwise a process-toolchain delta
could masquerade as mutant flapping. With an arcmutate licence active it refuses
to run without `-PnoMutationHistory` — assisted runs agree by construction.
Know what a green converge proves: both rounds run in the same serialized mode,
so zero flips demonstrates run-to-run determinism only — solo-vs-`qualityGate` load
flips are exactly what it cannot see. `TIMED_OUT` flapping appears between a
quiet run and a loaded one, never between two quiet runs, so two quiet runs
agreeing proves the weaker thing.

The mode comparison is scripted too. `pitestModeSnapshot -PpitestMode=<label>`
stashes the current reports under a label and **clears them** — not
optional. Not because Gradle would serve the task up-to-date; `pitest<Suite>`
is `@UntrackedTask` and re-runs whenever selected *(casebook: the fresh task Gradle
called up-to-date)*. Because a failed or
interrupted attempt leaves its report leaves behind, and an uncleared second
label would compare against those rather than against its own run. It refuses a
partial report set (a suite would be diffed against its absence) and a
history-assisted report (a reused status is not an observation of the
mode). `pitestModeCompare` then diffs **per-mutant status** across every
stashed label, keyed line-lessly on `(class, method, mutator)` with statuses
compared as sorted multisets per key — the baseline's own key shape, so an
insurance row written here is a row the verify's comparison recognizes —
strictly stronger than sub-totals, and it names which key moved:

    ./gradlew <every pitest suite> pitestModeSnapshot -PpitestMode=solo -PnoMutationHistory
    ./gradlew qualityGate pitestModeSnapshot -PpitestMode=gate -PnoMutationHistory
    ./gradlew pitestModeCompare

Benign flips (`KILLED` <-> `TIMED_OUT`) are counted and tolerated. A flip
crossing the unkilled boundary is exactly the row the `TIMED_OUT` section
says belongs in the baseline: the compare fails naming each one unless it is
already insured there with the literal `flip insurance` marker — baseline
multiplicity alone is not persistent insurance, because an unmarked row can
become tomorrow's prune candidate. Siblings still count: per gated status a
key needs as many marked rows as the widest mode observed, and one row cannot
insure two flipped siblings. `pitestModeCompareUnion` first annotates deterministic
existing rows, preserving their family label, note, and `# line` tags, then
adds only a true multiplicity shortfall. Every selected row gains
`# flip insurance (<per-mode statuses>)` (or the same evidence appended to its
existing note), so a later reader can re-measure it and prune recognizes the
same literal marker. Newly added rows carry the lines observed in the
snapshots so the verify's row-level drift advisory covers them (an untagged
row would drop its whole key to the partial-tag fallback, weakening the check
for its siblings too). Two runs can match in total while disagreeing about
which mutants died; the headline number is not the check.

**Sweep for accepted rows that match nothing in any mode** while you have the
data: per-run stale warnings get dismissed as solo-vs-gate mode noise, so
diff each `<suite>-accepted.csv` against the union of unkilled sets across
all runs — rows matching in *no* mode are widening the gate for nothing;
`pitestModeCompare` prints this sweep over its snapshots automatically.
And **revisit rows unioned for a flip once you remove the cause** (a clock
seam, a suite split): they still match real mutants, so no warning will ever
fire on them; only re-measuring tells you the insurance now covers nothing
*(casebook: flip insurance that outlived its cause)*.

### Invalid execution outcomes are not mutation results

Three recurring signatures cannot be treated as mutation results *(casebook:
MINION_DIED, worker EOF, and the daemon log)*:

- **PIT `MINION_DIED` during coverage generation** — the coverage minion's
  ~10s socket handshake timed out; upstream, intermittent, no exposed knob
  (`--timeoutConst` is per-mutant test time, unrelated). On macOS one cause is
  shown: the minion had connected to another program that listened on PIT's
  port *(casebook: the minion PIT never heard from)*. It fails *before any
  report is written*, so it can fail a build but never poison a result. On
  macOS the plugin repeats that shape once itself (below). On any other host
  re-run the suite; after a repeat that failed too, read both attempts' logs
  first.
- **`java.io.EOFException` from a test task** — the forked worker JVM died
  abruptly; no `hs_err` file means killed from outside, not crashed.
  One-shot; re-run.
- **`RUN_ERROR` on individual mutants** — the same shape per-mutant, observed
  often first under multi-suite load (but a quiet solo occurrence is possible).
  The report is refused rather than letting PIT's
  detected score turn infrastructure failure into certification. The refusal prints
  every offending CSV row, and `pitest<Suite>Debt` repeats those rows while falling
  back to the committed baseline for its read-only tally. Save that coordinate (or run
  Debt) and the attempt's `pitest.stderr.log`, which sits beside the report, before a
  re-run replaces them. `RUN_ERROR` alone diagnoses neither
  load nor memory and never justifies retuning the suite. The refusal prints the load
  average and CPU count measured at validation as context beside the coordinates; add
  PIT/minion RSS when you have it, then repeat once history-free, without waiting for a
  quiet machine, unless the refusal says the run was already the plugin's own repeat
  (below). PIT writes this row for several kinds of minion failure, and that log
  tells one kind apart: at `Minion did not start or died during analysis` the minion's
  process ended while PIT's parent still waited to hear from it. Where that minion never
  received its work, which is every such death traced so far, the row names the mutant
  PIT marked as it launched the minion, not one whose tests ran, so nothing about that
  mutant or its tests follows from it *(casebook: the minion PIT never heard from)*.
  Recurrence localizes a repeatable observation, not its cause: a stable mutation-unit
  partition can repeatedly attribute an aggregate-contention minion death to the same
  reported coordinate *(casebook: the load average that explained nothing)*. Compare
  fresh history-free full-suite attempts with
  `-PmutateOnly=<class> -PnoMutationHistory`. If the class-scoped batched run kills
  reliably while the full suite fails at a stable analysis point, investigate the
  broader population, unit packing, and cross-class effects rather than declaring the
  mutant defective or load proven. If scoped batching and `-PisolateMutants` disagree,
  the mutation-unit boundary matters: inspect leaked state first, then packing,
  process, and measurement overhead. For per-process progress run
  `pitest<Suite>Diagnostic` full and with `-PmutateOnly=<class>`; read its retained
  stdout and stderr separately. The last announced unit/mutation narrows where the
  worker stopped, not why, and the two streams establish no total order. Those
  comparisons are diagnostic only;
  only a clean fresh full unscoped run can support records or certification. Reduce
  `threads` for measured aggregate contention or set
  evidence-bound `minionJvmArgs` only when PIT's preceding output specifically
  diagnoses a process-resource or insufficient-memory failure; a generic minion
  death is not that diagnosis.

**On macOS the plugin repeats one shape, once.** A full-scope `pitest<Suite>` run,
alone or under `qualityGate`, a record writer or `hardeningCertify`, whose PIT log shows
a minion that ended before PIT heard from it is run once more by the same task, at
once. In the coverage phase that is the minion's own `Read timed out` followed by
`MINION_DIED`; in the mutation phase it is `Minion did not start or died during
analysis` once for each `RUN_ERROR` row, for at most five rows, with nothing else
invalid in the report or the log. A port PIT was given and another program held
produces exactly this. In the mutation phase a minion killed before it connected
looks the same, so the repeat is never silent: the task says what it discarded, the
build's advisories count it, and a suite that keeps needing it is recurring. Nothing
of the first attempt is evidence. Its logs and report move to
`build/reports/pitest-rerun/<suite>/`. The repeat is a new attempt with an identity of
its own, in the history mode the run was started in and with the history file as the
first attempt found it, and the report, its evidence and a certification receipt hold
the second attempt alone. The repeat is not repeated: if it is invalid too it fails as
any invalid run does, and the refusal says that it was the repeat, so read both
attempts' logs before any retry.
Never repeated: a scoped or isolated run, `pitestConverge`'s second round, the
diagnostic and trial tasks, a PIT release other than the one the rule was read
against, the quiet verbosities (PIT then prints too little to tell), a run whose history
file could not be copied aside first, and any host but macOS, where the collision has
not been seen. There the manual rule above stands.

A later clean, history-free, full unscoped run — or a successful
`hardeningCertify` — is sufficient closure for a non-recurring invalid execution.
The clean observation does not diagnose the earlier failure, and the invalid attempt
creates no accepted-baseline, timeout-set, provenance, or mutation-record debt; retain
its diagnostics only as operational reliability context under the repository's normal
policy. Continued invalid attempts still warrant investigation even when their
coordinates move. When an invalid outcome interrupts certification, retry the affected
project's `hardeningCertify`: its receipt is project-atomic, so all suites in that
project intentionally re-run in one invocation rather than stitching observations from
different attempts. The plugin's own repeat is not stitching: it replaces a suite's
only observation inside the suite's task, before anything is recorded, so the receipt
still holds one complete run per suite from one Gradle invocation. Receipts from other projects are independent
*(casebook: the invalid attempts that moved and then disappeared)*.

**The evidence usually survives you discarding it.** The Gradle daemon keeps
complete build output — including PIT minion stack traces — at
`~/.gradle/daemon/<version>/daemon-<pid>.out.log`, even when the invoking
shell piped everything to `/dev/null`. Read it before recording any failure
as unexplained. The ratchet's missing-report failure prints this pointer, so
the recipe no longer has to be rediscovered per repo. A failure that reproduces from a
known precondition — a `clean` first, another task rewriting state while it runs — is a
bug wearing a flake's clothing, so look for that precondition before recording a repeat
as transient *(casebook: the recompile that only failed when another compile ran)*.

## Shared test scaffolding (generated)

`hardening.generateTestSupport = true` generates six small classes into the
test source set. They default to package `software.sava.hardening.support`; an
unrelated adopter should set `hardening.testSupportPackage` to a package it owns
to avoid a foreign or split package. They compile inside the consuming module so
the module path and PIT's class path both just work: no published artifact,
no version skew across repos, always plugin-synced. Off by default;
regenerated every build.

- **`ConcurrencyHarness`** — deterministic sequencing for concurrency tests:
  `awaitTrue(what, condition)` polls an observable side effect instead of
  sleeping a guessed length; `awaitState(thread, states...)` proves a worker
  is parked (`WAITING` for an unbounded await, `TIMED_WAITING` for a bounded
  one) before the test pokes it; `joinOrFail(thread, millis, what)` bounds
  every join so a hung thread fails the test, not the build. The companion
  conventions: assert timing only as a *lower* bound (load lengthens
  intervals, never shortens them), and give the woken path a generous
  join — the mutants these tests target reveal themselves as never-wakes,
  which the bound converts into a clean assertion failure or a PIT timeout,
  both detected.

- **`Ports.freePort()`** — ephemeral-port probe. Connect to `127.0.0.1`,
  never `localhost` (see the socket determinism rules).
- **`LoopbackHttpServer`** — a scripted raw-socket HTTP server: enqueue the
  exact response bytes — a 199 status, a truncated header block, things a
  well-behaved server library refuses to produce — and assert the recorded
  requests. This is the standing scaffolding for transport paths and
  status-boundary guards otherwise accepted as *unreachable in-harness*; if
  an acceptance note names "a raw socket speaking HTTP/1.1 by hand" as its
  escape hatch, this is that escape hatch.
- **`ManualScheduledExecutor`** — a deterministic, single-threaded
  `ScheduledExecutorService`: tasks run only when the test advances the fake
  clock (non-zero origin, per the clock rules), so pacing, backoff and
  reconnect choreography become exact functions of the delays requested.
  Blocking multi-submit (`invokeAll`/`invokeAny`) deliberately throws — it
  has no deterministic single-threaded meaning.
- **`RecordingExecutor`** — delegates and counts dispatches, for
  "wire-invisible" executor configuration (see test conventions).
- **`JulRecorder`** — captures a logger's records while attached, forcing the
  logger to `ALL` with parent handlers detached and restoring both on close:
  attaching to a logger the repo silenced in test setup — the very pattern this
  replaces — would otherwise capture nothing at all, and anything it did
  publish would still reach the console. `messages()` renders each record the
  way a handler would, because services log `{0}` patterns whose interesting
  values live in the record's *parameters*; asserting against `getMessage()`
  alone silently never matches them. `logged(fragment)` is the predicate form.
  Needs `java.logging` readable from the test module — in a modular repo that
  is `testModuleInfo { requires("java.logging") }`, which also unlocks
  capturing `System.Logger` output through its JUL backend (see the test
  conventions). In a repo that will not add the requires, omit the class
  instead of forgoing the rest:
  `hardening.testSupportExcludes = listOf("JulRecorder")` (any helper can be
  excluded by simple name).

## Adopting in a new repo

The plugin has no package-namespace requirement. Any Java project can apply
`software.sava.build.feature.hardening`; the ArcMutate certificate described above is
an optional licensed PIT toolchain with its own, separate eligibility rules. A standalone
adopter must resolve the versioned plugin marker. A JUnit Platform consumer configures its
chosen engine normally, while a registered corpus additionally requires Jupiter for the
generated replay test. The minimal hardening-only build in the README shows that shape
without applying the other Sava conventions. Tool-bytecode releases follow the adopter's
Java toolchain, and the generated replay/support sources require Java 17+.

1. Apply `software.sava.build.feature.hardening` and register mutation suites
   (wildcard targets + exclusions) and fuzz targets. `hardeningInit` scaffolds
   the transcription: the `config/pitest/README.md` skeleton, the
   `.pitest-history/` git-ignore, and the adoption checklist. Run
   `./gradlew :module:hardeningHelp` for the installed
   version's exact task and option surface (or `./gradlew :hardeningHelp` when
   the root project owns the plugin).
2. Pin any unseeded randomness in the test suite (see above).
3. Seed the baselines with the applying project's qualified task (for example,
   `./gradlew :module:pitest<Suite>BaselineUpdate`, or
   `./gradlew :pitest<Suite>BaselineUpdate` when the root project owns hardening),
   review the written rows, and commit `config/pitest/`, including each suite's
   PIT-version and mutation-toolchain sidecars.
4. Review the `config/pitest/README.md` written by `hardeningInit`: an illustrative
   skeleton (a section per suite with its families, audited timeouts and declined debt,
   and one worked example to replace). Record accepted-mutant arguments (initially none)
   and any seeded untriaged debt there, and keep each argument current in place rather
   than appending pass reports.
5. Add the agent-instructions block below to the repo's `AGENTS.md`. Run the task on
   exactly one project that applies the plugin (`./gradlew :module:hardeningAgentTemplate`,
   or `./gradlew :hardeningAgentTemplate` when the root project owns hardening) to
   print the block carried by the installed plugin. A release waits for the pre-release
   `hardeningCertify` run to pass (the lifecycle section). Only where the owner states
   that nobody else consumes what this repository releases, record that in `AGENTS.md`,
   outside the block: the owner then decides at each release whether it waits. The run
   is local either way.
6. `hardeningInit` has already added `.pitest-history/` to `.gitignore`; leave that
   machine-local PIT-history and fuzz-campaign state boundary in place whether or not
   this repo is licensed. Git-ignored scratch sources (`Integ.java` drivers) go to a
   source set the plugin never reads, such as a git-ignored `scratch` test suite (the
   class-path section), never in a hardened project's `main` or `test`. If the package,
   repository visibility, and entitlement all apply to an eligible public Sava repo,
   deliberately copy the `sava-build` repository-root certificate here and commit it
   as `arcmutate-licence.txt`. The plugin never distributes it. Never copy the Sava OSS
   certificate into GLAM, a private `software.sava` repository, or an unrelated project; all
   of them work without it using open-source PIT, or may supply a different licence that applies
   to them. Keep every private subscription download URL out of the repository and
   commit messages.
7. Register fuzz targets wherever arbitrary structured input can expose deeper parser,
   codec, state-machine, or round-trip behavior, and own an explicit local `fuzzAll`
   budget before release. A project with no meaningful fuzzable boundary may have zero
   targets — `fuzzAll` then records a valid zero-target campaign — but should record that
   judgment in its hardening notes. Scheduled GitHub campaigns are optional and are not
   checked by the plugin.
8. For a first-party `sava-build` consumer, add its canonical GitHub slug to
   `tools/fleet-manifest.txt` in the plugin repo so an explicit cross-repository
   local-fuzz experiment can discover it *(casebook: the optional fleet runner that
   remained mandatory to maintain)*. Ordinary local-fuzz runs skip absent
   sibling checkouts; its opt-in strict mode refuses omissions. A private repository's
   slug stays out of that public file: ordinary mode runs its checkout when passed as an
   argument, and the release experiment, which takes no checkout arguments, leaves it out.
## Agent instructions template

Copy the block printed by `./gradlew :module:hardeningAgentTemplate` (or
`./gradlew :hardeningAgentTemplate` when the root project owns hardening) into the
repo's `AGENTS.md`, keeping its start and end comment lines so the copy can be found
and replaced on a later upgrade. Put repository-specific facts (suite roster, whether
only its owner consumes its releases, fuzz budgets, module notes) outside that block. Keep
the whole block, through its end marker, in the part of `AGENTS.md` that every agent's
harness reads: a harness that reads only the head of the file tells the model nothing of
the rest. The
block is short by design: it lists what an agent must do and where the reasons live. Nothing checks
the copy — a stale block costs a wrong instruction, not a red build — so re-copy it
when the printed block changes, and read HARDENING.md, not the block, when a rule
needs its argument. An unqualified task name can select every hardening project in a
multi-project build and print the block once per project.

The source block below is quoted only so it renders as one unit in this document;
the task prints it unquoted between `<!-- hardening-template block:start -->` and
`<!-- hardening-template block:end -->`.

> - Work with the module's `test` task; a push needs `check`. Unless it bumps sava-build
>   (next bullet) it owes no `pitest<Suite>`, no `qualityGate` and no record upkeep, and an
>   already-red suite does not hold it. No suite is owed per commit, amend or review round.
> - No CI workflow runs a mutation suite, even to report. The suites are a gate twice, both
>   local. At a release: `hardeningCertify` (or `:hardeningCertifyAll`), which must pass
>   first unless this repo's notes say only its owner consumes its releases; the owner may
>   then release first, and a failure gets a patch release. And every `pitest<Suite>` once
>   with `-PnoMutationHistory` before the push of a sava-build bump, unless the reachability
>   rule in sava-build's HARDENING.md (Lifecycle) says the bump owes none; a suite that run
>   finds red is fixed before the push, whichever change left it red. A change a gate forced
>   goes back through review as a delta and owes the gate again for the suites it can reach.
> - `pitest<Suite>Verify` answers one way: it keeps its report while only recompiled Java
>   sources changed and every recompiled class is byte-identical, which proves that suite is
>   owed nothing; a refusal names its cause and proves nothing by itself.
> - A scoped mutation run, `pitest<Suite> -PmutateOnly=<class-globs> -PnoMutationHistory`
>   over the classes being worked on, is a tool for writing tests: read it for what that
>   suite's tests miss in the code just written or fixed. It is expected after writing or
>   rewriting logic whose wrong answer is silent, and after a bug fix to see what they miss
>   in the fix; elsewhere it is optional. It never holds a push. Before any record decision,
>   re-run unscoped with `-PnoMutationHistory`: scoped and `[history]` reports support none.
> - An unkilled mutant has three outcomes: kill it with a test that asserts the
>   property it breaks, refactor it out of existence, or accept it with a written
>   reason in `config/pitest/README.md` and a family label on the row. Refreshes seed
>   rows `# untriaged`; triage replaces that label. Never accept a `NO_COVERAGE`
>   mutant as equivalent; it is an untested line. A scoped run lists accepted mutants too.
> - A mutant is a question, not a specification. State the intended property and an
>   oracle independent of the implementation before writing the killing test. If they
>   contradict current behaviour, prove the bug with a failing regression test first,
>   then fix production; never lock a bug in with a passing assertion.
> - Write records only through the installed writer tasks: `BaselineUnion` adds reviewed
>   rows, `BaselineRetag` refreshes `# line` metadata, `BaselinePrune` deletes only after
>   two matching fresh history-free previews, `BaselineUpdate` is for a first seed or a
>   reviewed complete rewrite, and `pitest<Suite>BaselineRebase` follows a PIT,
>   PIT-plugin/tool-artifact, ArcMutate-base, or certificate change. Never hand-edit
>   baseline rows or provenance stamps.
> - Baseline keys are line-less (`class,method,mutator,STATUS`); `# line` tags are review
>   metadata that belong to their row: a hand edit is a hand-edited row. Identical rows are
>   sibling mutants and the comparison is a multiset: never hand-dedupe.
> - `config/pitest/README.md` holds the arguments in force, each updated in place and
>   never appended to as a pass report: a family's members, reason, oracle and the
>   condition that invalidates it; an audited timeout's cause. The totals the build prints
>   are not restated there; the measurements it cannot reconstruct are kept.
> - A new `TIMED_OUT` mutant is a reviewer stop, never detection. Record it in
>   `config/pitest/<suite>-timeouts.csv` with a cause and argue it in the README; only
>   `cause:liveness` certifies. A member whose coordinate has left the population is
>   removed by hand after one fresh history-free run with valid committed provenance
>   omits it; while provenance is invalid, repair or rebase it first.
> - Tests are deterministic: fixed seeds, no sleeps, a clock with a non-zero origin,
>   stubs that return distinguishable non-default values, and the subject built inside
>   the test body. Exclusions must cover the test source set, not a naming convention.
> - Git-ignored scratch sources (`Integ.java` drivers) never sit in a hardened project's
>   `main` or `test` source set; keep them in a git-ignored `scratch` source set instead.
> - Verify by the absence of failures: trust the exit code and the `.running` sentinel,
>   not a summary. `MINION_DIED` and `RUN_ERROR` are not results: re-run once, unless the
>   plugin says it did. A suite that got faster without getting narrower is a bug report.
> - Fuzz findings become a committed seed input and a named regression test. Run
>   `fuzzAll` locally with an explicit `-PmaxFuzzTime` and `-PmaxParallelFuzzTargets`
>   before a release. Where one thing has two representations, fuzz the differential.
> - `./gradlew :module:hardeningHelp` lists the installed tasks and options and locates
>   sava-build's HARDENING.md, which argues every rule above and lists what a release owes.
