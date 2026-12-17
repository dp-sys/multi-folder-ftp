package io.github.dp_sys.multifolderftp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualPathResolverTest {
    private val resolver = VirtualPathResolver(listOf("Photos", "SD Card"))

    @Test
    fun mapsEachSharedFolderToItsVirtualTopLevelPath() {
        assertEquals("/Photos/2026/image.jpg", resolver.normalize("2026/image.jpg", "/Photos"))
        assertEquals("Photos", resolver.sharedRootFor("/Photos/2026/image.jpg"))
        assertEquals("SD Card", resolver.sharedRootFor("/SD Card"))
        assertNull(resolver.sharedRootFor("/Photos-elsewhere/file"))
    }

    @Test
    fun normalizesRelativeAndParentPathsWithoutLeavingTheVirtualRoot() {
        assertEquals("/Photos/sub", resolver.normalize("../sub", "/Photos/old"))
        assertNull(resolver.normalize("../../private", "/Photos"))
        assertNull(resolver.normalize("/Photos/../../private"))
        assertNull(resolver.normalize("/Photos\\..\\private"))
        assertEquals("/", resolver.normalize("/"))
        assertTrue(resolver.isVirtualRoot("/one/.."))
        assertNull(resolver.sharedRootFor("/Photos/../Private"))
        assertNull(resolver.sharedRootFor("/../../Photos"))
    }

    @Test
    fun acceptsWindowsSafeUnicodeNamesAndRejectsPathComponents() {
        assertTrue(VirtualPathResolver.isValidSharedName("旅行資料"))
        assertFalse(VirtualPathResolver.isValidSharedName("../private"))
        assertFalse(VirtualPathResolver.isValidSharedName("name."))
        assertFalse(VirtualPathResolver.isValidSharedName("a\\b"))
        assertFalse(VirtualPathResolver.isValidSharedName("CON"))
        assertFalse(VirtualPathResolver.isValidSharedName("nul.txt"))
    }
}
