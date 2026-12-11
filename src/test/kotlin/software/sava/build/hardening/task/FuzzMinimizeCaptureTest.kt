package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class FuzzMinimizeCaptureTest {

  private class CloseCountingOutput : ByteArrayOutputStream() {
    var closes = 0

    override fun close() {
      closes++
    }

    override fun flush() {
      if (closes > 0) throw IOException("flushed after close")
    }
  }

  @Test
  fun `a capture that collects no counts keeps none of the Done lines it sees`() {
    val capture = FuzzExecutionCountCapture(
      ByteArrayOutputStream(),
      ByteArrayOutputStream(),
      collectCounts = false,
    )
    repeat(3) { run ->
      capture.errorOutput.write("Done ${run + 1} runs in 1 second(s)\n".toByteArray())
      capture.standardOutput.write("Done ${run + 1} runs in 1 second(s)\n".toByteArray())
    }
    capture.close()

    val noCount = assertThrows(GradleException::class.java) { capture.requireUniquePositive("codec") }
    assertTrue(noCount.message.orEmpty().contains("emitted no terminal"), noCount.message)
  }

  @Test
  fun `one capture stands in for one stream given for both outputs`() {
    val shared = CloseCountingOutput()
    val capture = FuzzExecutionCountCapture(
      shared,
      shared,
      shareOneCapture = true,
      closeStandardDelegate = true,
      closeErrorDelegate = true,
    )

    assertSame(capture.standardOutput, capture.errorOutput)
    capture.errorOutput.write("WARN: Failed to instrument java/lang/ProcessBuilder::\n".toByteArray())
    capture.standardOutput.close()
    capture.close()

    assertEquals(1, shared.closes)
    assertTrue(shared.toString(Charsets.UTF_8).contains("Failed to instrument"))
    assertTrue(
      capture.instrumentationLossFailure("fuzz 'codec' minimize")?.message.orEmpty()
        .contains("(java.lang.ProcessBuilder)"),
    )
  }

  @Test
  fun `a delegate is closed when Gradle closes its capture, and only then`() {
    val standard = CloseCountingOutput()
    val error = CloseCountingOutput()
    val capture = FuzzExecutionCountCapture(
      standard,
      error,
      closeStandardDelegate = true,
      closeErrorDelegate = false,
    )
    capture.standardOutput.write("out\n".toByteArray())
    capture.errorOutput.write("err\n".toByteArray())

    capture.standardOutput.close()
    capture.standardOutput.close()
    capture.errorOutput.close()
    capture.close()

    assertEquals(1, standard.closes)
    assertEquals(0, error.closes)

    val neverClosedByGradle = CloseCountingOutput()
    FuzzExecutionCountCapture(neverClosedByGradle, CloseCountingOutput(), closeStandardDelegate = true).close()
    assertEquals(0, neverClosedByGradle.closes)
  }

  @Test
  fun `a failure to close the delegate goes to the closing thread, not the task`() {
    val failing = object : ByteArrayOutputStream() {
      override fun close() = throw IOException("close failed")
    }
    val capture = FuzzExecutionCountCapture(failing, ByteArrayOutputStream(), closeStandardDelegate = true)

    assertEquals("close failed", assertThrows(IOException::class.java, capture.standardOutput::close).message)
    assertDoesNotThrow(capture::close)
  }
}
