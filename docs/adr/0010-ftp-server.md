---
status: accepted
---

# An FTP server on the local network, and the `INTERNET` permission it needs

Copying ROMs to a handheld means taking the card out, or a cable that many handhelds and Macs handle
badly. The app can share one folder over FTP instead: a computer on the same Wi-Fi opens it with what
it already has, or with a free FTP app. Cesar asked for it in the first release on 2026-12-26 (HEM-148).

Android has no permission for "a server on this network only". Opening any port needs `INTERNET`, so
this ends one promise of [ADR 0008](0008-privacy.md): "no `INTERNET` permission, which anyone can check". The
promise that stays is the one that matters: **Hemisphere sends no data anywhere by itself.** It has no code that
connects to another machine, except back to a computer that is logged in to the server and asks for it
(`PORT`). The manifest check now holds the whole list of permissions, so any other one still fails the build.

## The server

- **Apache FtpServer 1.2.1** with Apache MINA, both Apache-2.0, in `core:ftp`. FtpServer asks for a MINA
  with known holes, so we name the version ourselves and look at MINA's security notes before each release.
- **Off until the user starts it**, and it never starts by itself: not at boot, and not again after Android
  closed the app. It stops when its Wi-Fi or Ethernet network goes or gives the device another address,
  and after 15 minutes with nobody logged in.
- **It listens on the address of Wi-Fi or Ethernet only**, never on mobile data or a VPN.
- **A user name and a password, always.** The password is random (59 bits), made on first use, and encrypted
  with an Android Keystore key. It is not backed up or logged. A wrong one costs 2 seconds, three wrong
  ones the connection. At most 3 connections. One that has not logged in is cut when it is quiet for
  30 seconds, or sends anything after them; one that has, when it is quiet for 5 minutes. Someone on the same network can still
  take the 3 places again and again: that keeps others out, and gives nothing away.
- **A client cannot use up the memory or the processor.** It is cut when it sends about 500 commands ahead
  of the one that runs, or leaves 500 replies unread, and what it sent before it was gone is not run any more. A pattern for a
  list (`*.gba`) may have two `*`: FtpServer needs years for some with more.
- **One folder**, which the user picks. A client names places below it only, so there is no path to anything else.
  Links are never followed or shown, since they can lead anywhere, and neither are the app's own files.
- **Read only until the user turns on "Allow changes".**
- **Only the commands a file manager needs.** What FtpServer has beyond those (`SITE`, `APPE`, `AUTH`, `EPRT`, which
  looks up host names on the internet) is refused. The data connection is made with the address of the
  logged-in client only, so the server cannot be sent to another machine (an "FTP bounce").
- **An upload has a hidden name until it is complete**, and a file it replaces keeps its bytes until then. FTP
  does not say how long a file is, so when a client is killed the server sees only that both its connections end:
  it waits 0.1 seconds after the last byte (0.4 when it replaces a file) and keeps the file only if the client is still there.

## Considered options

- **SMB.** Computers open it without extra software, but Android gives apps no port under 1024 and Windows' file
  manager uses port 445. No maintained library offers a server for Android.
- **SFTP or FTPS.** Encrypted, but no computer opens either from its file manager without extra software or a
  certificate warning. FTPS can be added later to the same server.
- **A web page.** Works in every browser, but not for folders with thousands of files. It can come later.
- **A server of our own.** Less code to trust than FtpServer, but we would find each client's habits ourselves.

## Consequences

- **FTP is not encrypted.** Whoever is on the same network can read the files and the password as they pass. The
  screen says so before the first start, and to use it on a network you trust.
- **What a client changes is not a job.** The client waits for each answer, so the queue does not run it, and there
  is no Undo. What a client deletes is gone, not in Trash: FTP has no question to ask first, and "Allow changes"
  says so. Only empty folders can be deleted in one command, and none on a card that
  Android 8 to 10 lets us write through SAF only, which has no safe call for it. A change is refused while a job uses the same
  files, and the other way round (`JobQueue.withClaim`).
- **A foreground service of type `specialUse`** keeps it running. `dataSync` ends after 6 hours a day, in the middle
  of a copy, and `connectedDevice` is for accessories and needs one more permission. `specialUse` has no time
  limit; Google Play asks for its reason in a form, F-Droid and GitHub do not.
- Four permissions are new: `INTERNET`, `ACCESS_NETWORK_STATE` (is there Wi-Fi), `FOREGROUND_SERVICE_SPECIAL_USE`, and
  `ACCESS_LOCAL_NETWORK`, which Android 17 asks the user for.
- The release notes and the store text say why the app asks for `INTERNET`.
