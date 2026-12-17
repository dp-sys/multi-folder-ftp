package io.github.dp_sys.multifolderftp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeNoException
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileSharePathResolverTest {
    @Test
    fun resolvesPathsUnderTheSelectedShareRoot() {
        val root = Files.createTempDirectory("ftp-share").toFile()
        try {
            val resolver = FileSharePathResolver(root.path)
            assertEquals(root.canonicalFile, resolver.resolve(emptyList()))
            assertEquals(File(root, "Photos/image.jpg").canonicalFile, resolver.resolve(listOf("Photos", "image.jpg")))
            assertNull(resolver.resolve(listOf("..", "private")))
            assertNull(resolver.resolve(listOf("Photos", "..", "..", "private")))
            assertNull(resolver.resolve(listOf("Photos\\..\\private")))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsSymlinksThatEscapeTheSelectedShareRoot() {
        val root = Files.createTempDirectory("ftp-share-root").toFile()
        val outside = Files.createTempDirectory("ftp-share-outside").toFile()
        val link = root.toPath().resolve("outside")
        try {
            try {
                Files.createSymbolicLink(link, outside.toPath())
            } catch (error: Exception) {
                assumeNoException(error)
            }
            assertNull(FileSharePathResolver(root.path).resolve(listOf("outside", "secret.txt")))
        } finally {
            Files.deleteIfExists(link)
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }
}
