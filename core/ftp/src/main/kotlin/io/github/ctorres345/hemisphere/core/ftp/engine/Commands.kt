package io.github.ctorres345.hemisphere.core.ftp.engine

import io.github.ctorres345.hemisphere.core.ftp.files.Refusal
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.ftpserver.command.AbstractCommand
import org.apache.ftpserver.command.Command
import org.apache.ftpserver.command.CommandFactory
import org.apache.ftpserver.command.CommandFactoryFactory
import org.apache.ftpserver.command.impl.ABOR
import org.apache.ftpserver.command.impl.CDUP
import org.apache.ftpserver.command.impl.CWD
import org.apache.ftpserver.command.impl.DELE
import org.apache.ftpserver.command.impl.EPSV
import org.apache.ftpserver.command.impl.FEAT
import org.apache.ftpserver.command.impl.LIST
import org.apache.ftpserver.command.impl.MDTM
import org.apache.ftpserver.command.impl.MFMT
import org.apache.ftpserver.command.impl.MKD
import org.apache.ftpserver.command.impl.MLSD
import org.apache.ftpserver.command.impl.MLST
import org.apache.ftpserver.command.impl.NLST
import org.apache.ftpserver.command.impl.NOOP
import org.apache.ftpserver.command.impl.OPTS
import org.apache.ftpserver.command.impl.PASS
import org.apache.ftpserver.command.impl.PASV
import org.apache.ftpserver.command.impl.PORT
import org.apache.ftpserver.command.impl.PWD
import org.apache.ftpserver.command.impl.QUIT
import org.apache.ftpserver.command.impl.REST
import org.apache.ftpserver.command.impl.RETR
import org.apache.ftpserver.command.impl.RMD
import org.apache.ftpserver.command.impl.RNFR
import org.apache.ftpserver.command.impl.RNTO
import org.apache.ftpserver.command.impl.SIZE
import org.apache.ftpserver.command.impl.STRU
import org.apache.ftpserver.command.impl.SYST
import org.apache.ftpserver.command.impl.TYPE
import org.apache.ftpserver.command.impl.USER
import org.apache.ftpserver.ftplet.DataConnectionFactory
import org.apache.ftpserver.ftplet.DataType
import org.apache.ftpserver.ftplet.DefaultFtpReply
import org.apache.ftpserver.ftplet.FtpReply
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.impl.FtpIoSession
import org.apache.ftpserver.impl.FtpServerContext
import org.apache.ftpserver.message.MessageResource
import java.io.IOException

/**
 * The commands the server knows, by name: what a file manager or an FTP app uses. Any other one FtpServer brings
 * (`SITE`, `AUTH`, `APPE`, `MD5`) is refused, also one that a later version adds.
 * `EPRT` too: it takes a host name, which FtpServer looks up on the internet. `PORT` takes numbers only.
 */
internal fun commandFactory(): CommandFactory =
    CommandFactoryFactory()
        .apply {
            isUseDefaultCommands = false
            commandMap = commands().mapValues { (_, command) -> LiveCommand(command) }
        }.createCommandFactory()

private fun commands(): Map<String, Command> =
    mapOf(
        "USER" to USER(),
        "PASS" to PASS(),
        "QUIT" to QUIT(),
        "NOOP" to NOOP(),
        "SYST" to SYST(),
        "FEAT" to FEAT(),
        "OPTS" to OPTS(),
        "TYPE" to TYPE(),
        "STRU" to STRU(),
        "PWD" to PWD(),
        "CWD" to CWD(),
        "CDUP" to CDUP(),
        "PASV" to PASV(),
        "EPSV" to EPSV(),
        "PORT" to PORT(),
        "LIST" to ListCommand(LIST()),
        "NLST" to ListCommand(NLST()),
        "MLSD" to ListCommand(MLSD()),
        "MLST" to MLST(),
        "SIZE" to SIZE(),
        "MDTM" to MDTM(),
        "MFMT" to MFMT(),
        "REST" to REST(),
        "RETR" to RetrieveCommand(),
        "STOR" to StoreCommand(),
        "ABOR" to AbortCommand(),
        "DELE" to DELE(),
        "MKD" to MKD(),
        "RMD" to RMD(),
        "RNFR" to RNFR(),
        "RNTO" to RNTO(),
    )

