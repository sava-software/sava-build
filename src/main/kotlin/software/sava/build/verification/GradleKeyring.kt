package software.sava.build.verification

import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * What a keyring file gives a build: the [fingerprints] of the keys read from it, primary and
 * subkey, of which [read] are primary keys, or the [failure] that keeps the file from being read.
 */
internal class KeyringKeys(val read: Int, val fingerprints: Set<String>, val failure: String?)

/**
 * A keyring as the running Gradle reads it. Gradle matches an ignored key's fingerprint only
 * through the keys its own reader takes from the file, and what that reader makes of text around
 * the blocks, or of a block out of shape, is not what a second reader makes of it: two readers
 * written here each called unreadable a keyring Gradle read, and that fails the check of every
 * repository that ignores a key. So Gradle is asked, and nothing here imitates it.
 *
 * The method is internal to Gradle, which may move it, and its result is of BouncyCastle types
 * that the Gradle API jar this plugin compiles against carries under another package than a
 * running build does, so code that named those types would compile, pass this repository's unit
 * tests and fail to link in a consumer's build. Everything is therefore reached by name, and a
 * Gradle on which that no longer works gives no answer, which is not a finding about the file:
 * the guard then says that it could not look, and reads the file through nothing else, since
 * this plugin's own reader of key blocks ([OpenPgpKeys.parse]) misses keys Gradle reads in a
 * file whose armor is out of shape.
 */
internal object GradleKeyring {

  /** The class Gradle's signature verification loads a keyring file through. */
  const val READER = "org.gradle.security.internal.SecuritySupport"

  /** Null when [reader] cannot be asked; a [KeyringKeys.failure] only for what the file itself causes, on which a build stops too. */
  fun read(keyring: File, reader: String = READER): KeyringKeys? {
    val rings = try {
      Class.forName(reader).getMethod("loadKeyRingFile", File::class.java).call(null, keyring)
    } catch (e: InvocationTargetException) {
      return (e.cause as? IOException)?.let { KeyringKeys(0, emptySet(), "${it.javaClass.simpleName}: ${it.message}") }
    } catch (e: ReflectiveOperationException) {
      return null
    } catch (e: RuntimeException) {
      return null
    } catch (e: LinkageError) {
      return null
    }
    return try {
      val fingerprints = (rings as Iterable<*>).map { ring ->
        val keys = ring!!.javaClass.getMethod("getPublicKeys").call(ring) as Iterator<*>
        keys.asSequence().map { key ->
          (key!!.javaClass.getMethod("getFingerprint").call(key) as ByteArray).joinToString("") { "%02X".format(it) }
        }.toList()
      }
      KeyringKeys(fingerprints.size, fingerprints.flatten().toSet(), null)
    } catch (e: ReflectiveOperationException) {
      null
    } catch (e: RuntimeException) {
      null
    } catch (e: LinkageError) {
      null
    }
  }

  /**
   * [Method.invoke], except that an [Error] the method ended in is thrown as it is. Wrapped as the
   * reflection hands it over, it would pass for a Gradle that cannot be asked, and a check that ran
   * out of memory, or whose reader was found, ran and failed an assertion, would end in a warning
   * that names the wrong cause. A linkage error thrown from here meets the same clauses of [read]
   * as one met while the class or the method is looked up: that is a Gradle that cannot be asked.
   */
  private fun Method.call(target: Any?, vararg arguments: Any?): Any? = try {
    invoke(target, *arguments)
  } catch (e: InvocationTargetException) {
    throw e.cause as? Error ?: e
  }
}
