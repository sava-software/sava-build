package software.sava.build.hardening.task

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.api.io.TempDir
import java.nio.channels.FileChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration

class FuzzAttemptRetentionTest {

  @TempDir
  lateinit var tempDir: Path

  private val target: Path by lazy { Files.createDirectories(tempDir.resolve("reports/fuzz/plain")) }

  private val owner = "/project\n:fuzzPlain"

  private val nothingUnremoved = emptyList<Pair<Path, Exception>>()

  private fun sweep(directory: Path = target) = removeEarlierFuzzAttempts(directory, owner)

  private fun ownAttempt(): Path {
    val logs = prepareFuzzAttemptLogs(target.toFile(), owner)
    logs.standardSink.write("${logs.attemptDirectory.name}\n".toByteArray())
    logs.standardSink.close()
    logs.errorSink.close()
    logs.releaseLock()
    return logs.attemptDirectory.toPath()
  }

  private fun copyOf(attempt: Path, name: String): Path {
    val copy = Files.createDirectories(target.resolve(name))
    Files.list(attempt).use { entries -> entries.forEach { Files.copy(it, copy.resolve(it.fileName)) } }
    return copy
  }

  private fun outside(): Path {
    val directory = Files.createDirectories(tempDir.resolve("outside"))
    Files.writeString(directory.resolve("jazzer.stdout.log"), "outside\n")
    Files.writeString(directory.resolve(FUZZ_ATTEMPT_LOCK), "")
    Files.writeString(directory.resolve(FUZZ_ATTEMPT_OWNER), "$owner\nattempt-x")
    return directory
  }

  @Test
  fun `a log directory that cannot be listed is reported, not thrown`() {
    val notADirectory = Files.writeString(tempDir.resolve("plain"), "")

    assertEquals(listOf(notADirectory), sweep(notADirectory).map { it.first })
  }

  @Test
  fun `a regular file named like an attempt is left alone`() {
    val file = Files.writeString(target.resolve("attempt-x"), "not an attempt\n")

    assertEquals(nothingUnremoved, sweep())

    assertEquals("not an attempt\n", Files.readString(file))
  }

  @Test
  fun `a link named like an attempt is not followed`() {
    val outside = outside()
    val link = Files.createSymbolicLink(target.resolve("attempt-x"), outside)

    assertEquals(nothingUnremoved, sweep())

    assertTrue(Files.isSymbolicLink(link))
    assertEquals("outside\n", Files.readString(outside.resolve("jazzer.stdout.log")))
    assertTrue(Files.exists(outside.resolve(FUZZ_ATTEMPT_LOCK)))
  }

  @Test
  fun `a sweep leaves a run's attempt in place until that run releases it`() {
    val logs = prepareFuzzAttemptLogs(target.toFile(), owner)
    val attempt = logs.attemptDirectory.toPath()

    assertEquals(nothingUnremoved, sweep())
    assertTrue(Files.isDirectory(attempt), "a sweep removed the attempt of a run that had not released it")

    logs.standardSink.close()
    logs.errorSink.close()
    logs.releaseLock()
    assertEquals(nothingUnremoved, sweep())
    assertFalse(Files.exists(attempt, LinkOption.NOFOLLOW_LINKS))
  }

