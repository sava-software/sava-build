package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LibFuzzerArgumentRefusalTest {

  private fun refused(vararg arguments: String): String? = try {
    refuseUncheckableLibFuzzerArguments("fuzz 'codec'", arguments.toList())
    null
  } catch (refusal: GradleException) {
    refusal.message
  }

  @Test
  fun `the refusal names the argument and why`() {
    assertEquals(
      "fuzz 'codec': refusing the libFuzzer argument -close_fd_mask=2: its stderr bit points " +
        "Jazzer's standard error at the null device, so the run could not be checked for classes " +
        "Jazzer did not instrument. Remove it from the task's arguments.",
      refused("-close_fd_mask=2"),
    )
  }

  @Test
  fun `a value that is not a plain decimal is refused as such`() {
    assertEquals(
      true,
      refused("-fork=1x")?.contains(
        "-fork=1x: its value is not a plain decimal number, which libFuzzer may read as one that " +
          "takes Jazzer's output away from the task, so the run could not be checked"
      ),
    )
  }

  @Test
  fun `close_fd_mask is refused whenever its stderr bit may be set`() {
    listOf("2", "3", "6", "7", "-2", "-1", "2x", "", " 2", "4294967298").forEach { value ->
      assertEquals(true, refused("-close_fd_mask=$value")?.contains("-close_fd_mask=$value:"), value)
    }
    listOf("0", "1", "4", "5", "00").forEach { value ->
      assertEquals(null, refused("-close_fd_mask=$value"), value)
    }
  }

  @Test
  fun `fork and jobs are refused unless they are zero`() {
    listOf("fork", "jobs").forEach { flag ->
      listOf("1", "2", "-1", "0x", "").forEach { value ->
        assertEquals(true, refused("-$flag=$value")?.contains("-$flag=$value:"), "$flag $value")
      }
      assertEquals(null, refused("-$flag=0"), flag)
    }
  }

  @Test
  fun `every occurrence is checked, whichever one libFuzzer would use`() {
    assertEquals(true, refused("-fork=1", "-fork=0")?.contains("-fork=1:"))
    assertEquals(true, refused("-fork=0", "corpus", "-fork=1")?.contains("-fork=1:"))
    assertEquals(true, refused("-close_fd_mask=2", "-close_fd_mask=1")?.contains("-close_fd_mask=2:"))
    assertEquals(true, refused("-jobs=0", "-jobs=3")?.contains("-jobs=3:"))
    assertEquals(
      true,
      refused("-ignore_remaining_args=00", "-close_fd_mask=2", "-ignore_remaining_args=1", "-close_fd_mask=0")
        ?.contains("-close_fd_mask=2:"),
    )
    assertEquals(null, refused("-fork=0", "-jobs=0", "-close_fd_mask=1", "-close_fd_mask=0"))
  }

  @Test
  fun `flags with two dashes, without a value, or of another name are not libFuzzer's`() {
    assertDoesNotThrow {
      refuseUncheckableLibFuzzerArguments(
        "fuzz 'codec'",
        listOf("--fork=1", "-fork", "-forks=2", "-close_fd_mask", "--target_class=com.example.CodecFuzz", "-merge=1"),
      )
    }
  }
}
