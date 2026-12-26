package io.github.ctorres345.hemisphere.core.model

/** The user name of the FTP server. It is no secret: the password is ([FtpSettings] never holds it). */
const val FTP_USER_NAME = "hemisphere"

/**
 * What the user chose for the FTP server (architecture §4a). It shares [folder] and all in it, read only until
 * [allowsChanges]. [port] is the one it tries first: when another app has it, the server takes a free one.
 */
data class FtpSettings(
    val folder: FsPath? = null,
    val allowsChanges: Boolean = false,
    val port: Int = DEFAULT_PORT,
) {
    companion object {
        /** Android gives no app the ports under 1024, so not the usual 21. */
        const val DEFAULT_PORT = 2121

        val PORTS = 1024..65_535
    }
}

/** What the FTP server does now. */
sealed interface FtpServerState {
    /** No port is open. [reason] says why it stopped or did not start; null when it was not started yet. */
    data class Off(
        val reason: FtpOffReason? = null,
    ) : FtpServerState

    data object Starting : FtpServerState

    /** Another device can connect to [address] at [port]. [clients] are the addresses of those logged in. */
    data class On(
        val address: String,
        val port: Int,
        val clients: List<String> = emptyList(),
    ) : FtpServerState {
        /** What the user types on the computer. */
        val url: String get() = "ftp://$address:$port"
    }
}

/** Why the FTP server is off. */
enum class FtpOffReason {
    /** The user stopped it. */
    Stopped,

    /** The Wi-Fi or Ethernet network it was on is gone, or gave the device another address. */
    NetworkGone,

    /** Nobody was connected for a while. */
    Idle,

    /** Android ended the service that keeps it running. */
    System,

    /** It did not start: there is no Wi-Fi or Ethernet network. */
    NoNetwork,

    /** It did not start: Android 17 and newer ask the user before an app talks to devices nearby. */
    NoLocalNetworkAccess,

    /** It did not start: the user picked no folder yet. */
    NoFolder,

    /** It did not start: the shared folder cannot be opened, as when its card is out. */
    FolderUnavailable,

    /** It did not start, or broke, for another reason. */
    Failed,
}
