package software.sava.build.verification

/**
 * Signing keys that must not vouch in any repository's policy. Each is one a policy of the fleet
 * has listed as such, today or in its history: it signed old releases and has since expired, been
 * revoked or superseded, or it is a DSA-1024 key, or it was a release manager's for one old
 * release. Gradle sees neither a revocation nor an expiry,
 * and a signature's date is written by its signer, so whoever holds such a key can sign other
 * bytes at any coordinates a rule covers: an exact version does not bind the bytes. The guard
 * therefore refuses every rule that trusts one of these keys, and a file one of them signed is
 * admitted by its SHA-256 alone ([VerificationPolicyRules]; README, Verifying sava artifacts).
 *
 * The list lives here, not in each repository, because a repository's own list is what a
 * regeneration or a hand edit gets wrong: a line dropped or relabelled there would leave the key
 * trusted with `check` green. It only grows, since a key never stops being one of these. A
 * repository that meets such a key before this list names it marks its own list line
 * ([VerificationPolicyRules.MUST_NOT_VOUCH]).
 */
internal object MustNotVouchKeys {

  /** The fingerprint of the signing key, a subkey's where a subkey signed, to why it must not vouch. */
  val reasons: Map<String, String> = mapOf(
    "0785B3EFF60B1B1BEA94E0BB7C25280EAE63EBE5" to "DSA-1024 key",
    "0CDE80149711EB46DFF17AE421A24B3F8B0F594A" to "expired key",
    "0F07D1201BDDAB67CFB84EB479752DB6C966F0B8" to "DSA-1024 key",
    "12D16069219C90212A974D119AE296FD02E9F65B" to "release-manager key of an old release",
    "1BD97A6A154E7810EE0BC832E2F38302C8075E3D" to "Gradle Inc. publishing key, revoked 2026-08-08 as superseded (gradle.org/keys)",
    "2E3A1AFFE42B5F53AF19F780BCF4173966770193" to "expired key",
    "41A1A08C62FCA78B79D3081164A16FAAEC16A4BE" to "release-manager key of an old release",
    "44FBDBBC1A00FE414F1C1873586654072EAD6677" to "DSA-1024 key",
    "517B94F8D0A46317A28D8AB30DA8A5EC02D11EAD" to "DSA-1024 key",
    "694621A7227D8D5289699830ABE9F3126BB741C1" to "release-manager key of an old release",
    "808D78B17A5A2D7C3668E31FBFFC9B54721244AD" to "expired key",
    "C8D37E9675158FF5B29B6D6452FC3551DA8DC57E" to "Oracle Maven Release Key 3, expired 2026-10-01",
    "D6F1BC78607808EC8E9F69437A8860944FAD5F62" to "release-manager key of an old release",
    "F254B35617DC255D9344BCFA873A8E86B4372146" to "DSA-1024 key",
  )
}