/** What [commandFactory] can do, for `FEAT`: FtpServer's own text names commands that are left out. */
internal class Messages(
    private val original: MessageResource,
) : MessageResource by original {
    override fun getMessage(
        code: Int,
        subId: String?,
        language: String?,
    ): String? =
        if (code == FtpReply.REPLY_211_SYSTEM_STATUS_REPLY && subId == "FEAT") {
            FEATURES
        } else {
            original.getMessage(code, subId, language)
        }

    private companion object {
        const val FEATURES =
            "Extensions supported\n SIZE\n MDTM\n MFMT\n REST STREAM\n MLST Size;Modify;Type;Perm\n" +
                " EPSV\n UTF8\n TVFS\nEnd"
    }
}

/**
 * Leaves out what a client sent before it was gone. FtpServer runs all of it, and each wrong password makes a thread
 * wait 2 seconds: a client that sends thousands and leaves would keep the threads from everyone for hours.
 */
private class LiveCommand(
    private val command: Command,
) : Command {
    override fun execute(
        session: FtpIoSession,
        context: FtpServerContext,
        request: FtpRequest,
    ) {
        if (session.isConnected && !session.isClosing) command.execute(session, context, request)
    }
}

/**
 * Lists a folder, or the names in it that fit a pattern such as `*.gba`. FtpServer tries every way to fit a pattern to
 * a name: with many `*` one long name takes it years, on a thread that nothing can stop.
 * So a pattern may have two (`*.*`).
 */
private class ListCommand(
    private val list: Command,
) : Command {
    override fun execute(
        session: FtpIoSession,
        context: FtpServerContext,
        request: FtpRequest,
    ) {
        if (request.argument.orEmpty().count { it == '*' } <= MAX_STARS) {
            list.execute(session, context, request)
        } else {
            session.resetState()
            session.write(
                DefaultFtpReply(FtpReply.REPLY_501_SYNTAX_ERROR_IN_PARAMETERS_OR_ARGUMENTS, "Use two * at most."),
            )
            session.dataConnection.closeDataConnection()
        }
    }

    private companion object {
        const val MAX_STARS = 2
    }
}

/** Resumes at a byte, whatever type of transfer the client asked for: [SocketData] changes no byte. */
private class RetrieveCommand : RETR() {
    override fun execute(
        session: FtpIoSession,
        context: FtpServerContext,
        request: FtpRequest,
    ) {
        session.dataType = DataType.BINARY
        super.execute(session, context, request)
    }
}

/** [SessionWatch] has ended the transfer already. This comes after it, and before the next one. */
private class AbortCommand : ABOR() {
    override fun execute(
        session: FtpIoSession,
        context: FtpServerContext,
        request: FtpRequest,
    ) {
        super.execute(session, context, request)
        SessionWatch.of(session).isAborted = false
    }
}

/** Takes an upload. The file is there only when the client gets the reply 226. */
private class StoreCommand : AbstractCommand() {
    override fun execute(
        session: FtpIoSession,
        context: FtpServerContext,
        request: FtpRequest,
    ) {
        val watch = SessionWatch.of(session)
        try {
            val name = request.argument
            val reply =
                when {
                    name == null -> {
                        DefaultFtpReply(FtpReply.REPLY_501_SYNTAX_ERROR_IN_PARAMETERS_OR_ARGUMENTS, "No file name.")
                    }

                    // The rest of a cut upload has nothing to go after: its first part is not kept.
                    session.fileOffset != 0L -> {
                        DefaultFtpReply(REPLY_554_NO_RESTART, "Send the whole file again.")
                    }

                    else -> {
                        store(session, watch, session.fileSystemView.getFile(name) as SharedFile)
                    }
                }
            session.write(reply)
        } finally {
            session.resetState()
            session.dataConnection.closeDataConnection()
            watch.isAborted = false
        }
    }

