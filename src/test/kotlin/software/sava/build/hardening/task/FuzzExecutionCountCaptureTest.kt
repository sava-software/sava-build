package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

class FuzzExecutionCountCaptureTest {

  @Test
  fun `retained log hashes and counts streamed bytes and advises once`() {
    val retained = ByteArrayOutputStream()
    val advisories = mutableListOf<Pair<String, Long>>()
    val evidence = FuzzLogEvidenceOutputStream(
      path = "/raw/jazzer.stdout.log",
      sink = retained,
      largeLogThresholdBytes = 5,
      onLargeLog = { path, bytes -> advisories += path to bytes },
    )

    evidence.write("abc".toByteArray())
    assertThrows(IllegalStateException::class.java, evidence::capturedLog)
    evidence.write("def".toByteArray())
    evidence.write('g'.code)
    evidence.close()

    val captured = evidence.capturedLog()
    val expected = "abcdefg".toByteArray()
    assertEquals("/raw/jazzer.stdout.log", captured.path)
    assertEquals(expected.size.toLong(), captured.bytes)
    assertEquals(MessageDigest.getInstance("SHA-256").digest(expected).toHex(), captured.sha256)
    assertEquals(expected.toList(), retained.toByteArray().toList())
    assertEquals(listOf("/raw/jazzer.stdout.log" to 6L), advisories)
  }

  @Test
  fun `retained log refuses evidence after partial write flush or close failure`() {
    class PartialWriteOutput : OutputStream() {
      val retained = ByteArrayOutputStream()

      override fun write(value: Int) = error("single-byte writes are not used by this test")

      override fun write(bytes: ByteArray, offset: Int, length: Int) {
        retained.write(bytes, offset, 2)
        throw IOException("partial write failed")
      }
    }
    class FlushAndCloseFailingOutput : ByteArrayOutputStream() {
      override fun flush() = throw IOException("flush failed")
      override fun close() = throw IOException("close failed")
    }

    val partialSink = PartialWriteOutput()
    val partial = FuzzLogEvidenceOutputStream("/raw/partial.log", partialSink)
    assertThrows(IOException::class.java) { partial.write("abc".toByteArray()) }
    assertThrows(IOException::class.java, partial::close)
    assertEquals("ab", partialSink.retained.toString(Charsets.UTF_8))
    assertThrows(IllegalStateException::class.java, partial::capturedLog)

    val flushAndClose = FuzzLogEvidenceOutputStream(
      "/raw/flush-close.log", FlushAndCloseFailingOutput())
    flushAndClose.write("abc".toByteArray())
    assertEquals("flush failed", assertThrows(IOException::class.java, flushAndClose::flush).message)
    val close = assertThrows(IOException::class.java, flushAndClose::close)
    assertEquals("flush failed", close.message)
    assertEquals(listOf("close failed"), close.suppressed.map { it.message })
    assertThrows(IllegalStateException::class.java, flushAndClose::capturedLog)
  }

