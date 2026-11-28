# AppMessage packets

Dictionary entry `0` will always contain the packet ID (uint8)

## Phone -> Watch

### Phone Welcome (packet 1)

Sent to the watch as the response to the packet 1.

* `1`. - phone protocol version (uint16)    
* `2` - Bucketsync sync data (byte array)
  * Sync status (uint8) - `2` - watch is up to date, `1` - this is the last sync packet, `0` - more packet 3 packets will follow this packet.
  * If latest bucketsync version does not match the watch's version:
    * Latest bucketsync version on the phone (uint16)
    * Number of currently active buckets (uint8)
    * For every active bucket:
      * Bucket id (uint8)
      * Bucket flags (uint8)
    * For every bucketsync updated bucket that can fit into this packet:
      * Bucket id (uint8)
      * Bucket size in bytes (uint8)
      * Bucket data (bytes)
* `3` - If this key exists, watch should auto-close after sync is completed (uint8)

(Note: if phone/watch protocol versions do not match, only dictionary entry `1` is sent).

### Re-start bucketsync sync (packet 2)

Sent to the watch when the watchapp is open and buckets on the phone change

* `1` - Bucketsync sync data (byte array)
  * Sync complete flag (uint8) - `1` if this is the last sync packet, `0` if more packet 3 packets will follow.
  * Latest bucketsync version on the phone (uint16)
  * Number of currently active buckets (uint8)
  * For every active bucket:
    * Bucket id (uint8)
    * Bucket flags (uint8)
  * For every bucketsync updated bucket that can fit into this packet:
    * Bucket id (uint8)
    * Bucket size in bytes (uint8)
    * Bucket data (bytes)

### Follow up bucket data (packet 3)

Optionally sent to the watch after packets 1 or 2. Can be repeated until data for all changed buckets has been sent

* `1` - Bucketsync bucket data (byte array)
  * Sync complete flag (uint8) - `1` if this is the last sync packet, `0` if more packet 3 packets will follow.
  * For every bucketsync updated bucket that can fit into this packet:
    * Bucket id (uint8)
    * Bucket size in bytes (uint8)
    * Bucket data (bytes)

### Notification details (packet 5)

Sent from the phone after the packet 4

* `1` - Data (byte array)
  * Notification (Bucket) ID to apply that to (uint8)
  * Number of actions (uint8)
  * For every action:
    * Action ID (uint8, the ID itself in the low 6 bits). The top bit (`0x80`) is set when the action removes the notification from the watch (Dismiss, Dismiss from watch); the next bit (`0x40`) is set when the action opens a submenu (Snooze, Mute & hide), which the watch marks with a caret. Neither bit is part of the ID the watch sends back. A watch that sees no flagged action falls back to treating action 0 as Dismiss.
    * Action text (cstring, up to 40 bytes + null terminator; Basalt, Diorite and Flint keep 30 and end a longer one in "...")
  * Number of bytes of the notification icon (uint16) - 0 means no icon
  * Icon data (bytes, encoded indexed png for color watches or grayscale png for black-and-white watches)
  * Text (cstring, up to the max size of the packet)
  
### Vibrate (packet 7)

Sent from the phone after new notificaton, when all data is synced. On reception, watch will vibrate with the provided pattern.

* `1` - Data (byte array)
    * Vibration pattern
      * Number of milliseconds to vibrate (uint16)
      * Number of milliseconds to stay quiet (uint16)
      * Number of milliseconds to vibrate (uint16)
      * Number of milliseconds to stay quiet (uint16)
      * ...


### Show a submenu (packet 9)

Sent from the phone after the packet 4

* `1` - Data (byte array)
  * Notification (Bucket) ID to apply the menu to (uint8)
  * Menu ID (uint8)
  * Number of actions (uint8)
  * For every action:
    * Action text (cstring, up to 40 bytes + null terminator; Basalt, Diorite and Flint keep 30 and end a longer one in "...")
    * Should send result with voice - 1 or 0 (uint8)
      * When `1`, upon selecting the item, watchapp will prompt the user for voice text entry and reply with it included in key `4` on packet 6.
* Menu IDs: `1` reply answers, `2` snooze intervals, `3` Mute & hide (picking an item runs that main menu action, so it can open a menu in turn), `4` confirmation to hide a channel (Cancel, then the confirming item).

### Show an image (packet 11)

