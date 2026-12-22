# Notification Sync user guide

This guide covers everything you can set on the phone and everything you can do on the watch. For a short overview, see the [README](../README.MD).

- [Getting started](#getting-started)
- [The phone app at a glance](#the-phone-app-at-a-glance)
- [Settings](#settings)
  - [Alerts](#alerts)
  - [Look](#look)
  - [Organize](#organize)
  - [What's mirrored](#whats-mirrored)
  - [Actions](#actions)
  - [Advanced](#advanced)
- [Rules](#rules)
- [History](#history)
- [Tools](#tools)
- [On the watch](#on-the-watch)
  - [The list](#the-list)
  - [Sections](#sections)
  - [Stacks](#stacks)
  - [The notification card](#the-notification-card)
  - [The action menu](#the-action-menu)
  - [Pop-ups](#pop-ups)
- [Good to know](#good-to-know)

## Getting started

1. Install both parts: the Android app (`notification-sync-mobile.apk`) and the watch app (`Notifications.pbw`). Use the two files from the same release; the phone and watch app must speak the same protocol.
2. Open Notification Sync on the phone. The welcome screen asks for three permissions:
   - **Notification access**: lets the app read your phone's notifications. Android asks you to pick a nearby device first. Pick anything in the list; it doesn't need to be a Pebble. Then turn Notification Sync on in the Notification Access screen that opens.
   - **Pebble app access**: lets the app talk to the watch through the Pebble app.
   - **Show notifications**: lets the app tell you when something goes wrong and send test notifications.

   Every step is optional, but nothing reaches the watch until Notification access and Pebble app access are both on.
3. If Android says **Restricted setting** when you turn on Notification access, that's because the app was installed from a file. Tap **Open App Info**, open the ⋮ menu in the top right, tap **Allow restricted settings**, then come back and try again.
4. Send yourself a test: **Tools → Test notifications → Send**, then lock the phone.

You can reopen the permission screen at any time from **Tools → Help → Permissions**.

Notification Sync has no internet access. Notifications only go to your watch over Bluetooth.

## The phone app at a glance

The app has four tabs:

| Tab | What it's for |
|---|---|
| **Settings** | How the watch behaves for all apps: alerts, look, list layout, what's mirrored, actions. |
| **Rules** | Per-app control: show, mute or hide an app, a group of its notification types, or a single type. Filters and advanced per-app options. |
| **History** | Recent notifications and what happened to each one. Make a rule from an entry. |
| **Tools** | Test notifications, help (user guide, permissions, logs) and About. |

## Settings

Settings is split into sections you can open and close. Each row says what it does underneath its name.

### Alerts

How the watch tells you about new notifications.

| Setting | What it does |
|---|---|
| **Mute watch** | No buzzing on the watch at all. Notifications still arrive in the list. |
| **Mute phone** | While the watch is connected, the phone stays silent, so only your wrist buzzes. |
| **Pop up on the watch** | Buzz and open new notifications on the watch. Turn it off to keep a quiet mirror: notifications still reach the list, but nothing opens or buzzes. Useful if the Pebble app's own alerts are on and you don't want to be alerted twice. The settings below it only apply while this is on. |
| ↳ **Vibration** | The buzz pattern. Pick one of the Core Pebble presets (Standard, Pulses, Double, Triple and others) or enter your own, so you can tell notifications from calls and alarms. *[Per app](#advanced-1).* |
| ↳ **Use the app's vibration** | When an app sets its own vibration pattern, use it instead. *[Per app](#advanced-1).* |
| ↳ **Repeat buzz** | Keep buzzing now and then until you press a button, so you don't miss an important notification. *[Per app](#advanced-1).* |
| ↳ **Wait until watchface** | Hold new notifications while you're in another watch app and show them when you go back to the watchface. |
| ↳ **Don't interrupt reading** | While you're using the watch (pressing buttons or touching the screen), a new notification waits instead of replacing the card you're reading. It pops up with a short tap when you go back to the list, or once you've stopped using the watch for the **Reading time**. If several arrive, the oldest pops up first and Back then shows the others in the order they arrived. If you're on the list, it's just added there as an unread row. |
| ↳↳ **Reading time** | How many seconds after your last button press or touch still count as reading. Only shown while Don't interrupt reading is on. |
| ↳ **Quiet while phone is in use** | Mirror without buzzing while the phone is unlocked, since you're already looking at it. |
| ↳ **Auto-close** | Close a popped-up notification after this many seconds, so the watch goes back to the watchface. 0 = off. Each button press restarts the countdown. |
| **Auto-close when opened manually** | Close the app after this many seconds without a button press when you opened it yourself from the watch menu. Works whether or not pop-ups are on. 0 = off (the default). |
| **Respect Do Not Disturb** | Stay quiet whenever the phone's Do Not Disturb would. *[Per app](#advanced-1).* |
| **Silent stays silent** | Don't buzz for notifications that are silent on the phone. *[Per app](#advanced-1).* |
| **Ignore repeats** | Don't buzz again when an app re-posts the same text. *[Per app](#advanced-1).* |
| **Catch up after reconnecting** | If notifications arrived while the watch was disconnected, show them when it reconnects. |

Watch alerts follow the same rules as stock PebbleOS:

- No buzzing during the watch's Quiet Time or while it's charging, and at most one buzz every 3 seconds. Pop-ups still appear.
- During Quiet Time, a pop-up stays on screen until you close it.
- A new notification turns on the backlight, except during Quiet Time and for notifications that don't buzz.

### Look

How notifications appear on the watch.

| Setting | What it does |
|---|---|
| **Text size** | **Match watch** (default), Small, Medium, Large or Extra large. Match watch follows the watch's own text size setting. Sizes the text in the list, on the notification card and in the card's top bar. |
| **Theme** | **Match watch** (default), **Light** or **Dark**. Match watch follows the watch's own Dark Mode, even on a schedule; it needs PebbleOS 4.45 or newer on a Pebble Time 2, Round 2 or 2 Duo, and other watches stay light. Dark is white text on black. |
| **Highlight colour** | The colour of the selected row in the watch list. **Automatic (light / dark)** uses Oxford blue, or Cobalt blue when the watch is dark. The other choices are Oxford blue, Cobalt blue, Dark grey, Imperial purple and PebbleOS red. Black-and-white watches use black or white. |
| **Real app icons** | Show each app's own icon in the list and on the card instead of a stock watch icon. Icons are shown as circles, like on the phone, and keep their colours in Dark mode. On by default. |
| **Oldest message first** | Show the messages inside a chat in reading order (oldest at the top). See [Chat message order](#chat-message-order). |

#### Chat message order

Inside one chat notification (WhatsApp, Messages, Signal and so on), messages are shown **newest first** by default. This is on purpose and comes from Notification Center 2: the new message is on screen without scrolling. It is the reverse of the phone, which shows them oldest first.

Because the sender's name is printed once for consecutive messages from the same person, two messages from one person can look like a single message with its lines in the wrong order.

To get the phone's order, turn on **Settings → Look → Oldest message first**.

This setting only changes the order *inside* one chat notification. Separate notifications in the list are always newest first.

### Organize

How the list on the watch is laid out. See [On the watch](#on-the-watch) for what these look like.

| Setting | What it does |
|---|---|
| **Group like the phone** | Split the list into sections with headers (Conversations, Notifications, Silent), like the phone's notification shade. You can open and close each section. Silent starts closed. On by default. |
| ↳ **Newest section first** | Put Notifications above Conversations when it holds the newest notification. Silent always stays last. Off by default. Only available while Group like the phone is on. |
| **Stack each app** | Fold several notifications from one app into one row, so a busy app doesn't fill the list. |
| ↳ **Start with stacks open** | Show every stack's notifications when the list opens. Select a stack to close it. Off by default. Only available while Stack each app is on. |
| **Wrap around** | Down on the last notification goes back to the first, and Up on the first goes to the last. The action menu wraps too, on every watch. Off by default. |
| **Categories** | Android 16 sorts some quiet notifications into Suggested, Promotions, News and Social. Untick one to keep that kind off the watch entirely. Ticked ones appear inside the Silent section. |

### What's mirrored

Which phone notifications reach the watch.

| Setting | What it does |
|---|---|
| **Default for new apps** | What happens with apps you haven't set on the Rules tab. **Shown**: buzz and show on the watch. **Muted**: show without buzzing. **Hidden**: keep off the watch. |
| **Hide ongoing** | Hide notifications the app marks as *ongoing*: timers, downloads, navigation, media. See [Hide ongoing](#hide-ongoing) for the exceptions and the per-app fix. *[Per app](#advanced-1).* |
| **Hide media** | Hide music and video controls. The watch's music app handles those better. *[Per app](#advanced-1).* |
| **Include phone-only** | Some notifications are marked for this phone only, like charging status. Turn on to send them to the watch anyway. *[Per app](#advanced-1).* |

Group summaries (the "5 new messages" line Android puts above a group) are always left out, because the phone doesn't show them either. There is no setting for this.

#### Hide ongoing

Some apps post ordinary notifications as "ongoing", so Hide ongoing can hide notifications you actually want.

- Ongoing **reminders** (Android's reminder category, used by apps like Todoist) always get through, even with Hide ongoing on.
- For any other app, if a notification you expect is missing from the watch, keep Hide ongoing on and make an exception for that app: **Rules → tap the app → Advanced… → turn off Hide ongoing notifications**. The [History](#history) tab tells you when a notification was hidden for being ongoing ("Reason: Ongoing notification").

### Actions

What you can do from the watch. See [The action menu](#the-action-menu) for what each action does.

| Setting | What it does |
|---|---|
| **Quick replies** | Ready-made reply texts offered by Reply, so you don't have to dictate. *[Per app](#advanced-1).* |
| **Snooze times** | The choices Snooze offers, in minutes. Android 8 and newer only. *[Per app](#advanced-1).* |
| **Tasker tasks** | Tasker tasks to add to every notification's actions. Picking one on the watch runs the task. *[Per app](#advanced-1).* |
| **Actions** | Choose which actions show on the watch and in what order. |

On the **Actions** screen:

- Hold the handle on the left of a row and drag to move it.
- Use the switch on a row to hide that action from the watch.
- **Dismiss** and **Apps' own actions (Reply, Archive…) go here** can't be switched off.
- The mute and hide actions move together as **Mute & hide**; each can still be switched off on its own.
- **Apps' own actions (Reply, Archive…) go here** is a placeholder for the app's own actions (Reply, Mark as read, Archive, Open on phone and so on) and your Tasker tasks. Each of those is added to the list just after the placeholder the first time you see it, and can then be moved or switched off on its own.

### Advanced

Rarely needed.

| Setting | What it does |
|---|---|
| **Text replacements** | Rewrite parts of notification text with regular expressions, to trim clutter or bring out what matters. Use `$1`, `$2` to refer to captured groups. *[Per app](#advanced-1).* |
| **Stock PebbleOS notifications** | Experimental. Send notifications to the watch's built-in notification list instead of this watch app, for watches without the app installed. |
| **Edit default rule** | Every option of the default rule in the full editor, including the ones not shown on this screen (for example *Apply app pause automatically*). |
| **Reset watch mirror** | Clear the watch's copy of your notifications and rebuild it from the phone. Use it if the watch ever looks out of date. |

## Rules

The Rules tab is where you set things per app. Settings is the default rule; a rule for an app wins over it.

### The app list

- The top shows how many apps are listed.
- The list holds apps Notification Sync has seen post a notification, plus apps you've made a rule for. **Notified only** (on by default) leaves out the ones with neither a recorded notification nor an app-wide rule; turn it off to see them all.
- **Recent**, **A-Z**, **Z-A** sort the list.
- **All**, **Enabled**, **Disabled**, **Shown**, **Muted**, **Hidden** filter it.
- **All Apps** shows the current default. **Mute All** sets the default and every app on this tab to Muted; **Enable All** sets them all to Shown.
- Each app row shows its icon and name, with a line under it such as *Shown - 12 in History -* followed by a date and time: its state (**Shown**, **Muted** or **Hidden**), how many of its notifications are in History (left out when there are none) and when it last posted. The switch is a quick on/off: on = Shown, off = Muted.

Tap an app to open its page.

### An app's page

**All notifications** sets the whole app to **Shown**, **Muted** or **Hidden**:

- **Shown**: buzz and show on the watch.
- **Muted**: show on the watch without buzzing.
- **Hidden**: keep off the watch.

Below that are the app's notification types (Android notification channels), grouped the way the app groups them. Apps that don't group their types have them under **Other**. You can set:

- a **group** (its header has its own Shown / Muted / Hidden), which covers every type in it, or
- a single **type**.

The line under each row tells you where its state comes from: **Direct setting** (set right here), **Using group setting**, **Using app setting** or **Using default setting**. **Mixed: some notification types differ** on a group means some of its types are set differently. **No longer offered by the app** marks a type the app has removed.

The most specific setting wins: a type beats its group, a group beats the app, the app beats the default rule.

### Filters

**Add filter…** makes a rule that only acts on this app's notifications whose text matches a pattern. It asks for a name (optional) and a regular expression; tick *Match notifications that do not contain it* to act on the ones that don't match. Nothing is saved until you enter a pattern, so cancelling leaves no rule behind. The filter then opens in the rule editor, where you can add more conditions or rename it.

The filter is listed as *App: name*. Left unnamed, it's numbered instead: *App: filter 1*, *App: filter 2*, and so on.

A filter left with no regular expression (for example, made by an earlier version) applies to every notification from the app. Add a pattern to it or delete it.

- *Notification contains* conditions must all match; *does not contain* conditions must all fail to match. Title, subtitle and text are searched.
- A filter can change anything the rule editor offers: show, mute or hide, vibration, actions, text replacements.
- A filter applies on top of the app's and its types' settings, so it wins for the notifications it matches.

The app's filters are listed under **Filters** on its page. Tap one to edit it, or delete it (you're asked to confirm).

### Advanced…

**Advanced…** opens the app's own rule in the full rule editor (it's created if it doesn't exist yet). It lets you give one app its own value for settings that normally come from the [Settings](#settings) tab, the rows marked *Per app* there. Anything you don't change for the app keeps following the Settings tab. The app calls the Settings tab's values the **default rule**.

The rule editor still uses older names for some of these; the Settings tab's name is in brackets:

- **Vibration pattern** (Vibration), **Use vibration patterns from OS** (Use the app's vibration), **Periodic vibration** (Repeat buzz),
- **Reply options** (Quick replies), **Snooze intervals** (Snooze times) and **Tasker task actions** (Tasker tasks),
- the **Default filter overrides**: Mute silent notifications (Silent stays silent), Mute notifications filtered by Do not disturb (Respect Do Not Disturb), Mute identical notifications (Ignore repeats), **Hide ongoing notifications** (Hide ongoing), Hide local only notifications (the opposite of Include phone-only), Hide media notifications (Hide media),
- **Regex replacement** (Text replacements).

It also has two options the Settings tab doesn't: **Apply app pause automatically** / **Apply conversation pause automatically**: after the first notification, don't buzz again for this app (or chat) until you unmute it or its notifications are cleared.

### Other rules

Rules not tied to an app (for example old copies from an earlier version) are listed under **Other rules** at the bottom of the app list. Tap one to edit it, or delete it (you're asked to confirm).

## History

History lists recent notifications and what happened to each:

- *Notification was shown on the watch normally*,
- *Notification was shown, but muted. Reason: …*, or
- *Notification was not shown. Reason: …*,

plus the notification's channel and group (when it has them) and the rules that applied to it. Use it to find out why something didn't buzz or didn't show up. Reasons include, for example, *Ongoing notification*, *Silent notification*, *Do not disturb on the phone active* and *Dismissed from the watch*.

Tap an entry to make a rule from it: **Mute this channel**, **Hide this channel**, **Mute this group**, **Hide this group**, **Mute this app** or **Hide this app** (channel and group options only appear when the notification has one). "Mute" here means the same as **Muted** on the Rules tab. You're asked to confirm, and you stay in History. A check mark shows what is already set; tap a checked item to undo it (for example *Unmute channel ‘Direct messages’?*). Entries from test notifications, and from before you updated to this version, can't be turned into rules.

When a rule muted or hid a notification, the reason names it, for example *Hidden by the rule for channel Direct messages* or *Muted by rule ‘Work hours’*.

## Tools

### Test notifications

Sends pretend notifications from this phone, so you can try the watch app without waiting for real ones. They're posted like any other app's notifications, so the watch gets them the normal way, and their buttons really work (what you press is written to Save logs).

- **Kind**: Chat message, Group chat, Photo, Email, Long notification, Calendar reminder, Silent, Stack of 3, Edited later, Download progress.
- **Looks like**: which app name the notification shows. The icon is always Notification Sync's, because the watch gets icons from the phone app that actually posted the notification. The choices depend on the kind, for example WhatsApp or Signal for a chat, Gmail or Outlook for an email.
- **Arrives**: Now, or in 5, 10 or 30 seconds. Pick a delay, then lock the phone so the watch alerts as it would for real.
- **Send**, **Send one of each Kind** (each kind looks like its usual app), **Clear**.

If Notification Sync isn't allowed to show notifications, tap **Allow notifications** first.

Test notifications are the only notifications from Notification Sync itself that reach the watch.

### Help

- **Permissions** reopens the permission screen.
- **Save logs** collects logs into a file and opens the share sheet, so you can send it with a problem report.
- **User guide** opens this guide.

### About

The app version, credits, and links to the privacy policy and source code.

## On the watch

### The list

Open Notification Sync from the watch menu to see the list of notifications currently on your phone, newest first.

| Button | In the list |
|---|---|
| Up / Down | Move the selection. Hold to scroll faster. With **Wrap around** on, Down on the last row goes to the first and Up on the first goes to the last. |
| Select | Open the notification. On a section header or a closed stack, open or close it. |
| Hold Select | On a notification, open its action menu straight away; when the action is done, or you press Back, you're back on the list. On a stack, open the stack menu. |
| Back | Leave the app. |

A dot under the app icon marks a notification you haven't opened yet. It goes away once you've opened the notification.

The list uses the **Text size** from Settings → Look. On rectangular watches, text too long for the selected row scrolls sideways. When there's nothing to show, the list says so.

### Sections

With **Group like the phone** on, the list is split like the phone's shade:

- **Conversations**: chats and messages.
- **Notifications**: everything else that alerts.
- **Silent**: quiet notifications. It starts closed. Android 16's **Suggested**, **Promotions**, **News** and **Social** categories appear inside it.

Each header shows how many notifications it holds. A closed header with anything unread inside has a dot after the count. Select a header to open or close it; the watch remembers which ones you closed. Conversations comes first unless **Newest section first** is on and Notifications holds the newest notification.

### Stacks

With **Stack each app** on, several notifications from one app fold into one row. A closed stack shows the app name with the newest notification's title under it, and a count. Select it to open the stack; each notification inside then shows its own title. Select the stack row again to close it. A closed stack has the unread dot while any notification in it is unread.

Hold Select on a stack to open the stack menu, headed with the app name and count. It acts on every notification in the stack:

| Action | What it does |
|---|---|
| **Dismiss all** | Dismiss them all on the phone. Ongoing ones stay, because Android won't dismiss them. |
| **Dismiss all from watch** | Remove them from the watch only. |
| **Mute *app* for now** | Stop buzzing for this app until its notifications are cleared. |
| **Always mute *app*** | Set the app to Muted on the Rules tab. |

The last three follow the matching actions' switches in **Settings → Actions → Actions**.

### The notification card

Selecting a notification opens its card: the app icon and name in the top bar, then the sender or title, and the full text.

| Button | On a card |
|---|---|
| Up / Down | Scroll. Hold to scroll continuously. At the bottom, Down moves to the next notification; at the top, Up moves to the previous one. |
| Double-press Down | Jump to the next notification. |
| Double-press Up | Jump to the previous notification (or to the top of this one if there's no previous one). |
| Select | Open the action menu. |
| Back | Back to the list (or out of the app, for a pop-up). Notifications that buzzed but you haven't seen yet, including ones held back by **Don't interrupt reading**, show first, oldest first. |
| Double-press Back | Leave the app straight away. |

On a touchscreen watch (Pebble Time 2, Pebble Round 2) you can also use touch:

- **On a card**: drag to scroll, swipe left to open the actions, swipe right to go back, and swipe up from the bottom edge to jump to the next notification. Tapping a card does nothing, so actions never open by accident.
- **In the list**: tap a row to open it, drag to scroll, swipe right to leave the app, and touch and hold for the same as holding Select.
- **In the action menu**: tap an action to run it, drag to scroll, swipe right to close it.
- **In the stack menu**: tap an action to run it, drag to move the selection, swipe right to close it.

Touching the screen counts as using the watch for **Don't interrupt reading**.

### The action menu

Press Select on a card. Up and Down move through the actions, Select runs one and Back closes the menu. With **Wrap around** on, the menu wraps.

Which actions appear, and in what order, is set in **Settings → Actions → Actions**. The built-in ones are:

| Action | What it does |
|---|---|
| **Dismiss** | Dismiss the notification on the phone, which removes it from the watch too. Always shown. |
| **Dismiss from watch** | Remove it from the watch only. It stays on the phone, and stays off the watch until its content changes or the phone removes it. This survives restarts and resyncs. |
| **Show image** | Show the notification's picture. Only when it has one. |
| *App actions* | The app's own buttons: Reply (Quick replies, the app's own suggestions and *- Voice -* for dictation), Mark as read, and so on, plus **Open on phone** and any Tasker tasks. |
| **Snooze** | Hide the notification on the phone and watch and bring it back later. Pick a time from **Snooze times**. Android 8 and newer. |
| **Mute *app* for now** / **Unmute *app*** | Stop buzzing for this app until its notifications are cleared, or until you pick Unmute. |
| **Always mute *app*** | Mute this app permanently: it sets the app to Muted on the Rules tab. Only shown while the app isn't muted already. |
| **Mute updates/thread** / **Unmute updates/thread** | Like Mute *app* for now, but just for this chat. |
| **Mute channel** / **Unmute channel** | Mute the notification's channel (named in brackets) permanently, or undo it. Only for apps that use channels. |
| **Hide channel** | Keep the notification's channel off the watch for good, after you confirm on the watch. Undo it on the Rules tab. |
| **Hide *app*** | Keep all of this app's notifications off the watch for good, after you confirm on the watch: it sets the app to Hidden on the Rules tab. Undo it there. |

When more than one of the mute and hide actions is switched on, they are grouped under one **Mute & hide** item; actions marked with ▸ open a submenu.

### Pop-ups

With **Pop up on the watch** on, a new notification buzzes and opens straight on its card. Several at once show in the order they arrived: the oldest you haven't seen yet is on screen, and one that arrives while that card is still unseen buzzes but waits its turn instead of replacing it. Back then shows the next one you haven't seen, oldest first. A notification counts as seen once it has been on screen for about 1.5 seconds or you've pressed a button or touched the screen on it. When none are left, Back closes the app instead of showing the list. Double-press Back to leave straight away. **Auto-close** closes it on its own after the time you set. **Wait until watchface** and **Don't interrupt reading** control when a pop-up may interrupt you.

## Good to know

- **The phone is the source of truth.** The watch shows what's in the phone's notification shade. Dismissing on the phone removes it from the watch.
- **Pebble and Core app notifications.** The Pebble / Core app's own service notifications and its permission requests are never mirrored: they're about the watch itself, and the watch already shows the request. Its other notifications are treated like any other app's.
- **Notification Sync's own notifications** (for example error messages) are never mirrored, except test notifications.
- **Group summaries** are always left out.
- **Not seeing a notification?** Check History for the reason, then Rules for that app, then **Hide ongoing**.
- **Watch looks out of date?** Use **Settings → Advanced → Reset watch mirror**.
