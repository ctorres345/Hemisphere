package io.github.ctorres345.hemisphere.core.model

/** One storage root with what it allows and what it can do. */
data class Volume(
    val id: VolumeId,
    val label: String,
    val kind: Kind,
    val limits: VolumeLimits = VolumeLimits.NONE,
    val capabilities: Capabilities = Capabilities.NONE,
    val access: Access = Access.Ready,
) {
    enum class Kind { Internal, SdCard, Usb, GrantedFolder }

    /** Whether the app can browse the volume now (architecture §3, "Providers in the MVP"). */
    enum class Access {
        /** Its provider is ready: listing and writing go through it. */
        Ready,

        /**
         * Mounted, but no provider serves it yet: on Android 11+ its path is not both readable
         * and writable, so it needs a SAF grant; on Android 8 to 10 it waits for the legacy
         * provider. Until then its provider is `AccessDenied`, and the UI offers "Grant access".
         */
        NeedsGrant,
    }
}

/** The volume's root path, carrying its case and id flags, so every path on it keys the same way. */
fun Volume.root(): FsPath = FsPath.root(id, limits.caseInsensitive, capabilities.idAddressed)