When user requests an image from the phone, one or more packets 11 will be sent, containing image data.

* `1` - Data (byte array)
  * Total size of the image bytes (uint16) 
  * Flags (uint8)
    * 0x01 - 1 when this is the first packet in the image sequence, 0 otherwise
    * 0x02 - 1 when this is the last packet in the image sequence, 0 otherwise
  * Image data (bytes, encoded indexed png for color watches or grayscale png for black-and-white watches)

### Request re-init (packet 12)

When sent, watch should re-send the welcome packet (packet 0) to the phone

### Notification photo (packet 16) and app icon (packet 19)

Answers to the watch's packets 16 and 19, in chunks sized to the watch's buffer. Once the answer to the hello is
delivered (or right after the hello when the watch is already up to date, so it already has those notifications), the
phone also sends packet 19 unasked for the newest notification of each of the up to 8 newest apps in the
list (25x25, behind the notification text), skipping apps without an icon; the watch keeps one for an app it has no icon
for. One icon transfer at a time: an icon's chunks are never interleaved with another icon's.

* `1` - Chunk (byte array, big endian)
  * Bucket id the watch asked about (uint8)
  * Flags (uint8): 0x01 first chunk, 0x02 last chunk, 0x04 no image (nothing else follows)
  * Offset of this chunk's pixels in the pixel stream (uint16)
  * First chunk only: width (uint16), height (uint16), palette count (uint8, 1-16), palette (GColor8 bytes;
    0x00 is transparent)
  * Pixels: 4 bits per palette index, rows of (width + 1) / 2 bytes, even x in the high nibble

## Watch -> Phone

### Watch Welcome (packet 0)

Sent from the watch when the app is opened.

* `1` - watch protocol version (uint16)
* `2` - current bucketsync watch version (uint16)
* `3` - Appmessage incoming buffer size in bytes (uint16)
* `4` - Watch info flags
  * 0x01 - 1 when the watch has a color screen, 0 otherwise
* `5` - Width of the watch screen (uint16)
* `6` - Height of the watch screen (uint16)
* `7` - List of bucket ids currently active on the watch (byte array)

### Notification opened notification (packet 4)

Sent from the watch when user opens/views a notification

* `1` - id of the seen bucket (uint8)

### Activate action (packet 6)

Sent from the watch when selects an action from the action menu

* `1` - id of the notification bucket (uint8)
* `2` - ID (main menu) / index (submenu) of the action (uint8)
* `3` - ID of the menu that the action is in (0 = regular actions menu, other menus are sent via packet 9) (uint8)
* `4` - Custom text from voice (optional) (cstring)

### Close me (packet 8)

Sent from the watch when it wants to close. Phone app will open the last app, closing the NC in the process.

### Change a setting (packet 10)

* `1` - ID of the setting (uint8)
  * 0 - Mute watch
  * 1 - Mute phone
* `2` - Value of the setting (uint8)
  * 0 = OFF
  * 1 = ON

### Request a notification photo (packet 16) or app icon (packet 19)

Packet 16 asks for the photo of a notification, packet 19 for the launcher icon of the notification's app. The phone
answers with the same packet id. Icons come back as "no image" when the Real app icons setting is off.

* `1` - id of the notification bucket (uint8)
* `2` - Width in pixels (uint16)
* `3` - Height in pixels (uint16)

### Group action (packet 20)

Sent when the user long-presses an app stack in the list and picks an action for all of its notifications.

* `1` - Action (uint8)
  * 0 - Dismiss all (ongoing notifications are skipped)
  * 1 - Dismiss all from the watch only
  * 2 - Mute the app for now (leaves an already muted app muted)
  * 3 - Always mute the app
* `2` - Bucket ids of the stack's notifications (bytes, one uint8 each)

# Buckets

Watch can store up to 15 of them, up to 255 bytes each.    
Every bucket is stored in the `2001` - `2015` storage keys.

## Bucket 1

Bucket data:

* Flags (uint8)
  * 0x01 - Watch mute on or off
  * 0x02 - Phone mute on or off
  * 0x04 - Defer new notifications while the user is interacting
  * 0x08 - Wrap-around navigation in the list and the action menu
  * 0x10 - Newest section first: with sections on, Notifications goes above Conversations when it holds the newest one
  * 0x20 - "Dismiss from watch" is switched off on the phone: don't offer "Dismiss all from watch" for a stack
  * 0x40 - The temporary app mute is switched off: don't offer it for a stack
  * 0x80 - The permanent app mute is switched off: don't offer it for a stack
