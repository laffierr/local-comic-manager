package com.example.comiclibrary.ui.component

import android.graphics.Rect as AndroidRect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.comiclibrary.domain.model.Comic
import com.example.comiclibrary.testing.InteractionTestActivity
import com.example.comiclibrary.ui.localcomics.ComicRatingDialog
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class InteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val density = instrumentation.targetContext.resources.displayMetrics.density
    private val saved = AtomicReference<Int?>(null)
    private val saves = AtomicInteger()
    private val dismissals = AtomicInteger()
    private var scenario: ActivityScenario<InteractionTestActivity>? = null

    @After
    fun cleanup() {
        scenario?.close()
        InteractionTestActivity.content = {}
    }

    @Test
    fun metadataAndBlankSpaceNeverOpenTheReaderButTheCoverDoes() {
        val opened = AtomicInteger()
        val bounds = AtomicReference(Rect.Zero)
        show {
            Column(Modifier.fillMaxSize()) {
                ComicCoverCard(comic(), { opened.incrementAndGet() },
                    modifier = Modifier.width(160.dp).onGloballyPositioned { bounds.set(it.boundsInWindow()) },
                    rating = 7)
            }
        }
        await { bounds.get().height > 0 }
        val card = bounds.get()
        tap(card.center.x, card.bottom - 12 * density)
        tap(card.center.x, card.bottom + 40 * density)
        instrumentation.waitForIdleSync()
        assertEquals(0, opened.get())
        tap(card.center.x, card.top + 100 * density)
        await { opened.get() == 1 }
    }

    @Test
    fun editingTagsDoesNotAlsoOpenTheReader() {
        val opened = AtomicInteger()
        val edited = AtomicInteger()
        show {
            Column(Modifier.fillMaxSize()) {
                ComicCoverCard(comic(), { opened.incrementAndGet() }, modifier = Modifier.width(160.dp),
                    onEditTags = { edited.incrementAndGet() })
            }
        }
        tapText("编辑标签")
        await { edited.get() == 1 }
        assertEquals(0, opened.get())
    }

    @Test
    fun selectionModeStillSelectsFromTheMetadataArea() {
        val selected = AtomicInteger()
        val bounds = AtomicReference(Rect.Zero)
        show {
            Column(Modifier.fillMaxSize()) {
                ComicCoverCard(comic(), { selected.incrementAndGet() },
                    modifier = Modifier.width(160.dp).onGloballyPositioned { bounds.set(it.boundsInWindow()) },
                    selectionMode = true, rating = 7)
            }
        }
        await { bounds.get().height > 0 }
        tap(bounds.get().center.x, bounds.get().bottom - 12 * density)
        await { selected.get() == 1 }
    }

    @Test
    fun tappingOutsideSavesTheChosenRatingExactlyOnce() {
        showRating(3)
        tapText("8")
        awaitText("8 / 10")
        tapOutside()
        await { saves.get() == 1 }
        assertEquals(8, saved.get())
        assertEquals(0, dismissals.get())
    }

    @Test
    fun outsideWithoutAChangeDoesNotWriteARating() {
        showRating(null)
        awaitText("漫画评分")
        tapOutside()
        await { dismissals.get() == 1 }
        assertEquals(0, saves.get())
    }

    @Test
    fun cancelDiscardsTheChangedRating() {
        showRating(3)
        tapText("8")
        awaitText("8 / 10")
        tapText("取消")
        await { dismissals.get() == 1 }
        assertEquals(0, saves.get())
    }

    @Test
    fun explicitSaveAndClearRemainAvailable() {
        showRating(3)
        tapText("8")
        awaitText("8 / 10")
        tapText("保存评分")
        await { saves.get() == 1 }
        assertEquals(8, saved.get())
        scenario!!.close()
        showRating(8)
        tapText("清除评分")
        await { saves.get() == 2 }
        assertNull(saved.get())
    }

    private fun showRating(initial: Int?) {
        show {
            var isOpen by remember { mutableStateOf(true) }
            if (isOpen) ComicRatingDialog("测试漫画", initial, onChoose = {
                saved.set(it)
                saves.incrementAndGet()
                isOpen = false
            }, onDismiss = {
                dismissals.incrementAndGet()
                isOpen = false
            })
        }
    }

    private fun show(content: @Composable () -> Unit) {
        InteractionTestActivity.content = { MaterialTheme { content() } }
        scenario = ActivityScenario.launch(InteractionTestActivity::class.java)
        instrumentation.waitForIdleSync()
    }

    private fun tapText(text: String) {
        val bounds = awaitText(text)
        tap(bounds.exactCenterX(), bounds.exactCenterY())
    }

    private fun awaitText(text: String): AndroidRect {
        var bounds: AndroidRect? = null
        await {
            val node = findText(instrumentation.uiAutomation.rootInActiveWindow, text)
            bounds = node?.let { AndroidRect().also(it::getBoundsInScreen) }
            bounds != null
        }
        return bounds!!
    }

    private fun findText(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.text?.toString() == text) return root
        for (index in 0 until root.childCount) {
            findText(root.getChild(index), text)?.let { return it }
        }
        return null
    }

    private fun tapOutside() {
        tap(4 * density, instrumentation.targetContext.resources.displayMetrics.heightPixels / 2f)
    }

    private fun tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(time, time + 16, MotionEvent.ACTION_UP, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue(instrumentation.uiAutomation.injectInputEvent(down, true))
            assertTrue(instrumentation.uiAutomation.injectInputEvent(up, true))
        } finally {
            down.recycle()
            up.recycle()
        }
        instrumentation.waitForIdleSync()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (!condition()) {
            if (SystemClock.uptimeMillis() >= deadline) {
                val root = instrumentation.uiAutomation.rootInActiveWindow
                error("界面操作超时，当前窗口：${root?.packageName} / ${root?.className}")
            }
            SystemClock.sleep(32)
        }
    }

    private fun comic(): Comic = Comic(1, "测试漫画", "test-comic", null, 1, 0, null, false)
}
