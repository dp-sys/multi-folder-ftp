package io.github.dp_sys.multifolderftp

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.apache.ftpserver.ftplet.FileSystemFactory
import org.apache.ftpserver.ftplet.FileSystemView
import org.apache.ftpserver.ftplet.FtpException
import org.apache.ftpserver.ftplet.FtpFile
import org.apache.ftpserver.ftplet.User
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

class SafFileSystemFactory(
    context: Context,
    private val folders: List<SharedFolder>
) : FileSystemFactory {
    private val resolver: ContentResolver = context.contentResolver
    private val folderAccess = folders.associate { it.name to SafTreeAccess(resolver, it) }
    private val pathResolver = VirtualPathResolver(folders.map { it.name })

    override fun createFileSystemView(user: User): FileSystemView = SafFileSystemView()

    private inner class SafFileSystemView : FileSystemView {
        private var workingDirectory = "/"

        override fun getHomeDirectory(): FtpFile = SafFtpFile("/")

        override fun getWorkingDirectory(): FtpFile = SafFtpFile(workingDirectory)

        override fun changeWorkingDirectory(dir: String): Boolean {
            val normalized = pathResolver.normalize(dir, workingDirectory) ?: return false
            val target = SafFtpFile(normalized)
            if (!target.doesExist() || !target.isDirectory) return false
            workingDirectory = normalized
            return true
        }

        override fun getFile(file: String): FtpFile {
            val normalized = pathResolver.normalize(file, workingDirectory) ?: return SafFtpFile("")
            return SafFtpFile(normalized)
        }

        override fun isRandomAccessible(): Boolean = true

        override fun dispose() = Unit
    }

    private inner class SafFtpFile(private val virtualPath: String) : FtpFile {
        private val segments = virtualPath.split('/').filter(String::isNotEmpty)
        private val virtualRoot = virtualPath == "/"
        private val shareName = segments.firstOrNull()
        private val access = shareName?.let(folderAccess::get)
        private val withinShare = segments.drop(1)

        private fun entry(): DocumentEntry? = access?.find(withinShare)
        private fun parentUri(): Uri? = access?.parentOf(withinShare)

        override fun getAbsolutePath(): String = virtualPath

        override fun getName(): String = segments.lastOrNull() ?: "/"

        override fun isHidden(): Boolean = false

        override fun isDirectory(): Boolean {
            if (virtualRoot) return true
            if (segments.size == 1 && access != null) return true
            return entry()?.isDirectory == true
        }

        override fun isFile(): Boolean = !isDirectory() && doesExist()

        override fun doesExist(): Boolean =
            virtualRoot || (segments.size == 1 && access != null) || entry() != null

        override fun isReadable(): Boolean = doesExist()

        override fun isWritable(): Boolean =
            !virtualRoot && access != null && !access.folder.readOnly &&
                withinShare.isNotEmpty() && parentUri()?.let(access::isDirectory) == true

        override fun isRemovable(): Boolean = isWritable() && entry() != null

        override fun getOwnerName(): String = ""

        override fun getGroupName(): String = ""

        override fun getLinkCount(): Int = 1

        override fun getLastModified(): Long = entry()?.lastModified ?: 0L

        override fun setLastModified(time: Long): Boolean = false

        override fun getSize(): Long = entry()?.size ?: 0L

        override fun getPhysicalFile(): Any = entry()?.uri?.toString() ?: virtualPath

        override fun mkdir(): Boolean {
            if (!isWritable() || entry() != null) return false
            val parent = parentUri() ?: return false
            return access!!.create(parent, getName(), DocumentsContract.Document.MIME_TYPE_DIR) != null
        }

        override fun delete(): Boolean {
            if (!isRemovable()) return false
            val document = entry()?.uri ?: return false
            return access!!.delete(document)
        }

        override fun move(destination: FtpFile): Boolean {
            if (destination !is SafFtpFile ||
                !isRemovable() ||
                !destination.isWritable() ||
                destination.entry() != null ||
                access?.folder?.treeUri != destination.access?.folder?.treeUri
            ) {
                return false
            }
            val source = entry()?.uri ?: return false
            val sourceParent = parentUri() ?: return false
            val destinationParent = destination.parentUri() ?: return false
            return access!!.move(source, sourceParent, destinationParent, getName(), destination.getName())
        }

        override fun listFiles(): List<SafFtpFile>? {
            if (!isDirectory() || !doesExist()) return null
            if (virtualRoot) {
                return Collections.unmodifiableList(folders.map { SafFtpFile("/${it.name}") })
            }
            val document = entry()?.uri ?: return null
            val children = access?.children(document) ?: return null
            val files: List<SafFtpFile> = children.map { child ->
                SafFtpFile(if (virtualPath == "/") "/${child.name}" else "$virtualPath/${child.name}")
            }
            return Collections.unmodifiableList(files)
        }

        override fun createOutputStream(offset: Long): OutputStream {
            if (offset < 0) throw IOException("The upload offset cannot be negative.")
            if (!isWritable()) throw IOException("The target is read-only or its parent is unavailable.")
            val current = entry()?.uri
            if (offset > 0 && current == null) throw IOException("Cannot resume an upload to a missing file.")
            val document = current ?: access!!.create(
                parentUri() ?: throw IOException("The parent directory is unavailable."),
                getName(),
                "application/octet-stream"
            ) ?: throw IOException("The storage provider could not create the file.")

            val stream = if (offset == 0L) {
                resolver.openOutputStream(document, "wt")
                    ?: throw IOException("The storage provider did not open the output stream.")
            } else {
                val descriptor = resolver.openFileDescriptor(document, "rw")
                    ?: throw IOException("The storage provider did not open the file.")
                seek(descriptor, offset)
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
            }
            return BufferedOutputStream(stream, TRANSFER_BUFFER_SIZE)
        }

        override fun createInputStream(offset: Long): InputStream {
            if (offset < 0) throw IOException("The download offset cannot be negative.")
            if (!doesExist() || isDirectory()) throw IOException("The target is not a readable file.")
            val document = entry()?.uri ?: throw IOException("The file is unavailable.")
            val stream = if (offset == 0L) {
                resolver.openInputStream(document)
                    ?: throw IOException("The storage provider did not open the input stream.")
            } else {
                val descriptor = resolver.openFileDescriptor(document, "r")
                    ?: throw IOException("The storage provider did not open the file.")
                seek(descriptor, offset)
                ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            }
            return BufferedInputStream(stream, TRANSFER_BUFFER_SIZE)
        }

        private fun seek(descriptor: ParcelFileDescriptor, offset: Long) {
            try {
                Os.lseek(descriptor.fileDescriptor, offset, OsConstants.SEEK_SET)
            } catch (error: Exception) {
                descriptor.close()
                throw IOException("The storage provider does not support resumed transfers.", error)
            }
        }
    }

    private data class DocumentEntry(
        val name: String,
        val uri: Uri,
        val isDirectory: Boolean,
        val size: Long,
        val lastModified: Long
    )

    private class SafTreeAccess(
        private val resolver: ContentResolver,
        val folder: SharedFolder
    ) {
        private val treeUri = Uri.parse(folder.treeUri)
        private val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        private val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocumentId)
        private val listings = ConcurrentHashMap<String, CachedListing>()

        fun find(segments: List<String>): DocumentEntry? {
            var parent = rootUri
            var found: DocumentEntry? = null
            for (segment in segments) {
                found = children(parent).firstOrNull { it.name == segment } ?: return null
                parent = found.uri
            }
            return found ?: DocumentEntry(
                folder.name,
                rootUri,
                true,
                0L,
                0L
            ).takeIf { segments.isEmpty() }
        }

        fun parentOf(segments: List<String>): Uri? {
            if (segments.isEmpty()) return null
            return find(segments.dropLast(1))?.uri
                ?: if (segments.size == 1) rootUri else null
        }

        fun isDirectory(uri: Uri): Boolean {
            if (uri == rootUri) return true
            return queryDocument(uri)?.isDirectory == true
        }

        fun children(parent: Uri): List<DocumentEntry> {
            val key = parent.toString()
            val now = System.currentTimeMillis()
            listings[key]?.takeIf { now - it.createdAt < CACHE_TTL_MILLIS }?.let { return it.children }
            return try {
                val parentId = DocumentsContract.getDocumentId(parent)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                val entries = mutableListOf<DocumentEntry>()
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                    val modifiedColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(idColumn) ?: continue
                        val name = cursor.getString(nameColumn) ?: continue
                        val mimeType = cursor.getString(mimeColumn)
                        entries += DocumentEntry(
                            name = name,
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                            isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR,
                            size = if (cursor.isNull(sizeColumn)) 0L else cursor.getLong(sizeColumn),
                            lastModified = if (cursor.isNull(modifiedColumn)) 0L else cursor.getLong(modifiedColumn)
                        )
                    }
                } ?: throw IOException("The storage provider returned no folder listing.")
                val immutable = entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                listings[key] = CachedListing(now, immutable)
                immutable
            } catch (error: Exception) {
                Log.e(TAG, "Unable to list shared folder ${folder.name}", error)
                emptyList()
            }
        }

        fun create(parent: Uri, name: String, mimeType: String): Uri? = try {
            DocumentsContract.createDocument(resolver, parent, mimeType, name).also {
                invalidate(parent)
                if (it == null) Log.e(TAG, "Storage provider did not create $name in ${folder.name}")
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to create $name in ${folder.name}", error)
            null
        }

        fun delete(uri: Uri): Boolean = try {
            val deleted = DocumentsContract.deleteDocument(resolver, uri)
            if (!deleted) Log.e(TAG, "Storage provider did not delete $uri")
            invalidateAll()
            deleted
        } catch (error: Exception) {
            Log.e(TAG, "Unable to delete $uri", error)
            false
        }

        fun move(
            source: Uri,
            sourceParent: Uri,
            destinationParent: Uri,
            sourceName: String,
            destinationName: String
        ): Boolean = try {
            val moved = if (sourceParent == destinationParent) {
                if (sourceName == destinationName) null
                else DocumentsContract.renameDocument(resolver, source, destinationName)
            } else {
                val relocated = DocumentsContract.moveDocument(resolver, source, sourceParent, destinationParent)
                if (relocated != null && sourceName != destinationName) {
                    DocumentsContract.renameDocument(resolver, relocated, destinationName)
                } else {
                    relocated
                }
            }
            if (moved == null) {
                Log.e(TAG, "Storage provider did not move $source")
                false
            } else {
                invalidateAll()
                true
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to move $source", error)
            false
        }

        private fun queryDocument(uri: Uri): DocumentEntry? = try {
            resolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val name = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                    ?: return null
                DocumentEntry(
                    name = name,
                    uri = uri,
                    isDirectory = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)) ==
                        DocumentsContract.Document.MIME_TYPE_DIR,
                    size = cursor.getLong(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)),
                    lastModified = cursor.getLong(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED))
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read document $uri", error)
            null
        }

        private fun invalidate(parent: Uri) {
            listings.remove(parent.toString())
        }

        private fun invalidateAll() = listings.clear()

        private data class CachedListing(val createdAt: Long, val children: List<DocumentEntry>)
    }

    companion object {
        private const val TAG = "SafFtpFileSystem"
        private const val TRANSFER_BUFFER_SIZE = 64 * 1024
        private const val CACHE_TTL_MILLIS = 1500L
    }
}
