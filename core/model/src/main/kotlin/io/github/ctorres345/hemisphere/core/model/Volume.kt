package io.github.ctorres345.hemisphere.core.model

/**
 * One storage root with what it allows and what it can do. [matchedByCapacity] is set for a removable volume
 * without a UUID: its [id] was picked by capacity alone, so it may be another card (architecture §3).
 * [pickedFolder] is the folder in it, or its root, that the user picked in the system's folder picker: there
 * browsing starts while the app has no storage access. Null when the user picked none.
 * [away] is true for a folder granted by hand that cannot be read because its card is out, or not known yet.
 */
data class Volume(
    val id: VolumeId,
    val label: String,
    val kind: Kind,
    val limits: VolumeLimits = VolumeLimits.NONE,
    val capabilities: Capabilities = Capabilities.NONE,
    val access: Access = Access.Ready,
    val matchedByCapacity: Boolean = false,
    val pickedFolder: FsPath? = null,
    val away: Boolean = false,
) {
    enum class Kind {
        Internal,
        SdCard,
        Usb,
        GrantedFolder,
        ;

        /** An SD card or USB drive: a volume that mounts and unmounts. */
        val removable: Boolean get() = this == SdCard || this == Usb
    }

    /** Whether the app can browse the volume now (architecture §3, "Providers in the MVP"). */
    enum class Access {
        /** Its provider is ready: listing and writing go through it. */
        Ready,

        /**
         * Mounted, but no provider serves it yet: its path is not readable (or, on Android 11+,
         * not writable), so it needs a SAF grant; or internal storage without storage access. Until
         * then its provider is `AccessDenied`, and the UI offers "Grant access".
         */
        NeedsGrant,

        /**
         * Android 8 to 10: browsable by path, but every change is `ReadOnly` until its volume-root
         * SAF grant arrives, so the UI offers "Grant access" too.
         */
        ReadOnly,
        ;

        /** The app can list it now: [Ready] or [ReadOnly]. */
        val browsable: Boolean get() = this != NeedsGrant
    }
}

/** The volume's root path, carrying its case and id flags, so every path on it keys the same way. */
fun Volume.root(): FsPath = FsPath.root(id, limits.caseInsensitive, capabilities.idAddressed)
