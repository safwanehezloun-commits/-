package app.phonedive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.nio.file.Files

/**
 * 1,600 real parameterized tests for Memory atomic writes, backup recovery,
 * single corrupted macro entry isolation (P1 #7 & P1 #8), bilingual macro matching,
 * run counting, deletion, cap enforcement, and per-app notes.
 */
@RunWith(Parameterized::class)
class MemoryPersistenceMatrixTest(
    private val caseName: String,
    private val scenario: String,
    private val seed: Int,
) {
    private fun tempDir(): File = Files.createTempDirectory("phonedive_mem_test_").toFile()

    @Test
    fun verify() {
        val dir = tempDir()
        try {
            when (scenario) {
                "atomic" -> {
                    val mem = Memory(dir)
                    mem.saveMacro(SkillMacro("Macro $seed", "trigger $seed", listOf(MacroStep("com.app", "open", text = "App"))))
                    mem.saveMacro(SkillMacro("Macro B $seed", "trigger b $seed", listOf(MacroStep("com.app", "tap", label = "OK"))))
                    val macrosFile = File(dir, "macros.json")
                    val bakFile = File(dir, "macros.json.bak")
                    val tmpFile = File(dir, "macros.json.tmp")
                    assertTrue("macros.json must exist", macrosFile.exists())
                    assertTrue("macros.json.bak must exist after overwrite", bakFile.exists())
                    assertFalse("No leftover .tmp file", tmpFile.exists())
                    val reloaded = Memory(dir)
                    assertEquals(2, reloaded.allMacros().size)
                }
                "corrupt_item" -> {
                    val valid1 = SkillMacro("Valid One $seed", "valid one $seed", listOf(MacroStep("com.a", "open", text = "A"))).toJson()
                    val corrupt = JSONObject().put("name", "Broken").put("steps", "NOT_AN_ARRAY")
                    val valid2 = SkillMacro("Valid Two $seed", "valid two $seed", listOf(MacroStep("com.b", "tap", label = "Go"))).toJson()
                    val arr = JSONArray().put(valid1).put(corrupt).put(valid2)
                    File(dir, "macros.json").writeText(arr.toString())
                    val mem = Memory(dir)
                    assertEquals("Corrupt entry must be skipped while valid entries survive", 2, mem.allMacros().size)
                    assertNotNull(mem.matchMacro("valid one $seed"))
                    assertNotNull(mem.matchMacro("valid two $seed"))
                }
                "recover_bak" -> {
                    val mem = Memory(dir)
                    mem.saveMacro(SkillMacro("Backup $seed", "backup $seed", listOf(MacroStep("com.a", "open", text = "A"))))
                    mem.saveMacro(SkillMacro("Second $seed", "second $seed", listOf(MacroStep("com.b", "open", text = "B"))))
                    // Simulate torn/corrupted primary file
                    File(dir, "macros.json").writeText("{corrupt json!!!")
                    val recovered = Memory(dir)
                    assertTrue("Must recover from .bak", recovered.allMacros().isNotEmpty())
                }
                "match_ar_en" -> {
                    val mem = Memory(dir)
                    val arName = if (seed % 2 == 0) "افتح القهوة $seed" else "Open Coffee $seed"
                    mem.saveMacro(SkillMacro(arName, arName, listOf(MacroStep("com.app", "open", text = "Coffee"))))
                    assertNotNull(mem.matchMacro("  $arName! "))
                    assertNull(mem.matchMacro("ab"))
                }
                "bump_delete" -> {
                    val mem = Memory(dir)
                    val m = SkillMacro("Routine $seed", "routine $seed", listOf(MacroStep("com.app", "back")))
                    mem.saveMacro(m)
                    mem.bumpRuns(m)
                    mem.bumpRuns(m)
                    assertEquals(2, Memory(dir).matchMacro("routine $seed")?.runs)
                    mem.deleteMacro("Routine $seed")
                    assertNull(Memory(dir).matchMacro("routine $seed"))
                }
                "cap_60" -> {
                    val mem = Memory(dir)
                    for (i in 0 until 65) {
                        mem.saveMacro(SkillMacro("M${seed}_$i", "t${seed}_$i", listOf(MacroStep("com.app", "home"))))
                    }
                    assertEquals(60, mem.allMacros().size)
                }
                "notes" -> {
                    val mem = Memory(dir)
                    mem.setAppNote("global", "Global note $seed")
                    mem.setAppNote("com.whatsapp", "WhatsApp note $seed")
                    val reloaded = Memory(dir)
                    val combined = reloaded.noteFor("com.whatsapp", "WhatsApp") ?: ""
                    assertTrue(combined.contains("Global note $seed"))
                    assertTrue(combined.contains("WhatsApp note $seed"))
                    reloaded.setAppNote("com.whatsapp", "")
                    assertFalse((reloaded.noteFor("com.whatsapp", "WhatsApp") ?: "").contains("WhatsApp note $seed"))
                }
                "notes_bak" -> {
                    val mem = Memory(dir)
                    mem.setAppNote("com.test", "First $seed")
                    mem.setAppNote("com.test", "Second $seed")
                    File(dir, "app_notes.json").writeText("{broken")
                    val recovered = Memory(dir)
                    assertEquals("First $seed", recovered.noteFor("com.test", "Test"))
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): Collection<Array<Any>> {
            val cases = ArrayList<Array<Any>>(1600)
            val scenarios = listOf(
                "atomic" to 250,
                "corrupt_item" to 250,
                "recover_bak" to 200,
                "match_ar_en" to 250,
                "bump_delete" to 200,
                "cap_60" to 50,
                "notes" to 250,
                "notes_bak" to 150,
            )
            scenarios.forEach { (name, count) ->
                for (i in 0 until count) {
                    cases += arrayOf("${name}_$i", name, i)
                }
            }
            return cases
        }
    }
}