  @Test
  fun `an attempt whose lock is held is left`() {
    val attempt = ownAttempt()

    val unremoved = FileChannel.open(attempt.resolve(FUZZ_ATTEMPT_LOCK), StandardOpenOption.WRITE).use { channel ->
      channel.lock().use { sweep() }
    }

    assertEquals(nothingUnremoved, unremoved)
    assertTrue(Files.isRegularFile(attempt.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `a run's attempt records its owner and its path, and only that owner's later sweep removes it`() {
    val attempt = ownAttempt()
    val other = Files.createDirectories(target.resolve("other"))

    assertEquals("$owner\n$attempt", Files.readString(attempt.resolve(FUZZ_ATTEMPT_OWNER)))
    assertEquals(
      setOf("jazzer.stdout.log", "jazzer.stderr.log", FUZZ_ATTEMPT_LOCK, FUZZ_ATTEMPT_OWNER),
      Files.list(attempt).use { entries -> entries.map { it.fileName.toString() }.toList().toSet() },
    )
    assertEquals(nothingUnremoved, removeEarlierFuzzAttempts(target, "/other\n:fuzzPlain"))
    assertTrue(Files.isDirectory(attempt))
    assertEquals(nothingUnremoved, sweep())
    assertFalse(Files.exists(attempt, LinkOption.NOFOLLOW_LINKS))
    assertTrue(Files.isDirectory(other))
  }

  @Test
  fun `an attempt without an owner record is left`() {
    val legacy = Files.createDirectories(target.resolve("attempt-legacy"))
    Files.writeString(legacy.resolve("jazzer.stdout.log"), "legacy\n")
    Files.writeString(legacy.resolve("jazzer.stderr.log"), "legacy\n")

    assertEquals(nothingUnremoved, sweep())

    assertEquals("legacy\n", Files.readString(legacy.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `a copy of an own attempt under another attempt name is left`() {
    val attempt = ownAttempt()
    val copy = copyOf(attempt, "attempt-copy")

    assertEquals(nothingUnremoved, sweep())

    assertFalse(Files.exists(attempt, LinkOption.NOFOLLOW_LINKS))
    assertEquals("${attempt.fileName}\n", Files.readString(copy.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `an owner record that is not a regular file or is longer than the expected record matches no owner`() {
    val directoryRecord = ownAttempt()
    Files.delete(directoryRecord.resolve(FUZZ_ATTEMPT_OWNER))
    Files.createDirectories(directoryRecord.resolve(FUZZ_ATTEMPT_OWNER))
    val linkedRecord = ownAttempt()
    val recordElsewhere = Files.move(linkedRecord.resolve(FUZZ_ATTEMPT_OWNER), tempDir.resolve("owner-elsewhere"))
    Files.createSymbolicLink(linkedRecord.resolve(FUZZ_ATTEMPT_OWNER), recordElsewhere)
    val longRecord = ownAttempt()
    Files.writeString(longRecord.resolve(FUZZ_ATTEMPT_OWNER), "\n", StandardOpenOption.APPEND)

    assertEquals(nothingUnremoved, sweep())

    listOf(directoryRecord, linkedRecord, longRecord).forEach { kept ->
      assertTrue(Files.isRegularFile(kept.resolve("jazzer.stdout.log")), kept.toString())
    }
  }

  @Test
  fun `an own attempt loses the files the task wrote and keeps what else it holds`() {
    val notes = ownAttempt()
    Files.writeString(notes.resolve("notes.txt"), "mine\n")
    val nested = ownAttempt()
    Files.createDirectories(nested.resolve("inner"))
    val linked = ownAttempt()
    val outside = outside()
    Files.createSymbolicLink(linked.resolve("escape"), outside)

    assertEquals(nothingUnremoved, sweep())

    assertEquals(listOf("notes.txt"), Files.list(notes).use { entries -> entries.map { it.fileName.toString() }.toList() })
    assertEquals("mine\n", Files.readString(notes.resolve("notes.txt")))
    assertEquals(listOf("inner"), Files.list(nested).use { entries -> entries.map { it.fileName.toString() }.toList() })
    assertEquals(listOf("escape"), Files.list(linked).use { entries -> entries.map { it.fileName.toString() }.toList() })
    assertTrue(Files.isSymbolicLink(linked.resolve("escape")))
    assertEquals("outside\n", Files.readString(outside.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `a log the plugin's name stands for but that is not a regular file stays`() {
    val attempt = ownAttempt()
    val outside = outside()
    Files.delete(attempt.resolve("jazzer.stderr.log"))
    Files.createSymbolicLink(attempt.resolve("jazzer.stderr.log"), outside.resolve("jazzer.stdout.log"))

    assertEquals(nothingUnremoved, sweep())

    assertTrue(Files.isSymbolicLink(attempt.resolve("jazzer.stderr.log")))
    assertEquals("outside\n", Files.readString(outside.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `a copy of an own attempt in another log directory is left by a sweep there`() {
    val attempt = ownAttempt()
    val elsewhere = Files.createDirectories(tempDir.resolve("reports/fuzz/elsewhere"))
    val copy = Files.createDirectories(elsewhere.resolve(attempt.fileName))
    Files.list(attempt).use { entries -> entries.forEach { Files.copy(it, copy.resolve(it.fileName)) } }

    assertEquals(nothingUnremoved, sweep(elsewhere))

    assertTrue(Files.isRegularFile(copy.resolve("jazzer.stdout.log")))
    assertTrue(Files.isRegularFile(copy.resolve(FUZZ_ATTEMPT_OWNER)))
  }

  @Test
  fun `an own attempt whose lock entry is a directory or a link is left`() {
    val directoryLock = ownAttempt()
    Files.delete(directoryLock.resolve(FUZZ_ATTEMPT_LOCK))
    Files.createDirectories(directoryLock.resolve(FUZZ_ATTEMPT_LOCK))
    val linkedLock = ownAttempt()
    val lockElsewhere = Files.writeString(tempDir.resolve("lock-elsewhere"), "elsewhere\n")
    Files.delete(linkedLock.resolve(FUZZ_ATTEMPT_LOCK))
    Files.createSymbolicLink(linkedLock.resolve(FUZZ_ATTEMPT_LOCK), lockElsewhere)

    assertEquals(nothingUnremoved, sweep())

    assertTrue(Files.isDirectory(directoryLock.resolve(FUZZ_ATTEMPT_LOCK), LinkOption.NOFOLLOW_LINKS))
    assertTrue(Files.isSymbolicLink(linkedLock.resolve(FUZZ_ATTEMPT_LOCK)))
    assertEquals("elsewhere\n", Files.readString(lockElsewhere))
    listOf(directoryLock, linkedLock).forEach { kept ->
      assertTrue(Files.isRegularFile(kept.resolve("jazzer.stdout.log")), kept.toString())
    }
  }

  @Test
  fun `an own attempt whose lock entry is a FIFO is left without blocking the sweep`() {
    assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "no POSIX filesystem here")
    val fifoLock = ownAttempt()
    val lock = fifoLock.resolve(FUZZ_ATTEMPT_LOCK)
    Files.delete(lock)
    val mkfifo = ProcessBuilder("mkfifo", lock.toString()).inheritIO().start()
    assumeTrue(mkfifo.waitFor() == 0, "mkfifo did not make a FIFO")

    val unremoved = assertTimeoutPreemptively(Duration.ofSeconds(30), ThrowingSupplier { sweep() })

    assertEquals(nothingUnremoved, unremoved)
    assertTrue(Files.exists(lock, LinkOption.NOFOLLOW_LINKS))
    assertTrue(Files.isRegularFile(fifoLock.resolve("jazzer.stdout.log")))
  }

  @Test
  fun `an own attempt without its lock file is left`() {
    val attempt = ownAttempt()
    Files.delete(attempt.resolve(FUZZ_ATTEMPT_LOCK))

    assertEquals(nothingUnremoved, sweep())

    assertTrue(Files.isDirectory(attempt))
  }
}
