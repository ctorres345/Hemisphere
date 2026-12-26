package io.github.ctorres345.hemisphere.core.ftp.engine

import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.ftp.files.Refusal
import io.github.ctorres345.hemisphere.core.ftp.files.SharedEntry
import io.github.ctorres345.hemisphere.core.ftp.files.SharedPaths
import io.github.ctorres345.hemisphere.core.model.Entry
import org.apache.ftpserver.ftplet.FileSystemFactory
import org.apache.ftpserver.ftplet.FileSystemView
import org.apache.ftpserver.ftplet.FtpFile
import org.apache.ftpserver.ftplet.User
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant

/** The shared folder as FtpServer sees it, with each client's current folder. */
internal class SharedFileSystem(
    private val share: Share,
) : FileSystemFactory {
    override fun createFileSystemView(user: User): FileSystemView =
        object : FileSystemView {
            private var current = emptyList<String>()

            override fun getHomeDirectory(): FtpFile = file(emptyList())

            override fun getWorkingDirectory(): FtpFile = file(current)

            override fun changeWorkingDirectory(dir: String): Boolean {
                val names = SharedPaths.resolve(current, dir)
                val isFolder = file(names).isDirectory
                if (isFolder) current = names
                return isFolder
            }

            override fun getFile(file: String): FtpFile = file(SharedPaths.resolve(current, file))

            override fun isRandomAccessible(): Boolean = true

            override fun dispose() = Unit
        }

    private fun file(names: List<String>) = SharedFile(share, names, share.find(names))
}

/**
 * One place in the shared folder, as it was when a command asked for it. [found] is null when nothing is there, or
 * nothing that a client may see: both look the same.
 */
internal class SharedFile(
    private val share: Share,
    val names: List<String>,
    private val found: SharedEntry?,
) : FtpFile {
    override fun getAbsolutePath(): String = SharedPaths.toText(names)

    override fun getName(): String = names.lastOrNull() ?: "/"

    /** Only what FtpServer would leave out of a listing. A dot file is the user's own, so it is listed. */
    override fun isHidden(): Boolean = false

    override fun isDirectory(): Boolean = found?.entry?.kind == Entry.Kind.Folder

    override fun isFile(): Boolean = found?.entry?.kind == Entry.Kind.File

    override fun doesExist(): Boolean = found != null

    override fun isReadable(): Boolean = found != null

    override fun isWritable(): Boolean = share.allowsChanges

    override fun isRemovable(): Boolean = share.allowsChanges && names.isNotEmpty()

    override fun getOwnerName(): String = OWNER

    override fun getGroupName(): String = OWNER

    override fun getLinkCount(): Int = 1

    override fun getLastModified(): Long = found?.entry?.modified?.toEpochMilli() ?: 0

    override fun setLastModified(time: Long): Boolean = share.setModified(names, Instant.ofEpochMilli(time))

    override fun getSize(): Long = found?.entry?.size ?: 0

    override fun getPhysicalFile(): Any = names

    override fun mkdir(): Boolean = share.createFolder(names)

    override fun delete(): Boolean = share.delete(names)

    override fun move(destination: FtpFile): Boolean = share.move(names, (destination as SharedFile).names)

    /** Throws when the folder cannot be read, so the client is told, and does not take it for an empty one. */
    override fun listFiles(): List<FtpFile> =
        share.list(found ?: throw IOException("not found")).map { SharedFile(share, names + it.entry.name, it) }

    /** [StoreCommand] writes files: FtpServer's own cannot say that an upload was cut. */
    override fun createOutputStream(offset: Long): OutputStream = throw IOException("not used")

    /** Takes the bytes that [transfer] writes, which returns whether it got all of the file. */
    fun receive(transfer: (Sink) -> Boolean): Refusal? = share.receive(names, transfer)

    override fun createInputStream(offset: Long): InputStream =
        share.read(found ?: throw IOException("not found"), offset)

    override fun equals(other: Any?): Boolean = other is SharedFile && other.names == names

    override fun hashCode(): Int = names.hashCode()

    private companion object {
        const val OWNER = "hemisphere"
    }
}
