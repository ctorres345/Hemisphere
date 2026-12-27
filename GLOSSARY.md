# Hemisphere

An Android file manager with one or two panes, built for touch and gamepads.

## Layout

**Pane**:
One file browser showing one location. Single layout shows one pane; Dual shows two side by side.
_Avoid_: panel, column, window

**Active pane**:
The pane that receives input and actions. Marked with an accent bar.
_Avoid_: focused pane, current pane

**Tab**:
One open folder in a pane, with its own history, place and selection. A pane holds up to 8 and shows one.
_Avoid_: page, window

**Layout mode**:
Auto, Single or Dual. The screen says Automatic, One pane and Two panes.
_Avoid_: view mode (that word is for List, Grid, Gallery)

**View mode**:
How a pane shows a folder: List, Grid or Gallery.
_Avoid_: layout, display mode

**Places**:
The list of volumes and shortcuts, shown as a drawer on a phone and a rail in Dual.
_Avoid_: sidebar, locations

**Bookmark**:
A folder the user keeps in Places, under a name of its own.
_Avoid_: favorite, pin, shortcut

**Common folder**:
A folder Android makes on internal storage for one kind of file, such as Download. Places lists those that exist.
_Avoid_: default folder, system folder

## Storage

**Volume**:
One storage root: internal storage, an SD card, a USB OTG drive, or later a network share.
_Avoid_: drive, disk, storage, mount

**Entry**:
A file or folder inside a volume.
_Avoid_: item (outside jobs), node, document

**Hidden file**:
An entry whose name starts with a dot. Shown only while "Show hidden files" is on.
_Avoid_: dot file, invisible file

**Result**:
An entry that a search found, shown with the folder it is in.
_Avoid_: hit, match

## Jobs

**Job**:
One user action on files that runs in the queue, such as copying three files to a folder. On screen it is a "file task".
_Avoid_: task, operation, transfer

**Job queue**:
The ordered list of jobs, with their progress.
_Avoid_: operations queue, transfers, background tasks

**Conflict**:
A job wants to write an entry whose name already exists at the destination.
_Avoid_: collision, duplicate

**Clipboard tray**:
The bar at the bottom in Single layout that holds copied or cut entries until they are pasted.
_Avoid_: clipboard bar, paste bar

**Trash**:
The per-volume holding place for deleted entries, kept 30 days by default.
_Avoid_: recycle bin, bin

**Undo**:
Reverses the last job that deleted, moved, renamed or made something, with a job of its own.
_Avoid_: revert, rollback

## FTP server

**FTP server**:
Shares one folder with a computer on the same network, while the user has it on. The screen calls it "Share over Wi-Fi".
_Avoid_: file sharing (that is sending files to another app), hotspot

**Shared folder**:
The one folder the FTP server shows, with all in it.
_Avoid_: root, home

**Client**:
The program on the computer that is connected to the FTP server.
_Avoid_: user, peer

**Claim**:
Paths held by work that is no job, such as an upload to the FTP server, so that no job changes them meanwhile.
_Avoid_: lock

## Input

**Input mode**:
Touch or gamepad, set by the last input the user used.
_Avoid_: control scheme

**Focus ring**:
The visible outline on the element that gamepad input will act on.
_Avoid_: highlight, cursor

**Mark**:
To add an entry to the selection with the Ⓨ button.
_Avoid_: select (Select is a physical button)