  @Test
  fun `background pipe close defers retained close until task thread finalization`() {
    class CloseTrackingOutput : ByteArrayOutputStream() {
      var closeAttempted = false

      override fun close() {
        closeAttempted = true
        super.close()
      }
    }

    val retained = CloseTrackingOutput()
    val capture = FuzzExecutionCountCapture(
      ByteArrayOutputStream(), ByteArrayOutputStream(), retained, ByteArrayOutputStream())

    capture.standardOutput.write("Done 1 runs in 1 second(s)\n".toByteArray())
    capture.standardOutput.close()
    assertFalse(retained.closeAttempted)
    capture.close()

    assertTrue(retained.closeAttempted)
    assertEquals(1L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `parser and caller delegate failures refuse completion after retained streams close`() {
    class FailingDelegate : OutputStream() {
      override fun write(value: Int) = throw IOException("delegate write failed")
    }

    val parserRetained = ByteArrayOutputStream()
    val parserFailure = FuzzExecutionCountCapture(
      ByteArrayOutputStream(),
      ByteArrayOutputStream(),
      parserRetained,
      ByteArrayOutputStream(),
      forwardAll = false,
      conciseProgress = { throw IllegalStateException("progress parser failed") },
    )
    parserFailure.standardOutput.write("#1 INITED cov: 3 ft: 4\n".toByteArray())
    assertEquals(
      "progress parser failed",
      assertThrows(IllegalStateException::class.java, parserFailure::close).message,
    )
    assertTrue(parserRetained.toString(Charsets.UTF_8).contains("INITED"))

    val delegateFailure = FuzzExecutionCountCapture(
      FailingDelegate(), ByteArrayOutputStream(), ByteArrayOutputStream(), ByteArrayOutputStream())
    delegateFailure.standardOutput.write("Done 2 runs in 1 second(s)\n".toByteArray())
    assertEquals(
      "delegate write failed",
      assertThrows(IOException::class.java, delegateFailure::close).message,
    )
  }

  @Test
  fun `standalone capture retains and forwards both streams byte exactly`() {
    val standard = ByteArrayOutputStream()
    val error = ByteArrayOutputStream()
    val retainedStandard = ByteArrayOutputStream()
    val retainedError = ByteArrayOutputStream()
    val capture = FuzzExecutionCountCapture(
      standard,
      error,
      retainedStandard,
      retainedError,
    )

    capture.standardOutput.write("ordinary stdout\n".toByteArray())
    capture.errorOutput.write("native prelude\nDone 12".toByteArray())
    capture.errorOutput.write("345 runs in 7 second(s)\n".toByteArray())
    capture.close()

    assertEquals("ordinary stdout\n", standard.toString(Charsets.UTF_8))
    assertEquals(
      "native prelude\nDone 12345 runs in 7 second(s)\n",
      error.toString(Charsets.UTF_8),
    )
    assertEquals(standard.toByteArray().toList(), retainedStandard.toByteArray().toList())
    assertEquals(error.toByteArray().toList(), retainedError.toByteArray().toList())
    assertEquals(12345L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `concise capture retains raw streams and emits only native lifecycle progress`() {
    val standard = ByteArrayOutputStream()
    val error = ByteArrayOutputStream()
    val retainedStandard = ByteArrayOutputStream()
    val retainedError = ByteArrayOutputStream()
    val progress = mutableListOf<String>()
    val capture = FuzzExecutionCountCapture(
      standard,
      error,
      retainedStandard,
      retainedError,
      forwardAll = false,
      conciseProgress = progress::add,
    )
    val standardRaw = buildString {
      append("ordinary stdout\n")
      append("#1\tINITED cov: 3 ft: 4\n")
      append("#2\tNEW cov: 4 ft: 5\n")
    }
    val errorRaw = buildString {
      append("#4\tpulse  cov: 4 ft: 5\r\n")
      append("#8\tREDUCE cov: 4 ft: 5\n")
      append("#16\tDONE cov: 4 ft: 5\n")
      append("Done 16 runs in 7 second(s)\n")
      append("unterminated diagnostic tail")
    }

    capture.standardOutput.write(standardRaw.toByteArray())
    capture.errorOutput.write(errorRaw.take(11).toByteArray())
    capture.errorOutput.write(errorRaw.drop(11).toByteArray())
    capture.close()

    assertEquals("", standard.toString(Charsets.UTF_8))
    assertEquals("", error.toString(Charsets.UTF_8))
    assertEquals(standardRaw.toByteArray().toList(), retainedStandard.toByteArray().toList())
    assertEquals(errorRaw.toByteArray().toList(), retainedError.toByteArray().toList())
    assertEquals(
      listOf(
        "#1\tINITED cov: 3 ft: 4",
        "#4\tpulse  cov: 4 ft: 5",
        "#16\tDONE cov: 4 ft: 5",
      ),
      progress,
    )
    assertEquals(16L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `missing ambiguous and non-positive terminal counts are refused`() {
    fun failure(vararg lines: String): String {
      val capture = FuzzExecutionCountCapture(ByteArrayOutputStream(), ByteArrayOutputStream())
      lines.forEach { capture.errorOutput.write(it.toByteArray()) }
      capture.close()
      return assertThrows(GradleException::class.java) {
        capture.requireUniquePositive("codec")
      }.message.orEmpty()
    }

    assertTrue(failure("no summary\n").contains("emitted no terminal"))
    assertTrue(
      failure(
        "Done 10 runs in 1 second(s)\n",
        "Done 11 runs in 1 second(s)\n",
      ).contains("ambiguous"),
    )
    assertTrue(failure("Done 0 runs in 1 second(s)\n").contains("must be positive"))
    assertTrue(
      failure("Done 9007199254740992 runs in 1 second(s)\n")
        .contains("exact-integer boundary"),
    )
    assertTrue(
      failure("Done 999999999999999999999999 runs in 1 second(s)\n")
        .contains("exceeds a signed 64-bit integer"),
    )
  }

  @Test
  fun `closing capture attempts both retained streams and preserves failures`() {
    class FailingCloseOutput(private val label: String) : ByteArrayOutputStream() {
      var closeAttempted = false

      override fun close() {
        closeAttempted = true
        throw IOException("$label close failed")
      }
    }

    val retainedStandard = FailingCloseOutput("stdout")
    val retainedError = FailingCloseOutput("stderr")
    val capture = FuzzExecutionCountCapture(
      ByteArrayOutputStream(),
      ByteArrayOutputStream(),
      retainedStandard,
      retainedError,
      forwardAll = false,
    )
    capture.standardOutput.write("partial stdout".toByteArray())
    capture.errorOutput.write("partial stderr".toByteArray())

    val failure = assertThrows(IOException::class.java, capture::close)

    assertTrue(retainedStandard.closeAttempted)
    assertTrue(retainedError.closeAttempted)
    assertEquals("stdout close failed", failure.message)
    assertEquals(listOf("stderr close failed"), failure.suppressed.map { it.message })
    assertEquals("partial stdout", retainedStandard.toString(Charsets.UTF_8))
    assertEquals("partial stderr", retainedError.toString(Charsets.UTF_8))
  }

  @Test
  fun `retained write failure is remembered while the child stream keeps draining`() {
    class FailingWriteOutput : OutputStream() {
      var writes = 0
      var closeAttempted = false

      override fun write(value: Int) {
        writes++
        throw IOException("retained write failed")
      }

      override fun write(bytes: ByteArray, offset: Int, length: Int) {
        writes++
        throw IOException("retained write failed")
      }

      override fun close() {
        closeAttempted = true
      }
    }

    val forwarded = ByteArrayOutputStream()
    val retained = FailingWriteOutput()
    val capture = FuzzExecutionCountCapture(
      standardDelegate = forwarded,
      errorDelegate = ByteArrayOutputStream(),
      retainedStandardOutput = retained,
      retainedErrorOutput = ByteArrayOutputStream(),
    )

    capture.standardOutput.write("first chunk\n".toByteArray())
    capture.standardOutput.write("Done 37 runs in 2 second(s)\n".toByteArray())
    capture.standardOutput.flush()

    val failure = assertThrows(IOException::class.java, capture::close)
    assertEquals("retained write failed", failure.message)
    assertEquals(1, retained.writes, "a broken sink must not be retried on the pipe thread")
    assertTrue(retained.closeAttempted)
    assertEquals(
      "first chunk\nDone 37 runs in 2 second(s)\n",
      forwarded.toString(Charsets.UTF_8),
    )
    assertEquals(37L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `per-stream forwarding is independent and caller delegates remain open`() {
    class CloseTrackingOutput : ByteArrayOutputStream() {
      var closeAttempted = false

      override fun close() {
        closeAttempted = true
        super.close()
      }
    }

    val standard = CloseTrackingOutput()
    val error = ByteArrayOutputStream()
    val retainedStandard = ByteArrayOutputStream()
    val retainedError = ByteArrayOutputStream()
    val capture = FuzzExecutionCountCapture(
      standardDelegate = standard,
      errorDelegate = error,
      retainedStandardOutput = retainedStandard,
      retainedErrorOutput = retainedError,
      forwardAll = false,
      forwardStandard = true,
      forwardError = false,
    )

    capture.standardOutput.write("configured stdout\n".toByteArray())
    capture.errorOutput.write("quiet stderr\nDone 9 runs in 1 second(s)\n".toByteArray())
    capture.close()

    assertEquals("configured stdout\n", standard.toString(Charsets.UTF_8))
    assertFalse(standard.closeAttempted, "the capture must not take ownership of caller output")
    assertEquals("", error.toString(Charsets.UTF_8))
    assertFalse(retainedStandard.toString(Charsets.UTF_8).isEmpty())
    assertTrue(retainedError.toString(Charsets.UTF_8).contains("quiet stderr"))
    assertEquals(9L, capture.requireUniquePositive("codec"))
  }

  private fun lossMessage(
    vararg writes: String,
    toStandard: Boolean = false,
    forwardAll: Boolean = true,
    maxLostClassNames: Int = 1000,
  ): String? {
    val capture = FuzzExecutionCountCapture(
      ByteArrayOutputStream(),
      ByteArrayOutputStream(),
      forwardAll = forwardAll,
      maxLostClassNames = maxLostClassNames,
    )
    val output = if (toStandard) capture.standardOutput else capture.errorOutput
    writes.forEach { output.write(it.toByteArray()) }
    capture.close()
    return capture.instrumentationLossFailure("fuzz 'codec'")?.message
  }

  @Test
  fun `a Jazzer class-file version loss names the class, its version and what sets that version`() {
    // Jazzer 0.30.0 on a JDK 27, verbatim.
    val excerpt = "WARN: Failed to instrument java/util/regex/Pattern\$BnM::\n" +
      "java.lang.IllegalArgumentException: Unsupported class file major version 71\n" +
      "\tat com.code_intelligence.jazzer.third_party.org.objectweb.asm.ClassReader.<init>(ClassReader.java:200)\n"

    val message = lossMessage(excerpt)

    assertEquals(
      "fuzz 'codec': Jazzer could not instrument 1 class(es) (java.util.regex.Pattern\$BnM), " +
        "so this run fuzzed them blind; Jazzer reported class-file major version(s) 71 (Java 27), " +
        "newer than it reads. Classes on the fuzz class path get their class-file version from their " +
        "compilation (hardening.bytecodeRelease for this project's), and the JDK's own classes from " +
        "the JVM, which is a JDK of hardening.bytecodeRelease when that release is 23 or later and " +
        "below the toolchain's language version, unless the fuzz task sets its own JVM or the build " +
        "reads or locks its launcher during configuration.",
      message,
    )
  }

  @Test
  fun `a healthy Jazzer run reports no loss and keeps its execution count`() {
    // Jazzer 0.30.0 on a JDK 25, excerpt.
    val healthy = listOf(
      "Java HotSpot(TM) 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended",
      "INFO: Loaded 716 hooks from com.code_intelligence.jazzer.runtime.TraceCmpHooks",
      "INFO: Loaded 8 hooks from com.code_intelligence.jazzer.sanitizers.RegexInjection",
      "INFO: Loaded 20 hooks from com.code_intelligence.jazzer.sanitizers.XmlParserSsrfGuidance",
      "INFO: Instrumented demo.fuzz.ParserFuzz (took 10 ms, size +29%)",
      "INFO: found LLVMFuzzerCustomMutator (0x10521cc20). Disabling -len_control by default.",
      "INFO: Instrumented demo.fuzz.Parser (took 2 ms, size +73%)",
      "#2\tINITED cov: 2 ft: 2 corp: 1/1b exec/s: 0 rss: 917Mb",
      "#200000\tDONE   cov: 17 ft: 38 corp: 26/1354b lim: 1900 exec/s: 0 rss: 917Mb",
      "###### Recommended dictionary. ######",
      "\"\\215\\377\\377\\377\" # Uses: 18335",
      "###### End of recommended dictionary. ######",
      "Done 200000 runs in 0 second(s)",
    ).joinToString("\n", postfix = "\n")
    val capture = FuzzExecutionCountCapture(ByteArrayOutputStream(), ByteArrayOutputStream())
    capture.errorOutput.write(healthy.toByteArray())
    capture.close()

    assertEquals(null, capture.instrumentationLossFailure("fuzz 'codec'"))
    assertEquals(200000L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `a loss line split across writes is still seen`() {
    val line = "WARN: Failed to instrument java/util/regex/Pattern\$BnM::\n"

    val split = lossMessage("WARN: ", line.removePrefix("WARN: "))
    val byteAtATime = lossMessage(*line.map(Char::toString).toTypedArray())

    assertTrue(split.orEmpty().contains("(java.util.regex.Pattern\$BnM)"), split)
    assertTrue(byteAtATime.orEmpty().contains("(java.util.regex.Pattern\$BnM)"), byteAtATime)
  }

  @Test
  fun `losses without a class-file version are refused without naming a release`() {
    listOf(
      "WARN: Failed to instrument java.lang.Foo in unmodifiable module java.base, skipping\n" to
        "java.lang.Foo",
      "WARN: Error retransforming class java.lang.ProcessBuilder:\n" to "java.lang.ProcessBuilder",
      "WARN: Failed to load bytecode of class com.example.X\n" to "com.example.X",
    ).forEach { (line, name) ->
      val message = lossMessage(line).orEmpty()
      assertTrue(message.contains("could not instrument 1 class(es) ($name)"), message)
      assertTrue(message.contains("Jazzer printed no class-file version for them"), message)
      assertFalse(message.contains("bytecodeRelease below"), message)
    }
  }

  @Test
  fun `a class lost by both merge processes counts once and a later Done line does not mask it`() {
    val loss = "WARN: Failed to instrument java/util/regex/Pattern\$BnM::\n" +
      "java.lang.IllegalArgumentException: Unsupported class file major version 71\n"
    val capture = FuzzExecutionCountCapture(ByteArrayOutputStream(), ByteArrayOutputStream())
    capture.errorOutput.write((loss + loss + "Done 303 runs in 1 second(s)\n").toByteArray())
    capture.close()

    val message = capture.instrumentationLossFailure("fuzz 'codec'")?.message.orEmpty()
    assertTrue(message.contains("could not instrument 1 class(es) (java.util.regex.Pattern\$BnM)"), message)
    assertEquals(303L, capture.requireUniquePositive("codec"))
  }

  @Test
  fun `a loss on standard output in a concise capture is still seen`() {
    val message = lossMessage(
      "WARN: Failed to instrument java/lang/ProcessBuilder::\n",
      toStandard = true,
      forwardAll = false,
    )

    assertTrue(message.orEmpty().contains("(java.lang.ProcessBuilder)"), message)
  }

  @Test
  fun `the lost class names stay bounded and the message says so`() {
    val lines = (1..5).map { "WARN: Failed to instrument a/C$it::\n" }.toTypedArray()

    val capped = lossMessage(*lines, maxLostClassNames = 3).orEmpty()
    val listed = lossMessage(*lines, maxLostClassNames = 1000).orEmpty()

    assertTrue(capped.contains("could not instrument more than 3 class(es) (a.C1, a.C2, a.C3, and more)"), capped)
    assertTrue(listed.contains("could not instrument 5 class(es) (a.C1, a.C2, a.C3, a.C4, a.C5)"), listed)
    val more = lossMessage(*(1..7).map { "WARN: Failed to instrument a/C$it::\n" }.toTypedArray()).orEmpty()
    assertTrue(more.contains("(a.C1, a.C2, a.C3, a.C4, a.C5, and 2 more)"), more)
  }

  // Jazzer 0.30.0 on a JDK 27, three lines verbatim from its stderr.
  private val jazzerLossExcerpt = (
    "WARN: Failed to instrument java/util/regex/Pattern\$BnM::\n" +
      "java.lang.IllegalArgumentException: Unsupported class file major version 71\n" +
      "\tat com.code_intelligence.jazzer.third_party.org.objectweb.asm.ClassReader.<init>(ClassReader.java:200)\n"
    ).toByteArray()

  private val jazzerLossMessage =
    "fuzz 'codec': Jazzer could not instrument 1 class(es) (java.util.regex.Pattern\$BnM), " +
      "so this run fuzzed them blind; Jazzer reported class-file major version(s) 71 (Java 27), " +
      "newer than it reads. Classes on the fuzz class path get their class-file version from their " +
      "compilation (hardening.bytecodeRelease for this project's), and the JDK's own classes from " +
      "the JVM, which is a JDK of hardening.bytecodeRelease when that release is 23 or later and " +
      "below the toolchain's language version, unless the fuzz task sets its own JVM or the build " +
      "reads or locks its launcher during configuration."

  private fun unterminatedThenLoss(prefixBytes: Int): ByteArray =
    ByteArray(prefixBytes) { 'h'.code.toByte() } + jazzerLossExcerpt

  /** Writes [bytes] in the pieces [cuts] (ascending offsets) make of it. */
  private fun lossMessageOf(
    bytes: ByteArray,
    cuts: List<Int> = listOf(),
    toStandard: Boolean = false,
    forwardAll: Boolean = true,
  ): String? {
    val capture = FuzzExecutionCountCapture(
      OutputStream.nullOutputStream(),
      OutputStream.nullOutputStream(),
      forwardAll = forwardAll,
    )
    val output = if (toStandard) capture.standardOutput else capture.errorOutput
    var start = 0
    (cuts + bytes.size).forEach { end ->
      output.write(bytes, start, end - start)
      start = end
    }
    capture.close()
    return capture.instrumentationLossFailure("fuzz 'codec'")?.message
  }

  @Test
  fun `a loss behind unterminated output of any length is seen, whole and split at every offset`() {
    listOf(4095, 4096, 4097).forEach { prefix ->
      val bytes = unterminatedThenLoss(prefix)
      listOf(true, false).forEach { toStandard ->
        listOf(true, false).forEach { forwardAll ->
          assertEquals(
            jazzerLossMessage,
            lossMessageOf(bytes, toStandard = toStandard, forwardAll = forwardAll),
            "prefix $prefix, standard output $toStandard, forwarded $forwardAll",
          )
        }
      }
      (1 until bytes.size).forEach { cut ->
        assertEquals(jazzerLossMessage, lossMessageOf(bytes, listOf(cut)), "prefix $prefix, cut at $cut")
      }
    }
  }

  @Test
  fun `a loss behind a megabyte of unterminated output is seen, whole and split`() {
    val prefix = 1 shl 20
    val bytes = unterminatedThenLoss(prefix)
    val aroundTheLoss = (prefix - 8)..(prefix + jazzerLossExcerpt.size)
    val sampled = (1 until bytes.size step 65_521)

    assertEquals(jazzerLossMessage, lossMessageOf(bytes))
    assertEquals(jazzerLossMessage, lossMessageOf(bytes, toStandard = true, forwardAll = false))
    (aroundTheLoss + sampled).filter { it in 1 until bytes.size }.forEach { cut ->
      assertEquals(jazzerLossMessage, lossMessageOf(bytes, listOf(cut)), "cut at $cut")
    }
  }

  @Test
  fun `a loss marker split across three writes is seen`() {
    val bytes = unterminatedThenLoss(4096)
    val firstLine = 4096 until 4096 + jazzerLossExcerpt.indexOf('\n'.code.toByte())

    firstLine.forEach { first ->
      ((first + 1)..firstLine.last).forEach { second ->
        assertEquals(jazzerLossMessage, lossMessageOf(bytes, listOf(first, second)), "cuts at $first, $second")
      }
    }
  }

  @Test
  fun `a loss written a byte at a time behind unterminated output is seen`() {
    val capture = FuzzExecutionCountCapture(OutputStream.nullOutputStream(), OutputStream.nullOutputStream())
    unterminatedThenLoss(4096).forEach { capture.errorOutput.write(it.toInt()) }
    capture.close()

    assertEquals(jazzerLossMessage, capture.instrumentationLossFailure("fuzz 'codec'")?.message)
  }

  @Test
  fun `a class name too long to keep still fails the run and counts once`() {
    val name = "a/" + "N".repeat(100_000)
    val line = "WARN: Failed to instrument $name::\n"

    val whole = lossMessage(line, line).orEmpty()
    val split = lossMessage(line.substring(0, 50_000), line.substring(50_000), line).orEmpty()

    listOf(whole, split).forEach { message ->
      assertTrue(message.contains("Jazzer could not instrument 1 class(es) (a.NNN"), message)
      assertFalse(message.contains(name.replace('/', '.')), "an unbounded name was kept")
    }
  }

  @Test
  fun `a loss whose class name the stream cut short or left out still fails the run`() {
    val cutByTheEnd = lossMessage("WARN: Failed to instrument java/util/regex/Pattern")
    val noName = lossMessage("WARN: Failed to instrument \n")
    val nothingAfter = lossMessage("WARN: Failed to instrument ")

    assertTrue(cutByTheEnd.orEmpty().contains("(java.util.regex.Pattern)"), cutByTheEnd)
    assertTrue(noName.orEmpty().contains("Jazzer could not instrument"), noName)
    assertTrue(nothingAfter.orEmpty().contains("Jazzer could not instrument"), nothingAfter)
  }

  /**
   * Jazzer 0.30.0's stderr on a JDK 25 with one class compiled for Java 27, while a second thread
   * of the target printed "harness " to stderr: its output landed between Jazzer's "WARN: " and
   * the warning, which Jazzer writes separately.
   */
  private val capturedInterleavedWarning: ByteArray =
    checkNotNull(javaClass.getResourceAsStream("/fuzz/jazzer-0.30.0-interleaved-warning.stderr.bin")) {
      "missing test resource"
    }.use { it.readBytes() }

  @Test
  fun `a captured warning another writer separated from its prefix is seen, whole and at every cut on both streams`() {
    val expected =
      "fuzz 'codec': Jazzer could not instrument 1 class(es) (optional.Newer), " +
        "so this run fuzzed them blind; Jazzer reported class-file major version(s) 71 (Java 27), " +
        "newer than it reads. Classes on the fuzz class path get their class-file version from their " +
        "compilation (hardening.bytecodeRelease for this project's), and the JDK's own classes from " +
        "the JVM, which is a JDK of hardening.bytecodeRelease when that release is 23 or later and " +
        "below the toolchain's language version, unless the fuzz task sets its own JVM or the build " +
        "reads or locks its launcher during configuration."
    assertEquals(256, capturedInterleavedWarning.size)

    listOf(true, false).forEach { toStandard ->
      assertEquals(expected, lossMessageOf(capturedInterleavedWarning, toStandard = toStandard), "standard output $toStandard")
      (1 until capturedInterleavedWarning.size).forEach { cut ->
        assertEquals(
          expected,
          lossMessageOf(capturedInterleavedWarning, listOf(cut), toStandard = toStandard),
          "cut at $cut, standard output $toStandard",
        )
      }
    }
  }

  @Test
  fun `every loss body is seen when other output separates it from its prefix, on either stream`() {
    // Constructed in the shape of the captured bytes above: Jazzer's prefix, another writer's
    // output, then the body with its class name in one write.
    listOf(
      "Failed to instrument java/lang/ProcessBuilder::\n" to "java.lang.ProcessBuilder",
      "Error retransforming class java.lang.ProcessBuilder:\n" to "java.lang.ProcessBuilder",
      "Failed to load bytecode of class com.example.X\n" to "com.example.X",
    ).forEach { (body, name) ->
      val bytes = ("WARN: harness harness " + body).toByteArray()
      listOf(true, false).forEach { toStandard ->
        val whole = lossMessageOf(bytes, toStandard = toStandard).orEmpty()
        assertTrue(whole.contains("could not instrument 1 class(es) ($name)"), "$body: $whole")
        (1 until bytes.size).forEach { cut ->
          assertEquals(whole, lossMessageOf(bytes, listOf(cut), toStandard = toStandard), "$body cut at $cut")
        }
      }
    }
  }

  @Test
  fun `a delegate that rewrites the array it is handed does not hide a loss`() {
    class RewritingOutput : OutputStream() {
      override fun write(value: Int) {}

      override fun write(bytes: ByteArray, offset: Int, length: Int) {
        bytes.fill('x'.code.toByte(), offset, offset + length)
      }
    }

    listOf(true, false).forEach { toStandard ->
      val capture = FuzzExecutionCountCapture(RewritingOutput(), RewritingOutput())
      val output = if (toStandard) capture.standardOutput else capture.errorOutput
      output.write("WARN: Failed to instrument java/lang/ProcessBuilder::\n".toByteArray())
      capture.close()

      val message = capture.instrumentationLossFailure("fuzz 'codec'")?.message.orEmpty()
      assertTrue(message.contains("could not instrument 1 class(es) (java.lang.ProcessBuilder)"), "standard output $toStandard: $message")
    }
  }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
