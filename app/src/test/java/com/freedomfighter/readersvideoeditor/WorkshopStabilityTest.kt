package com.freedomfighter.readersvideoeditor

import com.freedomfighter.readersvideoeditor.cut.ArraySound
import com.freedomfighter.readersvideoeditor.cut.C
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.data.Atomic
import com.freedomfighter.readersvideoeditor.ui.Mode
import com.freedomfighter.readersvideoeditor.ui.Nav
import com.freedomfighter.readersvideoeditor.ui.Screen
import com.freedomfighter.readersvideoeditor.ui.Workshop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class WorkshopStabilityTest {
    private val tokens = listOf(
        Token("Bonjour", 0.2, 0.7, 0),
        Token("euh", 0.8, 1.1, 0),
        Token("bienvenue.", 1.2, 1.9, 0),
        Token("Passage", 3.0, 3.5, 1),
        Token("écarté.", 3.6, 4.2, 1),
        Token("Deuxième", 6.0, 6.6, 2),
        Token("partie.", 6.7, 7.4, 2),
    )
    private val sound = ArraySound(DoubleArray(16_000 * 8) { 0.0002 }, 16_000)

    private fun makeWorkshop(dir: File = Files.createTempDirectory("ws-test").toFile()): Pair<Workshop, File> {
        val selFile = File(dir, "selection.json")
        return Workshop(tokens, listOf(0, 3, 5), estimated = false, duration = 8.0, selectionFile = selFile) to selFile
    }

    @Test
    fun twoPenStrikeOutStaysStraightCutAndPersists() {
        val (ws, selFile) = makeWorkshop()
        ws.sel = 0..2
        ws.markSelected()
        ws.sel = 1..1
        ws.strikeSelected()
        assertEquals(listOf(0..0, 2..2), ws.ranges)
        assertEquals(listOf(1..1), ws.struck)
        assertFalse(ws.hasPassageJoins())

        ws.betweenFade = true
        val cuts = ws.computeCuts(sound)
        assertEquals(2, cuts.size)
        // Only a struck word lies between token 0 and token 2: removal, never a passage fade-to-black.
        assertFalse(cuts[0].vo)
        assertFalse(cuts[1].vi)
        assertFalse(cuts[1].passage)

        ws.save()
        val dir = selFile.parentFile!!
        val tokensJson = """{"tokens":[["Bonjour",0.2,0.7,0],["euh",0.8,1.1,0],["bienvenue.",1.2,1.9,0],["Passage",3.0,3.5,1],["écarté.",3.6,4.2,1],["Deuxième",6.0,6.6,2],["partie.",6.7,7.4,2]],"paragraphs":[0,3,5],"estimated":false}"""
        val tokFile = File(dir, "tokens.json")
        Atomic.write(tokFile, tokensJson)
        val reloaded = Workshop.open(tokFile, selFile, 8.0)!!
        assertEquals(listOf(0..0, 2..2), reloaded.ranges)
        assertEquals(listOf(1..1), reloaded.struck)
        assertTrue(reloaded.betweenFade)
    }

    @Test
    fun separateKeptPassagesSupportOptionalPassageFade() {
        val (ws, _) = makeWorkshop()
        ws.sel = 0..2; ws.markSelected()
        ws.sel = 5..6; ws.markSelected()
        assertTrue(ws.hasPassageJoins())

        ws.betweenFade = false
        val straight = ws.computeCuts(sound)
        assertEquals(2, straight.size)
        assertTrue(straight[1].passage)
        assertFalse(straight[0].vo)
        assertFalse(straight[1].vi)

        ws.betweenFade = true
        val faded = ws.computeCuts(sound)
        assertEquals(2, faded.size)
        assertFalse(faded[0].vi)
        assertTrue(faded[0].vo)
        assertTrue(faded[1].vi)
        assertTrue(faded[1].fo >= C.SOUND_FADE - 0.002)
    }

    @Test
    fun switchingToCutModeClearsStruckUndoablyAndEmptyCutIsEmpty() {
        val (ws, _) = makeWorkshop()
        ws.changeMode(Mode.CUT)
        assertEquals(emptyList<Any>(), ws.computeCuts(sound))

        ws.changeMode(Mode.KEEP)
        ws.sel = 0..2; ws.markSelected()
        ws.sel = 1..1; ws.strikeSelected()
        assertEquals(listOf(1..1), ws.struck)

        ws.changeMode(Mode.CUT)
        assertTrue(ws.struck.isEmpty())
        ws.undo()
        ws.changeMode(Mode.KEEP)
        assertEquals(listOf(1..1), ws.struck)
    }

    @Test
    fun searchClearAndTranscriptWork() {
        val (ws, _) = makeWorkshop()
        assertEquals(listOf(2), ws.findMatches("BIENVENUE"))
        assertEquals(listOf(3), ws.findMatches("passage écarté"))
        assertEquals("Bonjour euh bienvenue.\n\nPassage écarté.\n\nDeuxième partie.\n", ws.plainTranscript())

        ws.sel = 0..2; ws.markSelected()
        ws.clearAll()
        assertTrue(ws.ranges.isEmpty())
        ws.undo()
        assertEquals(listOf(0..2), ws.ranges)
    }

    @Test
    fun concurrentAtomicWriteAndNavRestore() {
        val dir = Files.createTempDirectory("atomic-test").toFile()
        val f = File(dir, "state.json")
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(40)
        repeat(40) { k ->
            pool.submit {
                try {
                    Atomic.write(f, """{"k":$k}""")
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()
        pool.shutdown()
        assertTrue(Atomic.read(f)!!.startsWith("{\"k\":"))
        assertEquals(listOf("state.json"), dir.list()?.toList())

        val nav = Nav()
        nav.go(Screen.Project("abc123"))
        nav.go(Screen.Settings)
        val saved = nav.toStrings()
        val restored = Nav().apply { restore(saved) }
        assertEquals(listOf(Screen.Home, Screen.Project("abc123"), Screen.Settings), restored.stack.toList())
    }
}
