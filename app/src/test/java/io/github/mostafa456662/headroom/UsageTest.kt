package io.github.mostafa456662.headroom

import io.github.mostafa456662.headroom.data.*
import io.github.mostafa456662.headroom.monitor.ProcParser
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class UsageTest {
    private fun proc(pid: Int, ticks: Long, start: Long = 1, uid: Int = 10001, imp: Int = 400, ram: Long = 100) =
        ProcSample(pid, uid, ticks, start, ram, ram, 0, "p$pid", imp, null)
    private fun snap(total: Long, vararg p: ProcSample) = Snapshot(p.toList(), 0, ProcParser.CpuTotals(0, total), emptyMap())
    private val owner = Owner("a", "A", "a.b", 0, false, null)

    @Test fun statWithBracketsInName() {
        val s = ProcParser.parseStat("42 (we) ird (x)) S 7 1 1 0 -1 0 0 0 0 0 150 50 0 0 20 0 9 0 9999 0 0")!!
        assertEquals("we) ird (x)", s.comm); assertEquals(7, s.ppid)
        assertEquals(200L, s.ticks); assertEquals(9999L, s.startTime)
    }
    @Test fun statRejectsGarbage() { assertNull(ProcParser.parseStat("")); assertNull(ProcParser.parseStat("1 (x) S 1")) }
    @Test fun status() {
        val s = ProcParser.parseStatus("Name:\tx\nUid:\t10123\t10123\nRssAnon:\t  2000 kB\nRssFile:\t 900 kB\nRssShmem:\t 24 kB\nVmSwap:\t 512 kB\n")!!
        assertEquals(ProcParser.Status(10123, 2024, 900, 512), s)
    }
    @Test fun cpuIgnoresGuestAndCountsIowaitAsIdle() {
        assertEquals(ProcParser.CpuTotals(30, 100), ProcParser.parseCpu("cpu  10 0 10 60 10 5 5 0 99 99"))
    }
    @Test fun cpuShareIsOfWholePhone() {
        val r = UsageMath.group(snap(1000, proc(1, 100), proc(2, 0)), snap(2000, proc(1, 200), proc(2, 50))) { owner }
        assertEquals(15f, r.single().cpu, 0.001f); assertEquals(200L, r.single().ramKb)
    }
    @Test fun reusedPidDoesNotGoNegative() {
        val r = UsageMath.group(snap(1000, proc(1, 900, start = 1)), snap(2000, proc(1, 20, start = 2))) { owner }
        assertEquals(2f, r.single().cpu, 0.001f)
    }
    @Test fun firstSampleHasNoCpu() {
        assertEquals(0f, UsageMath.group(null, snap(2000, proc(1, 900))) { owner }.single().cpu, 0f)
    }
    @Test fun mostImportantProcessDecidesState() {
        val s = snap(1, proc(1, 0, imp = 400), proc(2, 0, imp = 125), proc(3, 0, imp = 0))
        assertEquals(AppState.Active, UsageMath.group(null, s) { owner }.single().state)
    }
    @Test fun treemapFillsAreaWithoutOverlap() {
        val w = listOf(50f, 20f, 15f, 8f, 5f, 2f)
        val r = Treemap.layout(w, 10f, 20f, 300f, 200f)
        r.forEachIndexed { i, t ->
            assertEquals(w[i] / 100 * 60000, t.w * t.h, 5f)
            assertTrue(t.x >= 9.9f && t.y >= 19.9f && t.x + t.w <= 310.1f && t.y + t.h <= 220.1f)
            r.drop(i + 1).forEach { o ->
                val ox = minOf(t.x + t.w, o.x + o.w) - maxOf(t.x, o.x)
                val oy = minOf(t.y + t.h, o.y + o.h) - maxOf(t.y, o.y)
                assertTrue(ox < 0.1f || oy < 0.1f)
            }
        }
    }
    @Test fun treemapHandlesEmptyAndZero() {
        assertTrue(Treemap.layout(emptyList(), 0f, 0f, 1f, 1f).isEmpty())
        assertEquals(2, Treemap.layout(listOf(0f, 0f), 0f, 0f, 9f, 9f).size)
    }
    @Test fun formats() {
        Locale.setDefault(Locale.US)
        assertEquals("1.0 GB", Format.kb(1024 * 1024)); assertEquals("512 MB", Format.kb(512 * 1024))
        assertEquals("<0.1%", Format.percent(0.04f)); assertEquals("10%", Format.percent(9.96f)); assertEquals("9.9%", Format.percent(9.94f))
        assertEquals("1 h 5 min", Format.duration(65 * 60_000L))
    }
}
