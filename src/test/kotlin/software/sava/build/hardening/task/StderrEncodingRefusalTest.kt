package software.sava.build.hardening.task

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StderrEncodingRefusalTest {

  private fun refused(vararg settings: Pair<String, String>): String? = try {
    refuseUncheckableStderrEncoding("fuzz 'codec'", settings.toList())
    null
  } catch (refusal: GradleException) {
    refusal.message
  }

  @Test
  fun `the refusal names the setting and its value`() {
    assertEquals(
      "fuzz 'codec': refusing stderr.encoding=UTF-16LE, set by systemProperty(\"stderr.encoding\"): " +
        "Jazzer's warnings in that encoding are not the bytes the check reads, so the run could not " +
        "be checked for classes Jazzer did not instrument. Remove the setting from the task.",
      refused("systemProperty(\"stderr.encoding\")" to "UTF-16LE"),
    )
  }

  @Test
  fun `a charset that does not write the warnings as US-ASCII is refused`() {
    listOf("UTF-16LE", "UTF-16BE", "UTF-16", "UTF-32", "utf-16le", "IBM037", "x-JISAutoDetect").forEach { value ->
      assertEquals(true, refused("setting" to value)?.contains("refusing stderr.encoding=$value,"), value)
    }
  }

  @Test
  fun `a charset that writes the warnings as US-ASCII, or one this JVM does not know, is let through`() {
    listOf("UTF-8", "US-ASCII", "ISO-8859-1", "windows-1252", "x-no-such-charset", "", "not a name").forEach { value ->
      assertEquals(null, refused("setting" to value), value)
    }
  }

  @Test
  fun `every setting is judged, whichever one the JVM would use`() {
    assertEquals(
      true,
      refused("first" to "UTF-8", "second" to "UTF-16LE", "third" to "UTF-8")
        ?.contains("refusing stderr.encoding=UTF-16LE, set by second:"),
    )
  }

  @Test
  fun `option variables are split on whitespace outside quotes, and the quotes are dropped`() {
    assertEquals(listOf("-Xss4m", "-Dstderr.encoding=UTF-16LE"), jvmOptionWords("-Xss4m  -Dstderr.encoding=\"UTF-16LE\""))
    assertEquals(listOf("-Dstderr.encoding=UTF-16LE"), jvmOptionWords("'-Dstderr.encoding=UTF-16LE'"))
    assertEquals(
      listOf("-Dnote=example -Dstderr.encoding=UTF-16LE", "-Xss4m"),
      jvmOptionWords("-Dnote=\"example -Dstderr.encoding=UTF-16LE\" -Xss4m"),
    )
    assertEquals(listOf("-Da=", "-Db=x"), jvmOptionWords("-Da=\"\" -Db=x "))
    assertEquals(emptyList<String>(), jvmOptionWords("  "))
  }
}
