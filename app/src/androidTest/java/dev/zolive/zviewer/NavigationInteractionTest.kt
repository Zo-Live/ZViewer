package dev.zolive.zviewer

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.provider.DocumentsContract
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import dev.zolive.zviewer.data.AnimationEffect
import dev.zolive.zviewer.data.AnimationSpeed
import dev.zolive.zviewer.data.AppLanguage
import dev.zolive.zviewer.data.Book
import dev.zolive.zviewer.data.BookRepository
import dev.zolive.zviewer.data.LibraryFilter
import dev.zolive.zviewer.data.LibraryTab
import dev.zolive.zviewer.data.PreferenceStore
import dev.zolive.zviewer.reader.ZoomImageView
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class NavigationInteractionTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = PreferenceStore(context)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var book: Book

    @Before fun prepareLibrary() = runBlocking {
        context.getSharedPreferences("zviewer", Context.MODE_PRIVATE).edit().clear().commit()
        val repository = BookRepository(context)
        try {
            val tree = DocumentsContract.buildTreeDocumentUri("dev.zolive.zviewer.test.documents", "root/书库")
            val books = repository.scan(tree)
            book = books.first { it.kind == "cbz" }
            store.treeUri = tree.toString()
            store.saveLibrary(books)
            store.saveFavorites(setOf(book.id))
            store.saveProgress(book.id, 0, 3)
        } finally {
            repository.close()
        }
    }

    @After fun close() {
        rule.mainClock.autoAdvance = true
        if (::scenario.isInitialized) scenario.close()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) {
            rule.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        if (store.treeUri != null) rule.onNodeWithContentDescription("刷新书库").assertIsEnabled()
    }

    private fun tab(title: String) = rule.onNode(hasText(title) and isSelectable())

    @Test fun newLaunchAppliesStartupFilterAndRecreationKeepsCurrentFilter() {
        val finished = store.readLibrary().first { it.kind == "pdf" }
        store.saveProgress(finished.id, 2, 3)
        store.saveSettings(store.settings().copy(startupPage = LibraryTab.Recent, startupFilter = LibraryFilter.Read))

        launch()
        tab("最近阅读").assertIsSelected()
        rule.onNodeWithText("已读").assertIsSelected()
        rule.onNodeWithText(finished.title).assertIsDisplayed()
        rule.onNodeWithText(book.title).assertDoesNotExist()

        rule.onNodeWithText("在读").performClick()
        scenario.recreate()
        tab("最近阅读").assertIsSelected()
        rule.onNodeWithText("在读").assertIsSelected()
        rule.onNodeWithText(book.title).assertIsDisplayed()
        rule.onNodeWithText(finished.title).assertDoesNotExist()
    }

    @Test fun startupResumesLatestBookEvenAtTheLastPage() {
        val older = store.readLibrary().first { it.kind == "pdf" }
        store.saveProgress(older.id, 0, 3)
        context.getSharedPreferences("zviewer", Context.MODE_PRIVATE).edit()
            .putLong("read_${older.id}", 1L).commit()
        store.saveProgress(book.id, 2, 3)
        store.saveSettings(store.settings().copy(resumeReadingOnStartup = true, startupPage = LibraryTab.Favorites,
            paged = true))

        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(15_000) {
            rule.onAllNodes(hasText("3 / 3 页")).fetchSemanticsNodes().isNotEmpty()
        }
        scenario.onActivity {
            assertEquals(book.id, ViewModelProvider(it)[LibraryViewModel::class.java].state.value.session?.book?.id)
            it.onBackPressedDispatcher.onBackPressed()
        }
        tab("收藏").assertIsSelected()
        assertEquals(2, store.progress(book.id).page)
        scenario.recreate()
        tab("收藏").assertIsSelected()
    }

    @Test fun closingResetsPageAndKeepsRecentReading() {
        store.saveSettings(store.settings().copy(resetProgressOnClose = true, startupPage = LibraryTab.Recent,
            paged = true, volumeKeyPaging = true))
        launch()
        rule.onNodeWithText(book.title).performClick()
        rule.waitUntil(15_000) {
            rule.onAllNodesWithTag("library-screen").fetchSemanticsNodes().isEmpty()
        }
        rule.waitForIdle()
        pressVolumeDown(1)
        rule.waitUntil(10_000) { store.progress(book.id).page == 1 }
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.onNode(hasText(book.title) and hasText("1 / 3 页")).assertIsDisplayed().performClick()
        rule.waitUntil(15_000) {
            rule.onAllNodesWithTag("library-screen").fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithText("1 / 3 页").assertIsDisplayed()
    }

    @Test fun coverUsesTheModerateReaderTransitionAndToolbarReturnsOverTheLibrary() {
        verifyReaderTransition(AnimationSpeed.Moderate, fromContinue = false)
    }

    @Test fun continueUsesTheEnhancedReaderTransitionAndSystemBackReturnsOverTheLibrary() {
        verifyReaderTransition(AnimationSpeed.Enhanced, fromContinue = true)
    }

    @Test fun uncachedCoverFadesInAfterSlowArchivePreparation() {
        verifySlowArchiveEntry(AnimationSpeed.Moderate, fromContinue = false)
    }

    @Test fun uncachedContinueReadingFadesInAfterSlowArchivePreparation() {
        verifySlowArchiveEntry(AnimationSpeed.Enhanced, fromContinue = true)
    }

    @Test fun disablingReaderFadeShowsTheReadyPageAndClosesImmediately() {
        store.saveSettings(store.settings().copy(readerFade = false, paged = true))
        launch()
        lateinit var model: LibraryViewModel
        scenario.onActivity { model = ViewModelProvider(it)[LibraryViewModel::class.java] }
        val library = rule.onNodeWithTag("library-screen")
        rule.mainClock.autoAdvance = false
        try {
            for (entry in listOf(book.title, "继续阅读")) {
                rule.onNodeWithContentDescription(entry).performSemanticsAction(SemanticsActions.OnClick)
                rule.waitUntil(10_000) {
                    rule.mainClock.advanceTimeByFrame()
                    model.state.value.session?.book?.id == book.id && !model.state.value.waitingForReaderEntry
                }
                rule.mainClock.advanceTimeByFrame()
                library.assertDoesNotExist()
                scenario.onActivity { activity ->
                    assertTrue((activity.window.decorView as ViewGroup).descendants.filterIsInstance<ZoomImageView>()
                        .any { it.contentDescription?.startsWith("第 1 页") == true && it.drawable != null })
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertNull(model.state.value.session)
                }
                rule.mainClock.advanceTimeByFrame()
                library.assertIsDisplayed()
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun verifySlowArchiveEntry(speed: AnimationSpeed, fromContinue: Boolean) {
        store.saveSettings(store.settings().copy(animationSpeed = speed, paged = true))
        assertTrue(File(context.cacheDir, "books/${book.cacheKey}").deleteRecursively())
        launch()
        val authority = "dev.zolive.zviewer.test.documents"
        val document = DocumentsContract.getDocumentId(Uri.parse(book.uri))
        val resolver = context.contentResolver
        resolver.call(authority, "blockOpen", document, null)
        lateinit var model: LibraryViewModel
        scenario.onActivity { model = ViewModelProvider(it)[LibraryViewModel::class.java] }
        rule.mainClock.autoAdvance = false
        try {
            fun libraryBrightness(): Int {
                rule.waitForIdle()
                val frame = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                try {
                    val pixel = frame.getPixel(8, frame.height / 2)
                    return Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)
                } finally {
                    frame.recycle()
                }
            }
            val undimmed = libraryBrightness()
            val entry = if (fromContinue) "继续阅读" else book.title
            rule.onNodeWithContentDescription(entry).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(10_000) {
                model.state.value.opening == "正在打开《${book.title}》…" &&
                    resolver.call(authority, "enteredOpen", document, null)?.getBoolean("entered") == true
            }
            rule.mainClock.advanceTimeBy(304)
            val entering = libraryBrightness()
            rule.mainClock.advanceTimeBy(224)
            val dimmed = libraryBrightness()
            assertEquals("准备阅读遮罩应达到原有深度", undimmed * .4f, dimmed.toFloat(), 9f)
            assertTrue("遮罩应随弹窗入场逐渐变暗", entering - dimmed > 30)
            rule.onNodeWithTag("reader-opening-dialog").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "准备阅读"),
            )
            val title = rule.onNodeWithText("准备阅读").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            val indicator = rule.onNode(SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
            )).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertEquals(title.center.x, indicator.center.x, 1f)
            assertTrue(indicator.bottom < title.top)
            assertNull(model.state.value.session)
            resolver.call(authority, "releaseOpen", document, null)

            rule.waitUntil(10_000) {
                rule.mainClock.advanceTimeByFrame()
                rule.onNodeWithText("正在打开漫画…").assertDoesNotExist()
                model.state.value.session?.book?.id == book.id && !model.state.value.waitingForReaderEntry
            }
            assertReaderFadesIn(speed)
        } finally {
            rule.mainClock.autoAdvance = true
            resolver.call(authority, "releaseOpen", document, null)
        }
    }

    private fun verifyReaderTransition(speed: AnimationSpeed, fromContinue: Boolean) {
        store.saveSettings(store.settings().copy(
            animationSpeed = speed, paged = true, disabledAnimations = setOf(AnimationEffect.Icons),
        ))
        runBlocking {
            BookRepository(context).use { repository ->
                val session = repository.open(book)
                try {
                    repository.pageFile(session, 0)
                } finally {
                    repository.close(session)
                }
            }
        }
        launch()
        lateinit var model: LibraryViewModel
        scenario.onActivity { model = ViewModelProvider(it)[LibraryViewModel::class.java] }
        val library = rule.onNodeWithTag("library-screen")
        val faster = speed == AnimationSpeed.Enhanced
        rule.mainClock.autoAdvance = false
        try {
            val entry = if (fromContinue) "继续阅读" else book.title
            rule.onNodeWithContentDescription(entry).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(10_000) {
                rule.mainClock.advanceTimeByFrame()
                model.state.value.session?.book?.id == book.id && !model.state.value.waitingForReaderEntry
            }
            assertReaderFadesIn(speed)
        } finally {
            rule.mainClock.autoAdvance = true
        }

        if (!fromContinue) {
            scenario.onActivity { activity ->
                (activity.window.decorView as ViewGroup).descendants.filterIsInstance<ZoomImageView>()
                    .first { it.contentDescription?.startsWith("第 1 页") == true }.onTap()
            }
            rule.onNodeWithContentDescription("返回书库").assertIsDisplayed()
        }
        rule.mainClock.autoAdvance = false
        try {
            if (fromContinue) {
                scenario.onActivity {
                    val dispatcher = it.onBackPressedDispatcher
                    dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(300f, 300f, .4f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackCancelled()
                }
                rule.mainClock.advanceTimeBy(112)
                library.assertDoesNotExist()
                assertEquals(book.id, model.state.value.session?.book?.id)
                scenario.onActivity {
                    val dispatcher = it.onBackPressedDispatcher
                    dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.onBackPressed()
                }
            } else {
                rule.onNodeWithContentDescription("返回书库").performSemanticsAction(SemanticsActions.OnClick)
            }
            rule.mainClock.advanceTimeBy(64)
            library.assertExists()
            assertEquals(book.id, model.state.value.session?.book?.id)
            rule.mainClock.advanceTimeBy(80)
            if (faster) assertNull(model.state.value.session) else assertNotNull(model.state.value.session)
            rule.mainClock.advanceTimeBy(80)
            rule.waitUntil(5_000) { model.state.value.session == null }
            library.assertIsDisplayed()
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun assertReaderFadesIn(speed: AnimationSpeed) {
        val library = rule.onNodeWithTag("library-screen")
        rule.mainClock.advanceTimeBy(64)
        rule.onNodeWithText("准备阅读").assertDoesNotExist()
        library.assertExists()
        rule.mainClock.advanceTimeBy(80)
        if (speed == AnimationSpeed.Enhanced) library.assertDoesNotExist() else library.assertExists()
        rule.mainClock.advanceTimeBy(80)
        library.assertDoesNotExist()
    }

    @Test fun cancelledOpenCannotClearTheReplacementRequest() {
        val signature = System.nanoTime().toString()
        val first = book.copy(contentSignature = signature)
        val pdf = store.readLibrary().first { it.kind == "pdf" }
        val second = pdf.copy(contentSignature = signature)
        val firstId = DocumentsContract.getDocumentId(Uri.parse(first.uri))
        val secondId = DocumentsContract.getDocumentId(Uri.parse(second.uri))
        val resolver = context.contentResolver
        val authority = "dev.zolive.zviewer.test.documents"
        val firstCache = File(context.cacheDir, "books/${first.cacheKey}")
        resolver.call(authority, "blockOpen", firstId, null)
        resolver.call(authority, "blockOpen", secondId, null)
        try {
            launch()
            rule.mainClock.autoAdvance = false
            lateinit var model: LibraryViewModel
            scenario.onActivity {
                model = ViewModelProvider(it)[LibraryViewModel::class.java]
                model.open(first)
            }
            val openingArchive = "正在打开《${first.title}》…"
            rule.waitUntil(10_000) {
                model.state.value.opening == openingArchive &&
                    resolver.call(authority, "enteredOpen", firstId, null)?.getBoolean("entered") == true
            }
            val loadingDialog = rule.onNodeWithText("准备阅读")
            rule.mainClock.advanceTimeBy(192)
            loadingDialog.assertDoesNotExist()
            rule.mainClock.advanceTimeBy(112)
            loadingDialog.assertIsDisplayed()
            rule.onNodeWithText(openingArchive).assertIsDisplayed()
            rule.onNodeWithTag("library-screen").assertIsDisplayed()
            scenario.onActivity {
                model.cancelOpen()
                model.open(second)
            }
            resolver.call(authority, "releaseOpen", firstId, null)
            rule.waitUntil(10_000) {
                !firstCache.exists() && model.state.value.opening == "正在准备 PDF…" &&
                    resolver.call(authority, "enteredOpen", secondId, null)?.getBoolean("entered") == true
            }
            rule.mainClock.advanceTimeBy(192)
            loadingDialog.assertDoesNotExist()
            rule.mainClock.advanceTimeBy(112)
            loadingDialog.assertIsDisplayed()
            rule.onNodeWithText("正在准备 PDF", substring = true).assertIsDisplayed()
            resolver.call(authority, "releaseOpen", secondId, null)
            rule.waitUntil(10_000) {
                rule.mainClock.advanceTimeByFrame()
                model.state.value.session?.book == second && !model.state.value.waitingForReaderEntry
            }
            rule.mainClock.advanceTimeBy(112)
            loadingDialog.assertDoesNotExist()
        } finally {
            rule.mainClock.autoAdvance = true
            resolver.call(authority, "releaseOpen", firstId, null)
            resolver.call(authority, "releaseOpen", secondId, null)
        }
    }

    @Test fun openingImagesKeepsTheLibraryUntilTheFirstPageLoads() {
        val authority = "dev.zolive.zviewer.test.documents"
        val folder = store.readLibrary().first { it.kind == "folder" }
        val folderId = DocumentsContract.getDocumentId(Uri.parse(folder.uri))
        val firstPageId = "$folderId/page1.jpg"
        val resolver = context.contentResolver
        store.saveSettings(store.settings().copy(paged = true))
        launch()
        lateinit var model: LibraryViewModel
        scenario.onActivity { model = ViewModelProvider(it)[LibraryViewModel::class.java] }
        val uncachedFolder = folder.copy(contentSignature = System.nanoTime().toString())
        resolver.call(authority, "blockOpen", folderId, null)
        resolver.call(authority, "blockOpen", firstPageId, null)
        val dialog = rule.onNodeWithTag("reader-opening-dialog")
        val title = rule.onNodeWithText("准备阅读")
        val preparingFolder = rule.onNodeWithText("正在打开《${folder.title}》…")
        val openingComic = rule.onNodeWithText("正在打开漫画…")
        rule.mainClock.autoAdvance = false
        try {
            scenario.onActivity { model.open(uncachedFolder) }
            rule.waitUntil(5_000) { model.state.value.openingRequest != null }
            rule.mainClock.advanceTimeBy(192)
            title.assertDoesNotExist()
            rule.mainClock.advanceTimeBy(112)
            preparingFolder.assertIsDisplayed()
            assertNull(model.state.value.session)
            val dialogId = dialog.fetchSemanticsNode().id

            resolver.call(authority, "releaseOpen", folderId, null)
            rule.waitUntil(5_000) {
                rule.mainClock.advanceTimeByFrame()
                model.state.value.waitingForReaderEntry &&
                    resolver.call(authority, "enteredOpen", firstPageId, null)?.getBoolean("entered") == true
            }
            preparingFolder.assertIsDisplayed()
            rule.mainClock.advanceTimeBy(320)
            openingComic.assertIsDisplayed()
            assertEquals(dialogId, dialog.fetchSemanticsNode().id)
            val library = rule.onNodeWithTag("library-screen")
            val progress = rule.onAllNodes(SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
            library.assertIsDisplayed()

            resolver.call(authority, "releaseOpen", firstPageId, null)
            rule.mainClock.autoAdvance = true
            rule.waitUntil(10_000) {
                !model.state.value.waitingForReaderEntry &&
                    rule.onAllNodesWithTag("library-screen").fetchSemanticsNodes().isEmpty()
            }
            scenario.onActivity { activity ->
                assertTrue((activity.window.decorView as ViewGroup).descendants.filterIsInstance<ZoomImageView>()
                    .any { it.contentDescription?.startsWith("第 1 页") == true && it.drawable != null })
            }
            assertTrue(progress.fetchSemanticsNodes().indices.none { progress[it].isDisplayed() })
            rule.onNodeWithText("准备阅读").assertDoesNotExist()
        } finally {
            rule.mainClock.autoAdvance = true
            resolver.call(authority, "releaseOpen", folderId, null)
            resolver.call(authority, "releaseOpen", firstPageId, null)
        }
    }

    @Test fun openingVideoKeepsTheLibraryWhilePreparingTheFirstFrame() {
        val authority = "dev.zolive.zviewer.test.documents"
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "root/formats")
        val folderId = "root/formats/video-folder"
        val firstVideoId = "$folderId/video2.mp4"
        val folder = Book("video-entry", DocumentsContract.buildDocumentUriUsingTree(tree, folderId).toString(),
            "视频首帧测试", "video-folder", 0, 0)
        val resolver = context.contentResolver
        resolver.call(authority, "blockOpen", firstVideoId, null)
        try {
            launch()
            lateinit var model: LibraryViewModel
            scenario.onActivity {
                model = ViewModelProvider(it)[LibraryViewModel::class.java]
                model.open(folder)
            }
            rule.waitUntil(5_000) {
                model.state.value.waitingForReaderEntry &&
                    resolver.call(authority, "enteredOpen", firstVideoId, null)?.getBoolean("entered") == true
            }
            rule.mainClock.advanceTimeBy(3_200)
            assertTrue(model.state.value.waitingForReaderEntry)
            rule.onNodeWithTag("library-screen").assertIsDisplayed()
            rule.onNodeWithText("正在打开漫画…").assertIsDisplayed()
            rule.onNodeWithText("取消").performClick()
            rule.waitUntil(5_000) { model.state.value.session == null }
            rule.onNodeWithText("准备阅读").assertDoesNotExist()
            rule.onNodeWithTag("library-screen").assertIsDisplayed()
        } finally {
            resolver.call(authority, "releaseOpen", firstVideoId, null)
        }
    }

    @Test fun recreatingOnAnImageDoesNotRepeatVideoEntry() {
        val tree = DocumentsContract.buildTreeDocumentUri("dev.zolive.zviewer.test.documents", "root/formats")
        val entry = runBlocking {
            BookRepository(context).use { repository ->
                val book = repository.scan(tree).first { it.kind == "mixed-folder" }
                val session = repository.open(book)
                try {
                    val videoPage = session.pages.zipWithNext().indexOfFirst { (current, next) ->
                        current.isVideo && !next.isVideo
                    }
                    check(videoPage >= 0)
                    store.saveProgress(session, videoPage)
                    book to videoPage
                } finally {
                    repository.close(session)
                }
            }
        }
        val (book, videoPage) = entry
        val imagePage = videoPage + 1
        store.saveSettings(store.settings().copy(videoPreview = true, volumeKeyPaging = true))
        launch()
        openVideoBook(book)
        pressVolumeDown(1)
        rule.waitUntil(10_000) { store.progress(book.id).page == imagePage }
        scenario.recreate()
        rule.onNodeWithTag("library-screen").assertDoesNotExist()
        assertEquals(imagePage, store.progress(book.id).page)
    }

    @Test fun rapidVolumePressesAccumulateDuringVideoPaging() {
        val tree = DocumentsContract.buildTreeDocumentUri("dev.zolive.zviewer.test.documents", "root/formats/video-folder")
        val book = runBlocking { BookRepository(context).use { it.scan(tree).single() } }
        store.saveSettings(store.settings().copy(videoPreview = true, loopMode = true, volumeKeyPaging = true))
        launch()
        openVideoBook(book)
        pressVolumeDown(2)
        rule.waitForIdle()
        assertEquals(0, store.progress(book.id).page)
        pressVolumeDown(3)
        rule.waitUntil(10_000) { store.progress(book.id).page == 1 }
    }

    private fun openVideoBook(book: Book) {
        lateinit var model: LibraryViewModel
        scenario.onActivity {
            model = ViewModelProvider(it)[LibraryViewModel::class.java]
            model.open(book)
        }
        rule.waitUntil(15_000) {
            model.state.value.session?.book == book &&
                !model.state.value.waitingForReaderEntry &&
                rule.onAllNodesWithTag("library-screen").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun pressVolumeDown(count: Int) {
        scenario.onActivity { activity ->
            repeat(count) {
                val key = android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                assertTrue(activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key)))
                activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, key))
            }
        }
    }

    private fun swipe(left: Boolean) {
        rule.onNodeWithTag("library-pager").performTouchInput {
            if (left) swipeLeft() else swipeRight()
        }
        rule.waitForIdle()
    }

    private fun systemBack() {
        rule.waitForIdle()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun swipesAndNavigationButtonsStayInSyncAtBothEnds() {
        launch()
        swipe(false)
        tab("书库").assertIsSelected()
        swipe(true)
        tab("收藏").assertIsSelected()
        rule.onNodeWithText(book.title).assertIsDisplayed()
        swipe(true)
        tab("最近阅读").assertIsSelected()
        rule.onNodeWithText(book.title).assertIsDisplayed()
        swipe(true)
        tab("最近阅读").assertIsSelected()
        swipe(false)
        tab("收藏").assertIsSelected()
        swipe(false)
        tab("书库").assertIsSelected()
        tab("最近阅读").performClick().assertIsSelected()
        swipe(false)
        tab("收藏").assertIsSelected()
    }

    @Test fun emptyPagesAndWelcomeStillAcceptSwipes() {
        store.saveFavorites(emptySet())
        launch()
        swipe(true)
        tab("收藏").assertIsSelected()
        rule.onNodeWithText("暂无收藏的漫画").assertIsDisplayed()
        swipe(true)
        tab("最近阅读").assertIsSelected()
        scenario.close()
        context.getSharedPreferences("zviewer", Context.MODE_PRIVATE).edit().clear().commit()
        launch()
        rule.onNodeWithContentDescription("搜索漫画").assertDoesNotExist()
        rule.onNodeWithText("选择书库目录").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithText("导入已有配置").assertIsDisplayed().assertHasClickAction()
        swipe(true)
        tab("收藏").assertIsSelected()
        swipe(true)
        tab("最近阅读").assertIsSelected()
        rule.onNodeWithText("选择书库目录").assertIsDisplayed()
        rule.onNodeWithText("导入已有配置").assertIsDisplayed()
    }

    @Test fun bottomNavigationJumpsStraightToTheRequestedPage() {
        store.clearProgress()
        launch()
        rule.mainClock.autoAdvance = false

        tab("最近阅读").performClick()
        rule.mainClock.advanceTimeBy(32)
        tab("最近阅读").assertIsSelected()
        rule.onNodeWithText("暂无最近阅读的漫画").assertIsDisplayed()

        tab("书库").performClick()
        rule.mainClock.advanceTimeBy(32)
        tab("书库").assertIsSelected()
        rule.onNodeWithText(book.title).assertIsDisplayed()
    }

    @Test fun emptyIconsAlignAcrossTabsWithEnglishFiltersAndMessages() {
        store.saveFavorites(emptySet())
        store.saveSettings(store.settings().copy(language = AppLanguage.ENGLISH))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.onNodeWithText("Finished").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Finished").performClick().assertIsSelected()
        rule.onNodeWithText("No matching comics").assertIsDisplayed()
        val icon = rule.onNodeWithTag("empty-library-icon")
            .assertWidthIsEqualTo(52.dp).assertHeightIsEqualTo(52.dp)
        val libraryCenter = icon.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y

        tab("Favorites").performClick()
        rule.onNodeWithText("No favorites yet").assertIsDisplayed()
        icon.assertWidthIsEqualTo(52.dp).assertHeightIsEqualTo(52.dp)
        assertEquals(libraryCenter, icon.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y, 1f)

        tab("Recently read").performClick()
        rule.onNodeWithText("No matching comics").assertIsDisplayed()
        rule.onNodeWithText("Unread").assertDoesNotExist()
        icon.assertWidthIsEqualTo(52.dp).assertHeightIsEqualTo(52.dp)
        assertEquals(libraryCenter, icon.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.y, 1f)
    }

    @Test fun swipingFiltersKeepsTheCurrentTabWhenTheRowFits() {
        launch()
        tab("收藏").performClick()
        val filters = rule.onNodeWithTag("library-filters")
        val scrollRange = filters.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertEquals(0f, scrollRange.maxValue(), 0f)
        filters.performTouchInput { swipeLeft() }
        tab("收藏").assertIsSelected()
        filters.performTouchInput { swipeRight() }
        tab("收藏").assertIsSelected()
        assertEquals(0f, scrollRange.value(), 0f)
        rule.onNodeWithText("已读").performClick().assertIsSelected()
        swipe(true)
        tab("最近阅读").assertIsSelected()
    }

    @Test fun partialDragCanBeCancelledAndVerticalScrollDoesNotChangeTab() {
        launch()
        rule.onNodeWithTag("library-pager").performTouchInput {
            down(Offset(width * .8f, centerY))
            moveTo(Offset(width * .55f, centerY), 250)
            moveTo(Offset(width * .8f, centerY), 250)
            up()
        }
        tab("书库").assertIsSelected()
        rule.onNodeWithTag("library-grid-0").performTouchInput { swipeUp() }
        tab("书库").assertIsSelected()
        assertTrue(rule.onNodeWithTag("library-grid-0").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
    }

    @Test fun settingsReturnsToSearchFilterAndSelectedPage() {
        launch()
        swipe(true)
        rule.onNodeWithContentDescription("搜索漫画").performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused().performTextReplacement(book.title)
        rule.onNodeWithText("在读").performClick()
        rule.onNodeWithContentDescription("排序").performClick()
        rule.onNodeWithText("最近修改").performClick()
        rule.onNodeWithContentDescription("设置").performClick()
        rule.onNodeWithContentDescription("返回书库").performClick()
        tab("收藏").assertIsSelected()
        rule.onNode(hasSetTextAction()).assertTextEquals(book.title).assertIsNotFocused()
        rule.onNodeWithText("在读").assertIsSelected()
        rule.onNodeWithContentDescription("取消收藏 ${book.title}").assertIsDisplayed()
        rule.onNodeWithContentDescription("设置").performClick()
        systemBack()
        tab("收藏").assertIsSelected()
        rule.onNodeWithContentDescription("关闭搜索").assertIsDisplayed()
        systemBack()
        rule.onNodeWithContentDescription("关闭搜索").assertDoesNotExist()
    }

    @Test fun searchMovesContentSmoothlyOnEveryTab() {
        launch()
        rule.onNodeWithTag("library-grid-0").performTouchInput {
            swipe(center, center - Offset(0f, 220.dp.toPx()), durationMillis = 700)
        }
        listOf("书库", "收藏", "最近阅读").forEachIndexed { index, title ->
            tab(title).performClick()
            val pager = rule.onNodeWithTag("library-pager")
            val grid = rule.onNodeWithTag("library-grid-$index")
            val original = pager.fetchSemanticsNode().boundsInRoot
            val scroll = grid.fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
            if (index == 0) assertTrue(scroll > 0f)
            rule.mainClock.autoAdvance = false
            rule.onNodeWithContentDescription("搜索漫画").performClick()
            rule.mainClock.advanceTimeBy(96)
            val entering = pager.fetchSemanticsNode().boundsInRoot
            rule.mainClock.advanceTimeBy(80)
            val expanding = pager.fetchSemanticsNode().boundsInRoot
            rule.mainClock.advanceTimeBy(300)
            val expanded = pager.fetchSemanticsNode().boundsInRoot
            assertTrue(entering.top > original.top)
            assertTrue(expanding.top > entering.top)
            assertTrue(expanded.top > expanding.top)
            assertEquals(original.bottom, expanded.bottom, 1f)
            rule.onNodeWithContentDescription("关闭搜索").assertIsDisplayed().performClick()
            rule.mainClock.advanceTimeBy(64)
            val leaving = pager.fetchSemanticsNode().boundsInRoot
            rule.mainClock.advanceTimeBy(64)
            val collapsing = pager.fetchSemanticsNode().boundsInRoot
            assertTrue(leaving.top < expanded.top)
            assertTrue(collapsing.top < leaving.top && collapsing.top > original.top)
            rule.mainClock.advanceTimeBy(300)
            rule.mainClock.autoAdvance = true
            assertEquals(original, pager.fetchSemanticsNode().boundsInRoot)
            assertEquals(scroll, grid.fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value(), .01f)
            rule.onNodeWithContentDescription("关闭搜索").assertDoesNotExist()
            tab(title).assertIsSelected()
        }
    }

    @Test fun searchTransitionCanReverseAndBackClearsQuery() {
        launch()
        val pager = rule.onNodeWithTag("library-pager")
        val original = pager.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("搜索漫画").performClick()
        rule.mainClock.advanceTimeBy(96)
        assertTrue(pager.fetchSemanticsNode().boundsInRoot.top > original.top)
        rule.onNodeWithContentDescription("搜索漫画").performClick()
        rule.mainClock.advanceTimeBy(32)
        rule.onNodeWithContentDescription("搜索漫画").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithContentDescription("关闭搜索").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextReplacement("搜索动效验收_无匹配")
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("没有符合条件的漫画").assertIsDisplayed()
        systemBack()
        rule.mainClock.advanceTimeBy(64)
        assertTrue(pager.fetchSemanticsNode().boundsInRoot.top > original.top)
        rule.mainClock.advanceTimeBy(300)
        rule.mainClock.autoAdvance = true
        assertEquals(original, pager.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithContentDescription("关闭搜索").assertDoesNotExist()
        rule.onNodeWithContentDescription("搜索漫画").performClick()
        rule.onNode(hasSetTextAction()).assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.EditableText,
            androidx.compose.ui.text.AnnotatedString("")))
    }

    @Test fun swipingRightOnSettingsReturnsToLibrary() {
        launch()
        rule.onNodeWithContentDescription("设置").performClick()
        val settings = rule.onNodeWithTag("settings-screen").assertIsDisplayed()
        val original = settings.fetchSemanticsNode().boundsInRoot
        settings.performTouchInput {
            down(Offset(centerX, 48.dp.toPx()))
            moveBy(Offset(30.dp.toPx(), 25.dp.toPx()))
        }
        assertEquals(original, settings.fetchSemanticsNode().boundsInRoot)
        settings.performTouchInput {
            moveBy(Offset(120.dp.toPx(), 0f))
            up()
        }
        assertEquals(original, settings.fetchSemanticsNode().boundsInRoot)
        settings.performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag("library-screen").assertIsDisplayed()
        rule.onNodeWithTag("settings-screen").assertDoesNotExist()
    }

    @Test fun enhancedBackSwipeFinishesEarlierAfterRelease() {
        val moderate = store.settings().copy(animationSpeed = AnimationSpeed.Moderate)
        val enhanced = moderate.copy(animationSpeed = AnimationSpeed.Enhanced)
        val enhancedWithoutPageTransition = enhanced.copy(disabledAnimations = setOf(AnimationEffect.PageTransition))
        for (settingsToTest in listOf(moderate, enhanced, enhancedWithoutPageTransition)) {
            store.saveSettings(settingsToTest)
            launch()
            rule.onNodeWithContentDescription("设置").performClick()
            val settings = rule.onNodeWithTag("settings-screen").assertIsDisplayed()
            rule.mainClock.autoAdvance = false
            try {
                settings.performTouchInput {
                    swipe(Offset(width * .3f, centerY), Offset(width * .66f, centerY), durationMillis = 240)
                }
                rule.mainClock.advanceTimeBy(192)
                if (settingsToTest == enhanced) settings.assertDoesNotExist() else settings.assertExists()
                rule.mainClock.advanceTimeBy(400)
                rule.onNodeWithTag("library-screen").assertIsDisplayed()
            } finally {
                rule.mainClock.autoAdvance = true
                scenario.close()
            }
        }
    }

    @Test fun predictiveBackFollowsProgressAndSettlesOnCancellationOrCommit() {
        store.saveSettings(store.settings().copy(animationSpeed = AnimationSpeed.Enhanced))
        launch()
        rule.onNodeWithContentDescription("设置").performClick()
        val settings = rule.onNodeWithTag("settings-screen")
        val original = settings.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        try {
            repeat(2) { attempt ->
                scenario.onActivity {
                    val dispatcher = it.onBackPressedDispatcher
                    dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(300f, 300f, .4f, BackEventCompat.EDGE_LEFT))
                }
                rule.mainClock.advanceTimeBy(48)
                val dragging = settings.fetchSemanticsNode().boundsInRoot
                assertEquals(original.left + original.width * .4f, dragging.left, 2f)
                scenario.onActivity {
                    if (attempt == 0) it.onBackPressedDispatcher.dispatchOnBackCancelled()
                    else it.onBackPressedDispatcher.onBackPressed()
                }
                rule.mainClock.advanceTimeBy(192)
                if (attempt == 0) assertEquals(original, settings.fetchSemanticsNode().boundsInRoot)
                else settings.assertDoesNotExist()
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun diagnosticsUsesTheSameTransitionAndReturnsOnePageAtATime() {
        launch()
        rule.onNodeWithContentDescription("设置").performClick()
        val settings = rule.onNodeWithTag("settings-screen")
        val diagnostics = rule.onNodeWithTag("settings-diagnostics-screen")
        val original = settings.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithText("诊断").performClick()
            rule.mainClock.advanceTimeBy(160)
            val outgoing = settings.fetchSemanticsNode().boundsInRoot
            val incoming = diagnostics.fetchSemanticsNode().boundsInRoot
            assertTrue(outgoing.height < original.height)
            assertTrue(outgoing.right < original.right)
            assertTrue(incoming.left > original.left && incoming.left < original.right)
            rule.mainClock.advanceTimeBy(400)
        } finally {
            rule.mainClock.autoAdvance = true
        }
        diagnostics.performTouchInput {
            swipe(Offset(width * .4f, centerY), Offset(width * .5f, centerY))
        }.assertIsDisplayed()
        rule.onNodeWithText("查看日志").performClick()
        rule.onNodeWithTag("log-list-screen").assertIsDisplayed()
        scenario.recreate()
        rule.onNodeWithContentDescription("返回诊断").performClick()
        diagnostics.assertIsDisplayed().performTouchInput { swipeRight() }
        settings.assertIsDisplayed()
        diagnostics.assertDoesNotExist()
    }

    @Test fun logScrollWithSidewaysDriftKeepsThePageStill() {
        val directory = File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }
        val file = File(directory, "zviewer-20991231-235959.log")
        file.writeText(List(300) { "诊断日志 ${it + 1}" }.joinToString("\n"))
        try {
            launch()
            rule.onNodeWithContentDescription("设置").performClick()
            rule.onNodeWithText("诊断").performClick()
            rule.onNodeWithText("查看日志").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText(file.name).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(file.name).performClick()
            var scroll: ScrollView? = null
            rule.waitUntil(5_000) {
                scenario.onActivity { activity ->
                    (activity.window.decorView as ViewGroup).descendants.filterIsInstance<ScrollView>()
                        .firstOrNull()?.let { scroll = it }
                }
                scroll != null
            }

            val detail = rule.onNodeWithTag("log-detail-screen")
            val original = detail.fetchSemanticsNode().boundsInRoot
            detail.performTouchInput {
                down(center)
                moveBy(Offset(13.dp.toPx(), -7.dp.toPx()))
            }
            assertEquals(original, detail.fetchSemanticsNode().boundsInRoot)
            detail.performTouchInput {
                moveBy(Offset(8.dp.toPx(), -45.dp.toPx()))
                moveBy(Offset(8.dp.toPx(), -45.dp.toPx()))
            }
            assertEquals(original, detail.fetchSemanticsNode().boundsInRoot)
            scenario.onActivity { assertTrue(checkNotNull(scroll).scrollY > 0) }
            detail.performTouchInput {
                moveBy(Offset(160.dp.toPx(), -20.dp.toPx()))
                moveBy(Offset(0f, -1f), delayMillis = 160)
                up()
            }
            detail.assertIsDisplayed()
            assertEquals(original, detail.fetchSemanticsNode().boundsInRoot)

            detail.performTouchInput { swipeRight() }
            rule.onNodeWithTag("log-list-screen").assertIsDisplayed()
            detail.assertDoesNotExist()
        } finally {
            file.delete()
        }
    }

    @Test fun gridPositionSurvivesTabSwitchSettingsAndRecreation() {
        launch()
        rule.onNodeWithTag("library-grid-0").performTouchInput { swipeUp() }
        val scroll = rule.onNodeWithTag("library-grid-0").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue(scroll > 0f)
        swipe(true)
        swipe(false)
        assertEquals(scroll, rule.onNodeWithTag("library-grid-0").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value(), .01f)
        rule.onNodeWithContentDescription("设置").performClick()
        rule.onNodeWithTag("settings-screen").assertIsDisplayed()
        scenario.recreate()
        rule.onNodeWithContentDescription("返回书库").performClick()
        tab("书库").assertIsSelected()
        assertEquals(scroll, rule.onNodeWithTag("library-grid-0").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange].value(), .01f)
    }

    @Test fun returnToTopFollowsEachTabAndMovesTheManagementButton() {
        store.readLibrary().forEach { store.saveProgress(it.id, 0, 3) }
        store.saveFavorites(store.readLibrary().mapTo(mutableSetOf()) { it.id })
        launch()
        val arrow = rule.onNodeWithContentDescription("回到顶部")
        val close = rule.onNodeWithContentDescription("退出收藏管理")
        rule.onNodeWithContentDescription("切换书库目录").assertDoesNotExist()
        arrow.assertDoesNotExist()
        rule.onNode(hasText(book.title) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
            .performScrollTo().performTouchInput {
                longClick(Offset(centerX, height * .3f))
            }
        val trailingPosition = close.fetchSemanticsNode().boundsInRoot.center.x
        val grid = rule.onNodeWithTag("library-grid-0")
        grid.performTouchInput { swipeUp(durationMillis = 700) }
        arrow.assertIsDisplayed()
        assertEquals(trailingPosition, arrow.fetchSemanticsNode().boundsInRoot.center.x, 1f)
        assertTrue(close.fetchSemanticsNode().boundsInRoot.center.x < trailingPosition)
        tab("收藏").performClick()
        arrow.assertDoesNotExist()
        assertEquals(trailingPosition, close.fetchSemanticsNode().boundsInRoot.center.x, 1f)
        rule.onNodeWithTag("library-grid-1").performTouchInput { swipeUp() }
        arrow.assertIsDisplayed().performClick().assertDoesNotExist()
        tab("最近阅读").performClick()
        arrow.assertDoesNotExist()
        rule.onNodeWithTag("library-grid-2").performTouchInput { swipeUp() }
        arrow.assertIsDisplayed().performClick().assertDoesNotExist()
        tab("书库").performClick()
        arrow.assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        try {
            val leadingPosition = close.fetchSemanticsNode().boundsInRoot.center.x
            arrow.performClick()
            val scroll = grid.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            var movedBeforeTop = false
            for (frame in 1..120) {
                rule.mainClock.advanceTimeByFrame()
                if (scroll.value() == 0f) break
                val position = close.fetchSemanticsNode().boundsInRoot.center.x
                movedBeforeTop = movedBeforeTop || position > leadingPosition + 1f
            }
            assertTrue(movedBeforeTop)
            assertEquals(0f, scroll.value(), .001f)
            arrow.assertDoesNotExist()
            assertEquals(trailingPosition, close.fetchSemanticsNode().boundsInRoot.center.x, 1f)
        } finally {
            rule.mainClock.autoAdvance = true
        }
        close.performClick()
        close.assertDoesNotExist()
    }

    @Test fun settingsAnimationMovesAndScalesBothDirections() {
        launch()
        val original = rule.onNodeWithTag("library-screen").fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("设置").performClick()
        rule.mainClock.advanceTimeBy(160)
        val outgoing = rule.onNodeWithTag("library-screen").fetchSemanticsNode().boundsInRoot
        val incoming = rule.onNodeWithTag("settings-screen").fetchSemanticsNode().boundsInRoot
        assertTrue(outgoing.height < original.height)
        assertTrue(outgoing.height > original.height * .79f)
        assertTrue(outgoing.top > original.top)
        assertTrue(outgoing.right < original.right)
        assertTrue(incoming.left > original.left && incoming.left < original.right)
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithTag("library-screen").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回书库").performClick()
        rule.mainClock.advanceTimeBy(160)
        val returning = rule.onNodeWithTag("library-screen").fetchSemanticsNode().boundsInRoot
        val leaving = rule.onNodeWithTag("settings-screen").fetchSemanticsNode().boundsInRoot
        assertTrue(returning.height < original.height)
        assertTrue(returning.top > original.top)
        assertTrue(leaving.left > original.left && leaving.left < original.right)
        rule.mainClock.advanceTimeBy(400)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("settings-screen").assertDoesNotExist()
        assertEquals(original, rule.onNodeWithTag("library-screen").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun backDuringSettingsEntranceRestoresLibrary() {
        launch()
        swipe(true)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("设置").performClick()
        rule.mainClock.advanceTimeBy(96)
        rule.onNodeWithTag("settings-screen").assertExists()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(600)
        rule.mainClock.autoAdvance = true
        tab("收藏").assertIsSelected()
        rule.onNodeWithTag("settings-screen").assertDoesNotExist()
        rule.onNodeWithContentDescription("设置").performClick()
        rule.onNodeWithContentDescription("返回书库").performClick()
        tab("收藏").assertIsSelected()
    }
}
