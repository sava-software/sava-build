# Changelog

## [21.8.16](https://github.com/sava-software/sava-build/compare/21.8.15...21.8.16) (2026-12-24)


### Bug Fixes

* **hardening:** point the missing-report error at PIT's own log ([72933e2](https://github.com/sava-software/sava-build/commit/72933e25a999f861fbc88c8e04d0c834b40570eb))
* **jmh:** read an iteration JMH prints in the middle of a line ([395d0d4](https://github.com/sava-software/sava-build/commit/395d0d40a9ed85fc5682feb1b79cb237d83f6371))


### Build System

* **deps:** bump actions/create-github-app-token from 3.4.0 to 3.5.0 ([#196](https://github.com/sava-software/sava-build/issues/196)) ([a8ee14f](https://github.com/sava-software/sava-build/commit/a8ee14f07906d3b0c785d2dff592e9d418b3acfa))
* **deps:** bump google-github-actions/auth ([#198](https://github.com/sava-software/sava-build/issues/198)) ([d92c52e](https://github.com/sava-software/sava-build/commit/d92c52e7edfaa642c36d88e5070a9e42fef01380))
* **deps:** bump googleapis/release-please-action from 5.0.3 to 5.0.4 ([#197](https://github.com/sava-software/sava-build/issues/197)) ([ad6d1d3](https://github.com/sava-software/sava-build/commit/ad6d1d3290f00f257da7233381bd0ffff35f1de6))

## [21.8.15](https://github.com/sava-software/sava-build/compare/21.8.14...21.8.15) (2026-12-21)


### Build System

* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#193](https://github.com/sava-software/sava-build/issues/193)) ([cd0ed24](https://github.com/sava-software/sava-build/commit/cd0ed2445da1b30a328294ae029916f3d315bc73))
* **deps:** bump the gradle-actions group across 1 directory with 2 updates ([#190](https://github.com/sava-software/sava-build/issues/190)) ([00af29f](https://github.com/sava-software/sava-build/commit/00af29fc92a06f937f96c7c91c822a99c56dd862))
* **deps:** update Google Cloud KMS fixtures to 2.108.0 ([4633bd1](https://github.com/sava-software/sava-build/commit/4633bd10ac95147394fb0b9a8e8bff0277c9fb8d))
* **deps:** update Google Cloud KMS fixtures to 2.109.0 ([b2f6960](https://github.com/sava-software/sava-build/commit/b2f6960f05fd9c66e5ca27c659f91b6be6a35d8f))
* **hardening:** update PIT to 1.31.1 and ArcMutate base to 1.8.0; each suite owes a history-free review run and its BaselineRebase ([0a8547e](https://github.com/sava-software/sava-build/commit/0a8547e418a08447707e91045a5cbce45a0325d0))


### CI

* drop the jlink job on a JDK without jmods ([fbd7900](https://github.com/sava-software/sava-build/commit/fbd790050084b266f6d138dfa5c30e4a3bda824d))

## [21.8.14](https://github.com/sava-software/sava-build/compare/21.8.13...21.8.14) (2026-12-15)


### Bug Fixes

* **hardening:** a Debt task judges no exclusion over a class tree no recompile vouches for ([c7444ff](https://github.com/sava-software/sava-build/commit/c7444ffb40ada23363652191c37670b32e9c1d2c))
* **hardening:** a Debt task waits for a recompile in the same run ([9e22967](https://github.com/sava-software/sava-build/commit/9e22967d4e798fa5e80d5f0224c5359ebdad69e8))
* **verification:** verificationKeyStatus no longer warns on a subkey no rule names ([5eaad30](https://github.com/sava-software/sava-build/commit/5eaad301888c2769638daf05fbeeaa3d494a2e70))


### Build System

* **deps:** bump googleapis/release-please-action from 5.0.0 to 5.0.2 ([#188](https://github.com/sava-software/sava-build/issues/188)) ([a5046dc](https://github.com/sava-software/sava-build/commit/a5046dcfc7f031866275eef5f0de348b76fbd043))
* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#187](https://github.com/sava-software/sava-build/issues/187)) ([ef323fb](https://github.com/sava-software/sava-build/commit/ef323fb6680e8039e09acef0076a31c452f1f281))
* update the Gradle wrapper to 9.9.4 ([b42f7fb](https://github.com/sava-software/sava-build/commit/b42f7fbfb8f3a7e97bc7adc29909d3b434e790bd))


### CI

* drop the release-please guard and run release-please-action 5.0.3 ([959e4f5](https://github.com/sava-software/sava-build/commit/959e4f5e5ef8d3e62890007fcc8958d8c143d127))


### Documentation

* **hardening:** guide corrections from a read against the source at 21.8.13 ([114ad5a](https://github.com/sava-software/sava-build/commit/114ad5a2319f1e1c66e5e6bd9d45b346e1a3738c))
* **hardening:** say when a test that reads a fuzz seed is done ([1d82949](https://github.com/sava-software/sava-build/commit/1d82949e347a520779e8ed48440e964e4110402d))
* **verification:** the dependency-analysis write takes no guard exclusion ([ef54c0f](https://github.com/sava-software/sava-build/commit/ef54c0f6d685feba1e97ec957a958de15181fe0e))

## [21.8.13](https://github.com/sava-software/sava-build/compare/21.8.12...21.8.13) (2026-12-13)


### Features

* **hardening:** a fuzz target without a seed corpus or a reasoned decline fails the build ([9b9f1b6](https://github.com/sava-software/sava-build/commit/9b9f1b6ef4b086b31ea71a4c23a30acb14cd3d73))
* **hardening:** fuzzAll states its fuzzing budget and hardeningHelp the last receipt's elapsed times ([b773286](https://github.com/sava-software/sava-build/commit/b773286dde18a1d60d07084621ed65e164f9b56f))
* **hardening:** print the wall-clock time of each pitest suite and hardeningCertify at the end of the build ([52528e0](https://github.com/sava-software/sava-build/commit/52528e0b24ff4438f59790d86860428ea1d62331))
* **verification:** allow the sources-jar exemption as a policy's one trust entry ([2e2b4b7](https://github.com/sava-software/sava-build/commit/2e2b4b73c257d1fecc77c8a9264369a0dad4de78))


### Bug Fixes

* **attestations:** request documentation jars only for the groups verifySavaAttestations verifies ([e20c91e](https://github.com/sava-software/sava-build/commit/e20c91ec2755624dc0bb9a4fe147ce2078161e7f))
* **hardening:** a fuzz run Jazzer could not instrument fails, and Jazzer runs on the bytecodeRelease JDK ([3610865](https://github.com/sava-software/sava-build/commit/3610865b146badefeab0b7ab4704c57040a15f01))
* **hardening:** a fuzz run removes its target's earlier logs ([d80ce22](https://github.com/sava-software/sava-build/commit/d80ce22e589da1e91f85c1ec6c6e36d483406a96))
* **hardening:** nothing asks for a README beside a fuzz corpus ([09c7c9a](https://github.com/sava-software/sava-build/commit/09c7c9acc4ae0da10904341cbb65ad2e7f1949f8))
* **verification:** verificationKeyStatus fails when gradle/gradle's policy cannot be fetched ([2398ac3](https://github.com/sava-software/sava-build/commit/2398ac31bc0df74379082fe719cd6a682377eb41))


### Build System

* **deps:** bump com.google.cloud:google-cloud-kms ([885dc6b](https://github.com/sava-software/sava-build/commit/885dc6bd4dbe91bbf96632a402945e0f039a7e32))


### Documentation

* guide corrections from the conversions to 21.8.12 ([3c52ce8](https://github.com/sava-software/sava-build/commit/3c52ce8ff2235b67016aed472b88fc28a8a46112))
* **hardening:** drop the claim that PIT discards class-path roots containing "pitest" ([86b68cc](https://github.com/sava-software/sava-build/commit/86b68ccac196e5e04dc7b42c5d40f2aa9c37be01))
* **hardening:** move the 21.8.8 scope-check incident from Lifecycle to the casebook ([f4f3099](https://github.com/sava-software/sava-build/commit/f4f3099d264c3bc277ab1e41f68a569eb4159622))
* **hardening:** the agent block sits where every harness reads it ([e436adf](https://github.com/sava-software/sava-build/commit/e436adfc3c2eac3e3cbfd540460fa5cdb1f2fac1))
* **verification:** a cold run leaves GRADLE_RO_DEP_CACHE unset ([6680314](https://github.com/sava-software/sava-build/commit/6680314170bc5c5e605ff38abc1aa472a42cecff))
* **verification:** a lookup one server failed is repeated, and a key no server holds has no revocation to read ([ba2c33d](https://github.com/sava-software/sava-build/commit/ba2c33d8daa713157b67a5d455276f0fa8f0df35))
* **verification:** a scratch build's two links are checked before its run counts, so one refusal is enough ([f6ec941](https://github.com/sava-software/sava-build/commit/f6ec941317403bc815309ce4a5b9eccbf34362a9))
* **verification:** before 21.8.2 there is no key status task, and the key is looked up directly ([5b3555c](https://github.com/sava-software/sava-build/commit/5b3555c5c1249a69101491d350a5a48f8c54126f))
* **verification:** clarify how to convert and validate signing-key rules ([466967f](https://github.com/sava-software/sava-build/commit/466967f0d5f80c7cba95925d88f79fb00c7f6ceb))
* **verification:** each key's whole certificate is read before it is converted ([b2a216c](https://github.com/sava-software/sava-build/commit/b2a216cc183696af4f4b7f3545b9c7fdb6b04205))
* **verification:** steps 1 and 2 point at two rules stated elsewhere ([667ef8a](https://github.com/sava-software/sava-build/commit/667ef8a4696fefd12135733a9716c7487ab8bd99))
* **verification:** the certificate read for revocations is checked by its full fingerprint ([d9e1497](https://github.com/sava-software/sava-build/commit/d9e149743684312846a2535b1a7da0ca21918bf5))
* **verification:** the conversion's cold runs take nothing from the Maven local repository ([90615b0](https://github.com/sava-software/sava-build/commit/90615b0d59daa0892de3136a54c2e35b2207f166))
* **verification:** the optional sources-jar exemption in the guide ([8c18b4c](https://github.com/sava-software/sava-build/commit/8c18b4c21f29f7c9ea0846b2d49c9bcab1ce7473))
* **verification:** the outgoing key's status is read before its checksums are taken ([e9609c5](https://github.com/sava-software/sava-build/commit/e9609c5e3bfff51646f49289d6857dcd037aaf5f))

## [21.8.12](https://github.com/sava-software/sava-build/compare/21.8.11...21.8.12) (2026-12-06)


### Features

* **hardening:** a scoped listing marks the mutants the record already accepts ([8bac71c](https://github.com/sava-software/sava-build/commit/8bac71c48469bed276ed3cc797ce8577807c7a3f))


### Bug Fixes

* **hardening:** a scoped listing reads the record without following a link, and catches only the file's own failures ([bea59a0](https://github.com/sava-software/sava-build/commit/bea59a011d24368902133f8940f06def9f351ab4))
* **verification:** a failing JVM fails the keyring check instead of ending in its warning ([62f2ebf](https://github.com/sava-software/sava-build/commit/62f2ebf784322212da7d48729368c275e46dc3ff))
* **verification:** a key that must not vouch is trusted for nothing, and a checksum admits each file it signed ([8613714](https://github.com/sava-software/sava-build/commit/861371453cab6721c829ab0641dcafb6cf9a9e53))
* **verification:** an error inside Gradle's keyring reader fails the check, whatever its kind ([24de3d1](https://github.com/sava-software/sava-build/commit/24de3d1721add0e8331e59fd908d2d19ecfa5888))
* **verification:** the guard names the step that converts an old key, and the step says which sources jars ([48077e0](https://github.com/sava-software/sava-build/commit/48077e0f5c49d7851c29e1e4d06c9b6ddebc05c7))
* **verification:** the guard reads the four settings where Gradle reads them ([b54c52b](https://github.com/sava-software/sava-build/commit/b54c52bf19b894c955f6fe99872f8614e5ef1d3a))


### CI

* the dependency-graph guard says why a dependency did not resolve ([4293d23](https://github.com/sava-software/sava-build/commit/4293d2351933979a9bddf82df186aa36bcf38ddb))

## [21.8.11](https://github.com/sava-software/sava-build/compare/21.8.10...21.8.11) (2026-12-03)


### Features

* **check:** sava-build's module supplies the dependency-analysis plugin's version ([83be652](https://github.com/sava-software/sava-build/commit/83be652ab4bb8b581f184c7bf9e49aa7d3910bb9))


### Bug Fixes

* **hardening:** the mutation gates run locally, and only a sole-consumer owner may release before they pass ([16e6f94](https://github.com/sava-software/sava-build/commit/16e6f946beddd0ac05b21af7e42ff2a1f75770c6))
* **hardening:** the mutation suites gate a release and a relevant plugin upgrade, not every push ([dcf97cc](https://github.com/sava-software/sava-build/commit/dcf97cc7e704a618d9d5b10b507e6e862afd57cc))
* **hardening:** the upgrade's run is history-free, and the block leaves its exemption to the guide's rule ([96df29b](https://github.com/sava-software/sava-build/commit/96df29bc6c90d5c0ab6255e5cb6c831e0487349d))


### Build System

* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#178](https://github.com/sava-software/sava-build/issues/178)) ([8085c63](https://github.com/sava-software/sava-build/commit/8085c6300f86adc1e3ac95335bc3b8d247be5e05))
* **deps:** update dependency-analysis fixtures to 3.21.0 ([ac12fab](https://github.com/sava-software/sava-build/commit/ac12fab60d610bb60cfb0ae2b03f2d8017f23fcd))
* **deps:** update Gradle wrapper to 9.9.3 ([bba1aae](https://github.com/sava-software/sava-build/commit/bba1aae45fe4054ade7940decb99a033900b2e20))


### CI

* pilot a workflow that reports mutation testing on a release pull request ([0ce05d1](https://github.com/sava-software/sava-build/commit/0ce05d1dd89986ba845a4078c0146c656c7ecc11))
* remove the release mutation workflow ([2369bb7](https://github.com/sava-software/sava-build/commit/2369bb7a576d4ff2b9ac8cbf493dac45659bb228))
* the release mutation report names a refused run and shows its reason ([3378a61](https://github.com/sava-software/sava-build/commit/3378a61751fdbed12bf1ace59ea6588369949b24))

## [21.8.10](https://github.com/sava-software/sava-build/compare/21.8.9...21.8.10) (2026-11-23)


### Bug Fixes

* **check:** check no longer realizes every task to find the scope check ([f503b19](https://github.com/sava-software/sava-build/commit/f503b19fc2add8a09a913abc96ff72c10ee5f9c3))
* **kms:** preserve DirectPath dependencies and isolate the GAX test module ([7b9aec4](https://github.com/sava-software/sava-build/commit/7b9aec4cdbb16d5823db2cfc0f9621952dec8e37))


### Documentation

* **hardening:** 21.8.8's range could move what PIT is given after all ([8329e7e](https://github.com/sava-software/sava-build/commit/8329e7e54f886c13b5a458123dac46a749bf72dc))
* **hardening:** the status rule 21.8.8 applied matches more than prereleases ([9d86a52](https://github.com/sava-software/sava-build/commit/9d86a526711f44d121e8cc515de16c6225731c23))
* **verification:** sava's audit-only rules at its 21.8.9 adoption are eleven under nine keys ([bc8c889](https://github.com/sava-software/sava-build/commit/bc8c889a960270bb5d6dc0670ee95de6f8e7dd1c))
* **verification:** which drafted lines a write leaves out, and how to see an ignoreSourceSet block apply ([f6c69fd](https://github.com/sava-software/sava-build/commit/f6c69fd9d7317d49628dde0c531e547a9a41ebc3))

## [21.8.9](https://github.com/sava-software/sava-build/compare/21.8.8...21.8.9) (2026-11-20)


### Features

* **hardening:** on macOS a PIT attempt whose minion never reached PIT is repeated once ([851c042](https://github.com/sava-software/sava-build/commit/851c042c1b202545f27d145c8c6b7f3d64024539))


### Bug Fixes

* **hardening:** a RUN_ERROR is repeated without waiting for a quiet machine, and its row may name a mutant whose tests never ran ([91ec659](https://github.com/sava-software/sava-build/commit/91ec6597ccfb6c59c37a21b4f44149c71fce6485))


### Build System

* **deps:** bump actions/create-github-app-token to 3.4.0 ([9a18385](https://github.com/sava-software/sava-build/commit/9a18385b02aa179f27b96fcefdb7a0e78fe8daed))
* **deps:** bump actions/setup-java from 6.2.0 to 6.3.0 ([#173](https://github.com/sava-software/sava-build/issues/173)) ([f220fc2](https://github.com/sava-software/sava-build/commit/f220fc29b4ab91a0eaaea03dc6ad3acab2259567))
* **deps:** bump bouncyCastleVersion from 1.86 to 1.87 ([#172](https://github.com/sava-software/sava-build/issues/172)) ([eb9b68f](https://github.com/sava-software/sava-build/commit/eb9b68f7700b8caa4a2e658e7fe725741f08a896))
* **deps:** update dependency-analysis fixtures to 3.20.3 ([05b860f](https://github.com/sava-software/sava-build/commit/05b860f89afccdb3b0c36fe48ef703a08658e212))
* **deps:** update dependency-analysis fixtures to 3.20.4 ([697f577](https://github.com/sava-software/sava-build/commit/697f577d64de80f11074f0a7204f4d6ca530e4bf))
* the build's own dependencies resolve from Maven Central first, the Plugin Portal second ([b9a84bd](https://github.com/sava-software/sava-build/commit/b9a84bd3f1ce30bb117c7ddfad35b0f9301efacd))


### Documentation

* **hardening:** a plugin upgrade's source patches are part of the record, and a print-only hunk owes no suite ([3aaf152](https://github.com/sava-software/sava-build/commit/3aaf152134221593088f77339192073d1e51f4c0))
* **hardening:** the port collision behind a minion PIT never hears from is shown with stock PIT ([a1e3b26](https://github.com/sava-software/sava-build/commit/a1e3b267e512d97ed7abff24b9e1c56a16447369))
* **verification:** an on-demand build checks its policy a second time with the audit property ([738a145](https://github.com/sava-software/sava-build/commit/738a145832433da2b97d3d8e9baaa687bb92c543))

## [21.8.8](https://github.com/sava-software/sava-build/compare/21.8.7...21.8.8) (2026-11-14)


### Features

* **check:** the dependency-analysis plugin is the consumer's to declare, and without it check has no module-directive scope check ([a67fc97](https://github.com/sava-software/sava-build/commit/a67fc972e6161d534bec3b5fce1ec62f6a00d180))


### Bug Fixes

* **hardening:** name what moved across a mutation toolchain change, and say when no stash exists to compare ([443883d](https://github.com/sava-software/sava-build/commit/443883d7364741ebf48e565726779f4ff32a9e1e))


### Build System

* update Gradle wrapper to 9.9.1 ([7e8d978](https://github.com/sava-software/sava-build/commit/7e8d978a9c31919984ee170b2a2d6895a457bf53))


### Chores

* **build:** the policy drops the nine keys only the dependency-analysis plugin's chain needed ([b6a30ef](https://github.com/sava-software/sava-build/commit/b6a30efebf3413c431ced3a551f01536c9e6e78a))
* **repositories:** remove solana-programs and solana-web2 from GitHub Packages ([32462cb](https://github.com/sava-software/sava-build/commit/32462cb585211bcfe149149e7143b56b143bd0cd))


### Documentation

* answer adoption feedback from idl-clients, idl-src-gen and ravina ([f3a376e](https://github.com/sava-software/sava-build/commit/f3a376ea9ef44fd76bb2ac7b8c4633dd573a07ae))
* **check:** what two local adoptions found in the dependency-analysis section ([d1d45ff](https://github.com/sava-software/sava-build/commit/d1d45ffe6673c07890aae1a88f5374bb34bcfc91))
* **fixtures:** a download a strict build refused stays in the Gradle user home ([629741c](https://github.com/sava-software/sava-build/commit/629741c37fc574174e560f45639daa7b4c5c3b62))
* **hardening:** a @NullMarked module never reaches PIT's JSpecify filter ([5f83c81](https://github.com/sava-software/sava-build/commit/5f83c8164c231b891c2f0dfa065bee4b9a49cb2d))
* **hardening:** a timeout that differs across a transition is not yet the tool's ([131ac1c](https://github.com/sava-software/sava-build/commit/131ac1c387c9270023f0dfe7a17c55d9fc490520))
* **hardening:** a transition owes an old-toolchain control only for an unexplained move ([fcad294](https://github.com/sava-software/sava-build/commit/fcad294ec5704c986bd469fa76cb6e808aad0abb))
* **hardening:** after a Rebase, a passing direct verify is the suite's gate ([d7a964e](https://github.com/sava-software/sava-build/commit/d7a964eb1c79db41cfa4dd853f9bc6ad9af21684))
* **verification:** a new policy's write run skips the guard ([5890ee4](https://github.com/sava-software/sava-build/commit/5890ee4db935f787847a56fdeed135f7ac503f2b))
* **verification:** adding a Gradle-API build widens the Groovy rule back, and a copied stash is a free comparison ([65503fe](https://github.com/sava-software/sava-build/commit/65503fe47a9c8f4d99f978d4778837eeccca2680))
* **verification:** drop the IntelliJ sync step ([269572a](https://github.com/sava-software/sava-build/commit/269572af3f020c116900d7644620471e15413c4e))
* **verification:** say what checking a library signer's release means ([9957e23](https://github.com/sava-software/sava-build/commit/9957e239f561299950fa7ec87d0fe765e96009cc))
* **verification:** scope the Groovy rule to groovy-bom where no build uses the Gradle API ([e38fd7e](https://github.com/sava-software/sava-build/commit/e38fd7eaaa0b3e6ccd25887b657edf859d702ea7))
* **verification:** the dependencies reports do not show the plugin class path, and 21.8.7 is silent on a missing stash ([22e5eb4](https://github.com/sava-software/sava-build/commit/22e5eb4c7e25d9bb1568bcc9cffcbbc5003f4d2c))

## [21.8.7](https://github.com/sava-software/sava-build/compare/21.8.6...21.8.7) (2026-11-09)


### Build System

* **deps:** update Docker login, CodeQL and setup-java actions ([4741b33](https://github.com/sava-software/sava-build/commit/4741b33d9804b5b0ae3b2ba885fafb772352d6ae))
* **hardening:** update PIT to 1.30.2 and ArcMutate base to 1.7.3; each suite owes a fresh review run and its BaselineRebase ([868ae66](https://github.com/sava-software/sava-build/commit/868ae66933838e2cc5af44362c8ca05b9ebfe723))

## [21.8.6](https://github.com/sava-software/sava-build/compare/21.8.5...21.8.6) (2026-11-08)


### Bug Fixes

* **build:** raise metaspace to 768 m to avoid Kotlin configuration OOM ([055d2b3](https://github.com/sava-software/sava-build/commit/055d2b3941f12bd36ae3d00d3551a1dc17c1ddf3))

## [21.8.5](https://github.com/sava-software/sava-build/compare/21.8.4...21.8.5) (2026-11-08)


### Features

* **jmh:** the benchmark build declares the JMH Gradle plugin; sava-build no longer ships it ([6e0f7a2](https://github.com/sava-software/sava-build/commit/6e0f7a2b531a05085e70d0d42000b2ccd3d6cc79))


### Bug Fixes

* **jmh:** a redirected run is checked by its files, each results file and format has its own series, and the -o report counts only when the run wrote it ([fb0e2fb](https://github.com/sava-software/sava-build/commit/fb0e2fb3c1617ec712409c627e92771ce5da966d))
* **jmh:** every refusal says where the plugin goes, a newer plugin is warned of, a version-less one is checked for --jmhArgs ([eee4a9e](https://github.com/sava-software/sava-build/commit/eee4a9e06558a21f319ab6ef03a116cbab900b21))
* **jmh:** the archive step follows --jmhArgs, stamps in UTC, and the policy drops jmh-core's chain ([4c0df38](https://github.com/sava-software/sava-build/commit/4c0df38c5af3df3470d60f49d8e2ef7908b46ef3))


### Chores

* **build:** the keyring carries only the keys the policy names ([5995566](https://github.com/sava-software/sava-build/commit/59955661c1449f3e5f637bb64bcf06a499301de8))


### Documentation

* **readme:** the consumer settings blocks carry the repository content filters the fleet uses ([c607d6c](https://github.com/sava-software/sava-build/commit/c607d6cdb4ac0a01d7a1c58107b902e400687845))

## [21.8.4](https://github.com/sava-software/sava-build/compare/21.8.3...21.8.4) (2026-11-07)


### Features

* **jmh:** fail the jmh task at the end of the run, keeping the passing benchmarks' rows ([6f57439](https://github.com/sava-software/sava-build/commit/6f574395679ee3c5680b9b49f697c04cfe182adb))


### Bug Fixes

* **build:** upgrade to Gradle 9.9 and narrow dependency lookups ([d319045](https://github.com/sava-software/sava-build/commit/d3190457edcb47650ebfc7db71158e6979f5209e))
* **deps:** expose fixture and JMH versions to Dependabot ([19d7b26](https://github.com/sava-software/sava-build/commit/19d7b26ab754c28d7d6cc9a6b569ab5f8f4bd89d))
* **jmh:** the merged scoreboard keeps JMH's parameter columns ([1154cb7](https://github.com/sava-software/sava-build/commit/1154cb7ff9446f42af083346eeaaa378989ec53b))
* **verification:** a key a trim dropped comes back from git history, and the guard's notice says so ([a00bad8](https://github.com/sava-software/sava-build/commit/a00bad892a3897ddf0eaf4bc37c17fe710f23c86))


### Build System

* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#156](https://github.com/sava-software/sava-build/issues/156)) ([8c033c7](https://github.com/sava-software/sava-build/commit/8c033c7b6382c818c7f04059930045e46bfbda43))


### Documentation

* **jmh:** the first error costs the scores before it, and only a run that writes results is archived ([5f4d5de](https://github.com/sava-software/sava-build/commit/5f4d5defcc8b8d34038f4d2cd9176b4fa0cee282))
* the mutation-suite rule reads the files between the pins, since release notes are commit subjects ([8ddcdf4](https://github.com/sava-software/sava-build/commit/8ddcdf482443b32fd2e9aa11c97e7faa3358b0f8))

## [21.8.3](https://github.com/sava-software/sava-build/compare/21.8.2...21.8.3) (2026-11-03)


### Features

* **jmh:** run benchmarks on JMH 1.37, the plugin's own default ([f562e55](https://github.com/sava-software/sava-build/commit/f562e556daf4ceb776ee023394e7bb663fa5480b))


### Bug Fixes

* **jmh:** archive only a results file the run wrote, under a name that stays chronological ([b0804cb](https://github.com/sava-software/sava-build/commit/b0804cb47b66ed92a2d957749c840a146217669b))
* **jmh:** take plugin 0.7.4 so failOnError reaches JMH, and hold JMH at 1.36 ([8683853](https://github.com/sava-software/sava-build/commit/8683853c3a8e569ae1517bcb64b918ec43028bce))


### Documentation

* a trim's proof ends with a cold run, which a warm write run cannot replace ([521c997](https://github.com/sava-software/sava-build/commit/521c997d8e5302d8fa0a76262281e55f42c0c939))

## [21.8.2](https://github.com/sava-software/sava-build/compare/21.8.1...21.8.2) (2026-11-01)


### Features

* **gcp-kms:** map the Google auth module names, so a requires of them becomes a dependency ([3e4cd96](https://github.com/sava-software/sava-build/commit/3e4cd96d7c8bf878c7159f61c7f4743ff7b4492c))
* **verification:** ask the key servers whether a trusted key was revoked or has expired ([298b0a2](https://github.com/sava-software/sava-build/commit/298b0a29fdd62a0036c45bc5a17928fb4d9c19c1))
* **verification:** say what a corroboration proves, and warn when gradle/gradle withdraws it ([9bde3d2](https://github.com/sava-software/sava-build/commit/9bde3d23966173743fbb37e3b2692151ebd6d2ff))


### Bug Fixes

* **verification:** guard the jlink image task too, and name the included sibling in the guard's refusal ([79d3db8](https://github.com/sava-software/sava-build/commit/79d3db84a68497eabff6c8672bec625f8bc8937c))


### Documentation

* **gcp-kms:** declaring grpc-xds does not opt into DirectPath by itself ([45c51ee](https://github.com/sava-software/sava-build/commit/45c51ee2746f5f906af5d8d98791fb2371f0d22c))
* say how an included sibling runs under the policy, and name every list category and guard rule ([2b27627](https://github.com/sava-software/sava-build/commit/2b276271ccbe54ec87266d3c9f6daf2ea78f8eaf))
* the lenient flag's two uses, and the image task among the guarded ones ([f958748](https://github.com/sava-software/sava-build/commit/f9587481df285231ba128a20c8b86d990134e916))

## [21.8.1](https://github.com/sava-software/sava-build/compare/21.8.0...21.8.1) (2026-10-31)


### Features

* **gcp-kms:** exclude the runtime dependencies the KMS client never uses ([8280714](https://github.com/sava-software/sava-build/commit/8280714c147b2488eb0bc95f8aedf3a75bd035f2))


### Bug Fixes

* **gcp-kms:** keep the DirectPath opt-in buildable and correct the reasoning the review refuted ([f83f84b](https://github.com/sava-software/sava-build/commit/f83f84b65d04cedf363e7d6f1235fb4810ec71f5))


### Build System

* version-scope Gradle Inc.'s revoked publishing key and record the fleet's key audit ([0c72b14](https://github.com/sava-software/sava-build/commit/0c72b146d0b58c5de2354feedea280f79e1f3632))


### Documentation

* name every adopted consumer as a starting set for a new policy, released as a patch ([27443a4](https://github.com/sava-software/sava-build/commit/27443a4593415dc4ac5796241cea44e7c1128e1a))
* say that the key export keeps every key already in the keyring ([c55bcd2](https://github.com/sava-software/sava-build/commit/c55bcd242112128e1f7f46c1e18c329e09323b67))
* say what a cold verification run proves, and that a policy is trimmed per rule ([2738331](https://github.com/sava-software/sava-build/commit/27383310ef6d50322af7bf0f15f46e6455f0c7a7))
* state the bump rule for unauthenticated library signers and corroborated keys ([07ff6f1](https://github.com/sava-software/sava-build/commit/07ff6f1d91d4f073112da7ec31f867f091a0dc4e))

## [21.8.0](https://github.com/sava-software/sava-build/compare/21.7.2...21.8.0) (2026-10-30)


### Features

* catch a deleted or uncommitted dependency verification policy ([d80d78f](https://github.com/sava-software/sava-build/commit/d80d78f47d445083d7ab0a292b97fe45981daa19))
* guard every repository's dependency verification policy from the settings plugin ([b0dd123](https://github.com/sava-software/sava-build/commit/b0dd123d34c1d9d040f36b0f97966500cb72b4a4))
* **hardening:** resolve the PIT, ArcMutate and Jazzer artifacts without a campaign ([344c316](https://github.com/sava-software/sava-build/commit/344c3161875febc1f0f46efe2fda2f2a7ff2d67d))


### Bug Fixes

* **hardening:** pair baseline siblings by one least-cost objective, exact matches included ([aa5dc42](https://github.com/sava-software/sava-build/commit/aa5dc42a01b28003ff9980857c3aa3ce6e6bbdd4))
* **hardening:** run local-repo consumer builds with lenient dependency verification ([a7a53c8](https://github.com/sava-software/sava-build/commit/a7a53c850c706737baedb077088e416594bcde40))


### Build System

* declare the template digest input relocatable and move the repository into settings ([bc1c419](https://github.com/sava-software/sava-build/commit/bc1c419cfeace7959f68f9348b58ee830f3fb0ea))
* keep the dependency verification engine controls in tools ([2b302cb](https://github.com/sava-software/sava-build/commit/2b302cb214af96af5ab0148db65ea9ae405d8f50))
* trust Gradle's publishing key and align the verification policy with the fleet's rules ([3df327d](https://github.com/sava-software/sava-build/commit/3df327d735a330784581c4babc8c5706dc51f4d4))


### CI

* name a verification refusal in the fork pull request's offline hint ([113b8f4](https://github.com/sava-software/sava-build/commit/113b8f45fdcdb213295b0880546716d00738f2c4))


### Documentation

* rewrite Verifying sava artifacts around the reviewed policy ([57838d4](https://github.com/sava-software/sava-build/commit/57838d48e9227c12310495cc9b1ae0db80d5a11c))

## [21.7.2](https://github.com/sava-software/sava-build/compare/21.7.1...21.7.2) (2026-10-28)


### CI

* update Gradle actions to v6.4.1 ([b206909](https://github.com/sava-software/sava-build/commit/b206909e84755fa72126347934d5aea3c401dc98))

## [21.7.1](https://github.com/sava-software/sava-build/compare/21.7.0...21.7.1) (2026-10-27)


### Bug Fixes

* **attestations:** accept the GitHub Packages publish workflow as a library's signer ([c71efb8](https://github.com/sava-software/sava-build/commit/c71efb8625efb10c6c622d037a4efc973bf53533))


### CI

* distrust the OS store before the jmods-less job's install, which asks for the latest ([cf87ae5](https://github.com/sava-software/sava-build/commit/cf87ae59f8514501e1dc5f725449ea20e35d1fbe))
* read gradle.properties in notice.sh as java.util.Properties does ([c1d377a](https://github.com/sava-software/sava-build/commit/c1d377a1ad0336c961dd8e7011a5eb96cfdccd2e))
* refuse a malformed input before the root action's pre-checkout steps ([15f8b81](https://github.com/sava-software/sava-build/commit/15f8b815ede4c28c3ed8718e5f7f4941e640d917))
* run the jlink tests on a JDK without jmods in every check of the plugin ([8b8375b](https://github.com/sava-software/sava-build/commit/8b8375bcbc15cbe88316f85c3a733d546e5d3d2f))

## [21.7.0](https://github.com/sava-software/sava-build/compare/21.6.9...21.7.0) (2026-10-27)


### ⚠ BREAKING CHANGES

* **jlink:** images no longer hold service providers that no linked module requires. Set jlinkApplication.bindServices = true to restore the old behaviour, or name the providers the application loads at run time in jlinkApplication.addModules: jdk.localedata for non-English formatting, jdk.charsets, jdk.zipfs, jdk.crypto.cryptoki, an SLF4J provider, a driver declared 'requires static'; and the JDK tools and agents it needs, jdk.jfr, jdk.jdwp.agent for -agentlib:jdwp, jdk.attach. The image task prints what it left out and, until bindServices is set, what binding would have linked; the imageModules task shows what an image holds.

### Features

* **jlink:** link images without service binding by default ([1d451eb](https://github.com/sava-software/sava-build/commit/1d451eb1e17df1ced15a9ea8e983e1a70cf44cf2))


### Bug Fixes

* **jlink:** relink the image when the toolchain JDK changes within a release ([ad39f4d](https://github.com/sava-software/sava-build/commit/ad39f4d13ae5a6657e28f3623f14b55a0952a5eb))
* **jlink:** withhold bindServices = true where binding reaches a module jlink cannot link ([27b9143](https://github.com/sava-software/sava-build/commit/27b914381bdb5b7e7d7bf716e0def8abe176eb57))


### Build System

* declare the files the tests read, as one list per task the tests hold to ([00bb793](https://github.com/sava-software/sava-build/commit/00bb793429c33eb220deeb825422b3040fed26a5))
* **deps:** bump docker/login-action ([#144](https://github.com/sava-software/sava-build/issues/144)) ([6a63b45](https://github.com/sava-software/sava-build/commit/6a63b45d8dbaeac94052679d63a752a8caff6ee8))
* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#145](https://github.com/sava-software/sava-build/issues/145)) ([fb0e81a](https://github.com/sava-software/sava-build/commit/fb0e81abcacba1e71a0f02116e8896c6c8fd6da3))
* let the Gradle daemon follow the JDK the build installs ([ce62fa7](https://github.com/sava-software/sava-build/commit/ce62fa7e0c8ce097d5d376227670ac07a28dd89b))
* pin the Gradle 9.8.2 distribution checksum ([3e46003](https://github.com/sava-software/sava-build/commit/3e46003c0bb22c0b6138cbd24dbbd788933ca33e))


### CI

* check the release in setup-checked-jdk by the root action's rule ([3510705](https://github.com/sava-software/sava-build/commit/3510705b4317d3e9a9638842d072a8117ff49efd))
* distrust the compromised emSign root and check the JDKs the workflows install ([626981e](https://github.com/sava-software/sava-build/commit/626981e1f750feaf71e163128bcfc3656add03df))
* install the consumers' JDKs through setup-checked-jdk ([f60551e](https://github.com/sava-software/sava-build/commit/f60551edfab93402edabcd2c831af60693aeeb50))
* self-test the root action's two-JDK install ([d49d871](https://github.com/sava-software/sava-build/commit/d49d871a00d9bc556b3d2b9fe1d7f4888c412aec))

## [21.6.9](https://github.com/sava-software/sava-build/compare/21.6.8...21.6.9) (2026-10-23)


### Features

* **hardening:** announce a change in a suite's mutant population, by class ([e57e371](https://github.com/sava-software/sava-build/commit/e57e3714cd573e7e547fc01cd67f5797e1cf4369))


### Bug Fixes

* **hardening:** announce a quiet-counter reset only when the stash held counts ([df45a78](https://github.com/sava-software/sava-build/commit/df45a780fea753a8f4d297f12830a7d3024fd335))
* **hardening:** print the debt listing and the mutator trial's table under -q ([0fb1ddb](https://github.com/sava-software/sava-build/commit/0fb1ddb52afc86a73e08185b493672d145cc5df8))


### Build System

* compile the plugin for Java 21 whatever JDK runs the build ([8eb809c](https://github.com/sava-software/sava-build/commit/8eb809c1e95f83369a35e0b82f34db8adcbd0af4))
* **deps:** bump actions/create-github-app-token from 3.2.0 to 3.3.0 ([#139](https://github.com/sava-software/sava-build/issues/139)) ([9b0f5f5](https://github.com/sava-software/sava-build/commit/9b0f5f50b3b93bda44758c9cd87502a764750f3c))
* **deps:** bump the codeql-action group across 1 directory with 2 updates ([#142](https://github.com/sava-software/sava-build/issues/142)) ([b5fb9ab](https://github.com/sava-software/sava-build/commit/b5fb9ab0c99795aadf09fc41320b8b72790b5b58))


### Chores

* **gradle:** bump Gradle wrapper to 9.8.2 ([977d46b](https://github.com/sava-software/sava-build/commit/977d46b42c8268eae1a91ab6f40cb90e1bbe23cc))
* **gradle:** replace the Kotlin DSL property delegates Gradle 10 removes ([9b01691](https://github.com/sava-software/sava-build/commit/9b01691cc432e95b8df70a6ca4c66ed8812cdc96))

## [21.6.8](https://github.com/sava-software/sava-build/compare/21.6.7...21.6.8) (2026-10-14)


### Features

* **ci:** build pull requests from forks offline from main's Gradle cache ([0a6dbd4](https://github.com/sava-software/sava-build/commit/0a6dbd46b34995e6f84caae78611d7a1fdc7a48a))
* **ci:** port the release-please guard to Java, with no JavaScript left ([723db8e](https://github.com/sava-software/sava-build/commit/723db8ea7966b3e13be489cd3ef4d75c29c68363))
* **ci:** refuse a Release-As footer that belongs to a pull request ([2794215](https://github.com/sava-software/sava-build/commit/2794215dd187a2566b0f3a471d39501e636d2f79))


### Bug Fixes

* **ci:** end commit headers at a lone CR in the release-please guard ([c03a5c6](https://github.com/sava-software/sava-build/commit/c03a5c60566f02d2aace970ac5245d8463c6fd21))
* **ci:** judge a merged release pull request's version from the commits it was built from ([33144b7](https://github.com/sava-software/sava-build/commit/33144b78f3cde273876930cdfaa00f5d8fe9753a))
* **ci:** keep ref names out of shell scripts and publish only X.Y.Z tags ([595aa08](https://github.com/sava-software/sava-build/commit/595aa0812d3039c31e537c6ab9f2040a3c709177))
* **ci:** publish a tag only when its commit's release manifest names it ([75b88a3](https://github.com/sava-software/sava-build/commit/75b88a3db83d1de7c8534b38fff953a08a041cb7))
* **ci:** refuse a release whose tag is not the X.Y.Z version it should be ([ff73f1b](https://github.com/sava-software/sava-build/commit/ff73f1b478ceb50911d57e115b10d2d5549043dc))
* **ci:** report every finding of the release guard's check, open or merged ([ac38089](https://github.com/sava-software/sava-build/commit/ac38089ff2e68f52feb5a157e5445cc8c8a64588))
* **ci:** run release tests where no publishing secret reaches them ([9b80f43](https://github.com/sava-software/sava-build/commit/9b80f43cc5d8badf66c6b16c27b9c0d0040afcf7))


### Refactors

* **ci:** read requires directives with Java and the dependency snapshot with jq, with no Python left ([bfad414](https://github.com/sava-software/sava-build/commit/bfad414cb8b38462da8621f24aba8f559a54f5d8))
* **ci:** take the Java version from a checked tag's major ([22b3e6c](https://github.com/sava-software/sava-build/commit/22b3e6c2d606de99e840c9b2408e31d62294dd58))

## [21.6.7](https://github.com/sava-software/sava-build/compare/21.6.6...21.6.7) (2026-10-12)


### Bug Fixes

* **build:** update Gradle wrapper to 9.8.1 ([cd8b542](https://github.com/sava-software/sava-build/commit/cd8b5422bf9fb742227934e096798a554f25f3b8))
* **hardening:** name the plugin build that wrote the report a debt preview reads ([a340a9d](https://github.com/sava-software/sava-build/commit/a340a9d265a64fd088fa38d17fcfe86a57f0ca81))
* **hardening:** rule that git-ignored scratch sources live in a source set the plugin never reads ([928cac5](https://github.com/sava-software/sava-build/commit/928cac5b0da8999f07f8c35279969804e2b00f97))


### Build System

* **ci:** update cache and CodeQL actions ([c3580c7](https://github.com/sava-software/sava-build/commit/c3580c7787f4126778a850b7cae1c3803464f491))


### Documentation

* **hardening:** say what a plugin upgrade owes at the mutation gate ([6444b40](https://github.com/sava-software/sava-build/commit/6444b406902594f2b7242159b772791a5af651b3))


### Performance

* **ci:** speed up checks and balance TestKit suites ([e8ba91f](https://github.com/sava-software/sava-build/commit/e8ba91f63a66806934526b2691578b54d8c54c56))

## [21.6.6](https://github.com/sava-software/sava-build/compare/21.6.5...21.6.6) (2026-10-08)


### Features

* **hardening:** generate one dynamic replay test per fuzz seed ([423c900](https://github.com/sava-software/sava-build/commit/423c90053156244c135037b926a052ee2f67bb9a))


### Bug Fixes

* **hardening:** keep a report under ArcMutate when only test-source text changed ([696ee28](https://github.com/sava-software/sava-build/commit/696ee28f7f81559f37e4c35a4893a023aa742dec))
* **hardening:** name the worktree remedy and the retained marker in the clean-tree refusal ([0acf819](https://github.com/sava-software/sava-build/commit/0acf819f0682ce1e631e4ab29ef1ffd2ef25a07b))
* **hardening:** pair shifted siblings in recorded order and name every fallback that moved a label ([306bd7f](https://github.com/sava-software/sava-build/commit/306bd7f8b4ffe80e39dfb622e408ccfb95206d6b))
* **hardening:** print the load average and CPU count beside a RUN_ERROR refusal ([252039a](https://github.com/sava-software/sava-build/commit/252039a6693e77dd7a02a8ca0240eee0c8bb28d6))
* **hardening:** record a clean-tree refusal as refused and refuse it before PIT ([0fb162f](https://github.com/sava-software/sava-build/commit/0fb162ffbecac5566de841f169cca6c8cbbcfa97))
* **hardening:** resolve labels against the arguments in force and pair fallback siblings by nearest line ([a9fb492](https://github.com/sava-software/sava-build/commit/a9fb492a2b3739fa331282ccd63eedece4026b0a))


### CI

* **workflows:** decide conventional headers with the parser and honour exclude-paths in the guard ([a508551](https://github.com/sava-software/sava-build/commit/a50855192303e254b943e4d14837280a1326b81b))
* **workflows:** refuse commits release-please would drop from the release notes ([e11a2b7](https://github.com/sava-software/sava-build/commit/e11a2b7f0553064d8aed48441943d11523c26001))

## [21.6.5](https://github.com/sava-software/sava-build/compare/21.6.4...21.6.5) (2026-10-06)


### Bug Fixes

* **hardening:** clarify test gates and adoption diagnostics ([42da0f3](https://github.com/sava-software/sava-build/commit/42da0f3f9a92f18dc659da972950019e64c2df6e))
* **hardening:** consolidate guidance after adoption review ([856f9d7](https://github.com/sava-software/sava-build/commit/856f9d7a7b358762fa9a84f21de10cf846297570))


### Build System

* **deps:** bump gradle/actions/setup-gradle from 6.3.0 to 6.4.0 ([#129](https://github.com/sava-software/sava-build/issues/129)) ([6c8c7ed](https://github.com/sava-software/sava-build/commit/6c8c7ed868f0f04e745dc62dab151e204adc4445))
* **deps:** update Kotlin publishing helpers to Bouncy Castle 1.86 ([1062e76](https://github.com/sava-software/sava-build/commit/1062e76a94abd6559c2e4d210846c08671fb43dc))


### CI

* **workflows:** restore advanced CodeQL analysis ([dd6aa64](https://github.com/sava-software/sava-build/commit/dd6aa64da6577fd487b147fab9cce098a312c795))
* **workflows:** submit verified Gradle dependency graphs ([696debb](https://github.com/sava-software/sava-build/commit/696debb3c3c758abd06c576ab5f3ee831db3ff6f))

## [21.6.4](https://github.com/sava-software/sava-build/compare/21.6.3...21.6.4) (2026-10-04)


### Features

* **hardening:** keep config/pitest/README.md to the arguments in force ([d59a713](https://github.com/sava-software/sava-build/commit/d59a7132a4284af0e9b79caec25cd97f3e96251c))

Adoption from 21.6.3: `hardeningHelp` and the mutation toolchain are unchanged. The
printed agent template now names the README rule. `hardeningInit` uses the new README
skeleton for new scaffolds and preserves existing files; this upgrade requires no baseline rebase.

## [21.6.3](https://github.com/sava-software/sava-build/compare/21.6.2...21.6.3) (2026-10-01)


### Bug Fixes

* **hardening:** keep a completed report across Java edits that leave the recompiled classes byte-identical ([05522e4](https://github.com/sava-software/sava-build/commit/05522e4a9d92ab0106fc3a05445245c982b3e41f))
* **hardening:** make the mutation suites a pre-push gate and state the kept-report rule ([3c74df4](https://github.com/sava-software/sava-build/commit/3c74df44255f97605120e3984ae2d47fab88da3d))
* **hardening:** refuse the master-JVM settings PIT forwards to its minions ([92f3d4a](https://github.com/sava-software/sava-build/commit/92f3d4aeb3021fadd32e5d4559981c37a7f9364d))

## [21.6.2](https://github.com/sava-software/sava-build/compare/21.6.1...21.6.2) (2026-09-27)


### Bug Fixes

* **hardening:** record a refused fuzzAll campaign when a target fails ([51e9671](https://github.com/sava-software/sava-build/commit/51e96716e4640d781ac3d779f5f9725c8a9f7182))
* **hardening:** scope a prune selection to one suite for gate-load previews ([6e8c1e4](https://github.com/sava-software/sava-build/commit/6e8c1e461052d0f7537d87db693ef60beceee7e5))


### Chores

* **tools:** point the fuzz roster at glamsystems/ix-mapper-java ([57944fc](https://github.com/sava-software/sava-build/commit/57944fc170683778302ff55c67e622adc942f6d5))

## [21.6.1](https://github.com/sava-software/sava-build/compare/21.6.0...21.6.1) (2026-09-24)


### Bug Fixes

* **modules:** map CEL's jars for google-cloud-kms 2.100.0 and later ([1cf2c69](https://github.com/sava-software/sava-build/commit/1cf2c6900252d068e403be2768d2551ff3acd13e))


### Build System

* bump the Gradle wrapper to 9.8.0 and prune stale verification entries ([a79c7a0](https://github.com/sava-software/sava-build/commit/a79c7a09e0c9968657ed9f6599cf9d044d13bf04))

## [21.6.0](https://github.com/sava-software/sava-build/compare/21.5.37...21.6.0) (2026-09-23)


### Features

* **publish:** upload to GitHub Packages with SHA-1 and SHA-256 checksums and no MD5 ([f8e4d09](https://github.com/sava-software/sava-build/commit/f8e4d0996301d6e58c1d6f8b6e2d0a18cc3d0c51))


### Bug Fixes

* **ci:** restrict workflow token permissions ([dc02151](https://github.com/sava-software/sava-build/commit/dc02151da2ad28e06546b19858f469a6152db1ae))
* **javadoc:** leave the DejaVu font notice out with the fonts ([ee44550](https://github.com/sava-software/sava-build/commit/ee445503cb04074538ee425b60f2f8a5acf2e97b))
* **publish:** drop .sha512 from the Central bundle by default ([8e4c769](https://github.com/sava-software/sava-build/commit/8e4c76915007e1b45b7294e9b977ddd3ebe91b0c))


### Documentation

* **hardening:** cite every casebook entry from a rule or retire it ([2edae79](https://github.com/sava-software/sava-build/commit/2edae794ec45436474c47be7911f081f26dd8fc7))
* **hardening:** keep each rule in one home ([3bf4fef](https://github.com/sava-software/sava-build/commit/3bf4fef4cc53e952fe9b794a0c2356fd370ea058))
* **hardening:** move four mechanics paragraphs behind hardeningHelp ([17fdf13](https://github.com/sava-software/sava-build/commit/17fdf131e8b28e78f5c0d0cfbcedda93dc2278b9))
* **hardening:** restore the Debt ranking rule and point the family-label rule at its section ([b37b31a](https://github.com/sava-software/sava-build/commit/b37b31a7d2a44409d32291e94460975acc1c9cee))

## [21.5.37](https://github.com/sava-software/sava-build/compare/21.5.36...21.5.37) (2026-09-16)


### ⚠ BREAKING CHANGES

* **hardening:** check and qualityGate no longer depend on agentsTemplateInSync, and hardeningAgentTemplateDiff no longer exists. Existing AGENTS.md blocks and hardening-template digest markers are inert; replace the block with the printed one whenever convenient.

### Bug Fixes

* **hardening:** refuse non-tree source inputs and retire stale timeout rows by hand ([330dc80](https://github.com/sava-software/sava-build/commit/330dc8075a83c7b8820492dd025bc2a6b8e51d30))


### Refactors

* **hardening:** drop the agent-template digest gate and shrink the template ([6f7ba59](https://github.com/sava-software/sava-build/commit/6f7ba59a3bec35b9cd8ff8b27e5325e65bc123f0))

## [21.5.36](https://github.com/sava-software/sava-build/compare/21.5.35...21.5.36) (2026-09-15)


### Bug Fixes

* **hardening:** bind runtime classpath in certification receipts ([e845f9c](https://github.com/sava-software/sava-build/commit/e845f9c27cddf17edf7961af55f569ed1f2805ea))

## [21.5.35](https://github.com/sava-software/sava-build/compare/21.5.34...21.5.35) (2026-09-12)


### Bug Fixes

* **hardening:** await certification completion events ([f8ba7a3](https://github.com/sava-software/sava-build/commit/f8ba7a3631436bf2da3ab969ff7d06b208143942))

## [21.5.34](https://github.com/sava-software/sava-build/compare/21.5.33...21.5.34) (2026-09-12)


### Features

* **hardening:** capture fuzz source and log evidence ([552aa9b](https://github.com/sava-software/sava-build/commit/552aa9b31b7a1aae50c0aff6e7788eb311f7bbe7))


### Build System

* **deps:** bump docker/setup-qemu-action ([#112](https://github.com/sava-software/sava-build/issues/112)) ([832f9a7](https://github.com/sava-software/sava-build/commit/832f9a756645ef98e98f602f2a5392243624e616))

## [21.5.33](https://github.com/sava-software/sava-build/compare/21.5.32...21.5.33) (2026-09-06)


### Features

* **hardening:** support reviewed prune key subsets ([ac40b1d](https://github.com/sava-software/sava-build/commit/ac40b1db18941be19f31bd99b4891b8f314e2a8c))


### Bug Fixes

* **hardening:** address consumer adoption feedback ([29768d6](https://github.com/sava-software/sava-build/commit/29768d65774ea411a4011e7374900a91edbd4b55))
* **hardening:** preserve template digest for adoption fixes ([535e7f0](https://github.com/sava-software/sava-build/commit/535e7f084f04481f25f5656aaaa11ed63b381fe3))

## [21.5.32](https://github.com/sava-software/sava-build/compare/21.5.31...21.5.32) (2026-09-05)


### Bug Fixes

* **hardening:** finish selected tests before PIT ([0976f9e](https://github.com/sava-software/sava-build/commit/0976f9e27b06a54cd1f10a1ba81a71d80752d929))
* **hardening:** preflight adoption transitions ([00fee51](https://github.com/sava-software/sava-build/commit/00fee512c8d3f57320f5254646a55fc50444f6a6))

## [21.5.31](https://github.com/sava-software/sava-build/compare/21.5.30...21.5.31) (2026-09-04)


### Bug Fixes

* **hardening:** close local adoption evidence gaps ([3fe70fd](https://github.com/sava-software/sava-build/commit/3fe70fdab29f5637076793e1ead241039d2631b3))

## [21.5.30](https://github.com/sava-software/sava-build/compare/21.5.29...21.5.30) (2026-09-01)


### Bug Fixes

* **hardening:** close published adoption gaps ([9a9f95f](https://github.com/sava-software/sava-build/commit/9a9f95fca2b2c25cb8b8b95c04e48e08dc70965b))
* **hardening:** keep adoption checks mechanical ([23dbca5](https://github.com/sava-software/sava-build/commit/23dbca5fe48648804b4169890300acf72617329f))
* **hardening:** tighten adoption audit boundaries ([10e5b5e](https://github.com/sava-software/sava-build/commit/10e5b5edc2f84aaf48fd8261a09b8b37f207ab91))

## [21.5.29](https://github.com/sava-software/sava-build/compare/21.5.28...21.5.29) (2026-08-31)


### Bug Fixes

* **hardening:** close canary adoption gaps ([bc2e880](https://github.com/sava-software/sava-build/commit/bc2e880c456a90739d1c063cbef87e3e137a84d5))
* **hardening:** close RC adoption gaps ([b0a7844](https://github.com/sava-software/sava-build/commit/b0a7844b011be774ceb709db9a53bb0d1eb0966a))


### Build System

* **deps:** update Gradle analysis plugins ([d84ced5](https://github.com/sava-software/sava-build/commit/d84ced5a608e510005f6fd13edd817682e4deff4))
* **hardening:** update PIT and ArcMutate Base ([ddbbaf2](https://github.com/sava-software/sava-build/commit/ddbbaf2240cb534f7c794a6f1818827c7baf7f80))

## [21.5.28](https://github.com/sava-software/sava-build/compare/21.5.27...21.5.28) (2026-08-26)


### Features

* **hardening:** expose PIT's excludedTestClasses on MutationSuite ([#104](https://github.com/sava-software/sava-build/issues/104)) ([6fd42c2](https://github.com/sava-software/sava-build/commit/6fd42c20e61811920a0b25497e304a0d7181c545)), closes [#95](https://github.com/sava-software/sava-build/issues/95)


### Bug Fixes

* **hardening:** make the evidence identity injective over its inputs ([2d54a00](https://github.com/sava-software/sava-build/commit/2d54a0097dcfec8254322ce3a4820f22274db76d))


### Build System

* **gradle:** update wrapper to Gradle 9.7.1 ([2bd0725](https://github.com/sava-software/sava-build/commit/2bd0725012c51db9b80c346a795845df97858a0b))


### CI

* **release:** remove the owner-attestation release gate ([68733c6](https://github.com/sava-software/sava-build/commit/68733c64b7442f923d6090624a691cd8449da91f))

## [21.5.27](https://github.com/sava-software/sava-build/compare/21.5.26...21.5.27) (2026-08-23)


### Bug Fixes

* **hardening:** preserve actionable adoption evidence ([#96](https://github.com/sava-software/sava-build/issues/96)) ([c2ecd76](https://github.com/sava-software/sava-build/commit/c2ecd76bae6b01125b5bf6a632a8546de3c46c44))
* **release:** stage attestations in draft pull requests ([a203cfe](https://github.com/sava-software/sava-build/commit/a203cfec2f041d5fd5c8e5f0a8decd05a44ed81f))
* **release:** stage bot refreshes without red checks ([#97](https://github.com/sava-software/sava-build/issues/97)) ([b8ec50c](https://github.com/sava-software/sava-build/commit/b8ec50c7d3c021f154ee86a37207f222c5115bb1))


### Build System

* **deps:** bump docker/setup-buildx-action ([#94](https://github.com/sava-software/sava-build/issues/94)) ([882ff32](https://github.com/sava-software/sava-build/commit/882ff3270db8febda6e654bc4a8ae52a5031ac1e))

## [21.5.26](https://github.com/sava-software/sava-build/compare/21.5.25...21.5.26) (2026-08-16)


### Features

* **hardening:** add isolated PIT diagnostics ([764ad1f](https://github.com/sava-software/sava-build/commit/764ad1f167d6be7e8dfc3af5694deff0b9c5068b))
* **hardening:** strengthen review and certification inputs ([2e9c8d4](https://github.com/sava-software/sava-build/commit/2e9c8d4a4d8ab97563598178bbf9b6aae7fd2a7d))


### Bug Fixes

* **hardening:** align derived PIT task toolchains ([cfe2300](https://github.com/sava-software/sava-build/commit/cfe2300081922212a7292a9c8169cecf843930a1))
* **hardening:** deduplicate and clarify diagnostics ([777c4b2](https://github.com/sava-software/sava-build/commit/777c4b243521432d4a8bc6634f99a0f8d876dd9b))
* **hardening:** enforce honest PIT execution diagnostics ([325ab47](https://github.com/sava-software/sava-build/commit/325ab4722fafcdcee5a7bdbf2ab0c164c21740bc))
* **hardening:** make baseline remediation non-destructive ([45e30ed](https://github.com/sava-software/sava-build/commit/45e30ed6d6626e9c2fc73a260f8ca45626e3b24b))
* **hardening:** preserve certification evidence ([8b58c98](https://github.com/sava-software/sava-build/commit/8b58c98fe74a74dca4b7b5a19504ebb0c289c7ca))
* **hardening:** surface review-state diagnostics ([fdc5483](https://github.com/sava-software/sava-build/commit/fdc5483ed5e28cb131937d4271b91c50c34efafb))
* **release:** bind attestation to release target ([b86becd](https://github.com/sava-software/sava-build/commit/b86becd083ac3aaff70556c38c2350fc8e95b528))


### Build System

* **deps:** bump actions/attest from 4.2.1 to 4.2.2 ([#89](https://github.com/sava-software/sava-build/issues/89)) ([a9af2e8](https://github.com/sava-software/sava-build/commit/a9af2e8469abb3848bc8f6038389257e1ea679b0))
* **deps:** bump org.junit.jupiter:junit-jupiter from 6.1.2 to 6.1.3 ([#91](https://github.com/sava-software/sava-build/issues/91)) ([07b2b2f](https://github.com/sava-software/sava-build/commit/07b2b2fa9a2acc9e9fe0517e175221615e4db9b0))

## [21.5.25](https://github.com/sava-software/sava-build/compare/21.5.24...21.5.25) (2026-08-07)


### Features

* **hardening:** surface slow PIT coverage costs ([345845b](https://github.com/sava-software/sava-build/commit/345845b183b089b97d2340a4b92cd93c154ab25b))


### Bug Fixes

* **hardening:** bind timeout retirement evidence ([8986c56](https://github.com/sava-software/sava-build/commit/8986c5656e0d7f0c6a55eb5fde3f553e63ad0cea))
* **hardening:** keep mutation records reviewable ([5dad64e](https://github.com/sava-software/sava-build/commit/5dad64ea3ec96cc5570fc709f275c9a4868e4cbd))
* **hardening:** make timeout debt diagnosable ([ef68cfb](https://github.com/sava-software/sava-build/commit/ef68cfb016bc96655b5d07dffccca12e5e847602))
* **hardening:** preserve full mutation evidence ([e6fa4f5](https://github.com/sava-software/sava-build/commit/e6fa4f5a617f4556efed8ee808b57826b2ef6398))
* **hardening:** protect mutation evidence integrity ([0a14b89](https://github.com/sava-software/sava-build/commit/0a14b89ea67cc0e21f1c9d0b67801af5d94139f5))
* **hardening:** sharpen timeout retirement evidence ([07b9e0c](https://github.com/sava-software/sava-build/commit/07b9e0c04e13fb5c3718b7ecc27a6d560d6d9ee3))
* **hardening:** strengthen certification evidence ([6043158](https://github.com/sava-software/sava-build/commit/6043158bbb2e491ec8d13c87619794dbc8e160fb))


### Build System

* **deps:** bump gradle/actions/setup-gradle from 6.2.0 to 6.3.0 ([#85](https://github.com/sava-software/sava-build/issues/85)) ([226520e](https://github.com/sava-software/sava-build/commit/226520e5a3cac08f14a6a6ebe477d5b8ecee5de3))


### Chores

* **build:** update Gradle and verification metadata ([37c363c](https://github.com/sava-software/sava-build/commit/37c363c33ccd1a8e3bee69cb00dd142cb65dbd08))

## [21.5.24](https://github.com/sava-software/sava-build/compare/21.5.23...21.5.24) (2026-08-06)


### Bug Fixes

* **hardening:** finalize local release evidence ([a0df2a6](https://github.com/sava-software/sava-build/commit/a0df2a6c16bb950caf67491f672d4b6cd33fc8d6))
* **hardening:** qualify timeout evidence notices ([f25726f](https://github.com/sava-software/sava-build/commit/f25726fa74665c74e5967b404c0d1280341777d5))
* **hardening:** require fresh mutation decisions ([aa4d565](https://github.com/sava-software/sava-build/commit/aa4d565670e3ebc02b0867f945c765ce0ae244cc))
* **hardening:** scope timeout liveness evidence ([2b1c646](https://github.com/sava-software/sava-build/commit/2b1c6467542fb96eed205e450d54f6b15a8470f8))
* **hardening:** tighten local adoption evidence ([d3cc565](https://github.com/sava-software/sava-build/commit/d3cc565a743c3765a5c55925846f1194c32b93de))
* **release:** allow plugin-only attestation ([ddd334c](https://github.com/sava-software/sava-build/commit/ddd334cbe91cf1529d2c620e6be85704e60ed423))

## [21.5.23](https://github.com/sava-software/sava-build/compare/21.5.22...21.5.23) (2026-08-05)


### Features

* **hardening:** extract the baseline engine, add the golden fleet corpus and canary gate ([7bebc1e](https://github.com/sava-software/sava-build/commit/7bebc1edcbce29c0858886bb41f4251174ddf731))
* **hardening:** make certification portable and reproducible ([2f352bb](https://github.com/sava-software/sava-build/commit/2f352bbec2f122318cd1dcc4b5b6ed31bc6814b2))


### Bug Fixes

* **hardening:** close certification and runner evidence gaps ([7fc2a3a](https://github.com/sava-software/sava-build/commit/7fc2a3aff94bfd8ed3be5220ad81273e710cd1ca))
* **hardening:** close evidence graph regressions ([282a912](https://github.com/sava-software/sava-build/commit/282a9124bfcbe407f07871d3c8ee6e5af92edbf3))
* **hardening:** close release candidate gaps ([6df93b9](https://github.com/sava-software/sava-build/commit/6df93b9dacd48dba65003daa1977ff9d07476543))
* **hardening:** finish named writer migration ([f0718b4](https://github.com/sava-software/sava-build/commit/f0718b40c03ba860738d6cc50dcf286e6e6a3efb))
* **hardening:** make execution and evidence structural ([d3db3ec](https://github.com/sava-software/sava-build/commit/d3db3eca288e5cffd3148bf526911b2e231ffbdd))
* **hardening:** make local fuzz evidence explicit ([3149b9f](https://github.com/sava-software/sava-build/commit/3149b9fc62c01496f72df254011751696d6bf1d9))
* **hardening:** preserve licensed PIT population ([23b0165](https://github.com/sava-software/sava-build/commit/23b016502227dfc768b2efd44050c6715ce62b14))
* **hardening:** preserve mutant and receipt identity ([43692d0](https://github.com/sava-software/sava-build/commit/43692d0ddcb6c5d9650e554ceb92ecc170579c5f))
* **hardening:** preserve records and expose timeout drift ([608260c](https://github.com/sava-software/sava-build/commit/608260c9b2214ce396001f0ca0099611041caa26))
* **hardening:** refuse partial and reused reports, diagnose malformed rows ([a8e0435](https://github.com/sava-software/sava-build/commit/a8e0435f5537adfbc3bbbae654b789bc9899dec2))
* **hardening:** refuse stray canary flags and correct the detected-set doc ([df8c001](https://github.com/sava-software/sava-build/commit/df8c00167868f2d93a6baad9edbbc61ed4543745))
* **hardening:** restore anchor and verifier guards ([43fc9ba](https://github.com/sava-software/sava-build/commit/43fc9ba37eae19fe5ef8480edf1b6a6707194bd5))
* **hardening:** strengthen mutation and release evidence ([04f0b09](https://github.com/sava-software/sava-build/commit/04f0b09104b13a069b9395e0f7ff495713420fc7))
* **release:** attest reviewed local adoptions ([1908786](https://github.com/sava-software/sava-build/commit/19087864b468c0a4c8bc17f671ed1b1fcaaf6ceb))
* **release:** bind published jar to certification ([a950a40](https://github.com/sava-software/sava-build/commit/a950a40c1d7cb75340e2c65e4a3f5f1bf01cd5a7))
* **release:** enforce hardening certification ([a9465a4](https://github.com/sava-software/sava-build/commit/a9465a43cbb580ebbbc137540f1a5df94c6f2eba))
* **test:** isolate ArcMutate drift scenarios ([1e51491](https://github.com/sava-software/sava-build/commit/1e51491fb4996f86843b7d6de3a90cc9641545ae))
* **test:** make hardening fixtures clean-build safe ([39f1333](https://github.com/sava-software/sava-build/commit/39f1333cbc21c4dbdd6d924b2ce0f986ae672ef9))


### Build System

* **hardening:** update PIT to 1.25.9 ([ab49585](https://github.com/sava-software/sava-build/commit/ab49585b499312b4492fa0d26944c120b2b3d1d5))


### Documentation

* **hardening:** clarify torn provenance adoption ([44b5849](https://github.com/sava-software/sava-build/commit/44b584983f55d4caf2d527cce86f3d39ba266059))
* **hardening:** require contract-first mutation triage ([bf84c7b](https://github.com/sava-software/sava-build/commit/bf84c7b844025bb060b1491e6fc7eeb73f76ecdb))


### Refactors

* **hardening:** interpret mutants through one typed model ([5bc4121](https://github.com/sava-software/sava-build/commit/5bc412147e2ce9ada5d6b799619ff1218587ec93))

## [21.5.22](https://github.com/sava-software/sava-build/compare/21.5.21...21.5.22) (2026-08-03)


### Features

* **hardening:** print adoption-nudge rows and honour flip insurance ([3925181](https://github.com/sava-software/sava-build/commit/39251815cf301c150e986ae3d3448b3b5dfbae3a))


### Bug Fixes

* **hardening:** require an unmatched counterpart for prune's pending-flip keep ([b6291af](https://github.com/sava-software/sava-build/commit/b6291af87359a4e628b44f5498feda85561f84f0))
* **hardening:** reset the drift comparison on a pre-line-less status stash ([bb4f89e](https://github.com/sava-software/sava-build/commit/bb4f89e776f03fec69cad3f5915b3eb97d7697a7))
* **hardening:** unify the prune/hint keep plan and stash every status ([c435126](https://github.com/sava-software/sava-build/commit/c43512669dfac960b096a53b411dd9cd1a9e2963))
* **hardening:** write the status stash atomically and reprint canary payloads ([9eef139](https://github.com/sava-software/sava-build/commit/9eef1396674811c32efc65f21c607d20b0a181cb))


### Documentation

* **hardening:** expand NO_COVERAGE handling and improve process clarity ([07a07f3](https://github.com/sava-software/sava-build/commit/07a07f3663024517c6703e09a187d1379cd82815))

## [21.5.21](https://github.com/sava-software/sava-build/compare/21.5.20...21.5.21) (2026-08-02)


### Bug Fixes

* **hardening:** only report a SURVIVED -&gt; TIMED_OUT flip when per-key counts change ([ddc3d08](https://github.com/sava-software/sava-build/commit/ddc3d08254d6a14e8cedc62dd2144d4d2a87c195))

## [21.5.20](https://github.com/sava-software/sava-build/compare/21.5.19...21.5.20) (2026-08-01)


### Features

* **hardening:** add deliberate exclusion audit and partition handling ([7484702](https://github.com/sava-software/sava-build/commit/74847028e20017776be04936f36b80c89479ad7d))
* **hardening:** handle sibling flips and version stamp retirement ([0d244c0](https://github.com/sava-software/sava-build/commit/0d244c07f25817c04b659da2c08f10f34f1e3c0a))
* **hardening:** retire lines from accepted-baseline identity ([2ec8875](https://github.com/sava-software/sava-build/commit/2ec88754178e09e2f0e2914bb5284d83aa7a69a4))


### Documentation

* **hardening:** carry GitHub Packages credentials in the canonical fuzz workflow ([d03de83](https://github.com/sava-software/sava-build/commit/d03de8328e237fbd19e93890f9aa4531d68dabee))

## [21.5.19](https://github.com/sava-software/sava-build/compare/21.5.18...21.5.19) (2026-08-01)


### Features

* **hardening:** audit excluded production classes and enforce PIT version checks ([f02048a](https://github.com/sava-software/sava-build/commit/f02048a32f98d4732a89cfdeee4a63f1a26fda7b))
* **hardening:** automate fuzz exclusions and workflow sync checks ([850e938](https://github.com/sava-software/sava-build/commit/850e9385c95bb7561a4c19e9b56bbd25b057d6b1))
* **hardening:** close the timeout audit's cause-keeping gaps ([627a084](https://github.com/sava-software/sava-build/commit/627a08421a3d0296a06048655c32934e349814df))
* **hardening:** improve workflow validation and fuzz target exclusions ([0dfa8b0](https://github.com/sava-software/sava-build/commit/0dfa8b0c5ed51fa47688e73e1748edee1dc0858a))
* **hardening:** refine version stamping for PIT baseline writes ([698c036](https://github.com/sava-software/sava-build/commit/698c036535b9457389809d9b9bc76d3354f6a6f6))


### Bug Fixes

* **hardening:** match constructor causes and slash-separated line anchors ([6dba861](https://github.com/sava-software/sava-build/commit/6dba861bf551523d6fbe0bbcad1d57bc22089f3c))
* **hardening:** resolve timeout causes at section granularity, not paragraph ([c0c2d8e](https://github.com/sava-software/sava-build/commit/c0c2d8e4a4eb6eabcdd0fd27b38848c17d99b6eb))


### Build System

* **deps:** bump actions/attest from 4.2.0 to 4.2.1 ([#79](https://github.com/sava-software/sava-build/issues/79)) ([e977712](https://github.com/sava-software/sava-build/commit/e97771223edfaa39a9ee3dd747b60f7ea661052b))
* **deps:** bump com.autonomousapps:dependency-analysis-gradle-plugin ([#76](https://github.com/sava-software/sava-build/issues/76)) ([ba109d0](https://github.com/sava-software/sava-build/commit/ba109d0b1cf6508bb8c6b6eb307a60aadc10c832))
* **deps:** bump docker/login-action in /.github/actions/docker-setup ([#80](https://github.com/sava-software/sava-build/issues/80)) ([0018267](https://github.com/sava-software/sava-build/commit/00182672bbddc2ed720bfac9918b108fe573a8b1))


### Documentation

* **hardening:** clarify redundant task example in baseline adoption section ([8498e64](https://github.com/sava-software/sava-build/commit/8498e64e9c6ec4e2c3292e1747fe0805f724ceb3))
* **hardening:** state the work's first-party, defensive purpose ([f43de3a](https://github.com/sava-software/sava-build/commit/f43de3a9010f9e78cc67bf257d2426973c0745b4))

## [21.5.18](https://github.com/sava-software/sava-build/compare/21.5.17...21.5.18) (2026-07-28)


### Features

* **hardening:** add advisory log for end-of-build hardening summary ([2b3bfea](https://github.com/sava-software/sava-build/commit/2b3bfeae1eece5311c47807e79355da564aa59e1))
* **hardening:** add advisory log for end-of-build hardening summary ([d2e22de](https://github.com/sava-software/sava-build/commit/d2e22de56dd5180b32bd4af80ca0502f4544926d))
* **hardening:** add fleet canary for pre-release validation ([13d6231](https://github.com/sava-software/sava-build/commit/13d6231c4d36bc03292ef7677898b3fc33548126))
* **hardening:** handle stale members in timeout audit ([e3f708c](https://github.com/sava-software/sava-build/commit/e3f708c574d7e2d20a36e29dd4f99f42f3725d37))
* **test:** add local repo notice and configuration cache reuse tests ([c359a9f](https://github.com/sava-software/sava-build/commit/c359a9fe6e4166ec72c9ea935b5a1cf30da21243))

## [21.5.17](https://github.com/sava-software/sava-build/compare/21.5.16...21.5.17) (2026-07-27)


### Features

* **hardening:** enhance timeout audit and baseline drift detection ([150e5b0](https://github.com/sava-software/sava-build/commit/150e5b0a35dfec74f96711f49210f8c6e47a4fed))
* **hardening:** enhance timeout audit and baseline refresh validation ([8720da8](https://github.com/sava-software/sava-build/commit/8720da803c623cf0375661ae8230bcf88378b039))
* **hardening:** improve handling of tied delta splits and timeout audits ([bfe11a9](https://github.com/sava-software/sava-build/commit/bfe11a93e1086894200ffc76612ad2c699322e5a))
* **hardening:** improve timeout audit and baseline refresh handling ([798baae](https://github.com/sava-software/sava-build/commit/798baae48173a89b5d824bcd0f3982e43748dcc7))
* **hardening:** normalize spacing in timeout audit membership rows ([83f0842](https://github.com/sava-software/sava-build/commit/83f084276dc25ca63e1b47000be9118a3d728ec0))


### Chores

* **dependabot:** update schedules with time and timezone configs ([f75a77e](https://github.com/sava-software/sava-build/commit/f75a77e30cf5576f8572acbc6a6edf72d83151ad))

## [21.5.16](https://github.com/sava-software/sava-build/compare/21.5.15...21.5.16) (2026-07-26)


### Features

* **test:** refactor test repo handling and argument passing ([31373b6](https://github.com/sava-software/sava-build/commit/31373b6196532247c45cb26c3bbb3490b455fd48))
* **test:** replace includeBuild with local repo for plugin resolution ([5933ee9](https://github.com/sava-software/sava-build/commit/5933ee9b6bcf29fd3a23dbab3b11d781673b0670))


### Bug Fixes

* **test:** adjust maxParallelForks for optimal daemon reuse ([e58acc9](https://github.com/sava-software/sava-build/commit/e58acc9547ad63eee9f236d2a702af8b563f4164))


### Documentation

* **hardening:** expand guidelines on timeout-detected mutants ([ae15bcd](https://github.com/sava-software/sava-build/commit/ae15bcd991d5b8c686f0b4aa923ed39b77910625))

## [21.5.15](https://github.com/sava-software/sava-build/compare/21.5.14...21.5.15) (2026-07-26)


### Features

* **hardening:** add functional test for declineMutator propagation ([628de75](https://github.com/sava-software/sava-build/commit/628de75facb89aed9ed36ba44648adcb5fbf8e73))
* **hardening:** preserve unlabeled rows across line shifts ([f5d8cd4](https://github.com/sava-software/sava-build/commit/f5d8cd4b7b6870c1e6f4b218a73318232f30ed0f))


### Bug Fixes

* **hardening:** preserve triage state of unlabeled rows during refresh ([c8464b5](https://github.com/sava-software/sava-build/commit/c8464b52eb50421484c108b28725e0080b632262))


### Build System

* **deps:** bump docker/login-action in /.github/actions/docker-setup ([#69](https://github.com/sava-software/sava-build/issues/69)) ([2736ef3](https://github.com/sava-software/sava-build/commit/2736ef39833336eb817a552ac60bc51d0ef0fcc2))

## [21.5.14](https://github.com/sava-software/sava-build/compare/21.5.13...21.5.14) (2026-07-25)


### Features

* **hardening:** add comprehensive smoke tests for hardening plugin behaviors ([489b24a](https://github.com/sava-software/sava-build/commit/489b24a19129e98b897e001cc11806dc386901db))
* **hardening:** add mutator-blindness scan and advice for BigDecimal/BigInteger math ([575d292](https://github.com/sava-software/sava-build/commit/575d2924a32962779f3a61a06b3be541d95ba5c8))
* **hardening:** add unit tests for atomic writes and baseline parsing ([cdabf62](https://github.com/sava-software/sava-build/commit/cdabf62a7c210722b115ce21a5e75c346919a978))
* **hardening:** enhance decline diagnostics and seed corpus handling ([9009d26](https://github.com/sava-software/sava-build/commit/9009d2673aedaf2ad0f7195e05aef91fa71b9c1c))
* **hardening:** handle stale declines for mutators and seed corpora ([9cf324d](https://github.com/sava-software/sava-build/commit/9cf324d5c841a157e8eaf34b02412d7f63b98a21))
* **publish:** add retryDelayMillis support for configurable retries ([8646d14](https://github.com/sava-software/sava-build/commit/8646d146d4dba54836d2b5912e7aa25c1b710ddd))

## [21.5.13](https://github.com/sava-software/sava-build/compare/21.5.12...21.5.13) (2026-07-24)


### Features

* **hardening:** add smoke test for detected-sibling hint in unkilled listing ([f9ca45a](https://github.com/sava-software/sava-build/commit/f9ca45a9f95f5d2b54f2fd48a47adff379627aee))
* **hardening:** warn on unresolved labels in baseline and debt listing ([77ff89b](https://github.com/sava-software/sava-build/commit/77ff89b254c4ed76100c469c4f9f2f6e3bfd3105))


### Bug Fixes

* **hardening:** read configured classpath to fix inconsistent recompile failures ([e7356ac](https://github.com/sava-software/sava-build/commit/e7356acdc03f07fdbe0cb14f6fbc9844f601077a))

## [21.5.12](https://github.com/sava-software/sava-build/compare/21.5.11...21.5.12) (2026-07-24)


### Features

* **hardening:** centralize and streamline baseline note parsing ([91f0b20](https://github.com/sava-software/sava-build/commit/91f0b20686233ba9d510d1437a59e0836431721e))
* **hardening:** introduce atomic baseline writes to prevent corruption ([9186caa](https://github.com/sava-software/sava-build/commit/9186caae965b3c3eef23f1902ecb4fad79f82026))

## [21.5.11](https://github.com/sava-software/sava-build/compare/21.5.10...21.5.11) (2026-07-24)


### Features

* **hardening:** carry notes across line shifts, drop orphaned ones ([469740c](https://github.com/sava-software/sava-build/commit/469740c6ea2cf7913659b21f07f1df14e4fed985))
* **hardening:** enforce maxLen check on corpus seeds, prevent truncation ([418eadc](https://github.com/sava-software/sava-build/commit/418eadcc232935f8323683bef92a33ae5438b571))


### Build System

* **deps:** bump actions/checkout from 7.0.0 to 7.0.1 ([#64](https://github.com/sava-software/sava-build/issues/64)) ([421b207](https://github.com/sava-software/sava-build/commit/421b2074861b530d576fccea84fbabaf12dbb37b))

## [21.5.10](https://github.com/sava-software/sava-build/compare/21.5.9...21.5.10) (2026-07-23)


### Features

* **hardening:** note-carrying refresh, prune flag, surfaced-sibling classifier, corpus minimize ([4b6decc](https://github.com/sava-software/sava-build/commit/4b6deccf02a920ab18ca6c5fee271cbe4eb773b3))

## [21.5.9](https://github.com/sava-software/sava-build/compare/21.5.8...21.5.9) (2026-07-23)


### Features

* **hardening:** Add repetive tasks needed for adopting the hardening process. ([767b5d5](https://github.com/sava-software/sava-build/commit/767b5d5e15f511e1fc2b6f1e1d3545eb10f0da0e))
* **hardening:** improve tracking status flips. ([2607369](https://github.com/sava-software/sava-build/commit/2607369586e49248b9a2bcf5e012bc1fa06a47b6))
* **hardening:** Knobs to tune timeouts. Improve context. ([63d0f95](https://github.com/sava-software/sava-build/commit/63d0f95659b4162944bd2b0a9bc7278a3d024e3d))


### Bug Fixes

* **hardening:** close minion filters even when a pitest run fails ([d8c269d](https://github.com/sava-software/sava-build/commit/d8c269dd1586a37e740d57a2a890aff0a55f6a5c))
* **hardening:** collapse repeated minion log lines on stderr ([ad5d8af](https://github.com/sava-software/sava-build/commit/ad5d8af64b398827fa1a499fd2dcf75652b2c30d))


### Documentation

* **hardening:** add six casebook entries from the http-servers adoption ([a6de477](https://github.com/sava-software/sava-build/commit/a6de47793624edf1730da649f4c0063a225c60fd))
* **hardening:** Add strategy for when a full sweep is not feasable. ([11180bd](https://github.com/sava-software/sava-build/commit/11180bd690a036539a9b53a697d5ad048d67dbe3))
* **hardening:** scope the "never settles" doctrine to live causes ([d4833a9](https://github.com/sava-software/sava-build/commit/d4833a992cb3bdff1ab36854058f8bbcfc8d58bd))

## [21.5.8](https://github.com/sava-software/sava-build/compare/21.5.7...21.5.8) (2026-07-21)


### Build System

* **hardening:** Fail downstream builds if an agent does not sync AGENTS.md template with HARDENING.md updates. ([bb108bc](https://github.com/sava-software/sava-build/commit/bb108bca90646971b8303437d267efdf1794a268))


### Documentation

* **hardening:** Clarify when to run the full quality gate. ([9427b44](https://github.com/sava-software/sava-build/commit/9427b442a10723b6fcb8773d6d29409ec7f42e94))
* **hardening:** General improvements to the process. ([504369a](https://github.com/sava-software/sava-build/commit/504369ad582ebe27078cb4d8f6d44d5ef86d3b7e))
* **hardening:** Prepare for arcmutate incremental analysis, unlocked with OSS license. ([bf41545](https://github.com/sava-software/sava-build/commit/bf41545199ea26b7e7c0a27b1a96f56ab9ec89f0))
* **hardening:** record traps found in a full adoption pass ([d487796](https://github.com/sava-software/sava-build/commit/d4877963ae7927a25d9cfea40e92c39ab82faf6c))
* **hardening:** Separate the rules from the cases that lead to them to keep the HARDENING.md context lean. ([e0b15b2](https://github.com/sava-software/sava-build/commit/e0b15b2f4b53e025c008a1a73c7d55fd79d83f51))

## [21.5.7](https://github.com/sava-software/sava-build/compare/21.5.6...21.5.7) (2026-07-20)


### Bug Fixes

* **hardening:** Update pitest version to 1.25.8 ([b5eb31e](https://github.com/sava-software/sava-build/commit/b5eb31ecc15b245155a56ca14dc2141234795280))

## [21.5.6](https://github.com/sava-software/sava-build/compare/21.5.5...21.5.6) (2026-07-18)


### Features

* **build:** add qualityGate task and mutation-baseline ratchet ([a0a3927](https://github.com/sava-software/sava-build/commit/a0a39276a7526062400048ff7d73b691223729b9))


### Build System

* **deps:** bump actions/attest from 4.1.1 to 4.2.0 ([#58](https://github.com/sava-software/sava-build/issues/58)) ([f983cf7](https://github.com/sava-software/sava-build/commit/f983cf74be710d150cdf3761879eb5991706698c))
* **deps:** bump com.autonomousapps:dependency-analysis-gradle-plugin ([#56](https://github.com/sava-software/sava-build/issues/56)) ([ca13a2f](https://github.com/sava-software/sava-build/commit/ca13a2f0fe08371ae8a6ccf7cf058b35b08a3ac2))

## [21.5.5](https://github.com/sava-software/sava-build/compare/21.5.4...21.5.5) (2026-07-17)


### Features

* **build:** add support for excluded classes in PIT mutation testing ([e89b69f](https://github.com/sava-software/sava-build/commit/e89b69fd8edaac90d2155fb9c72fbf51a950da44))

## [21.5.4](https://github.com/sava-software/sava-build/compare/21.5.3...21.5.4) (2026-07-16)


### Features

* **build:** improve resource handling for PIT and Jazzer tasks ([146e54d](https://github.com/sava-software/sava-build/commit/146e54d033e1d1dcfe06e168b5c9099dee0180b8))

## [21.5.3](https://github.com/sava-software/sava-build/compare/21.5.2...21.5.3) (2026-07-16)


### Features

* **build:** add hardening plugin for mutation testing and fuzzing ([e33fbf4](https://github.com/sava-software/sava-build/commit/e33fbf472058d3ff5d56a343412e4122cdae5233))
* **build:** enhance fuzz testing with maxLen and JVM args support ([7f67935](https://github.com/sava-software/sava-build/commit/7f67935cb4cd8fb924dc6d1770b246f79df68589))
* **build:** improve JMH result parsing to support @Param variants ([b3af996](https://github.com/sava-software/sava-build/commit/b3af996e7bfda4f7c4876c67d2c9af32043720d8))


### Build System

* **deps:** bump org.junit.jupiter:junit-jupiter from 6.1.1 to 6.1.2 ([#54](https://github.com/sava-software/sava-build/issues/54)) ([919b01a](https://github.com/sava-software/sava-build/commit/919b01a45138ed9e1725fd9581a5d49dd44db58d))

## [21.5.2](https://github.com/sava-software/sava-build/compare/21.5.1...21.5.2) (2026-07-12)


### Features

* **build:** add JMH benchmarking plugin and smoke tests ([900d730](https://github.com/sava-software/sava-build/commit/900d730e5e9f344cf625da45c43c16fb611817ef))


### Chores

* **build:** update verification metadata for jmh plugin sources jar ([2b7df49](https://github.com/sava-software/sava-build/commit/2b7df49ca5eb56b2cd39a81908a7678fd8ae02d6))

## [21.5.1](https://github.com/sava-software/sava-build/compare/21.5.0...21.5.1) (2026-07-11)


### ⚠ BREAKING CHANGES

* **build:** The `com.gradleup.nmcp` plugin and its aggregation tasks are no longer supported. Consumers must migrate to the in-house Central Portal deployment pipeline tasks.
* **attestations:** Consumers must adopt the extended `software.sava.build.check.attestations` plugin configuration for verifying sava-build plugin jars and documentation artifacts. Use the new `verifyBuildPlugin` and `verifyDocumentation` options to enable or customize behavior.
* **build:** Projects using the `java-module` plugin will now include `software.sava.build.check.attestations` by default. Missing attestations warn unless explicitly required with `savaAttestations.requireAttestations = true`. Configure cosign using Gradle properties or Docker image.

### Features

* **attestations:** add support for plugin and documentation jar verification ([d8bfda0](https://github.com/sava-software/sava-build/commit/d8bfda00d141e4dbaf9bc2ebe0a3291b70439412))
* **build:** add `verifySavaAttestations` task to validate artifact provenance ([562e916](https://github.com/sava-software/sava-build/commit/562e916bee5839bbe2ac4fc266078d8997e2452f))
* **build:** add PGP keyring for artifact signature verification ([1f8e390](https://github.com/sava-software/sava-build/commit/1f8e39007e1c8f6a7cedfb5bffd9a576337950f8))
* **build:** remove nmcp pipeline and references across build scripts ([0cbab81](https://github.com/sava-software/sava-build/commit/0cbab81cfed928bae3eff59fe87fef60ef343841))
* **build:** trim checksum files to meet Central's publishing limits ([9945420](https://github.com/sava-software/sava-build/commit/9945420ab2357182c63ac53516c14e45ca8cb636))


### Chores

* add gradle/verification-keyring.gpg to gitignore ([17b5f16](https://github.com/sava-software/sava-build/commit/17b5f162972b5a9d87e56e17e7bfb7443aca3496))

## [21.5.0](https://github.com/sava-software/sava-build/compare/21.4.3...21.5.0) (2026-07-10)


### ⚠ BREAKING CHANGES

* **build:** The `com.gradleup.nmcp` plugin has been replaced by a custom implementation. Consumer projects must update to `publishCentralPortalDeployment` and `releaseCentralPortalDeployment` tasks.
* **jlink:** The `com.github.iherasymenko.jlink` plugin has been removed. Consumer projects must migrate to the new `software.sava.build.feature.jlink`. No build script changes are required if using the `jlinkApplication` block.

### Features

* **build:** replace nmcp pipeline with custom Central Portal deployment ([ff5abd0](https://github.com/sava-software/sava-build/commit/ff5abd0ff53b051bded7bc399ec42df220d5a826))
* **jlink:** replace deprecated plugin with in-house implementation ([289b614](https://github.com/sava-software/sava-build/commit/289b614efeaa40e31f79d511db2e6b7bc1b6e258))


### Build System

* **deps:** bump org.junit.jupiter:junit-jupiter from 5.13.4 to 6.1.1 ([#51](https://github.com/sava-software/sava-build/issues/51)) ([2e13e79](https://github.com/sava-software/sava-build/commit/2e13e794640697ba9ec2078345d1de6126cd5fa3))


### Chores

* release 21.5.0 ([a5d932c](https://github.com/sava-software/sava-build/commit/a5d932c60604e0ca84a3145174e3327e83e2ff9c))


### Documentation

* **build:** clarify requirements for JDK provisioning plugin ([21a3a22](https://github.com/sava-software/sava-build/commit/21a3a22c5c902427fd754b1e904cc827c8dcf700))

## [21.4.3](https://github.com/sava-software/sava-build/compare/21.4.2...21.4.3) (2026-07-09)


### ⚠ BREAKING CHANGES

* **jdk-provisioning:** Consumer projects must update to `software.sava.build.feature.jdk-provisioning`. The alias plugin is deprecated and will be removed in a future version.

### Features

* **jdk-provisioning:** add build plugins, tests, and deprecate alias ([70195e4](https://github.com/sava-software/sava-build/commit/70195e4fb70c0c0cbe1b1257a2d0bbb8087d4f2a))


### Bug Fixes

* **build:** simplify GitHub Packages credential resolution ([11ffbe1](https://github.com/sava-software/sava-build/commit/11ffbe1d54a38fccb49008a4b993b6ba3e109c99))


### Build System

* **deps:** bump actions/attest from 4.1.0 to 4.1.1 ([#38](https://github.com/sava-software/sava-build/issues/38)) ([4b383be](https://github.com/sava-software/sava-build/commit/4b383bef6fa403377d4a61909b216eee19e7cfd1))
* **deps:** bump com.autonomousapps:dependency-analysis-gradle-plugin ([#37](https://github.com/sava-software/sava-build/issues/37)) ([954aa9f](https://github.com/sava-software/sava-build/commit/954aa9fda5525b2e0801c7b95df22e9bd9e0efcf))
* **deps:** bump com.autonomousapps:dependency-analysis-gradle-plugin ([#48](https://github.com/sava-software/sava-build/issues/48)) ([2944c17](https://github.com/sava-software/sava-build/commit/2944c178a7bf6599633483a49a666b8410c66d9f))
* **deps:** bump com.gradle:develocity-gradle-plugin ([#41](https://github.com/sava-software/sava-build/issues/41)) ([c2d9ec0](https://github.com/sava-software/sava-build/commit/c2d9ec05e4b27c1c3acacb8b76f63f76eaabdd8e))
* **deps:** bump docker/build-push-action ([#45](https://github.com/sava-software/sava-build/issues/45)) ([6d7462b](https://github.com/sava-software/sava-build/commit/6d7462b3108e551b0e9e02abb2e94632ca266fee))
* **deps:** bump docker/login-action in /.github/actions/docker-setup ([#47](https://github.com/sava-software/sava-build/issues/47)) ([8bf6f5f](https://github.com/sava-software/sava-build/commit/8bf6f5fdbd43c1486fc08a1bf9ab9f637578b705))
* **deps:** bump docker/metadata-action ([#44](https://github.com/sava-software/sava-build/issues/44)) ([3e99b6e](https://github.com/sava-software/sava-build/commit/3e99b6e1563c76eb3ca1e7fa4d15841910f4da5d))
* **deps:** bump docker/setup-buildx-action ([#46](https://github.com/sava-software/sava-build/issues/46)) ([c732b14](https://github.com/sava-software/sava-build/commit/c732b14ea78d79b570cd237e0ef017cb49b37bfc))
* **deps:** bump docker/setup-qemu-action ([#49](https://github.com/sava-software/sava-build/issues/49)) ([92f2c3e](https://github.com/sava-software/sava-build/commit/92f2c3eee79b2500b39f81d59acb4c64026a6f3f))
* **deps:** bump org.gradlex:extra-java-module-info from 1.14 to 1.14.2 ([#36](https://github.com/sava-software/sava-build/issues/36)) ([d82a82e](https://github.com/sava-software/sava-build/commit/d82a82e4fc1a2a95724d722596f0ad9c90e0b845))
* **deps:** bump org.gradlex:java-module-dependencies ([#43](https://github.com/sava-software/sava-build/issues/43)) ([7cbcfa7](https://github.com/sava-software/sava-build/commit/7cbcfa70317661dc325b8d1384fade1bd530ad9d))


### Chores

* **build:** update Gradle wrapper to v9.6.1 ([22e252c](https://github.com/sava-software/sava-build/commit/22e252cd53c52c99bf4eeb802d203aa0a159c4e9))

## [21.4.2](https://github.com/sava-software/sava-build/compare/21.4.1...21.4.2) (2026-06-22)


### Bug Fixes

* **build:** add trusted artifact regex for Gradle source distribution ([d3f2ad9](https://github.com/sava-software/sava-build/commit/d3f2ad98c107b49df5539c24a275ad521ab5d03f))


### Chores

* **build:** update trusted keys and cleanup verification metadata ([74e37d6](https://github.com/sava-software/sava-build/commit/74e37d6f52ab42293235e7b4fcfae39f48cb4cdf))

## [21.4.1](https://github.com/sava-software/sava-build/compare/21.4.0...21.4.1) (2026-06-22)


### Features

* **workflows:** add build provenance attestation to publish workflows ([4eb1b44](https://github.com/sava-software/sava-build/commit/4eb1b4404901fb014194e8f414295825f24cd875))
* **workflows:** make attest subject path configurable in publish-gh workflow ([ba42494](https://github.com/sava-software/sava-build/commit/ba42494dd755f0a83533a2896705386819652489))


### Build System

* **deps:** bump actions/attest-build-provenance from 2.4.0 to 4.1.0 ([#31](https://github.com/sava-software/sava-build/issues/31)) ([9b8fda6](https://github.com/sava-software/sava-build/commit/9b8fda647d4736f62ee4196e07a527e1f6b778e5))
* **deps:** bump actions/checkout from 6.0.3 to 7.0.0 ([#32](https://github.com/sava-software/sava-build/issues/32)) ([39ce6a5](https://github.com/sava-software/sava-build/commit/39ce6a5e123aed6fb9835c61a2c3e563c53e871b))
* **deps:** bump com.gradle:develocity-gradle-plugin ([#29](https://github.com/sava-software/sava-build/issues/29)) ([6c90fd1](https://github.com/sava-software/sava-build/commit/6c90fd1ad48ed9bee0cdd5d48e55758a8f742e9f))
* **deps:** bump org.gradlex:java-module-dependencies ([#34](https://github.com/sava-software/sava-build/issues/34)) ([8617f60](https://github.com/sava-software/sava-build/commit/8617f60adb6a6712c908c8c6fb053fbaf6594da6))


### Chores

* **build:** update Gradle wrapper to v9.6.0 and verification metadata ([4bd9b45](https://github.com/sava-software/sava-build/commit/4bd9b454615c6763cfdbf662e1851eba80aefae6))
* **build:** update trusted key metadata in verification file ([06487cc](https://github.com/sava-software/sava-build/commit/06487cc1a6eff9545b1d8f6b8dcc355018d83b5e))
* **workflows:** grant artifact-metadata permission and update attest action ([03ac143](https://github.com/sava-software/sava-build/commit/03ac143e6eb2909e08e84969b5d67ed1f965fa54))
* **workflows:** pin attest-build-provenance action version ([a7bdcc4](https://github.com/sava-software/sava-build/commit/a7bdcc420fb82cc1a456f52d6197a908981801ca))
* **workflows:** remove unused comment in attest-build-provenance steps ([ff579ad](https://github.com/sava-software/sava-build/commit/ff579ad8460c4e8e11564d7b9bf7e6a92fcdae14))

## [21.4.0](https://github.com/sava-software/sava-build/compare/21.3.15...21.4.0) (2026-06-18)


### Features

* **build:** add dependency verification metadata and checksum exclusion ([aa0827e](https://github.com/sava-software/sava-build/commit/aa0827e9f8bc1a0940441b86a082cdeedaa5a6d4))
* **workflows:** add publish workflow for GitHub Packages ([455066b](https://github.com/sava-software/sava-build/commit/455066b80cae77d618ecfceed10d5601e0986cb2))
* **workflows:** add secrets for publishing and extend repository list ([9d11eba](https://github.com/sava-software/sava-build/commit/9d11eba2c4bf08bceb077c2ed731ee58ef0f95eb))
* **workflows:** add support for Docker target build stage input ([2f22c7e](https://github.com/sava-software/sava-build/commit/2f22c7e93267c5a127543fed90ae06bc68cba427))


### Bug Fixes

* **workflows:** update Gradle publish task for GitHub Packages ([68ead6d](https://github.com/sava-software/sava-build/commit/68ead6d4e3890719a2467e3b7f5759851322a8ea))


### Build System

* **deps:** bump gradle/actions from 6.1.1 to 6.2.0 ([#28](https://github.com/sava-software/sava-build/issues/28)) ([68b2026](https://github.com/sava-software/sava-build/commit/68b2026c593d07650253168794095646c9771722))


### Chores

* **build:** update verification metadata for Gradle and new plugin ([00a33e2](https://github.com/sava-software/sava-build/commit/00a33e2cecfa5cd218c43927abd941aa06846326))
* **build:** update verification metadata for new trusted keys and artifacts ([0719b24](https://github.com/sava-software/sava-build/commit/0719b24fdcdb7cd42232dc5fe4230b8e10a10a16))
* release 21.4.0 ([e9fb27d](https://github.com/sava-software/sava-build/commit/e9fb27dcf7dc183d0b987e413b01859ddb40d2d0))
* **workflows:** remove CodeQL workflow configuration ([0562d0a](https://github.com/sava-software/sava-build/commit/0562d0a72638912d807e6e8d4b6e3df5f97693d7))
* **workflows:** update PR check to exclude dependabot user ([ae36de5](https://github.com/sava-software/sava-build/commit/ae36de53ad464cc1b394193d3177933a15e43534))


### CI

* **dependabot:** switch update schedule to daily ([b55b9fc](https://github.com/sava-software/sava-build/commit/b55b9fc3eab73d70299fea0288e7413698961eb2))

## [21.3.15](https://github.com/sava-software/sava-build/compare/21.3.14...21.3.15) (2026-06-01)


### Bug Fixes

* **workflows:** update Gradle publish step and refine secrets usage ([909e680](https://github.com/sava-software/sava-build/commit/909e680c96145ff082954d36fe0e999f1fd56b23))

## [21.3.14](https://github.com/sava-software/sava-build/compare/21.3.13...21.3.14) (2026-06-01)


### CI

* **workflows:** revert release-please action version ([757dd79](https://github.com/sava-software/sava-build/commit/757dd79097a93466014f73879d2dbbfec4db60cf))
* **workflows:** update release-please action to latest commit ([a202300](https://github.com/sava-software/sava-build/commit/a2023008138719f25f790a9d61f665a9e9d14056))
* **workflows:** update workflows with refined credentials and repository config ([62ff619](https://github.com/sava-software/sava-build/commit/62ff619312276461f8ff225ca24076d7e28e37ca))

## [21.3.13](https://github.com/sava-software/sava-build/compare/21.3.12...21.3.13) (2026-05-30)


### Refactors

* **dependency-rules:** remove unused mergeJar entry for jsr305 ([ecb392a](https://github.com/sava-software/sava-build/commit/ecb392a11fe6566c0d3ce20d299d85ab73b0f40c))

## [21.3.12](https://github.com/sava-software/sava-build/compare/21.3.11...21.3.12) (2026-05-28)


### CI

* **actions:** add shared GitHub Actions for Docker and GCP setup ([74a30dd](https://github.com/sava-software/sava-build/commit/74a30ddbefdcdc6778eb5944045ab42cb25d473c))
* **workflows:** add Gradle PR check workflow ([c8bba13](https://github.com/sava-software/sava-build/commit/c8bba13ca717e6f8c888130bdfc070506dd8c6e8))
* **workflows:** add permissions block to release-please workflow ([971bba7](https://github.com/sava-software/sava-build/commit/971bba7855835a90880123da9c9ba003a85c1d3e))
* **workflows:** add shared release-please workflow. ([0c181d1](https://github.com/sava-software/sava-build/commit/0c181d1cad62e02fcef7ada5cb5556143d5dc47c))
* **workflows:** optimize concurrency groups and remove redundant comments ([2a5d0d9](https://github.com/sava-software/sava-build/commit/2a5d0d91e4c4a44cb787d63f74240f44a3ef1709))
* **workflows:** re-add shared publish and build workflows for Gradle ([35d34ce](https://github.com/sava-software/sava-build/commit/35d34ce4067f6cac345af7f79b26cf9025528ea3))
* **workflows:** remove redundant version comments in GitHub workflows ([17ba211](https://github.com/sava-software/sava-build/commit/17ba2117ddc141134cce1559c25330f15cc93310))
* **workflows:** update release workflow to use shared configuration ([7368e85](https://github.com/sava-software/sava-build/commit/7368e8510a3737ec8e249efa7a38593a108968f6))

## [21.3.11](https://github.com/sava-software/sava-build/compare/21.3.10...21.3.11) (2026-05-18)


### Build System

* update dependency versions for gradle plugins ([f49db39](https://github.com/sava-software/sava-build/commit/f49db39587155823ae361ed81b8480b2d1120e50))


### Chores

* **build:** configure changelog sections in release-please ([c00baf4](https://github.com/sava-software/sava-build/commit/c00baf40767fb9346828d2dc5c0847d887e8422a))


### CI

* replace workflows and refactor Gradle actions ([158eab2](https://github.com/sava-software/sava-build/commit/158eab218c52b9dde4b818f2a12f3a37a5fa3087))
* **workflows:** add CodeQL analysis workflow ([a11a662](https://github.com/sava-software/sava-build/commit/a11a662e767b88ac2cd68da1fede66ed7fcab872))
* **workflows:** enhance CodeQL workflow with matrix support ([7e763aa](https://github.com/sava-software/sava-build/commit/7e763aa72a33c6d5ec59191efbd13b429ecbee02))
* **workflows:** rename CodeQL workflow to 'CodeQL Advanced' ([8b69747](https://github.com/sava-software/sava-build/commit/8b69747c01ca40c0672e083208d92e37ddf60d38))
* **workflows:** update Gradle assemble task in CodeQL workflow ([158616d](https://github.com/sava-software/sava-build/commit/158616d7248d5284e971c287dcf55fa3666c6064))