* Auto close seconds (uint16)
  * 0 means disabled
* New notification interaction timeout seconds (uint16)
* Text size (uint8): 0 = Small, 1 = Medium, 2 = Large, 3 = Extra large (PebbleOS's `PreferredContentSize`),
  4 = Match watch (the watch uses `preferred_content_size()`). The watch draws with PebbleOS's own fonts for that size.
* Unused (uint8), always 0. Was "sender bold"; kept so the bytes after it don't move.
* Unused (uint8), always 0. Was "message bold".
* Theme (uint8): 0 = Light, 1 = Dark, 2 = Match watch (follows PebbleOS Dark Mode on firmware 4.45+ on Emery, Gabbro
  and Flint; other watches stay light). Older phones send 0 or 1 here, which keep their meaning.
* Group sections (uint8): 1 = on
* Stack apps (uint8): 1 = on
* Auto close seconds when opened manually (uint16), 0 means disabled
* List flags (uint8)
  * 0x01 - App stacks start open
* List highlight colour (uint8, byte 14), the selected row on colour watches: 0 = Automatic (Oxford blue in light
  mode, Cobalt blue in dark mode), 1 = Oxford blue, 2 = Cobalt blue, 3 = Dark grey, 4 = Imperial purple, 5 = Folly.
  Unknown values are Automatic; black and white watches ignore it.

Older phones send a shorter bucket; the watch treats missing trailing bytes as 0.

## Buckets 2-15

Bucket flags:

* 0x01 - When set, notification was not seen by the user yet
* 0x02 - When set, notification has a pause enabled
* 0x04 - When set and this notification is present, app should do periodic vibration
* 0x08 - When set, the notification text in the bucket is the whole text

Bucket data:

* Notification receive timestamp, in unix time (uint32)
* Stock icon id (uint8)
* Colour id (uint8)
* Photo aspect, height/width in sixteenths, 0 for none (uint8)
* Photo tag, changes with the photo (uint8)
* Section (uint8): bits 0-1 shade section (0 alerting, 1 conversation, 2 silent), bits 2-4 Android 16 category
  (1 suggested, 2 promotions, 3 news, 4 social), bit 7 (0x80) set when the package hash below follows
* Stack id, same non-zero value for notifications the phone stacks together, 0 for none (uint8)
* Only when bit 7 of the section byte is set: package hash (uint16), the low 16 bits of the CRC-32 of the package
  name's UTF-8 bytes. The watch keys app icons by it; for buckets without it (older phones) it uses the app name.
* App name (string, up to 24 bytes + null terminator)
* Notification title (string, up to 40 bytes + null terminator)
* Notification text: as much as fits in the watch's buffer. No null terminator (end of bucket functions as the end of
  string)

# Non-bucket storage on the watch

160 bytes left over from buckets

`1000` - List of all buckets on the watch (up to 60 bytes)    
* array of tuples (up to 15 items)
* array size determined through `persist_get_size()`
* Tuple: (2 bytes each)
  * Bucket id (uint8)
  * Flags (uint8) - For future use

`1001` - Current version of the data on the watch (uint16)
`1002` - Protocol version of the last data writing on the watch (uint16)
  If this changes, the watch is wiped and re-synced to the phone

`3002` - `3015` - On-watch per-notification flags
  * When flag is set to 1, it means user has already seen the notification

### Notification opened (packet 4) - extra keys

* `2` - (optional, uint8) `1` when this is a speculative prefetch. Phone sends details but must not mark the notification read.
* `3` - (optional, uint8) `1` when the watch already has the details and only reports that the user saw the notification. Phone marks it read and sends nothing back.

## Reliability update (protocol 11)

The watch hello adds key 8 (uint16), its maximum UTF-8 body size. Emery and Gabbro advertise 8192 bytes;
older watches retain their platform limits. The phone ellipsizes only at that negotiated limit.
Phone packet 17 means notification-listener access is temporarily unavailable; it is not an empty shade.
Detail and bucket-sync chunks are transmitted as indivisible batches. Receivers reject missing/mismatched
text chunks and ignore duplicate continuations. A failed details request keeps its preview partial and retryable.