    private fun store(
        session: FtpIoSession,
        watch: SessionWatch,
        file: SharedFile,
    ): FtpReply {
        // Taken here: this thread holds the session's lock, and the file is written on another one.
        val ports = session.dataConnection
        val graceMs = if (file.doesExist()) GRACE_REPLACING_MS else GRACE_MS
        var hasData = true
        val refusal =
            file.receive { sink ->
                session.write(DefaultFtpReply(FtpReply.REPLY_150_FILE_STATUS_OKAY, "Ready for the file."))
                val data = connect(ports)
                hasData = data != null
                data != null && data.receive(sink) && session.isStillThere(watch, graceMs)
            }
        return if (hasData) {
            replyTo(refusal)
        } else {
            DefaultFtpReply(FtpReply.REPLY_425_CANT_OPEN_DATA_CONNECTION, "No data connection.")
        }
    }

    private fun connect(ports: DataConnectionFactory): SocketData? =
        try {
            ports.openConnection() as SocketData
        } catch (
            @Suppress("SwallowedException") e: IOException, // the client never connected, or is gone
        ) {
            null
        }

    /**
     * Whether the client still waits for the reply. FTP has no other sign that a file is complete: when a client is
     * killed, its upload ends as a complete one does, but its other connection ends too, a moment before or after.
     */
    private fun FtpIoSession.isStillThere(
        watch: SessionWatch,
        graceMs: Long,
    ): Boolean {
        val end = System.nanoTime() + graceMs * NANOS_PER_MS
        while (isConnected && !isClosing && !watch.isAborted) {
            if (System.nanoTime() >= end) return true
            Thread.sleep(LOOK_MS)
        }
        return false
    }

    private fun replyTo(refusal: Refusal?): FtpReply =
        when (refusal) {
            null -> {
                DefaultFtpReply(FtpReply.REPLY_226_CLOSING_DATA_CONNECTION, "The file is saved.")
            }

            Refusal.Cut -> {
                DefaultFtpReply(
                    FtpReply.REPLY_426_CONNECTION_CLOSED_TRANSFER_ABORTED,
                    "Cut: nothing was saved.",
                )
            }

            Refusal.ReadOnly -> {
                notTaken("Changes are not allowed. Turn them on in Hemisphere.")
            }

            Refusal.InUse -> {
                DefaultFtpReply(FtpReply.REPLY_450_REQUESTED_FILE_ACTION_NOT_TAKEN, "The file is in use.")
            }

            is Refusal.Failed -> {
                replyTo(refusal.error)
            }
        }

    private fun replyTo(error: FsError): FtpReply =
        when (error) {
            FsError.NoSpace, FsError.FileTooLarge -> {
                DefaultFtpReply(FtpReply.REPLY_552_REQUESTED_FILE_ACTION_ABORTED_EXCEEDED_STORAGE, "It does not fit.")
            }

            FsError.InvalidName -> {
                DefaultFtpReply(
                    FtpReply.REPLY_553_REQUESTED_ACTION_NOT_TAKEN_FILE_NAME_NOT_ALLOWED,
                    "Name not allowed.",
                )
            }

            else -> {
                notTaken("The file could not be saved.")
            }
        }

    private fun notTaken(why: String) = DefaultFtpReply(FtpReply.REPLY_550_REQUESTED_ACTION_NOT_TAKEN, why)

    private companion object {
        const val REPLY_554_NO_RESTART = 554
        const val LOOK_MS = 10L
        const val NANOS_PER_MS = 1_000_000L

        /** Each upload waits this long, so many small files take longer. */
        const val GRACE_MS = 100L

        /** The old file is gone for good after it. Long enough for Wi-Fi to send a lost packet again. */
        const val GRACE_REPLACING_MS = 400L
    }
}
