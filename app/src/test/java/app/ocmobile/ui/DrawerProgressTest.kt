package app.ocmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerProgressTest {
    @Test fun wideClosedZeroOffsetStaysClosed() =
        assertEquals(0f, drawerUiProgress(wide = true, isOpen = false, offset = 0f, sheetW = 1000f), 0.001f)
    @Test fun wideOpenStaysClosed() =
        assertEquals(0f, drawerUiProgress(wide = true, isOpen = true, offset = 0f, sheetW = 1000f), 0.001f)
    @Test fun wideNaNOffsetStaysClosed() =
        assertEquals(0f, drawerUiProgress(wide = true, isOpen = false, offset = Float.NaN, sheetW = 1000f), 0.001f)
    @Test fun wideIgnoresPull() =
        assertEquals(0f, drawerUiProgress(wide = true, isOpen = false, offset = 0f, sheetW = 1000f, pull = 0.8f), 0.001f)
    @Test fun compactClosedFullOffsetIsZero() =
        assertEquals(0f, drawerUiProgress(wide = false, isOpen = false, offset = -940f, sheetW = 940f), 0.001f)
    @Test fun compactOpenZeroOffsetIsOne() =
        assertEquals(1f, drawerUiProgress(wide = false, isOpen = true, offset = 0f, sheetW = 940f), 0.001f)
    @Test fun compactClosedHalfOffsetIsHalf() =
        assertEquals(0.5f, drawerUiProgress(wide = false, isOpen = false, offset = -470f, sheetW = 940f), 0.001f)
    @Test fun compactClosedZeroSheetIsZero() =
        assertEquals(0f, drawerUiProgress(wide = false, isOpen = false, offset = 0f, sheetW = 0f), 0.001f)
    @Test fun compactOpenZeroSheetIsOne() =
        assertEquals(1f, drawerUiProgress(wide = false, isOpen = true, offset = 0f, sheetW = 0f), 0.001f)
    @Test fun compactClosedNaNOffsetIsZero() =
        assertEquals(0f, drawerUiProgress(wide = false, isOpen = false, offset = Float.NaN, sheetW = 940f), 0.001f)
    @Test fun compactPullCounts() =
        assertEquals(0.8f, drawerUiProgress(wide = false, isOpen = false, offset = -940f, sheetW = 940f, pull = 0.8f), 0.001f)
}
