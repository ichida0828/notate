package app.lecturetranscriber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuInfoTest {
    private val sample = """
        processor	: 0
        BogoMIPS	: 38.40
        Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp
        CPU implementer	: 0x41

        processor	: 1
        Features	: fp asimd evtstrm aes asimddp i8mm bf16
    """.trimIndent()

    private fun cpu(features: Set<String>) = CpuInfo(features, 8, null, null)

    @Test
    fun 全コア共通の命令だけを残す() {
        val f = CpuInfo.parseFeatures(sample)
        assertTrue("asimddp" in f)
        assertFalse("i8mm" in f)
    }

    @Test
    fun i8mmを全コアが持てば検出する() {
        val text = "Features : fp asimd asimddp i8mm\nFeatures : fp asimd asimddp i8mm bf16"
        val c = cpu(CpuInfo.parseFeatures(text))
        assertTrue(c.hasDotprod)
        assertTrue(c.hasI8mm)
    }

    @Test
    fun x86のflagsも読めるがFeatures無しは空() {
        assertTrue("avx2" in CpuInfo.parseFeatures("flags : sse4_2 avx2"))
        assertTrue(CpuInfo.parseFeatures("processor : 0").isEmpty())
        assertTrue(CpuInfo.parseFeatures("").isEmpty())
    }

    @Test
    fun 要求する命令セットを判定する() {
        assertEquals(RequiredIsa.I8MM, CompatCheck.requiredIsa("armv8.2-a+dotprod+i8mm"))
        assertEquals(RequiredIsa.DOTPROD, CompatCheck.requiredIsa("armv8.2-a+dotprod"))
        assertEquals(RequiredIsa.NONE, CompatCheck.requiredIsa(""))
    }

    @Test
    fun i8mm版でi8mm非対応ならエラー() {
        val noI8 = cpu(setOf("asimd", "asimddp"))
        val msg = CompatCheck.errorMessage("armv8.2-a+dotprod+i8mm", true, noI8)
        assertNotNull(msg)
        assertTrue(msg!!.contains("i8mm に非対応"))
        assertTrue(msg.contains("dotprod 版"))
    }

    @Test
    fun 対応していれば通る() {
        val full = cpu(setOf("asimd", "asimddp", "i8mm"))
        assertNull(CompatCheck.errorMessage("armv8.2-a+dotprod+i8mm", true, full))
        assertNull(CompatCheck.errorMessage("armv8.2-a+dotprod", true, cpu(setOf("asimddp"))))
    }

    @Test
    fun dotprod版でdotprod非対応ならエラー() {
        assertNotNull(CompatCheck.errorMessage("armv8.2-a+dotprod", true, cpu(setOf("asimd"))))
    }

    @Test
    fun x86_64では判定しない() {
        assertNull(CompatCheck.errorMessage("armv8.2-a+dotprod+i8mm", false, cpu(setOf("avx2"))))
    }

    @Test
    fun Featuresを読めないときは止めない() {
        assertNull(CompatCheck.errorMessage("armv8.2-a+dotprod+i8mm", true, cpu(emptySet())))
    }
}
