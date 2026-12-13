# sava-build

Shared [Gradle convention plugins](https://docs.gradle.org/current/samples/sample_convention_plugins.html),
a composite GitHub Action, and reusable GitHub workflows used by
[sava-software](https://github.com/sava-software) projects.

- [Consumer Setup](#consumer-setup)
- [Plugins](#plugins)
- [Configuration](#configuration)
- [Publishing](#publishing)
- [GitHub Workflows & Action](#github-workflows--action)
- [Developing sava-build](#developing-sava-build)

## Consumer Setup

### Credentials

[Generate a classic token](https://github.com/settings/tokens) with the `read:packages` scope
to access dependencies hosted on the GitHub Package Repository, and add it to
`$HOME/.gradle/gradle.properties`:

```properties
savaGithubPackagesUsername=GITHUB_USERNAME
savaGithubPackagesPassword=GITHUB_TOKEN
```

In CI these are passed as the `ORG_GRADLE_PROJECT_savaGithubPackagesUsername` / `..Password`
environment variables, which Gradle maps to the properties automatically. The full Sava settings
plugin skips GitHub Packages repositories with a warning when credentials are absent. A standalone
build applying a plugin from that repository cannot resolve it without credentials, so the
hardening-only example below fails fast instead.

### settings.gradle.kts

```kotlin
rootProject.name = "my-project"

pluginManagement {
  repositories {
    gradlePluginPortal()
    mavenCentral()
    val gprUser = providers.gradleProperty("savaGithubPackagesUsername")
      .orNull?.takeIf { it.isNotBlank() }
    val gprToken = providers.gradleProperty("savaGithubPackagesPassword")
      .orNull?.takeIf { it.isNotBlank() }
    if (gprUser != null && gprToken != null) {
      maven {
        name = "savaGithubPackages"
        url = uri("https://maven.pkg.github.com/sava-software/sava-build")
        // Serves sava-build and its plugin markers (every plugin id is its marker's group),
        // nothing else: a publish of another name into this repository resolves nothing here.
        content {
          includeModule("software.sava", "sava-build")
          includeGroupByRegex("software[.]sava[.]build($|[.].*)")
        }
        credentials {
          username = gprUser
          password = gprToken
        }
      }
    }
  }
}

plugins {
  id("software.sava.build") version "<version>"
  // Optional: auto-provision JDKs (foojay). The version is required — every settings
  // plugin id resolves its own marker from the repositories.
  id("software.sava.build.feature.jdk-provisioning") version "<version>"
}

javaModules {
  directory(".") {
    group = "software.sava"
    plugin("software.sava.build.java-module")
  }
}
```

Each Java module lives in a sub-directory containing `src/main/java/module-info.java` and is
discovered automatically; nested locations can be registered explicitly with
`module("path/to/dir") { artifact = "artifact-id" }`.

### Standalone hardening-only project

The hardening plugin does not require the Sava settings plugin, module conventions,
Solana BOM, or a `software.sava.*` package. An unrelated Java build resolves its
versioned marker directly from Sava's GitHub Packages repository. Put that authenticated
repository in `pluginManagement` using the credentials described above:

```kotlin
// settings.gradle.kts
pluginManagement {
  repositories {
    gradlePluginPortal()
    mavenCentral()
    val gprUser = providers.gradleProperty("savaGithubPackagesUsername").orNull
      ?.takeIf { it.isNotBlank() }
      ?: error("savaGithubPackagesUsername is required to resolve sava-build")
    val gprToken = providers.gradleProperty("savaGithubPackagesPassword").orNull
      ?.takeIf { it.isNotBlank() }
      ?: error("savaGithubPackagesPassword is required to resolve sava-build")
    maven {
      url = uri("https://maven.pkg.github.com/sava-software/sava-build")
      // sava-build and its plugin markers only, as in the quick start above.
      content {
        includeModule("software.sava", "sava-build")
        includeGroupByRegex("software[.]sava[.]build($|[.].*)")
      }
      credentials {
        username = gprUser
        password = gprToken
      }
    }
  }
}
```

Then apply only the Java and hardening plugins. PIT's tool classpath includes its JUnit 5
integration, and every registered seed corpus produces a generated Jupiter replay test. A
standalone JUnit Platform build must supply compatible Platform/engine versions and select
`useJUnitPlatform()`; the example uses Jupiter, which is specifically required whenever replay
tests are generated:

```kotlin
// build.gradle.kts
plugins {
  java
  id("software.sava.build.feature.hardening") version "<sava-build-version>"
}

repositories { mavenCentral() }

dependencies {
  testImplementation("org.junit.jupiter:junit-jupiter:<junit-version>")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:<junit-platform-version>")
}

tasks.test { useJUnitPlatform() }

hardening {
  mutation.register("core") {
    targetClasses = listOf("com.acme.product.*")
    targetTests = "com.acme.product.*Test*"
    // Optional when PIT itself diagnoses child/minion memory pressure:
    // each entry must begin with '-' and contain no whitespace, braces,
    // '#', quotes, or backslashes.
    // minionJvmArgs = listOf("-Xmx1g")
    // Optional: keep a test out of PIT's selection while it still runs under
    // 'test'. Kills come only from targetTests, so say why in the reason.
    // excludeTestClass("com.acme.product.ScriptTests", "spawns a git subprocess per test")
  }
  fuzz.register("parser") {
    targetClass = "com.acme.product.ParserFuzz"
    seedCorpus = layout.projectDirectory.dir("src/test/resources/fuzz/parser")
  }
  // Optional generated helpers should live in a package the adopter owns.
  testSupportPackage = "com.acme.testing.hardening"
}
```

The tool-bytecode releases default to the consuming Java toolchain rather than Sava's
toolchain; lower `bytecodeRelease` or `mutationBytecodeRelease` only if a bundled tool
cannot yet read that class-file version. A lowered `bytecodeRelease` of 23 or later is also
the Java version the fuzz tasks run Jazzer on, unless a fuzz task sets its own `executable`
or `javaLauncher`, or the build reads or locks that task's `javaLauncher` during
configuration. Generated corpus replay and shared-support
sources require Java 17 or newer. Run `./gradlew :hardeningInit`, complete its ownership
and baseline checklist, then run the template task on exactly one project that applies
the plugin (for example, `./gradlew :module:hardeningAgentTemplate`, or
`./gradlew :hardeningAgentTemplate` when the root project owns hardening) and copy the
short agent-instructions block it prints into `AGENTS.md` before treating
`hardeningCertify` as a release gate. Nothing checks that copy; re-copy it when the
printed block changes.

### gradle/sava.properties

Project defaults read by the convention plugins. Values must be unquoted; every key can be
overridden on the command line with `-P<key>=<value>`.

| Key | Default | Used for |
|---|---|---|
| `solanaBOMVersion` | *(required)* | Version of `software.sava:solana-version-catalog` used for consistent dependency resolution |
| `javaVersion` | `25` | Java toolchain language version |
| `javaVendor` | `ORACLE` | Java toolchain vendor |
| `extraGithubPackageRepos` | *(empty)* | Additional GitHub Packages repositories, comma-separated `owner/repo` entries or full URLs |
| `productDescription` | *(empty)* | Published POM description |
| `orgName` | `Sava Software` | Published POM organization name |
| `orgPathSegment` | `sava-software` | GitHub org used in published POM URLs |
| `developerName` / `developerId` / `developerEmail` | Jim / jpe7s / jpe7s.salt188@passfwd.com | Published POM developer info |

### gradle/modules.properties

Maps Java module names of external dependencies to their Maven coordinates for
[java-module-dependencies](https://github.com/gradlex-org/java-module-dependencies), e.g.:

```properties
software.sava.core=software.sava:sava-core
org.postgresql.jdbc=org.postgresql:postgresql
```

### Upgrading the plugin

Treat the installed plugin as the task authority: on an upgrade, run the applying
project's `hardeningHelp` (for example, `./gradlew :module:hardeningHelp`) for the
installed task surface, and re-copy the block printed by its project-qualified
`hardeningAgentTemplate` into `AGENTS.md` when it changed. Nothing gates `check` on
that copy. In a multi-project build, keep the task names project-qualified so one
chosen owner reports the installed version's guidance.

Run that project's `savaBuildIdentity` (for example,
`./gradlew :module:savaBuildIdentity`) to inspect the loaded plugin coordinates, code
path, SHA-256, and local validation state without running PIT. Use this identity when
checking a published upgrade: a version pin alone does not prove what Gradle loaded.
The `local override` state is `inactive` when `savaBuildLocalRepo` is unset or blank,
`not verified` when it is configured without a verified local resolution, and
`verified resolved local test publication` when the configured artifact matches the
loaded local publication. These states do not attest to the validity or provenance of
a published artifact; read the loaded coordinates and SHA-256 separately.
An empty `-PsavaBuildLocalRepo=` clears an inherited override in the consumer setup
shown below.

An upgrade owes every hardened project's mutation suites once, with `-PnoMutationHistory`, before
the bump is pushed, unless
the files that changed between the two pins touch neither the PIT task nor
what PIT is given: a release's notes are its commit subjects (and any BREAKING CHANGE
footer) and rule nothing out, so the record to cite is the compare's file list,
`gh api 'repos/sava-software/sava-build/compare/<old>...<new>' --jq '.files[].filename'`,
with the patch of every build file in it (`build.gradle.kts` and `gradle/libs.versions.toml`
feed PIT's, ArcMutate's and Jazzer's versions into the plugin) and of every file under
`src/main/`, the plugin's source, for example
`--jq '.files[] | select(.filename == "build.gradle.kts" or .filename == "gradle/libs.versions.toml" or (.filename | startswith("src/main/"))) | .filename, .patch'`;
HARDENING.md (Lifecycle) holds the rule and says how a hunk of that source is read. A
compare that moves PIT, PIT-JUnit, or (for a suite that runs it) ArcMutate also makes each
provenance-bound suite a toolchain transition (HARDENING.md, Rebase is the sole transition
path).
Completed reports and certification receipts bind the plugin binary that wrote them,
so those written under the previous plugin stay historical and the next release
certifies fresh under the new one; a verify refuses a report whose recorded plugin
build is not the loaded one.

## Plugins

### Settings plugins

| Plugin | Description |
|---|---|
| `software.sava.build` | Entry point. Applies centralized repositories and module discovery (`javaModules {}`). Includes the `:aggregation` project when `gradle/aggregation/build.gradle.kts` exists ([Publishing](#publishing)). |
| `software.sava.build.feature.jdk-provisioning` | Auto-provisions JDK toolchains via the [foojay resolver](https://github.com/gradle/foojay-toolchains). Separate from the entry point so provisioning (and its network access) stays opt-in; the resolver is a dependency of the published plugin, so every consumer resolves and verifies it, applied or not. |
| `software.sava.build.feature-jdk-provisioning` | **Deprecated** alias for the above. |
| `software.sava.build.version-catalog` | Standalone: exposes the solana version catalog as `savaCatalog` without the rest of the conventions. Its GitHub repository is restricted to `software.sava:solana-version-catalog`. |
| `software.sava.build.base.repositories` | Centralized dependency repositories: Maven Central plus sava GitHub Packages (and `extraGithubPackageRepos`). Built-in GitHub repositories accept only `software.sava`; Maven Central still serves public Sava artifacts, and extra repositories remain unrestricted for private or third-party groups. Project-level `repositories {}` blocks are rejected (`FAIL_ON_PROJECT_REPOS`). Applied by `software.sava.build`. |

### Project plugins

`software.sava.build.java-module` is the aggregate applied to every module via `javaModules {}`;
it composes the `base.*`, `feature.*`, and `check.*` plugins below. The `feature.jlink`,
`feature.jmh`, `feature.hardening`, `feature.publish-maven-central`, and `modules.*`
plugins are applied per project as needed. When the `software.sava.build` settings plugin is
present they resolve from its settings classpath and need no project-level version; a standalone
project must request its plugin by an explicit version, as in the hardening-only example above.
`feature.jmh` also needs the JMH Gradle plugin declared where the feature's own version is: the
settings plugins block, with `apply false`, in the first case, the standalone build's own block
in the second (its row below says how).

| Plugin | Description |
|---|---|
| `software.sava.build.java-module` | Java library with modules: dependency rules, versioning, compilation, testing, javadoc, publishing, and dependency checks. |
| `software.sava.build.feature.jlink` | jlink images built by invoking the toolchain JDK's `jlink` directly: signed jars are linked with their signature files dropped (`--ignore-signing-information`), and there is no service binding unless `bindServices = true` (`--bind-services` would add some forty JDK modules, javac, jshell and jlink among them, to a plain service image, cannot link from a JDK without jmods, and fails on an automatic module among the providers it reaches). Name the providers an application loads at run time in `addModules` (`jdk.localedata`, `jdk.charsets`, `jdk.zipfs`, `jdk.crypto.cryptoki`, an SLF4J provider, a driver declared `requires static`), and the JDK tools and agents it needs (`jdk.jfr`, `jdk.jdwp.agent` for `-agentlib:jdwp`, `jdk.attach`); `jdk.crypto.ec` below Java 22, `jdk.random` on Java 17 to 22, `jdk.localedata` with `includeLocales` and `java.logging` with `generateCdsArchive` are linked on their own. Configured via `jlinkApplication {}`; adds `image`, `imageRun`, and `imageModules` tasks with output under `build/images/<applicationName>`; on a Java 21 or newer toolchain `image` lists the module-path modules it left out and, until `bindServices` is set either way, what service binding would have linked, withholding `true` where binding would reach a module jlink cannot link. |
| `software.sava.build.feature.publish` | Maven publishing with sources/javadoc jars, POM metadata from [sava.properties](#gradlesavaproperties), optional GPG signing, and the `uploadToGitHubPackages` task (see [Publishing](#publishing)). Applied by `java-module`. |
| `software.sava.build.feature.publish-maven-central` | Maven Central publishing for the `:aggregation` project: stages, bundles (`zipCentralPortalDeployment`), and uploads (`publishCentralPortalDeployment`) deployments straight to the [Central Portal API](https://central.sonatype.org/publish/publish-portal-api/), and registers `publishToGitHubPackages` over the same projects. The `nmcpAggregation` configuration and `publishAggregationToCentralPortal` task from the retired [nmcp](https://github.com/GradleUp/nmcp) plugin remain as deprecated aliases. |
| `software.sava.build.feature.jmh` | [JMH](https://github.com/melix/jmh-gradle-plugin) benchmarking conventions for standalone benchmark builds, over the JMH Gradle plugin, which the benchmark build declares in the plugins block that declares the feature's version (its own, a parent project's in a multi-project build, or the settings plugins block where `software.sava.build` is applied there): `id("me.champeau.jmh") version "<version>" apply false` (`apply false` leaves the application to the feature; a standalone build's own block may also apply it outright), at the version the feature is compiled and tested against (`jmh-gradle-plugin` in [`gradle/libs.versions.toml`](gradle/libs.versions.toml); the feature's messages print it, and a sava-build release that moves it moves the benchmark build's declaration and plugin pins with it). Build logic that depends on sava-build (buildSrc, an included build, a plugin under test) declares a dependency on `me.champeau.jmh:jmh-gradle-plugin:<version>` beside it instead. The feature applies the plugin, and fails naming that declaration when the plugin is missing, declared where the feature's classes cannot see it (a plugins or buildscript block, or buildSrc, under or beside the classpath the feature loads from), or older than that version; a newer plugin passes with a warning, the feature having been tested against that version alone, and a plugin whose version it cannot read passes with a warning when its task has the `--jmhArgs` option 0.7.4 added and is refused otherwise. sava-build does not ship the plugin, so a consumer that never benchmarks never resolves it, nor jmh-core and its chain; the Plugin Portal serves it unsigned, so the benchmark build's [policy](#the-policy-and-what-it-trusts) pins the checksums of its jar, module metadata and marker POM, and, unless a [sources-jar exemption](#the-policy-and-what-it-trusts) matches it, of its sources jar for IDE sync. Quick-look run defaults (JMH version from [`gradle/libs.versions.toml`](gradle/libs.versions.toml), 1 fork, 5×1s warmup, 8×1s measurement, fail-on-error at the end of the run: every benchmark runs, and a benchmark that errors, in a warmup or a measurement iteration, a fork that dies included, fails the `jmh` task once the run is over, named with its parameters, its rows (a late failure's short row included) left out of the archive in the default text format while the passing benchmarks' rows are kept, and the run's report, its console output or the file `--jmhArgs` `-o <file>` (or `-o=<file>`) sent it to, read only when the run rewrote it, saved as `build/results/jmh/output.txt` (`report.txt` where a results file takes that name; a report sent by a spelling the feature does not read, `-o<file>` or the extension's `jmhOptions`, leaves the run unreadable); `-PjmhFailOnError=false` turns that failure into a warning, `-PjmhFailFast=true` has JMH stop at the first error instead, which archives nothing and saves no output, a run under JMH's verbosity `SILENT` cannot be checked, so it is not archived and fails the task, a warning under `-PjmhFailOnError=false`, and a table the feature cannot pair with the run's output is not archived and fails the task whatever `-PjmhFailOnError` says), a `jmh` task that is never skipped as `UP-TO-DATE`, each run that writes a row archived under `<project>/jmh-results/`, stamped in UTC (archives stamped in local time by 21.8.4 and earlier keep their order on their own checkout; combined across checkouts through git they interleave with UTC names for one zone offset) and named after the task's results file and the format the run used: the file's name without its extension where that extension is the format's, spelled as the plugin spells it, and the rest of the name holds no dot (`results-<stamp>.txt`, the name every archive has carried), a name without an extension with a trailing dot (`results.-<stamp>.txt`), the whole name otherwise (`results.txt-<stamp>.json`, `results.log-<stamp>.txt`, `results.log.txt-<stamp>.txt`), so two files never share a series, nor two formats of one file (archives named by 21.8.4's rule, the results file's extension, stay out of the merge where the two differ: rename them; in the default text format a run whose every benchmark failed archives nothing; another format, the extension's `resultFormat` or a `--jmhArgs=-rf` override, archives whole whenever an attempt produced a result, a late failure's short entry included, and leaves the results file as JMH wrote it, with no text scoreboard; a run JMH ends after listing or printing help archives nothing; a run `--jmhArgs=-rff` sends to another file is checked and reported like any other (one into something that is not a regular file, `/dev/null`, is checked whatever its flags say, so a listing run sent there is refused; a results file or report sent under `jmh-results/` is refused before JMH runs), its report saved as above, but its table is left where it went, as JMH wrote it, neither archived nor merged) — outside `build/`, so `clean` keeps measurement history — with `results.txt` re-rendered after each text-format run that wrote results as the newest-wins merge of all its archived runs (the stamped copies named after it; another file's archives and a hand-kept table stay out), per benchmark, mode and parameter values, under a header that keeps JMH's parameter columns, `N/A` where a row lacks one (subset runs converge on a full scoreboard; delete archive files to drop stale rows), and service-replicating JVM flags (compact object headers, generational ZGC, pinned pre-touched 2g heap, `-XX:+PerfDisableSharedMem`) — override wholesale with `jmh { jvmArgsAppend.set(...) }`. Every default is overridable per invocation: `-PjmhVersion`, `-PjmhFork`, `-PjmhIncludes=<regex>[,...]`, `-PjmhWarmupIterations`, `-PjmhWarmup`, `-PjmhIterations`, `-PjmhTimeOnIteration`, `-PjmhFailOnError`, `-PjmhFailFast`, and `-PjmhJvmArgsAppend="<flag> <flag>..."` (replaces the service flag list wholesale). Decision-grade comparisons need 3+ forks and isolation from other load. Leaves the toolchain to the consuming build (benchmark harnesses often pin bespoke JDKs). |
| `software.sava.build.feature.hardening` | Registers configured [PIT](https://pitest.org) mutation suites, [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer) fuzz targets, baseline diagnostics and writers, release certification, and optional generated test support through `hardening {}`. It is package-agnostic and works with open-source PIT; an applicable ArcMutate licence is optional. See the [standalone example](#standalone-hardening-only-project), run `./gradlew :module:hardeningHelp` for the installed version's tasks and options (or `./gradlew :hardeningHelp` when the root project owns the plugin), and use [HARDENING.md](HARDENING.md) for policy. |
| `software.sava.build.modules.postgresql` | Opt-in [extra-java-module-info](https://github.com/gradlex-org/extra-java-module-info) patch converting the PostgreSQL JDBC driver into an explicit module (required for jlink). |
| `software.sava.build.modules.gcp-kms` | Opt-in module patches for the Google Cloud KMS client and its non-modular transitive dependencies, and exclusions, published with the library, of the runtime dependencies the client never uses on a TLS path to the public endpoint (the DirectPath bundle with the in-process channel, the legacy Apache transport, two annotation-only jars and the orphan they leave); the convention file names them, says why, and says how DirectPath is opted back in. |
| `software.sava.build.base.dependency-rules` | Consistent resolution against the solana version catalog BOM. |
| `software.sava.build.base.version` | Sets the project version from `-Pversion`. |
| `software.sava.build.feature.compile` | Java toolchain from `javaVersion` / `javaVendor`. |
| `software.sava.build.feature.test` | JUnit test logging; drops the `junit-jupiter` aggregate the test suite adds to the test dependencies, so a test module declares the JUnit modules it uses. |
| `software.sava.build.check.attestations` | `verifySavaAttestations` task: verifies the GitHub build-provenance attestations of resolved sava dependencies (sha256 lookup in the org attestation store, cosign verification against the identity of the reusable publish workflow that released them, `publish.yml` or `publish-gh.yml`), plus their sources/javadoc jars and the sava-build plugin jar in use (attested by `gradle_plugin_publish.yml`). Missing attestations warn until `savaAttestations.requireAttestations = true`; failed verifications always fail. Configure via `savaAttestations {}`; needs a `cosign` executable or a Docker image passed as `-PsavaCosignImage=...`. Applied by `java-module`; not part of `check` (requires network). |
| `software.sava.build.feature.javadoc` | Lenient javadoc (`Xdoclint:none`, HTML5). |
| `software.sava.build.check.dependencies` | Makes `check` depend on the module-directive scope check (`checkModuleDirectivesScope`) in a build that declares the dependency-analysis plugin, which sava-build does not ship: java-module-dependencies registers the check only when that plugin is applied, and [Dependency analysis](#dependency-analysis) says how a build opts in. Turns the directive ordering check off. |

The hardening plugin is not restricted to Sava package names. Any Java project can
register its own production namespaces, mutation suites, exclusions, and fuzz targets.
The ArcMutate certificate committed at this repository's root is optional and applies
only to eligible public `software.sava.*` projects—not GLAM, a private `software.sava`
repository, or unrelated adopters. It is not packaged into the plugin or copied into consumers. An
eligible repository normally activates it by deliberately placing the certificate at
that repository's root; a project-directory certificate can instead activate one module,
with the nearest ancestry certificate becoming effective. Every other adopter uses the
same process with open-source PIT.

### Dependency analysis

sava-build does not ship the
[dependency-analysis plugin](https://github.com/autonomousapps/dependency-analysis-gradle-plugin).
A build that declares nothing has no module-directive scope check, so `check` does not say that
a `requires` should be `requires transitive` or that a module requires a library it never uses
(the check works from the plugin's advice on dependencies, so an unused JDK module such as
`java.sql` was never in its reach), and
it has none of the plugin's tasks (`buildHealth`, `projectHealth`, `fixDependencies`). The plugin
and its dependencies were 27 of the 34 components the sava-build module put on a consumer's
settings classpath: every build loaded them, a release build holding signing and publishing
credentials included, and every consumer's [policy](#the-policy-and-what-it-trusts) trusted
their signing keys.

A build that wants the check puts the plugin on its settings classpath itself, in one of two
forms, and names no version: sava-build's published module constrains the plugin to the
version sava-build is tested against (`dependency-analysis-gradle-plugin` in
[`gradle/libs.versions.toml`](gradle/libs.versions.toml)), so the plugin moves with the build's
sava-build version. A `classpath` line that still names an older version, not a strict one,
is raised to at least the constrained one. In both forms,
[java-module-dependencies](https://github.com/gradlex-org/java-module-dependencies) registers
`checkModuleDirectivesScope` in every module, `software.sava.build.check.dependencies` makes
`check` depend on it, and the plugin's tasks exist.

**On demand.** The plugin joins the settings classpath only when the invocation sets a Gradle
property, so an ordinary build, a release build among them, resolves and loads nothing of it,
and `./gradlew -PdependencyAudit check` runs the check. The property's presence is the
switch, whatever its value: `-PdependencyAudit=false` turns the audit on too, and so does a
line in `gradle.properties`, in every build. Between `pluginManagement {}` and `plugins {}`:

```kotlin
buildscript {
  if (providers.gradleProperty("dependencyAudit").isPresent) {
    dependencies { classpath("com.autonomousapps:dependency-analysis-gradle-plugin") }
  }
}
```

and after the plugins block:

```kotlin
if (providers.gradleProperty("dependencyAudit").isPresent) {
  apply(plugin = "com.autonomousapps.build-health")
}
```

**Always.** The same two declarations without their conditions, so every build resolves and
loads the plugin.

The buildscript block needs no repositories of its own: beside the plugins block that applies
sava-build it resolves from the `pluginManagement` repositories, in one resolution with
sava-build, which is where the constraint applies. Each switch between an ordinary and an audit invocation
recomputes the configuration cache entry. Either form edits `settings.gradle.kts`, which every
mutation suite records among its inputs: a direct `pitest<Suite>Verify` refuses over the edit
exactly as it does over a pin bump, and the edit owes no suite, since it changes nothing PIT
is given ([HARDENING.md](HARDENING.md)).

Dependency verification covers whatever a build resolves but a file a policy's
[sources-jar exemption](#the-policy-and-what-it-trusts) matches, the settings classpath included, so
either form keeps the plugin's chain in the policy. A policy written before sava-build stopped
shipping the plugin has those rules. An on-demand build resolves the chain only in an audit
invocation, so each step of a policy change runs both ways, without the property and with it
([Adopting and updating](#adopting-and-updating), step 1): a write without it drafts nothing
for the chain, and a check without it passes whatever became of the chain's rules. Neither
form resolves the plugin's marker POMs, which the Plugin Portal serves unsigned, so the policy
needs no checksum pin for them. A build that declares neither form can trim the chain from its policy, by the rules of any trim
([The policy and what it trusts](#the-policy-and-what-it-trusts)). Its own graph may still meet
part of the chain (jspecify through JUnit, in one consumer), which only a write from an empty
`<trusted-keys/>` shows, and the `org.jetbrains.kotlin` rule stays for the IDE sync even where
no command-line run meets it any more.

The plugin's classes have to be visible to the class loader that loaded sava-build, which both
forms arrange. The plugin resolved in a project's own build script alone sits below that loader
and fails the configuration with
`NoClassDefFoundError: com/autonomousapps/AbstractPostProcessingTask`.

A typed `dependencyAnalysis { }` block in a project script compiles only where the plugin is
always present. A script that also has to compile without it, as under the on-demand form,
configures the extension when the plugin is applied:

```kotlin
pluginManager.withPlugin("com.autonomousapps.dependency-analysis") {
  extensions.getByName("dependencyAnalysis").withGroovyBuilder {
    "issues" {
      "ignoreSourceSet"("scratch")
    }
  }
}
```

Any other typed block takes the same shape, each name written as a string:
`"issues" { "onAny" { "severity"("ignore") } }` ignores every finding of a module. A block that
suppresses nothing can simply go. A wrong plugin id in `withPlugin` is silent, since the block
then never runs, and so is an `ignoreSourceSet` name that matches no source set. For an
`ignoreSourceSet` block, an audit's dry run, `./gradlew -PdependencyAudit --dry-run check`,
shows that it took effect when it lists no analysis task of the ignored source set (the analysis
names each of a source set's tasks after it, `explodeJarScratch` and the like) and the same dry
run without the block lists them.

Without the plugin nothing analyses a source set, so `check` compiles no source set it does not
otherwise reach, a `scratch` suite ([HARDENING.md](HARDENING.md)) among them, and a build needs
no such block; a suite that should compile on `check` wires its compile task there itself.

## Configuration

Build-level Gradle properties (typically passed by the [workflows](#github-workflows--action)):

| Property | Description |
|---|---|
| `-Pversion` | Version to build/publish (the git tag in CI). |
| `-Psign=true` | Enables artifact signing; keys come from the `GPG_PUBLISH_SECRET` / `GPG_PUBLISH_PHRASE` environment variables. |
| `-PjavaVersion` | Overrides the toolchain version from `sava.properties`. |
| `-PmavenCentralExcludeChecksums=<ext>,...` | Drops further checksum files from the Maven Central bundle. The bundle already leaves out `.sha256`, `.sha512` and checksums of signatures, keeping the `.md5` and `.sha1` Central requires; `-PmavenCentralPublishAllChecksums=true` restores them. |

Publishing credentials:

| Credential | Description |
|---|---|
| `savaGithubPackagesPublishUsername` / `..Password` | GitHub Packages repository to publish to (write token). |
| `MAVEN_CENTRAL_TOKEN` / `MAVEN_CENTRAL_SECRET` (env) | [Central Portal](https://central.sonatype.org/) publishing token. |

## Publishing

Library repositories create `gradle/aggregation/build.gradle.kts`, which pulls the
`:aggregation` project into the build:

```kotlin
plugins {
  id("software.sava.build.feature.publish-maven-central")
}

dependencies {
  // 'nmcpAggregation(...)' still works as a deprecated alias.
  centralPortalAggregation(project(":my-module"))
}
```

- `./gradlew :aggregation:publishCentralPortalDeployment` — bundle and upload to Maven Central
  (`publishAggregationToCentralPortal` is a deprecated alias).
- `./gradlew :aggregation:publishToGitHubPackages` — publish to GitHub Packages.

Both tasks come from the plugins, over the projects declared with `centralPortalAggregation`
(a module that is published to GitHub Packages only is declared there too; nothing reaches
Central until `publishCentralPortalDeployment` runs). An aggregation that declares no project
fails `publishToGitHubPackages` rather than passing with nothing uploaded.
`software.sava.build.feature.publish` registers `uploadToGitHubPackages` on each library
project (a module's `publish` runs it too), and the aggregation's task runs it for every
aggregated project; the name differs so that an unqualified `publishToGitHubPackages` still
reaches only the aggregation. The upload stores each staged file with a SHA-1 and a SHA-256
checksum beside it, no MD5, and no checksum of a signature; the task's `checksums` property
changes the set, except that MD5 is never sent. Gradle's own Maven publisher is not used for
GitHub Packages because it uploads MD5 beside every file and cannot be told not to. GitHub
Packages answers a `.md5`, `.sha1` or `.sha256` request for any stored file with a digest it
computes itself (and `.sha512` only when one was uploaded), so the set changes what is
stored, not what Gradle, Maven Resolver or coursier can fetch. A checksum only catches a
corrupt download; the `.asc` signatures and the build-provenance attestation are what a
consumer trusts. `maven-metadata.xml` is not uploaded (the registry regenerates it from its
own version records), and a version the registry already holds fails the upload, since
GitHub Packages versions are immutable. Maven Central still receives MD5 and SHA-1, which it
requires, through the deployment bundle.
`-PsavaGithubPackagesPublishUrl` points the upload at another registry, which the
functional tests use.

Aggregation scripts written before sava-build 21.6.0 register their own
`publishToGitHubPackages` on top of `:<module>:publishMavenJavaPublicationToSavaGithubPackagesPublishRepository`.
They keep working unchanged, and upload the same way: those task names remain as deprecated
aliases of `uploadToGitHubPackages`, and the plugin then leaves `publishToGitHubPackages` to
the script, with a deprecation warning. To migrate, declare every module the script's task
publishes with `centralPortalAggregation(project(...))`, then delete the registration. A
script that does not apply `publish-maven-central` depends on
`:<module>:uploadToGitHubPackages` instead.

Repositories that publish nothing (services) simply omit the aggregation build file.

## GitHub Workflows & Action

The composite action ([action.yml](action.yml)) checks out the repository, sets up Gradle, and
provisions JDKs. It derives the Java version from the branch (`java-21`) or tag (`21.0.3`) name,
falling back to `default-java-version`, and exposes it as the `java-version` output. On a tag
ref it first refuses any tag that is not a plain `X.Y.Z` version, whichever workflow calls it,
then, after checkout, any tag other than the version the tagged commit's
`.release-please-manifest.json` names, when the repository has one, and takes the tag's major
as the Java version. A pull
request from a fork receives no configuration variables, so there it falls back to
`javaVersion` in `gradle/sava.properties` (which a repository taking outside pull requests must
set) for both JDKs and to `oracle.com` as the download site.

It closes the eMudhra incident (CVE-2026-91403) around the JDKs. Before the checkout, on a
Linux runner, it distrusts the compromised intermediates' roots in the OS trust store git
fetches over, and it checks the runner JDK that `oracle-actions/setup-java` downloads with
(`JAVA_HOME_21_X64` or `JAVA_HOME_21_arm64`; a runner without one, or whose JDK still trusts
the chains, as a macOS image does until its Temurin 21 is patched, fails here; a Windows runner
is unverified).
After each install it checks the installed JDK. Java 21 is the floor of the versions it
installs, since that check compiles with the installed JDK. Its
last step warns when the repository has no `gradle/verification-metadata.xml`, or one that does
not verify both checksums and signatures (see [Verifying sava artifacts](#verifying-sava-artifacts)).
The reusable `release-please.yml` installs through `.github/actions/setup-checked-jdk@main`,
which follows this repository's `main` whatever ref a caller names for the workflow, and now
needs `JAVA_VERSION` and `JDK_SRC` set (an empty value is refused by name). Out of reach of all
this: the runner fetches the actions themselves at job setup, before any step and so over the
unfixed store, and Node-based actions such as `setup-gradle` use Node's bundled store.
`action_self_test.yml` runs the action from this repository with two different JDK versions on
every change to the action files and weekly, the path a run whose two versions agree skips.
Every check of the plugin, on a push to `main`, on a pull request and on a release tag, runs a
second job on a Temurin JDK, which ships no jmods, for the jlink tests alone
(`gradle_plugin_jlink_without_jmods.yml`): the paths the image task takes on such a toolchain,
where jlink cannot link jdk.jlink, never run on the Oracle JDK the rest of the check uses.

Reusable workflows (all use the composite action and the repository variables
`JAVA_VERSION`, `JDK_SRC`, and `GRADLE_JAVA_VERSION`):

| Workflow | Purpose |
|---|---|
| [check-pr.yml](.github/workflows/check-pr.yml) | `gradlew check` on pull requests (skips release-please and dependabot PRs). A pull request from a fork receives no secrets, so it builds offline from `main`'s Gradle cache, and the [fork-pr-guard](.github/actions/fork-pr-guard) action fails it if it changes Gradle scripts, the wrapper, `gradle/`, version catalogs, release-please configuration, `.github/`, or a `requires` directive on a module outside the JDK in `module-info.java` (read by a Java program the action compiles, tested by `guardTest`). |
| [build.yml](.github/workflows/build.yml) | `gradlew check` on push. |
| [publish.yml](.github/workflows/publish.yml) | Check, publish to Maven Central and GitHub Packages, attest build provenance. |
| [publish-gh.yml](.github/workflows/publish-gh.yml) | Check, publish to GitHub Packages only, attest build provenance. |

Both publishing workflows run only for a tag that is a plain `X.Y.Z` version and, in a
release-please repository, the version the tagged commit's manifest names (pass `manifest-file`
when release-please.yml is given one), which no edit made while the tag was cut can change.
The release-please guard reads a release pull request before Release Please reads it again, so
someone able to edit that pull request in between could still have a tag and a GitHub release
created; this check keeps such a tag from being published. The guard also reads the commit
overrides in the merged pull requests' bodies before Release Please does, so a merged pull
request's author editing one in between could steer the version of the release pull request
Release Please then writes; the guard's version check (a release pull request's version must
be the one its commits give, up to its merge for a merged one, under `always-bump-patch`, `release-as` or a `Release-As`
footer, the cases it computes) refuses that pull request on its next run. Every expression reaches their scripts through environment
variables, since release-please takes the tag from the merged release PR's title. Each runs `check` through
[release-check.yml](.github/workflows/release-check.yml), a separate workflow passed only
`READ_SAVA_PACKAGES`, so no publishing secret is in its secrets context. GitHub's docs say
Actions "scrubs secrets from memory that are not referenced in the workflow", so a test job
inside the publishing workflow might still reach the signing key. The publish job then
builds again without running tests and without the Gradle cache (`cache-disabled`,
`--no-build-cache`), and its checkout persists no git credential for later steps
(`persist-credentials`). The plugin's own release does the same through
[gradle_plugin_release_check.yml](.github/workflows/gradle_plugin_release_check.yml).

For this repository, [Gradle Dependency Submission](.github/workflows/gradle_plugin_dependency_submission.yml)
reports resolved build and test dependencies and the Gradle version to GitHub on pushes to `main`
for Dependabot vulnerability alerts. A read-only job generates and checks the snapshot with
strict dependency verification; a separate job receives `contents: write` only to submit
that run's artifact, without checking out or executing the build. This does not enable
submission in the reusable workflows or composite action used by consumer repositories.

Example caller:

```yaml
name: Publish Release

on:
  push:
    tags:
      - '[0-9]*.[0-9]*.[0-9]*'

jobs:
  publish:
    uses: sava-software/sava-build/.github/workflows/publish.yml@main
    secrets: inherit
    permissions:
      contents: read
      packages: write
      id-token: write
      attestations: write
      artifact-metadata: write
```

Secrets: `READ_SAVA_PACKAGES` (read token for dependencies), `GPG_PUBLISH_SECRET` /
`GPG_PUBLISH_PHRASE` (signing), and `MAVEN_CENTRAL_TOKEN` / `MAVEN_CENTRAL_SECRET`
(Central Portal). Published-package attestations can be verified with the
`verifySavaAttestations` task ([check.attestations](#project-plugins)), which covers the
resolved library jars, their sources/javadoc jars, and the sava-build plugin jar itself.

## Verifying sava artifacts

Two independent trust roots cover published sava artifacts; using both means an attacker
has to compromise two separate systems:

1. **Build provenance (GitHub / Sigstore)** — the `verifySavaAttestations` task
   ([check.attestations](#project-plugins)) proves the exact bytes came out of the
   expected GitHub workflow.
2. **PGP signatures (sava release key)** — every artifact is signed with:

   ```
   pub  ed25519 2025-06-13  jpe7s <jpe7s.salt188@passfwd.com>
        01870AD9C9DFBB1F3502D06FB89447F3AD5E2ABF
   ```

Signature checking is deliberately **not** a convention plugin: Gradle's built-in
[dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html)
enforces signatures at resolution time — before any resolved code (including settings
plugins like sava-build itself) can run — and it is configured by a file Gradle reads
directly, on purpose outside the reach of plugins. What the policy cannot cover: the wrapper
distribution, which `distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties`
pins separately, JDK downloads, GitHub Actions and shell downloads. A verified artifact is
the publisher's, not necessarily free of vulnerabilities: keep patching dependencies.

### The policy and what it trusts

A repository's policy is `gradle/verification-metadata.xml`, with the public keys it names
in `gradle/verification-keyring.keys` and the version-scoped list below, all under the root
`gradle/`, and `org.gradle.dependency.verification=strict` in the root `gradle.properties`:
strict is Gradle's default while the file is present and does nothing without it, so the
line changes nothing for Gradle and declares the policy to [the guard](#the-guard), which
then fails `check` should the file go missing. Gradle reads only the invoking build's
`gradle/` directory, so a standalone build in the repository, a directory with a settings
script of its own such as sava's `jmh/` and `soak/`, holds symlinks to the metadata and the
keyring; an included build is covered by the build that includes it: an `includeBuild` of a
sibling repository is verified under this policy too, its own build logic included, and gets
no trust of its own, since CI never resolves that graph, and a refusal there (sava's nested
`gradle/plugins` build, for one, whose artifacts no other policy has met) is answered with
`--dependency-verification lenient` on that run, never with a rule. A Docker image build
copies the policy files together, and a deny-by-default `.gitignore` needs allow-rules for
all three and the `gradle/verification/` directory, or git drops the policy without a word:
CI then warns, and the guard fails `check` through the declaration and through any of the
files that survived.

The policy trusts, and nothing else:

- **Publisher keys**, each for the group or module it signs and for no version, so a release
  signed by the same key passes without an edit. Confirm a fingerprint from the publisher
  (its KEYS file, README or site, the key registered on the GitHub account of one of its
  maintainers, or its own committed verification policy naming the key: GradleX's internal
  build conventions trust `66D7CBFF956830FE9F5A723AFE6C7D77A1CE15A6` as "signed by the GradleX
  organisation (us)", the source of the `org.gradlex` rule), never from a key server alone. A
  key whose publisher publishes no fingerprint
  stays version-free only where gradle/gradle's own policy trusts it within the same group (for the
  group, or for a module of it), and the header of the list below names it as trusted on that,
  a note the guard does not read;
  with neither source the key goes on the list. The sava key is trusted for `software.sava`
  and its subgroups:

  ```xml
  <trusted-key id="01870AD9C9DFBB1F3502D06FB89447F3AD5E2ABF" group="^software[.]sava($|([.].*))" regex="true"/>
  ```

- **Keys listed in `gradle/verification/version-scoped-keys.txt`**, one key per line with
  the reason, trusted only at the exact versions in the policy: the PIT and ArcMutate
  signers and any library signer that neither source above authenticates. A bump under such
  a key moves the version after the release is checked, as step 2 of Adopting and updating
  says how, unless its line gives a reason to stop. Every repository with a policy has the
  file, comments alone when no key is version-scoped.
- **No key that must not vouch**: a key that signed old releases the graph still resolves
  and should sign nothing new, being expired, revoked or superseded, a DSA-1024 key, or a
  retired release manager's (an expired key its publisher still signs with is not one, and
  [Key status](#key-status) warns about it). Gradle sees neither a revocation nor an expiry,
  and a signature's date is written by its signer, so whoever holds such a key can sign other
  bytes at any coordinates a rule covers: an exact version does not bind the bytes. The
  policy has no rule for one, and admits each file it signed by SHA-256 alone, in an entry
  that ignores the key on that file (an exempt sources jar aside, below):

  ```xml
  <component group="org.jetbrains" name="annotations" version="13.0">
     <artifact name="annotations-13.0.jar">
        <ignored-keys>
           <ignored-key id="2E3A1AFFE42B5F53AF19F780BCF4173966770193"/>
        </ignored-keys>
        <sha256 value="ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478" origin="repo.maven.apache.org" reason="Signed by a key that must not vouch"/>
     </artifact>
  </component>
  ```

  The id is the 40-digit fingerprint of the key that signed, the one a rule for it carried
  (a subkey's where a subkey signed), and Gradle matches it only through the keyring, so the
  key's block stays there. The checksum's `reason` begins `Signed by a key that must not
  vouch`: a write run writes the same shape, under reasons of its own, for a file whose
  signature did not verify, and the guard takes the reason as the mark of a reviewed entry.
  It reads only how the reason begins, and no `origin`.
  An entry holds the ignored keys and the one checksum and nothing else, and a file has one
  entry, because Gradle admits a file under any SHA-256 value any entry for it offers. Keeping
  the rule and adding checksums beside it would not do: Gradle then still admits on the key
  any file of that version the entries miss (a `.module` file, a pom served without its
  marker, a sources jar), and only without the rule is a file with no entry refused.
  sava-build's settings plugin carries the list of these keys
  ([MustNotVouchKeys.kt](src/main/kotlin/software/sava/build/verification/MustNotVouchKeys.kt)),
  which no edit in a repository shortens. A repository that meets one the list does not name
  writes `must-not-vouch` after the fingerprint in its version-scoped list, ahead of the
  reason, and the guard then holds that key to the same form. Step 2 of
  [Adopting and updating](#adopting-and-updating) says how a key is converted.
- **SHA-256 checksums** for artifacts that are not signed, such as the jmh plugin in a
  repository with a benchmark build (its jar, module metadata, marker POM and, unless exempt
  (below), sources jar; see
  [`feature.jmh`](#project-plugins)) and in sava-build itself, whose compile-only dependency
  still resolves the plugin's jar and module metadata, the `org.gradle.kotlin.kotlin-dsl` plugin marker the
  wrapper embeds (its pin moves with a wrapper bump) and the antlr libraries PIT depends on,
  each reviewed before it is pinned.
- **Optionally, sources jars unverified**, by Gradle's exemption in the `<configuration>`
  element, the one `<trust>` the guard allows (a sava-build from 21.8.0 to 21.8.12 refuses
  it with every other):

  ```xml
  <trusted-artifacts>
     <trust file=".*-sources[.]jar" regex="true"/>
  </trusted-artifacts>
  ```

  On a file it matches, Gradle enforces neither a signature nor a checksum: it may still do
  the verification work and then drop the failure, so a pin or an entry left beside the line
  protects nothing, and a policy that adds the line deletes the pins and entries of the files
  it matches in the same change. That holds wherever a matching file is used: what an IDE attaches, what
  a task reads or unpacks, a matching file a build selects as an input, a sources jar
  declared as a runtime dependency. The line puts no file on a class path by itself. The
  match is on the whole file name, case-sensitive, whatever the publisher, version,
  classifier or use: a main jar whose name ends in `-sources.jar` matches too, and a sources
  variant with another ending does not; module metadata, the Gradle sources zip and a javadoc
  jar, as every file with another ending, stay verified. This guide calls a sources jar
  exempt when the policy carries the line and the line matches its file name; every
  requirement it sets for a sources jar applies to one that is not.
- Key servers are off (`<key-servers enabled="false"/>`), so keys come only from the
  committed keyring; `verify-metadata` and `verify-signatures` are true and `keyring-format`
  armored; a key is ignored only on a file whose key must not vouch, and there is no
  `trusted-artifacts` exemption but that one.

Start a repository from the keys this repository and the adopted consumers trust (sava, ravina,
idl-clients), never from a bulk copy of a policy, since every graph differs: ArcMutate appears only where
`arcmutate-licence.txt` exists, and a cold cache fetches BOM and parent POMs a warm one has.
Trim per rule, not per key: a key the graph meets keeps only the scopes the graph resolves
(a write run from an empty `<trusted-keys/>` with the fleet's keyring names them), a key the
graph never meets leaves with its keyring block and any list line, a key that must not vouch
with its entries and its block once nothing it signed is resolved (a `must-not-vouch` line the
repository wrote for it stays, since it is then all that keeps a later write from bringing the
key back as a rule), and the proof that nothing
was lost is a write run over the trimmed files that changes nothing but what it drafts
for keys that must not vouch (step 3), then step 4's run of every build from an empty
`GRADLE_USER_HOME`. A key a trim dropped comes back from git
history, its exact-version rule, its list line and its keyring block together, or for a key
that must not vouch its entries and its block
(`git show <trim commit> -- gradle/verification-metadata.xml gradle/verification-keyring.keys gradle/verification/version-scoped-keys.txt | git apply -R`
reverses everything that commit dropped from those files, so keep only that key's rule,
line and block, or trim such a chain in a commit of its own, and review the result; where
`git apply -R --check` refuses the patch, since a later commit edited the lines around
them, they are copied by hand from the files as they stood before the trim, such as
`git show '<trim commit>^:gradle/verification-metadata.xml'`, quoted since zsh's extended
globbing reads `^`), never
from a write run: Gradle consults key servers while writing whatever
`<key-servers enabled="false"/>` says, unless the run is `--offline`, and writes the key
back as an exact-version rule without its list line or as per-artifact `<pgp>` entries,
which the guard refuses; the guard's widening fixes, drop the version or trust the
publisher's group or module, are for a current key the publisher confirms or gradle/gradle
corroborates and never for a key that must not vouch, whoever corroborates it (gradle/gradle
trusts `12D16069219C90212A974D119AE296FD02E9F65B`, the retired release manager's key behind
commons-math3 3.2, for the whole module): the guard refuses every rule for such a key. So a
chain of such a key that a trim took while the key still had rules, before the policy was
converted, does not come back from history: that commit holds rules the guard refuses and no
entries, and the chain's files are held to what step 2 asks of a release this policy has
never trusted. Gradle keeps the parent POMs and imported BOMs
of every POM it parses among that module's metadata and checks them on every run; a POM that
defers to Gradle Module Metadata (`do_not_remove: published-with-gradle-metadata`) it parses,
parent and imports included, only while it has nothing cached for that module, and then uses
the `.module`. No warm run, check or write, meets such a POM's parent or imported BOM, so a
policy missing one passes every warm run: json-iterator's warm-derived policy never carried
`org.ow2:ow2:1.5`, the parent of asm 9.0's POM, passed its write runs, and was refused once a
cold cache fetched it (2026-11-02). A write run names
nothing that only the IDE sync or a workflow's init script resolves (the Gradle sources zip
under `gradle:gradle`, the sources and metadata of the Kotlin libraries Gradle embeds under
`org.jetbrains.kotlin` in a build whose own class paths hold no Kotlin, Groovy's sources and module in a
build that compiles against the Gradle API, an unsigned module's sources jar, the sources
jar of a module whose key must not vouch, the
dependency-graph plugin), so those rules keep their scopes and keys through a trim, a javadoc
entry stays while its module is on a project's `runtimeClasspath` in a group
`verifySavaAttestations` verifies, and the pin or entry of a sources jar that is not exempt
while its module is on a class path: no run of steps 1, 3 or 4 checks them, and the IDE's next sync, for the dependency-graph
plugin the dependency-submission workflow, or for a javadoc entry `verifySavaAttestations`,
refuses what a trim took (the end of Adopting and
updating, below). A repository with no build that compiles against the Gradle API, whose
cold run meets Groovy only as the `groovy-bom` that PIT's JUnit plugin imports, scopes its
`org.apache.groovy` rule to that module at its next policy edit, as it does the Spock key
to `spock-bom`. The change that later adds such a build takes the group-wide rule back,
since the IDE's sync then asks for Groovy's sources and module under it.

### Adopting and updating

A new policy is the three files and the declaration, committed together, with allow-rules
in a deny-by-default `.gitignore`; start it from the fleet's keys as above. For a new
policy and for every change to one:

1. Run the change through every build of the repository; CI runs only the root one:

   ```bash
   ./gradlew --no-configuration-cache check resolveVerificationTools
   ```

   Without the configuration cache: a reused entry resolves nothing, and so verifies nothing.
   `resolveVerificationTools`, registered by the [hardening feature](#project-plugins) in
   each hardened project, resolves the PIT, ArcMutate and Jazzer artifacts that only the
   mutation and fuzz tasks resolve, so `check` covers them without a campaign; without it a
   repository first meets an unverified tool artifact at a mutation run or a fuzz
   run. A repository with no hardened project runs `check` alone. ArcMutate is on that
   classpath only where `arcmutate-licence.txt` is present, so run this step on a licensed
   machine, or the ArcMutate rule goes unexercised until a licensed `pitest<Suite>` gate
   refuses the bump. Run a standalone build's own tasks too (`./gradlew -p jmh jmhJar`, in
   sava). On a tool bump, each hardened project's `dependencies --configuration pitest` and
   `jazzer` reports from before and after show the modules that left those graphs; one under
   an exact-version rule or a pin makes the bump a trim. The reports fetch no jar and name no
   parent POM, so they replace neither step 3's write run nor step 4's cold run, and they
   show nothing of the plugin class path: what a sava-build bump takes off it, as 21.8.5
   took the JMH plugin and its chain, shows only when the modules an empty home (step 4)
   fetched are compared with the policy.

   A build that declares the dependency-analysis plugin [on demand](#dependency-analysis)
   owes this step a second run, with the property set, and step 3's write and step 4's cold
   run owe the same one:

   ```bash
   ./gradlew --no-configuration-cache -PdependencyAudit checkModuleDirectivesScope
   ```

   The property puts the plugin's chain on the settings class path and the analysis into
   the build, and that one task runs the analysis in every module, so the second run does
   not repeat `check` or `resolveVerificationTools`.
   The run without the property resolves none of the plugin's chain, so it passes whatever
   became of the rules only the chain meets: in one consumer it still passed with six of
   them deleted, the `org.jetbrains.kotlin` rule among them, and only the audit run refused.
   Which rules those are differs by graph (sava's own class paths still hold Kotlin) and
   shows in an empty Gradle home (step 4): list the module directories under
   `caches/modules-2/files-2.1` after the runs without the property, run the audit in the
   same home, and compare. In sava, measured at its adoption of 21.8.9 (the plugin at
   3.20.4), they were eleven rules under nine keys, two of them exact-version rules for keys
   on the version-scoped list, so a trim judged without the audit run takes those keys' list
   lines and keyring blocks with it, and they come back only from git history. The second
   run is in addition to the first, which checks the class path every other build loads.

   After a policy edit `verificationKeyStatus` runs beside this check
   ([Key status](#key-status)): it asks the network, so `check` does not carry it. It reads
   only the keys the policy still trusts, so a key that is about to lose its rule is looked
   up before the edit (step 2's conversion).

2. A "Dependency verification failed" report names each refused artifact and the reason.
   A refusal that only the graph of an included sibling repository brings is the exception
   to every case below: it is answered with `--dependency-verification lenient` on that run
   and never with a rule ([The policy and what it trusts](#the-policy-and-what-it-trusts)).
   Lenient demotes every refusal of that run to a report, so read it: each refusal that is
   not the sibling graph's alone is settled by the cases below.
   For a file whose key a trim dropped, or whose entry under a key that must not vouch a trim
   dropped, read first where
   [The policy and what it trusts](#the-policy-and-what-it-trusts) begins "A key a trim dropped".
   - **A bump under a key listed as unauthenticated** (the PIT and ArcMutate signers, a
     library signer with no publisher source): check the release, then change the `version`
     on that key's rule, unless its line gives a reason to stop. For the PIT and ArcMutate
     signers sava-build audits the release in the commit that moves the tool, which the
     release notes link: read that audit, and check that the refused version is the one
     sava-build's `gradle/libs.versions.toml` pins at the tag you adopt. For a library signer,
     check that the refused version is the one the reviewed dependency change brings in and
     that the project announces it in its own repository or on its own site, as a tag or in
     release notes, and look once more for a publisher source. Finding one widens the rule to
     the group or module the key signs and takes the key off the list, in one edit.
   - **A key that must not vouch, to convert**, when the guard names its rule or
     `verificationKeyStatus` its revocation. For a release Gradle checks the jar, the
     `.module` file or else the pom, each parent pom and BOM, and a sources jar when the IDE
     asks for one, or a sources or javadoc jar when `verifySavaAttestations` does, for a module
     in a group it verifies; under the sources-jar exemption Gradle refuses no file the line matches. The pom beside a `.module` file it fetches and does not check while it
     reads the module file; served without its marker, or without the module file, that pom
     is checked and, having no entry, refused.
     1. Look the key up first. Run `verificationKeyStatus` while the rule still names the
        key, and read the key's own line in its receipt ([Key status](#key-status)), the
        revocation and its reason, even where the task passes: a sava-build from 21.8.2 to
        21.8.11 only warns of a revoked key that is trusted at an exact version, and once the
        rule is gone the task no longer reads the key. A key whose status a server left
        undecided has not been looked up, and the run is repeated until the servers answer.
        Nor has a revoked key whose line carries a server's error in its reason, and that
        run is repeated too: a revocation read from one server decides the state, and the
        server that did not answer may hold a harder one. A server's `404` is its answer
        that it holds no copy: a key one server holds, where every other server answers
        `404`, is decided, with that server alone in its `servers` column. A key no server
        holds has no
        revocation to read: what its publisher says of the key today is read in the
        lookup's place, and without that its files are held to what the next case asks of
        a release this policy has never trusted. The line does not show every revocation
        a certificate holds: the task reads no further than the first one listed for a key
        or for a subkey, and of a subkey the rule does not name it notes a date at most.
        So the whole certificate of each key to convert is read as well, from each server
        the task asks, these two unless `-PsavaBuildKeyServers` names others:

        ```bash
        home=$(mktemp -d) && n=0 &&
        for server in https://keys.openpgp.org https://keyserver.ubuntu.com; do
          n=$((n + 1)); echo "== $server"
          curl -fsSL --proto-redir '=https' -o "$home/$n.asc" "${server%/}/pks/lookup?op=get&options=mr&search=0x<fingerprint>" || continue
          gpg --homedir "$home" --dearmor < "$home/$n.asc" > "$home/$n.gpg" || continue
          gpg --homedir "$home" --no-default-keyring --keyring "$home/$n.gpg" --with-colons --with-fingerprint --with-subkey-fingerprint --list-keys
          gpg --homedir "$home" --list-packets "$home/$n.gpg"
        done
        ```

        GnuPG runs there in a home of its own, since one that uses `keyboxd` ignores
        `--keyring`. A server's `404` is its answer that it holds no copy; any other
        failure, and a saved answer that holds more than one `pub` record or none of whose
        `fpr` records is the fingerprint, all forty digits, is a server that did not
        answer. The packets are read from that same file. A
        signature packet of `sigclass 0x20` revokes the key, and one of `0x28` the subkey
        whose packet it follows; its reason is the `revocation reason` on its
        `hashed subpkt 29` line, `critical hashed subpkt 29` where the signer marked it
        so: `0x01` for superseded and `0x03` for retired. A reason on a `subpkt 29` line
        without `hashed` is not the signer's. A revocation with any other reason, or with
        none, bars this conversion whatever the receipt says: it counts as none given, and
        a key revoked as compromised, or with no reason given, is not converted this way
        (below). A sava-build older than 21.8.2 has no such task, and there these
        commands are the lookup. Then take the checksums while the
        rule still stands, and before the
        sava-build pin moves when it is the new guard that asks: run every build strictly
        from an empty
        `GRADLE_USER_HOME` (step 4), with `GRADLE_RO_DEP_CACHE` unset as there, and with
        `-Dmaven.repo.local=<an empty directory>`, so
        that each file is one Gradle fetched and accepted under the key's own rule. A build
        that declares the dependency-analysis plugin on demand runs both of step 1's
        invocations in that one home, since only the one with `-PdependencyAudit` fetches
        the plugin's chain. In that
        home the files Gradle checked are the ones with an `.asc` beside
        them; take `shasum -a 256` of each one the key signed (`gpg --list-packets` on the
        `.asc` prints the signature's key id, the last sixteen digits of the fingerprint the
        rule carries). Take the sources jar of each converted module as well, where it
        publishes one that is not exempt, whether or not the IDE
        has asked for it yet, and the javadoc jar of each one in a group
        `verifySavaAttestations` verifies (its `groups`: `savaAttestations.groups` unless the
        task sets its own, `software.sava` by default; a sava-build from 21.5.1 to 21.8.12
        asks whatever the group, so under such a pin that is every group, here and wherever
        this guide names the groups it verifies) on
        the `runtimeClasspath` of a project that applies
        `software.sava.build.check.attestations`, as every `software.sava.build.java-module`
        project does: with its documentation check on, the default, `verifySavaAttestations`
        asks for the sources and the javadoc jar of each module of those groups on that class
        path (of one published with Gradle Module Metadata, the ones that metadata
        names). Neither step 1's check
        nor step 4's cold run asks for either jar, so a scratch build does, where there is one
        to take, in the same home, with
        that variable unset and with the same property. It
        sits outside the checkout, where the guard does not take it for a standalone build
        of the repository, and holds an empty `settings.gradle.kts`, a `gradle/` directory
        with links to this checkout's policy and keyring (links, not copies, so that
        sub-step 4's run reads the policy as it then stands), and a `build.gradle.kts` that
        lists each jar to take, of each converted module at each of its versions:

        ```kotlin
        // The repositories of the build that resolves the modules listed below, in that build's
        // order and with its content filters. Maven Central alone is an example.
        repositories {
          mavenCentral()
        }

        val sources = listOf(
          "net.sf.jopt-simple:jopt-simple:4.9:sources",
          "net.sf.jopt-simple:jopt-simple:5.0.4:sources",
          // and "<group>:<name>:<version>:javadoc" for each javadoc jar to take
        ).map {
          configurations.detachedConfiguration(dependencies.create(it)).apply { isTransitive = false }
        }

        tasks.register("sources") {
          doLast { sources.forEach { println(it.singleFile) } }
        }
        ```

        ```bash
        env -u GRADLE_RO_DEP_CACHE ./gradlew -p <that directory> -Dmaven.repo.local=<an empty directory> --no-configuration-cache --dependency-verification strict sources
        ```

        Each line has a configuration of its own: asked for together, two versions of a
        module resolve to the higher one alone, and the lower one's jar is never
        requested. The `repositories` block is the one of the build that resolves the listed
        modules: for a module on the settings or a build script's class path, that script's
        own `buildscript` repositories, followed, when the script requests a plugin, by the
        settings script's `pluginManagement` repositories, or by the Gradle Plugin Portal
        where that block declares none, and for one on a project's class path the block
        sava-build declares for projects as the version the build pins at this point declares it
        ([base.repositories](src/main/kotlin/software.sava.build.base.repositories.settings.gradle.kts)
        is this version's), with the repository's `extraGithubPackageRepos`, each URL once
        and filtered only where it is one of the built-in ones, or a standalone build's own.
        Each block has a scratch build of its own, listing the
        modules that block resolves, so a module on a plugin's class path and on a project's
        is listed in two: the real build's cold run prints the URL of each file it fetches
        when `--info` is added, and a module it fetched from more than one repository goes
        on the list of each block that fetched it. Order and filters decide which repository
        serves a module's metadata, and Gradle asks that repository alone for the module's
        files: under another order this build can ask one that holds the pom and no sources
        jar, and find none where the real build's repository holds one.

        The run prints each jar Gradle accepted under the key's rule, the file to
        take the checksum of, when both links of that scratch build are this checkout's
        policy and keyring (`[ <link> -ef <file> ]` holds for each). With links that point
        nowhere the build verifies nothing and prints the jars all the same, and with links
        to another checkout it verifies that one's policy. A line comes off a list only
        when the repository that
        supplies its module to the real build under that block has no such jar for that
        version, as is usual for a parent pom or a BOM. The run then fails with
        `Could not find <name>-<version>-sources.jar`, or `-javadoc.jar`, and names the
        location it searched, and
        that location is in the repository the `--info` run shows the module's own files
        fetched from under that block. It stops at the first jar it cannot find, so it runs
        again after each line taken off, until it passes or no line is left. The same message with a location anywhere else shows
        only that the block differs from the build's.
        `Could not find <group>:<name>:<version>` means that no repository of the block
        serves the module: it belongs on another block's list, or the transcription dropped
        a repository the build's block declares. The remedy is never a repository that block
        does not declare.

        Where this conversion moves the sava-build pin and the new version's block for a
        listed module differs from the old one, one more scratch build carries the new
        version's block and lists every line of each converted module that block resolves,
        those the old block's run took off its list included: the
        repository it selects can
        serve other bytes, or a jar the old one lacked, and the rule still stands to admit
        them. A line this build's run takes off its list comes off provisionally, with the
        location the run searched kept: the real build still resolves under the old block,
        so no `--info` run yet shows the repository the new version takes the module from,
        and sub-step 4's cold run is the first that does.
        A file this build returns with another checksum than the one already taken is not
        entered twice, since a
        file has one entry: the pin waits until the difference is explained.
     2. Compare each checksum with a copy that predates the conversion where one exists,
        such as the same file in a Gradle home that has held it for months. A file the cold
        run took from the Maven local repository is no second copy: without the property
        above an empty Gradle home still uses that file when the remote's checksum matches
        it, and the run's `--info` output names both
        (`Found locally available resource with matching checksum`). The line also prints
        when a file one repository served, already in the home, answers for the same file
        asked of another, so the path it names says which: one outside the home is the
        Maven local copy. With the property the
        Maven local copy is one more to compare with. Its modification time can be the
        server's and not the day this machine got it, so it gives no held-since date. The
        checksum fixes the bytes the policy already trusted and proves nothing more about
        them.
     3. Enter the files, then delete the rule and the key's list line; a key that
        sava-build's list does not name keeps its line, marked `must-not-vouch`. Entries
        first: where the file is on the settings class path, as foojay-resolver's is in
        every consumer, a policy with neither rule nor entry refuses the build before the
        guard can say anything. Where it is a sava-build bump that brings this guard, the
        pins move now, in one commit with the policy: a guard older than 21.8.12 refuses each
        of these entries (`<ignored-key …> skips that key's signatures`, with advice to
        authenticate the key that does not apply here), so no run passes between entering
        the files and moving the pins.
     4. Run step 1's check and step 4's cold run again, the cold run as before, with
        `GRADLE_RO_DEP_CACHE` unset and the same `-Dmaven.repo.local`, and with `--info`
        where the new version's scratch build took a line off its list: the location that
        build searched is in the repository this run shows the module's own files fetched
        from. Where it is anywhere else, that build did not ask the repository the real
        build uses: with its block corrected and its lines back on its list, it runs with
        the others below. Then, in the cold
        run's empty home, the `sources` command of each scratch
        build that still lists a line, the new version's among them, each build's two
        links checked as in sub-step 1. The report says which a refusal is: a missing entry
        is a file this policy has never trusted (next case); a checksum that differs is the
        same file name served with other bytes, and then the reviewed checksum stays and the
        commit that moves the pin does not land until the difference is explained. With the
        rule gone, a scratch build refuses a jar on its list that has no entry; neither step 1's
        check nor step 4's cold run does. `verifySavaAttestations`, outside `check`, refuses
        a javadoc jar it asks for, of a module in a group it verifies, and a sources jar it
        asks for that is not exempt, as the IDE's next sync does such a
        sources jar of a module on a class path a sync reads (the end of this section); for
        a module that only a tool's configuration holds, such as `pitest`, neither asks. Where
        a scratch build still lists a line, see one refuse once: keep a copy of the policy file, delete from the working
        tree the entry of one jar on its list, and its run fails and names the
        jar. Copy the file back and run it again on the complete policy. That refusal shows
        one build's links at work; the other builds rest on the link check.

     What decides is whether the key's rule still stands: while it does, every file of the
     release that Gradle checks is entered this way, the sources jar, unless exempt, and any
     other this repository has never fetched among them, and once it is deleted a file with no entry is
     one this policy has never trusted (next case). A
     key revoked as compromised, or with no reason given, is not converted this way: its
     checksums cannot come from a fresh download ([Key status](#key-status)).
   - **A new release signed by a key that must not vouch**: stop, and find out why an old
     key signed it. An existing old release that a dependency change brings into the graph
     under one of these keys is one this policy has never trusted, and so is a file of a
     converted release that has no entry yet, such as a sources jar, not exempt, that the IDE
     asks for later or a parent pom only a cold cache meets. The key's signature over a fresh download
     does not admit such a file: that would be the key vouching once more, and a substitute
     signed with a stolen key would become the policy's baseline. Its checksum has to rest
     on something other than that key, and the commit says which of these it is, with the
     evidence:
     - the publisher's own checksum, taken from the project's site, its release
       announcement or its source distribution, not from the repository that serves the
       file;
     - a copy known to predate any possible compromise of the key, such as the same file in
       a Gradle home or a Maven local repository. The day the key was retired or expired
       does not give that cutoff by itself, since a key can be taken while it is still in
       use, so the commit says what is known of the key and since when the copy was held
       (for a file in a Maven local repository that is not its modification time, which can
       be the server's), and a copy that this does not show to be early enough is not such a
       copy.

     A pin already reviewed for the same file, in another policy of the fleet or in
     sava-build's own, shows that both hold the same bytes and counts only as far as the
     commit that entered it traces it to one of the two. A pin made by converting a rule
     (the case above) rests on the key's signature over a fresh download, which is enough
     for the repository that already trusted the release and for no other; sava-build's
     own entries, and those of the policy its tests use, are such pins.

     A file with neither stays out, and the dependency change waits or takes another
     release ([Key status](#key-status) holds every file of a key revoked as compromised,
     or with no reason given, to the same). The refusal's report names each file and the
     key that signed it, by the last sixteen digits of its fingerprint where the keyring
     does not hold the key; a parent pom or a BOM the release brings is a file of its own
     and goes by the case of the key that signed it. The entry needs the key's block in the
     keyring ([The guard](#the-guard)), taken from another policy's keyring or from the
     publisher's own key file: the block grants nothing, the checksum decides. Then step
     1's check and step 4's cold run.
   - **A new signing key**: confirm the fingerprint from the publisher, then add a
     `trusted-key` scoped to the publisher's group or module, and its public key to the
     keyring. With no publisher source, a key that gradle/gradle's own policy trusts is
     trusted here on that corroboration, with a note in the list's header: their trust
     establishes who owns the key, so the rule covers what that owner signs within the group
     gradle/gradle names for it, the module they name or any other, a parent POM included, and
     nothing in a group they do not name; `verificationKeyStatus` warns once their policy no
     longer carries the key or names only other groups. A key with neither source gets a rule
     at the exact version and a line in the list. A revoked or superseded key
     (gradle.org/keys lists Gradle Inc.'s) is a key that must not vouch, whatever its rule said
     before: the rule goes, the files it signed are admitted by SHA-256 (above), and its
     line in the list says `must-not-vouch`, under the fingerprint the rule carried. Gradle
     sees no revocation; `verificationKeyStatus` (Key status, below) is how one is learned.
   - **An unsigned artifact**: review it, then pin its SHA-256 in a `component` entry.

3. Gradle can draft these entries. Run it online, on a clean tree, from the checkout root
   (from a standalone build it replaces the keyring symlink with a copy; with `--offline`
   Gradle 9.8.2 pinned POMs whose cached signatures it did not consult), then keep only what
   you reviewed:

   ```bash
   ./gradlew --no-configuration-cache --write-verification-metadata pgp,sha256 --export-keys \
     build resolveVerificationTools
   ```

   A new policy adds `-x verificationPolicy` to that run, and so does a trim's write from an
   empty `<trusted-keys/>`: the guard runs before anything resolves and refuses a list whose
   keys no rule names, so the write would fail before it drafts them.

   A build that declares the dependency-analysis plugin on demand writes once more with the
   property (step 1), adding `-x verificationPolicy` where the run above takes it:

   ```bash
   ./gradlew --no-configuration-cache -PdependencyAudit --write-verification-metadata pgp,sha256 \
     --export-keys checkModuleDirectivesScope
   ```

   The result is a candidate, never the reviewed policy. On a tool bump it widens the
   version-scoped key to every version, and it can narrow a publisher key to the one version
   it saw, as a rule with a version or as a per-artifact `<pgp>` entry; it writes an
   `<ignored-keys>` fallback, with checksums, for a key it cannot find, after which that
   signature is never checked; for every key that must not vouch whose signature it can
   check it drafts a rule again, some wider than any the policy held (a module without its
   version, a whole group), and `<pgp>` lines beside them or inside the key's reviewed
   entries (one consumer's audit write put one into the entries of two parent poms), all of
   which the guard refuses and none of which is kept, so every write over such a policy has
   those lines to discard, the ones inside an entry among them, and apart from such a line
   the key's reviewed entries come through it as they were;
   it never removes a stale entry; and it consults key servers
   while writing, whatever `<key-servers enabled="false"/>` says, unless the run is
   `--offline`, so authenticate any key it adds. `--export-keys` writes every key
   Gradle met during the run together with every key already in the keyring file, so an
   export never drops a key: after a prune, delete by hand only the blocks that no remaining
   rule, `<pgp>` entry or ignored key names (a key that keeps any scope or any entry that
   ignores it keeps its block; a rule's id may
   be a subkey's fingerprint, so match a block by its primary or subkey fingerprint, whose
   last sixteen hex digits are the `pub` and `sub` labels in the file; cut each block with
   one adjacent blank line, the one before it for the file's last block), then write once
   more and commit what it leaves, since that write drops a blank line a cut left at the end
   of the file; the proof is the write after it, which changes nothing. The
   committed files should be Gradle's own output for the graph, so that a regeneration with
   no dependency change is a no-op and any diff is a change to review. A policy with a key
   that must not vouch is never quite that: each write drafts that key's rule again, so
   "changes nothing" there means nothing but those drafts.

   A write can also draft lines that are not the graph's. Two kinds are known, and both are
   discarded:
   - Under 21.8.8 and 21.8.9 `check` realized every task, java-module-dependencies'
     `recommendModuleVersions` among them, whose `latestVersionsClasspath` (the newest release
     of every module on the class paths) a write then resolves. Its lines trust what only that
     configuration needs: releases newer than any the graph resolves, alphas included, and the
     keys or version-free rules only those releases bring in (a Helidon regex, in one
     consumer). A write under the release after 21.8.9, which no longer realizes the task,
     drafts none of them.
   - Now and then a write drafts a checksum-only line, with no `reason`, for a metadata file (a
     `.module`, or a BOM's or a parent's `.pom`) under a key rule the policy already has,
     sometimes at a version no command-line run resolves. Where the file's own detached
     signature verifies under that rule (the Gradle cache keeps the `.asc` under the same
     version, in a directory of its own), the line only pins bytes the rule already vouches
     for, which this policy leaves to the signer; a file without a signature of its own is a
     pin to review like any other. Its cause is not traced, and a later write does not repeat
     it.

   Any other line is a change to review, even one that no command-line run needs: a scratch
   suite and the IDE's sync resolve what step 4's runs do not (the end of this section).

4. A warm cache can hide parent-POM metadata that a cold one fetches. Validate a new parent
   or BOM, and every trim, with an empty `GRADLE_USER_HOME`, running every build of the
   repository as in step 1, each standalone build with its own step-1 tasks (the hardened
   tasks and `resolveVerificationTools` exist only where the hardening feature is applied):
   copy only the `org.gradle.java.*` lines of your `gradle.properties`, keep the environment
   variables those lines name (`org.gradle.java.installations.fromEnv=JAVA_HOME` needs
   `JAVA_HOME`, which an `env -i` drops), and pass package credentials as
   `ORG_GRADLE_PROJECT_*` environment variables. Leave `GRADLE_RO_DEP_CACHE` unset: the
   read-only dependency cache it names serves metadata and files without fetching them, so
   the run is not cold and the home never holds what that cache served. Offline use needs an online run first; cached signature files
   alone do not prove an offline run can resolve them. A cold run resolves and verifies every
   class path but re-executes no task whose outputs are present, since task history lives in
   the project's own `.gradle` directory: it proves resolution, not a test run.

No step needs the IDE, and no session runs, asks for or reports a sync. IntelliJ's sync resolves through the
same policy in the same mode, so it can refuse an artifact and never admit one to a build,
and once the steps above pass it can refuse only what no command-line run resolved. The
known cases: the Gradle sources zip, which Gradle Inc.'s publishing key
(`EA96F38569C044AAEF7FCF732887F479B0B9771A`, signing subkey `51FBF517CE6D6B80`) covers under
a `gradle:gradle` rule, and the metadata and, unless exempt, the sources of the Kotlin libraries Gradle embeds, under the
`org.jetbrains.kotlin` key, both asked for whatever the download-sources setting; Groovy's
module and, unless exempt, its sources under the `org.apache.groovy` key, in a build that compiles against the
Gradle API (this one, and sava's `gradle/plugins`); the sources jar, unless exempt, of each module on a
source set's, a build script's or the settings script's class path, in the build and any it
includes, which passes under the rule that admits the jar when the module's key signs it
too, needs a pin of its own, beside the jar's, when the module is unsigned and publishes
one, and needs an entry of its own when the module's key must not vouch (step 2); and the
class path of a source set that no step above builds, such as the git-ignored
`scratch` suite HARDENING.md has each hardened project register. An IDE or plugin update
can add a case. No run of steps 1, 3 and 4 therefore checks what only those cases rest on:
a rule, a scope or a keyring block that nothing on the command line uses, an unsigned
module's sources pin, the sources entry of a module whose key must not vouch (step 2's
scratch build asks for it at a conversion, and `verifySavaAttestations`, outside `check`,
can ask for one, and for the javadoc entry, on a project's `runtimeClasspath` in a group it
verifies) and, after a wrapper bump, that the sources
zip and the Kotlin and
Groovy the new Gradle embeds are still signed by the keys the rules trust (gradle.org/keys
lists Gradle Inc.'s). A session that edits one of them, bumps the wrapper, or adds a build
that compiles against the Gradle API says so where
it reports the change, and a report of any other change says nothing about the IDE; the
IDE's next sync, whenever it comes, is the check. A refusal
shows in the sync output, a refused sources zip at first only as "Could not resolve Gradle
distribution sources" (the IDE reloads only after a build-script change that is not a
comment, and failures land in `~/.gradle/daemon/<version>/daemon-<pid>.out.log`), and the
rule comes back from git history as a trimmed key does.

### The guard

The settings plugin guards the policy: `verificationPolicy`, registered on the root project
with every project's `check`, `qualityGate` and jlink `image` task depending on it (the last
so that a Dockerfile's image-only run checks the policy too, since a build context that lost
the policy files would otherwise build an unverified image with no word while CI stays
green), fails when the policy breaks the rules above. Each of the four settings must be one
active `<configuration>` element written exactly; there are no other ignored keys, no
`trusted-artifacts` exemption but the sources-jar one above (at most one `<trust>` in the
file, empty, unprefixed, directly under `configuration/trusted-artifacts`, with no attribute
but its two, each with the value shown), and no per-artifact `<pgp>` entries, `md5` or
`sha1` pins, or `component` pins of `0.0.0-test`, which a regeneration run with `-PsavaBuildLocalRepo`
writes; no rule trusts a key that must not vouch, one sava-build's own list names or a
`must-not-vouch` line does, and such a key is ignored only by its fingerprint, in the entry
of a file that has one entry, holding the ignored keys, one `<sha256>` under the reason
above and nothing else, with the key among those Gradle itself reads from the keyring file,
which the guard asks Gradle's own reader for, since Gradle matches the fingerprint through
nothing else (on a Gradle that does not let it ask, the task warns that the keyring was not
checked and reads the file through nothing of its own); a checksum
under that reason sits in such an entry; every `trusted-key` rule names a group, trusts no file, and uses no regex but the
one Gradle writes for a group of at least two segments and its subgroups; a key listed in
`version-scoped-keys.txt` is trusted only at exact versions and an unlisted key never at a
version; a listed key no rule uses is a stale line unless the line says `must-not-vouch`,
and a key is listed once, by its 40-digit fingerprint; the root `gradle.properties` carries the
declaration, which a standalone build's own line never stands in for, and no committed
`gradle.properties`, in the root or in a standalone build, relaxes the mode, with or without
a policy; a keyring, a version-scoped list, a standalone
build's links or the declaration without the policy file is a policy deleted or never
committed and fails, while a repository with no policy and none of those is left to the CI
notice; and a standalone build, a direct child
directory with a settings script of its own, included by the root or not, holds the two
files as symlinks to the root's, since a build invoked directly reads only its own
`gradle/`; a child holding a `.git` entry is another checkout, not a build of this one. A
standalone build that applies the settings plugin itself gets a guard of its own, which
follows its policy link into its parent directory's build, runs the rules there and reports
them as the parent's; a link anywhere else, a dangling one, or a linker that guard would
never discover is refused. The
task reads the checkout as it is, the committed files and the direct child directories'
settings scripts, so a scratch project inside the root is seen too unless it is a clone with
a `.git` of its own; a mode passed on the command line or set in `~/.gradle` is beyond it,
as is the configuration cache, which Gradle reuses across `--dependency-verification`
changes. CI warns, through sava-build's root action, when a repository has no policy or a
committed `gradle.properties` relaxes the mode, on any plugin version; the no-policy warning
becomes an error once the fleet carries policies. A repository whose existing policy breaks
the rules fails `check` on adoption:
bring the policy into line first, starting from the fleet's keys.

### Key status

Gradle verifies a signature against the committed keyring and nothing else: a key its
publisher has revoked, or has let expire, goes on vouching for every release its rule covers,
and the keyring Gradle's export writes cannot even hold a revocation certificate.
`verificationKeyStatus`, registered on the root project beside the guard and outside `check`
because it asks the network, fetches every key the policy trusts (each `trusted-key` id and
each per-artifact `pgp` value) from keys.openpgp.org and keyserver.ubuntu.com, reads the
revocation and the expiry from the copies they hold, and writes
`build/reports/verification/key-status.tsv`, one dated line per key. A revoked key that any
rule still trusts fails the task, at exact versions too, and so does a key whose status a
server left undecided, by a timeout, a refusal or an answer that is not a key: a question not
answered is not a pass, and the run is repeated when the servers answer. An expired key, a
key no server holds, an expired or revoked signing subkey of a current key, and a
key whose expiry no server copy tells warn: publishers do sign with expired keys and Gradle
accepts those signatures, a
key no server holds was authenticated from the publisher's own file, and keys.openpgp.org
serves a key without its user ids, and so without the self-signature that carries its expiry,
until the holder verifies an address (the other server's copy then speaks). Run it on the
release checklist beside `hardeningCertify` (HARDENING.md), and after a policy edit beside
step 1's check; a revocation is answered by step 2, the key trusted for nothing, the files
it signed admitted by SHA-256, and a rule for the publisher's new key once confirmed. After a
hard one (key compromised, or no reason given) a signature proves nothing, not even when it
was made, so every file the key signed is held to what step 2 asks of a release the policy
never trusted: its checksum rests on the publisher's own checksum or on a copy known to
predate any possible misuse of the key, and never on a fresh download alone or on a pin that
traces to one; a release with neither is not admitted until a release under the new key
replaces it. The task also reads the keys the
list's header names as trusted on gradle/gradle's corroboration alone, fetches gradle/gradle's
policy as it is today, and warns when a key is no longer there or is vouched for in other
groups only, since that trust rests on their continued judgement; when that policy cannot
be fetched, or the answer is not one, those keys were not checked: the task fails as it does
for an undecided key, and the run is repeated when the source answers.
`-PsavaBuildKeyServers=<url>,<url>` replaces the two servers, for a mirror or a test, and
`-PsavaBuildCorroborationSource=<url>` the copy of gradle/gradle's policy. The task exists because Gradle Inc.'s publishing key, revoked
on 2026-08-08, was found trusted version-free in every fleet policy on 2026-10-31.

### Unpublished sava-build

The `0.0.0-test` artifacts that `-PsavaBuildLocalRepo` resolves are unsigned local build
output, so a strict policy refuses them at settings-plugin resolution. Pass
`--dependency-verification lenient` with the property, for that flow and for a run that
includes a sibling repository the policy refuses (above), and for nothing else; it reports the
refusals instead of failing, and `tools/local-fuzz.sh` passes it for every consumer run and
fails the run if anything else is refused. Never add trust for `0.0.0-test` to a policy, and
never relax `org.gradle.dependency.verification` in a committed or a user-wide
`gradle.properties`: the first `verificationPolicy` refuses, the second relaxes every build
on the machine where no guard can see it; the committed value is `strict`, the policy's
declaration. See [Local adoption and releasing](#local-adoption-and-releasing). This
repository's own tests pass the flag in one more place, offline, to the fixtures that run
outside the fixture policy ([The fixtures' verification policy](#the-fixtures-verification-policy)).

### Engine controls

`tools/VerificationControls.java` exercises Gradle's verification engine itself, with
disposable keys, artifacts and a loopback repository: checksum and signature refusals,
untrusted and missing keys, key scoping, artifact-level pins, a key ignored on one file so
that its checksum alone admits it, a keyring with a block that does not parse, policy
ownership in composite builds, and refusal before settings code runs. Re-run it after a Gradle wrapper bump, from
any checkout, with a JDK 25 or newer, GnuPG and that checkout's wrapper distribution
installed:

```bash
java --source 25 tools/VerificationControls.java --checkout <checkout> --work-dir <new directory>
```

It uses private Gradle and GnuPG homes (the GnuPG home under `/tmp`, where an agent socket
path fits the limit), passes child processes an allow-listed environment, reads no
credentials, writes no shared cache, and takes about a minute. It tests the engine, not a
repository's policy; `verificationPolicy` and the builds above do that.

## Developing sava-build

To drive a plugin change from a consumer project, publish this checkout to its local
Maven test repo and point the consumer at it. **The publish is not automatic**, and a
forgotten one is invisible in the consumer's output — it just keeps resolving the
previously published jar — so chain the two rather than remembering the first:

```shell
(cd <sava-build> && ./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository) \
  && ./gradlew check -PsavaBuildLocalRepo=<sava-build>/build/sava-test-repo --dependency-verification lenient
```

Run from the consumer's directory. The `0.0.0-test` publication is unsigned, so a consumer
that enforces [dependency verification](#verifying-sava-artifacts) refuses it under the
strict default; `--dependency-verification lenient` reports it instead of failing. Pass the
flag on every command that carries the property, and otherwise only on a run that includes a
sibling repository the policy refuses; with the property in
`~/.gradle/gradle.properties`, that is every command until it is removed. A republished
`0.0.0-test` is picked up immediately (`file:` repositories are re-read on each resolution),
so the chained form makes the stale case unreachable instead of merely detectable. In a
composite (a `jmh/` that `includeBuild`s its root), prefer an absolute property value: a
relative one is resolved against each build's own settings dir, so the builds would read two
different repos — and the notice reports the dir the build that registered it resolved,
which need not be the one that served the plugins.

Lenient mode demotes every refusal to a report, so read the "Dependency verification failed"
report of each run: anything refused other than `0.0.0-test` is a refusal to settle before
pushing, as `tools/local-fuzz.sh` does for every consumer run, failing the consumer on it
and naming the refused modules. A refusal of a third-party artifact that only the unreleased
plugin pulls in means the consumer's policy lags the plugin's dependencies: trust that
artifact or key in the consumer first. A run that reuses a configuration-cache entry reports
nothing, at execution time too, since Gradle reuses the stored resolution. The chained
command above configures afresh, because the publication's provenance sidecar changes with
every publish and invalidates the entry (Gradle attributes the change to the property); a
`check` repeated without the publish, the second half of the chain alone, replays it and
prints nothing, so pass `--no-configuration-cache` to such a run, as the script's discovery
run does. The script also fails a consumer that verifies its dependencies yet reports no
refusal of `0.0.0-test`, in either of its runs. Never set
`org.gradle.dependency.verification` in a user-wide `gradle.properties`, and never commit
trust for `0.0.0-test` to a consumer's policy: a policy that trusts unsigned local output is
no longer a record of reviewed trust.

Do not republish the static `0.0.0-test` coordinate while a consumer build is running.
The plugin freezes both the loaded code SHA-256 and the configured local-repository JAR
SHA-256 when settings apply, checks them again at evidence boundaries, and refuses PIT,
fuzz, and certification evidence if either path changes. After Maven publication succeeds,
the publish task writes a strict out-of-band provenance TSV beside the JAR. It binds that
JAR digest to the commit and tree, clean/dirty state and Git-status digest, a SHA-256 over
the names, kinds, and contents of every tracked and non-ignored untracked worktree path,
and UTC publication time without making reproducible JAR bytes vary. The task always
executes, so a newer source commit receives a fresh provenance record even when its
packaged bytes are identical. This is the
source snapshot observed as publication completed; Gradle's normal inputs remain responsible
for constructing the JAR, and the sidecar does not claim that the checkout was locked for the
whole build.
Start a new consumer invocation after every publish.

When a handoff or a stale-coordinate diagnosis calls for `--refresh-dependencies`, treat
that invocation as a transport refresh, not a configuration-cache reuse probe. Gradle
does not reuse an existing configuration-cache entry while that flag is present; repeat
the same task graph without it twice when needed — the second no-refresh run must report
that the configuration cache was reused.

Every build that resolves plugins from the local repo also says so, once, at the end:

```
sava-build: this build resolved every 'software.sava.build*' plugin to 0.0.0-test from
the local repo /…/build/sava-test-repo (published 2026-09-02T12:34:56Z (3 min ago);
source snapshot at publication: commit 012345…cdef; tree fedcba…543210; clean worktree; source-state SHA-256
789abc…456def; application-time SHA-256 abcdef…012345), NOT the versions in the plugins block.
```

That notice comes from the plugin itself (`SavaBuildLocalRepoNoticePlugin`, applied by
`software.sava.build`), as a dataflow action rather than a line in the consumer's
settings script — a settings script is skipped on a configuration cache hit, which
silenced the warning in exactly the cases worth warning about: a forgotten publish
changes nothing, so the entry is reused, and switching back into local-repo mode reuses
an existing entry too. The sidecar content is frozen when settings apply and its UTC
timestamp is aged when the action runs. A same-JAR republish changes the sidecar, invalidates
the consumer's configuration-cache entry, and reports the new source snapshot at publication,
including its commit and complete source-state digest. This snapshot records the checkout
observed when the publication completed; it does not claim that checkout is still unchanged
or that it was locked throughout artifact construction. The sidecar does not identify an
exact producer-checkout path, so the notice deliberately does not
guess one from the local Maven repository layout or turn later checkout drift into an artifact
provenance failure. The application-time SHA names
the bytes loaded when the settings plugin applied; a changed local artifact, sidecar, or
JAR/sidecar pairing makes the build fail instead of silently reporting mixed provenance.

The canonical consumer-side block, for a `settings.gradle.kts` `pluginManagement {}`
(copy it whole — the property belongs in `~/.gradle/gradle.properties` or on the CLI,
never hardcoded in the file):

```kotlin
pluginManagement {
  // Point '-PsavaBuildLocalRepo=<sava-build>/build/sava-test-repo' (or set it in
  // ~/.gradle/gradle.properties) at a local sava-build checkout to build against an
  // unpublished plugin change; sava-build publishes that repo with
  //   ./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository
  // and every id below then resolves to the 0.0.0-test module regardless of the
  // version the plugins block requests — which the plugin announces at the end of
  // each build, so this block stays silent. The useModule call also bypasses plugin
  // markers, which the test repo does not contain. Pass '--dependency-verification
  // lenient' with the property, on every command: the test repo's artifacts are
  // unsigned, so a strict verification policy refuses them. The repository filters
  // below are the same as on the sava GitHub Packages repository: sava-build and its
  // plugin markers only, so a stray file in either repository resolves nothing here
  // (the marker regex is unmatched while the test repo carries no markers, and
  // stays for the day it does).
  val savaBuildLocalRepo = providers.gradleProperty("savaBuildLocalRepo")
    .orNull?.takeIf { it.isNotBlank() }
  if (savaBuildLocalRepo != null) {
    resolutionStrategy.eachPlugin {
      if (requested.id.id.startsWith("software.sava.build")) {
        useModule("software.sava:sava-build:0.0.0-test")
      }
    }
  }
  repositories {
    if (savaBuildLocalRepo != null) {
      maven(url = savaBuildLocalRepo) {
        content {
          includeModule("software.sava", "sava-build")
          includeGroupByRegex("software[.]sava[.]build($|[.].*)")
        }
      }
    }
    gradlePluginPortal()
    mavenCentral()
  }
}
```

When done, drop the property and the flag; the unset path is the normal published
resolution.

Verify changes with:

```shell
./gradlew check
```

The [CodeQL Advanced workflow](.github/workflows/codeql.yml) scans GitHub Actions and
compiles the Kotlin convention plugins for analysis on pushes and pull requests to
`main`, weekly, and on manual dispatch. Its compilation keeps dependency verification
strict and disables build/configuration caches and Kotlin incremental compilation so
CodeQL observes the sources being compiled. The scan uses the repository's `JDK_SRC` and
`GRADLE_JAVA_VERSION` variables, matching the Gradle build workflow.

The `check` task also runs TestKit functional tests against a local publication of the
checkout. Tests use fresh fixture directories and two workers by default, and each fixture
verifies what it downloads ([The fixtures' verification policy](#the-fixtures-verification-policy)).
The larger functional suites are split by feature so both workers can stay busy. To compare worker
counts on a particular machine, force just the test task to execute with, for example,
`./gradlew test --rerun -PsavaBuildTestForks=4`; compare with the default two workers using
the same warm caches. Extra workers also need extra TestKit daemons and memory.

The plugin check workflows cache TestKit's separate dependency and compiled-script caches
under `build/tmp/test/work/.gradle-test-kit/caches`, in addition to the outer build's
`setup-gradle` cache. Only successful main builds save TestKit caches; PRs restore them.
Fixture outputs, daemon state, file locks, and configuration-cache encryption keys are
not retained. `check` also runs the local fuzz runner's syntax check and self-test, and
`guardTest`, the tests of the Java programs the composite actions under `.github/actions`
run, each action's source directory compiled on its own at Java 21 with every lint as an
error (the actions compile the same directories without the lints, so a lint a newer JDK
adds cannot fail every repository's release run).

When changing dependencies, regenerate the
[verification metadata](gradle/verification-metadata.xml):

```shell
./gradlew --no-configuration-cache --write-verification-metadata pgp,sha256 --export-keys \
  check generatePrecompiledScriptPluginAccessors
```

The result is a candidate, never the policy: review it against
[Verifying sava artifacts](#verifying-sava-artifacts), whose rules this repository's own
policy keeps (`VerificationPolicySelfTest` runs them against it, since the build cannot apply
the plugin it compiles to itself), and validate it as [Adopting and
updating](#adopting-and-updating) step 1 says, without the configuration cache: a reused entry
resolves nothing, and so verifies nothing. What a regeneration cannot know about this policy,
which it strips of comments on every write:

- The committed files are byte-identical to Gradle's output for the current graph, so a
  regeneration with no dependency change is a no-op but for the rules it drafts again for
  the two keys that must not vouch (below); any other diff is a change to review. Run it
  online: with `--offline`, Gradle 9.8.2 wrote SHA-256 pins for POMs whose cached signatures
  it did not consult. Regeneration never prunes a stale entry, and `--export-keys` writes
  every key Gradle met while verifying, referenced by a rule or not, together with every key
  already in the keyring (a key in the keyring grants nothing; the trust is the metadata's),
  so an export after a prune keeps the pruned entries' keys; prune by hand against a
  from-scratch regeneration, delete the blocks no remaining rule or ignored key names by
  its primary or subkey fingerprint (the file labels blocks with the last sixteen hex
  digits), and confirm the keyring's key set afterwards: in this repository `KeyStatusTest`
  fails when a block is named by no rule and no ignored key, a rule's or an ignored key's
  key is in no block, or a block is not read as one key under its label.
- The unsigned `org.gradle.kotlin.kotlin-dsl` plugin marker is pinned by SHA-256 at the
  version the wrapper embeds (9.7.1 took 6.7.3, 9.8.x took 6.7.6, 9.9.0 takes 6.7.13): a wrapper bump moves it,
  failing with "Dependency verification failed ... kotlin-dsl.gradle.plugin-<v>.pom", so
  replace that pin in the commit that bumps `distributionSha256Sum`.
- `org.gradle:github-dependency-graph-gradle-plugin` is resolved only by the
  dependency-submission workflow's init script, which no command-line regeneration sees:
  keep its `trusted-key` rule and its key in the keyring, and validate a change with the
  strict dependency-graph generation that workflow runs as well as with `check`.
- `org.jetbrains.kotlinx` is trusted group-wide on purpose: `kotlin-gradle-plugin` floats to
  new patch releases, and a cold cache fetches BOM and parent POMs that a warm-cache
  regeneration narrows away. Publisher keys are version-free for the same reason, so a
  `java-module-dependencies` bump that moves `asm` or `javaparser-core` needs no edit.
- [gradle/verification/version-scoped-keys.txt](gradle/verification/version-scoped-keys.txt)
  lists no key today. Two keys that must not vouch signed old releases in the graph, the
  revoked Gradle Inc. key (foojay-resolver 1.0.0) and an expired one (org.jetbrains
  annotations 13.0): the policy admits those files by SHA-256, and a regeneration drafts both keys back as rules, to discard (the
  DSA-1024 key and the retired release manager's key left with the dependency-analysis
  plugin's chain). A regeneration that narrows a publisher key to the one version it saw is
  a change to refuse too. The file's header
  names the keys trusted on gradle/gradle's corroboration alone: gson, javaparser and
  kotlinx, after the fleet's per-key source audit of 2026-10-31 (jmh left the list with
  jmh-core's chain when the JMH Gradle plugin became a non-transitive compile-only dependency).
- IntelliJ's sync resolves artifacts no command-line build does: the Gradle sources zip,
  which Gradle Inc.'s publishing key covers, Groovy's module under its group key, and sources
  jars, the jmh plugin's unsigned one among them, which the policy's sources-jar exemption
  admits unverified.

The root build constrains Kotlin's isolated Bouncy Castle publishing-helper dependencies
to at least 1.86, addressing [the name-constraints bypass](https://github.com/advisories/GHSA-9pwp-9qqc-pr26)
and [the lazy ASN.1 depth-limit bypass](https://github.com/advisories/GHSA-qp49-qgx5-5m26).
These constraints preserve Kotlin's default helper dependencies and do not add dependencies
to the published convention plugins. Remove them when Gradle's bundled Kotlin tooling
supplies Bouncy Castle 1.86 or newer in the helper configuration. Kotlin 2.4.21 still
defaults that helper to 1.84 even though Gradle 9.9.0 itself embeds 1.86. The tests' own
Bouncy Castle (`bcpg`, with which they sign what a fixture serves itself) is a test dependency
at the same version, under the same rule of this build's policy.

The separate [Kotlin cache advisory](https://github.com/advisories/GHSA-r937-wjx7-w2jp)
affects KAPT's incremental-cache deserialization, as shown by the
[upstream fix](https://github.com/JetBrains/kotlin/commit/bf51df665b458fda7c3eaf436c4d88dc119d7ec6).
This build does not apply KAPT or configure annotation processors. Gradle 9.9.0 bundles
Kotlin 2.4.21, beyond the advisory's patched threshold of 2.4.20-Beta1, so the wrapper
upgrade also removes the affected Kotlin tooling version without overriding Gradle's
expected tooling combination. Reassess this exposure if KAPT is introduced or the Kotlin
tooling changes.

### The fixtures' verification policy

A TestKit fixture is a build of its own, rooted in its own directory, and Gradle reads a
verification policy only from the root build's `gradle/` directory, so this repository's
policy does not reach what a fixture downloads into TestKit's Gradle user home, which the
fixtures share. Every fixture but the few named below runs under a second, test-only policy
instead, [src/test/resources/fixture-policy](src/test/resources/fixture-policy).
`FixtureVerification` installs its three files and the `strict` declaration when a fixture is
set up. `savaBuildRunner` refuses a fixture without them, when the runner is made and again
when it runs, passes `--dependency-verification strict` itself, and takes only the options it
lists, none of which can pick another mode, write a policy, run another build or move the
Gradle user home. What it hands a test can run the build and nothing else. So a fixture checks
what it downloads against a reviewed key or a pinned checksum before any of it runs, and fails
with Gradle's "Dependency verification failed" otherwise; the exception is an exempt sources
jar, in the few fixtures installed with the sources-jar exemption, whose subject it is.

The fixture policy keeps the rules of [Verifying sava artifacts](#verifying-sava-artifacts).
`FixtureVerificationTest` runs the guard's rules over what is installed and holds the keyring,
the rules and the list together as `KeyStatusTest` holds this repository's own, and the guard
itself checks the installed policy in every fixture that applies the settings plugin and runs
`check`, `qualityGate` or `image`. It is a separate policy on purpose.
[gradle/verification-metadata.xml](gradle/verification-metadata.xml) is what the build that
signs and publishes trusts, and the fixtures resolve PIT, ArcMutate, Jazzer, the Google Cloud
KMS client, the dependency-analysis plugin and an old JMH, none of which that build has a
reason to trust. Its rules, keyring blocks and list reasons are those of this repository's
policy and of sava's and ravina's, carried as reviewed there. Eleven keys that must not vouch
signed old releases in the fixtures' graphs, which the policy admits by SHA-256; three of
those releases are in no current policy of the fleet (ravina's held them until a trim).

What a fixture serves itself is unsigned: the `0.0.0-test` publication, and the stub modules
some tests write. No policy exempts them, an exempt sources jar aside, and none could be
committed that did: the guard refuses every other `<trust>` entry
and a pin of the test publication, and the jar changes with every
edit. Each test JVM makes one OpenPGP key instead, keeps its private half in memory, signs a
copy of the test publication and the stubs with it, and the installed policy trusts that key
for the stubs' groups alone. The rule against trusting `0.0.0-test` in a consumer's policy
stands: the committed fixture policy names neither that version nor a local group.

Two classes run outside the fixture policy because their subject is a policy of their own,
`VerificationPolicyFunctionalTest` and `KeyStatusFunctionalTest`, and so do two tests of
`FixtureVerificationFunctionalTest`, which show what such a fixture can and cannot reach.
Their runner, `savaBuildRunnerWithOwnPolicy`, passes `--dependency-verification lenient`,
since the policy under test refuses the plugin's test copy, together with `--offline`, in a
Gradle user home of their own that only a strict build downloads into. One strict build per
test JVM resolves there what such a fixture asks of a remote repository, and what no build
downloaded there is missing offline. That home is not a store of verified artifacts, though:
Gradle keeps a download a strict build refused, and one an earlier fixture policy accepted,
until `clean`, and a lenient, offline build resolves either. So these fixtures ask only for
what the strict build resolves, and a dependency one of them is given goes into that build
with it. A file repository such a fixture reads as it is: the plugin's test copy, and whatever
a test writes beside the build. Not covered at all: a toolchain Gradle provisions, and
anything a test fetches outside Gradle's dependency resolution.

A version bump can change what the fixtures download. A new version under a key the policy
trusts without a version needs nothing. Anything else fails a fixture, which names the refused
artifacts; Dependabot's pull requests skip CI, so it fails first on `main`. Then, in the
fixture policy, by the rules of any policy:

- a new PIT or ArcMutate release, whose signer the list holds as unauthenticated, moves that
  rule's version once the release is checked;
- a new version signed by an expired, revoked, DSA-1024 or retired release manager's key is a
  reason to stop: such a key has no rule, and why an old key signed a new release is
  the question to answer first
  ([Adopting and updating](#adopting-and-updating), step 2);
- a new version signed by another key is a new signer, which takes a rule and a keyring
  block, and the old rule stays for as long as a fixture resolves the old version;
- an unsigned artifact (the jmh plugin, a plugin marker POM) takes a new `sha256` pin, of the
  bytes the Plugin Portal serves, which is where the fixtures resolve plugins from (Maven
  Central's copy of a marker POM differs);
- a key the policy already trusts, signing in a group its rule does not name, takes that
  group on the publisher's word or, for the keys the list's header names, only where
  gradle/gradle's policy trusts the key for it.

Gradle's failure names the artifact, not the key or the checksum it wanted. To see those,
resolve the coordinate in a scratch build whose only repository is `gradlePluginPortal()`,
with `--write-verification-metadata pgp,sha256 --export-keys`, and carry over what the rules
allow: the draft is a candidate, as it is for this repository's own policy. Keep the
`trusted-key` rules sorted by id and each keyring block under its `pub` label, which
`FixtureVerificationTest` checks. Remove the rules, blocks and pins a bump left unused:
nothing fails on a stale rule or pin, and `FixtureVerificationTest` fails only on what a
partial removal leaves behind: a keyring block no rule and no ignored key names, a rule or
an ignored key no block holds, a list line whose rule is gone, or a header note naming a key
no rule trusts.
Validate once with the fixtures' caches emptied, since a warm cache hides parent POMs:
`rm -rf build/tmp/test/work/.gradle-test-kit build/fixture-verification`, then
`./gradlew test --rerun`; without `--rerun` the test task is up to date and resolves nothing.

`verificationKeyStatus` reads only the settings directory's policy, so it never sees this
one. Its keys other than the three old Apache keys are in sava's or ravina's policy, so a
finding of their key-status runs applies here. The three Apache keys must not vouch, so
no rule names them and no run needs to check them.

`./gradlew test --tests 'FixtureVerification*'` checks the files; the fixtures that resolve
the bumped artifact check the rest.

### Local adoption and releasing

The release proof for `sava-build` combines deliberate local adoption passes with the
plugin's own functional tests. Across a release, consumer passes can exercise real baselines,
timeout audits, configuration-cache graphs, fuzz targets, and repository-specific
conventions. A clean exact-byte hardening certification proves that graph passed; it does not by itself
prove that consumer exercised the behavior changed in this release. Re-running every
historical checkout as one final fleet is an
optional diagnostic, not a tag or publication prerequisite.

Consumers validate an unreleased plugin through the committed `-PsavaBuildLocalRepo`
support in their settings: publish with
`./gradlew publishSavaBuildTestPublicationToSavaTestRepoRepository`, point the property at
`build/sava-test-repo` (with `--dependency-verification lenient` in a consumer that verifies
dependencies; see Developing sava-build), and confirm the build's own notice names the expected
source snapshot at publication, tree state, and application-time SHA-256. Consumer project receipts
(`.pitest-history/pitest-certification.tsv`) and a successful `:hardeningCertifyAll`
Gradle-root manifest (`.pitest-history/pitest-certification-all.tsv`) remain machine-local
hardening evidence for their own repositories; a release does not collect them. The root
manifest hashes the strict child receipts published by that invocation and lists their exact
project/suite inventory. It verifies child task outcomes and receipt/session identity and
rehashes the receipt files around atomic manifest replacement. It does not recapture a common
source state across projects and does not claim independent or included builds elsewhere in
the repository. A recorded PIT, PIT-JUnit, or ArcMutate activation/base mismatch is discovered
first by the aggregate's read-only transition preflight. Its single report is an expected
candidate-adoption stop, not permission to ignore certification: review the named history-free
observations, run the exact listed `pitest<Suite>BaselineRebase` writers, review and commit
those transition records, then rerun the aggregate and fuzzing before declaring adoption
clean. Apply the normal
`software.sava.build` settings entry point when an empty root must still expose the aggregate
anchor under configuration-on-demand; standalone hardening-only builds should run the
aggregate with `--no-configure-on-demand`. Treat the aggregate's selection,
transition-preflight, and completion tasks as internal implementation boundaries.

A commit that moves PIT or ArcMutate carries this repository's audit of that release in its
message: what was compared with the previous release and, for PIT, with its sources, each
verdict, and a history-free run of a consumer's suites under the old and the new toolchain
(a licensed consumer's when ArcMutate moves) with the mutant counts and whether the
populations matched, so a consumer repeats that comparison only for a move it cannot explain
(HARDENING.md, Rebase is the sole transition path). Consumers trust both signers only at
exact versions and move their rules on that audit ([Adopting and
updating](#adopting-and-updating), step 2), so the commit keeps a type the release notes
list, which link it.

Releasing is Release Please plus the ordinary check:

1. Land changes on `main`; a green `Gradle Check` lets Release Please open or refresh its
   draft release pull request (`always-bump-patch`), once the commit guard below passes.
2. Review the CHANGELOG, mark the pull request ready, and squash-merge it. While the
   commit guard is red the pull request is not refreshed: restate the flagged commit first,
   then merge, or the commits pushed since the run went red are missing from the notes.
3. The merge is tagged by Release Please, and the tag-triggered workflow re-runs `check`
   without the Gradle build cache in a separate workflow that holds no publishing secret,
   then, in a job that runs no tests and uses no Gradle cache, publishes to GitHub Packages
   and attests build provenance with GitHub's native `actions/attest` — verifiable by
   consumers through the `software.sava.build.check.attestations` feature or
   `gh attestation verify`.

Release Please reads commits through the GitHub API and drops, at debug level, every
message its parser cannot read, `BREAKING CHANGE` footer included, while the run stays
green: sava 1d846b0 was released without its breaking note because a body line beginning
with `Arrays.compare(a.toByteArray(), b.toByteArray())` was read as a `type(scope)`
header. So the reusable [release-please.yml](.github/workflows/release-please.yml) first
checks out the branch with full history, sets up the repository's JDK, and runs
[release-please-guard](.github/actions/release-please-guard): a Java program the action
compiles there, since a composite action runs without a build, which rules out Kotlin and
the plugin jar. It parses every commit since the manifest version's tag (on a release-merge
run, before that tag exists, since the nearest earlier tag in the configured spelling) with
a port of the grammar Release Please uses (`@conventional-commits/parser` 0.4.1, as
release-please 17.6, the version `release-please-action` bundles, drives it; bump the port
with the action, against the golden corpus under `src/guardTest/resources`, which was
recorded from the JavaScript original over every commit message of the sava repositories),
split the way Release Please splits a squashed message, and fails the run naming any commit
whose header line parses but whose message does not, with the parser's own position.
Messages whose header is not a conventional commit (merges, imports, git's default
`Revert "..."` subject) are notices only, since Release Please ignores them by design; a
commit that `exclude-paths` keeps out of the notes, an empty commit included, is skipped as
Release Please skips it. The remedy for a flagged commit already on `main` is a commit that
restates its header, body and footers in parseable form and ends with the footer
`Restates: <sha>` (an empty commit, unless `exclude-paths` is configured, which excludes
empty commits); the guard then reports the original as a notice. The guard parses no more
than 2,000 lines of body text (Release Please's parser fails at a few thousand), in a message
or in a footer Release Please re-reads as a commit; past that it refuses the commit, since
Release Please may read on, a `Release-As` footer included: a commit pushed directly takes
the `Restates` remedy, one a pull request brought needs a shorter message in that pull
request's `BEGIN_COMMIT_OVERRIDE` block instead. The guard reads each commit
as Release Please reads it: with the pull request the commit belongs to (asked of GitHub in
one GraphQL query per hundred commits), whose `BEGIN_COMMIT_OVERRIDE` block, when its body
carries one, replaces the commit message.

A `Release-As` footer sets the next version outright, and Release Please reads it from any
commit since the last release, a squash-merged pull request's included, from a pull
request's commit override as much as from the commit itself, and from a footer's
continuation line as much as from a footer of its own, taking the newest. The guard finds
the footer Release Please would take (the config's `release-as` wins over every footer) in
the commits as Release Please reads them: a commit pushed to the branch directly sets the
version, and one that belongs to a pull request fails the run, since a pull request may not
choose the version. The remedy is a newer commit pushed directly with the intended footer
(an empty commit will do, unless `exclude-paths` is configured, which excludes empty
commits), or `release-as` in the config. A footer that is not a plain `X.Y.Z` version, or
one Release Please cannot read at all, is a warning before Release Please acts on it.

The guard also checks the release Release Please is about to cut from each release pull
request, since the publishing workflows refuse a tag that is not a plain `X.Y.Z` version.
Release Please tags a merged release pull request with the version in its title, unless its
body parses into more than one release section, when the body's version wins, and it reads
the body from a branch file instead when the body carries its overflow message; the sections
are HTML `details` elements found by an HTML parser, after a parse, serialize and parse again
that decodes escaped markup. Rather than predict that parse, the guard refuses a body whose
notes hold the markup a section is made of, as a tag or in any escaped spelling, or the
overflow message, and then requires the title's version (the body's single section's, for a
grouped title that names none) to be a plain `X.Y.Z` version, the one the pull request
wrote into the manifest at its own commit, and the one the commits give (those up to its merge,
under the config as of its merge, for a merged one): the config's
`release-as`, else the `Release-As` footer Release Please takes, else, under
`always-bump-patch`, the patch bump of the last release (under another versioning strategy,
or before a first release, that last part goes unchecked). A commit the guard would not read
to its end may carry the footer Release Please takes: one pushed directly leaves that part
unchecked, while a pull request's commit that carries or may carry it, with no footer the
guard did read deciding the version first, refuses the release, since a pull request may not
choose the version. A merged release pull request about to be tagged
fails the run; an open one, checked as if merged, is a warning, so Release Please keeps
running and can rewrite it once the source is fixed. A release pull request merged before
Release Please refreshed it for a newer footer or config is refused the same way, since its
title names a version its own commits do not give: remove the label, and Release Please
builds the next one afresh. A merged release pull request whose merge commit the checkout
does not have (the merge landed after the checkout fetched, or sits on no branch) is refused
too, since the commits it was built from cannot be read from there: run the workflow from the
branch's current head once it has the merge. A body that overflows GitHub's limit
is refused too, a legitimate one included; the remedy is to edit the merged pull request's
body and re-run. The `guardTest` suite builds scratch repositories for each of these rules
and stands in for the GitHub API with a local server; it runs under `check`.

Batch fixes and release on a cadence, not per fix: every release is re-adopted across
the fleet, so each one starts about ten adoption passes.

Report a plugin defect or a consumer workaround upstream, with the exact resolved plugin
JAR SHA-256 and the consumer's starting and final commits. A defect is a wrong or
irreproducible receipt, a refused build, lost data, a HARDENING.md promise contradicted
by behaviour, or a misread mutant. Everything else an adoption teaches — hazards, false
leads, local rules — stays in that repo's own notes; sava-build pulls from those notes
when a rule proves general, so an adoption pass owes no list of gaps.

The local fuzz runner remains available when a change warrants a cross-repository campaign:

```shell
tools/local-fuzz.sh --seconds 121 --parallel-targets 4 ../ravina
```

Scheduled GitHub fuzz workflows are likewise outside the plugin contract.
