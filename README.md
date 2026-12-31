[![Build](https://github.com/Eugeniusz-Gienek/smoothiessh/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/smoothiessh/actions/workflows/build.yml)

# SmoothieSSH

<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" align="right" alt="icon">

An SSH client for Android with a file manager built in.

[<img src=".github/badges/apk.png" alt="Download the APK" height="48" align="middle">](https://github.com/Eugeniusz-Gienek/smoothiessh/releases/latest)
[<img src=".github/badges/obtainium.png" alt="Get it on Obtainium" height="48" align="middle">](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2FEugeniusz-Gienek%2Fsmoothiessh)
[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="72" align="middle">](https://eugeniusz-gienek.github.io/smoothiessh/fdroid/repo?fingerprint=FBE1A9428FEE1D9028A4BBF13F3A7717D5C9D4F53DFFD56A73A78132E5312DC9)

The first button opens the newest release, tap the file ending in `.apk` there. It's for Android 8 or newer. With Obtainium or F-Droid you also get the updates. [More about that](#download)

I've used JuiceSSH for years and it did its job, but nobody works on it any more. And two things always bothered me: pasting a config into nano made a mess of it, and there was no way to get a file from the server to the phone, even though SSH can do that by itself.

No ads, no account, no tracking.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="160" alt="Servers in groups">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="160" alt="A config pasted into nano">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="160" alt="Files, in the folder of the terminal">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="160" alt="A config in the editor">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="160" alt="nano on the phone itself">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="160" alt="Port forwarding">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="160" alt="htop on an amber monitor">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" width="160" alt="Midnight Commander in DOS blue">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" width="160" alt="Settings with all the colours">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" width="160" alt="A path in the terminal, selected with one tap">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" width="160" alt="A database in hex">
</p>

## What it does

- **Pasting that works**: a config with twenty lines ends up in nano or vim as it was, no strange commands, no staircase. It doesn't matter if it comes from the paste button or from the clipboard of your keyboard, and there's nothing to set up
- **Files right where you are**: one tap opens the file manager in the folder your terminal is in, even inside of tmux. Save files to the phone, open them, send them to another app, or put files from the phone there. Other apps can share to SmoothieSSH, too
- **An editor of its own**: open a config right on the server, change it, save it. Files of root, too, and what you haven't saved yet stays on the phone, see [below](#the-editor)
- **Hex** for everything that isn't a text, no matter how big it is, see [below](#hex)
- **Selecting that works with real fingers**: like a marker, and not like a game of skill, see [below](#keys-and-selecting)
- **One login for everything**: several terminals and the files share the same connection
- **Mosh and Telnet**, not only SSH. With Mosh the terminal doesn't care about the tunnel, the other network or a night in your pocket, see [below](#mosh)
- **Keys**: make one on the phone or import what you have (OpenSSH or PEM, with or without a passphrase)
- **Coming from JuiceSSH?** It brings your servers over, and JuiceSSH can open the door for it: see [below](#moving-from-juicessh)
- **Port forwarding** in both directions, and a SOCKS5 proxy for apps that can use one. A web page that's only open behind the server is one tap away
- **Files as root**: if you may use `sudo` on the server, so can the file manager
- **Snippets** for the commands you need again and again. The ones from JuiceSSH come along
- **A terminal of the phone itself**, without any server, with nano, vi and a lot of small tools. Its files are there for your other apps, too, see [below](#the-terminal-of-the-phone)
- **Your servers in Android's file picker**: other apps can open a file on a server and save it there, as if it were on the phone
- **Widgets**: all servers or a group of them, or a single one that runs a snippet if you like
- **Groups** for your servers, and one server can be in several of them. The ones from JuiceSSH come along
- A long press is the right mouse button: paste, select, select all
- Ctrl, Alt, Esc, Tab, arrows, Home, End and F1 to F12 in two rows that never move. Volume keys change the text size
- Some servers want another terminal type (`linux`, `vt100` and so on) or never heard of UTF-8, so you can choose that for all or only for that server. There's a bell that vibrates or shows a notification, and a margin if your screen protector covers the edges
- It comes in raspberry, blueberry, kiwi, mango, blackcurrant, liquorice or the colours of your wallpaper, light, dark or really black, and the text can be bigger or smaller
- **Retro colours**, too, for the app and for the terminal: a green, amber or white monitor, DOS blue, an old home computer, teletext, cyan and magenta, or a pocket LCD
- Agent forwarding: a server you trust can use the keys of your phone to log in to the next one. It's off until you allow it for that server
- [Other apps](docs/OTHER-APPS.md) can log in through SmoothieSSH, the way plugins do with JuiceSSH. It asks you first, never tells them how it logs in, and writes down what they did
- **It comes back by itself**: out of the Wi-Fi, into the tunnel, server restarted, it logs in again as soon as that's possible, and what was in the terminal is still there to read. With tmux you don't even notice, see [below](#staying-connected)
- **No accidents**: before it disconnects, it asks, and tells you if nano or something else is still open there. Always, only if something is running, or never, for all servers or just for one, see [below](#disconnecting)
- **App lock**: fingerprint, face or the PIN of your phone, at once or after a while in other apps. Connections stay open meanwhile
- Search in your servers, by name, address, user or group
- It speaks several languages, and it doesn't have to be the one of your phone
- **Backup**: servers, passwords, keys, groups, snippets and settings in one file that's locked with your password, see [below](#backup)
- Asks if a server is new and warns you if it's suddenly another one

If there's something in JuiceSSH that you miss here, open an [issue](https://github.com/Eugeniusz-Gienek/smoothiessh/issues).

Nothing goes anywhere except to your servers. Passwords and keys are encrypted with a key that stays in the phone's own safe (Android Keystore). See [PRIVACY.md](PRIVACY.md).

## Download

The buttons are [at the top](#smoothiessh). APKs are attached to the [releases](https://github.com/Eugeniusz-Gienek/smoothiessh/releases). It needs Android 8 or newer. If you want updates without checking that page, [Obtainium](https://github.com/ImranR98/Obtainium) can follow the releases for you.

There's also an F-Droid repository with the same APKs, for F-Droid and the other apps that read F-Droid repos. [Open it on your phone](https://eugeniusz-gienek.github.io/smoothiessh/fdroid/repo?fingerprint=FBE1A9428FEE1D9028A4BBF13F3A7717D5C9D4F53DFFD56A73A78132E5312DC9), or add it in the app under Settings → Repositories:

```
https://eugeniusz-gienek.github.io/smoothiessh/fdroid/repo?fingerprint=FBE1A9428FEE1D9028A4BBF13F3A7717D5C9D4F53DFFD56A73A78132E5312DC9
```

It gets a new version a bit after the release is out, when all the tests on the emulated phones are through.

## Checking the APK

All releases are signed with the same key. To check one with [AppVerifier](https://github.com/soupslurpr/AppVerifier), copy this:

```
io.github.eugeniusz_gienek.smoothiessh
DF:A8:6B:63:5E:5F:9F:E7:61:6B:B2:94:F8:E5:84:BC:3B:3D:7D:0B:48:4C:94:40:E0:E2:60:88:38:25:48:E9
```

Or on a computer: `apksigner verify --print-certs smoothiessh-*.apk` should show the SHA-256 digest `dfa86b635e5f9fe7616bb294f8e584bc3b3d7d0b484c9440e0e26088382548e9`.

## How it knows the folder

Nothing is typed into your terminal and nothing gets installed on the server. SmoothieSSH runs a small command next to the terminal over the same connection, and Linux tells it where your shell is. It works with OpenSSH and BusyBox. With `sudo -i` or `su` the terminal belongs to another user and Linux keeps that to itself, so you get the folder where you started that.

When you come back to the files, they only go along if the terminal has gone somewhere in the meantime. So you can change something in `/etc`, restart the service in the terminal and you're in `/etc` again. The button on the right of the path always brings you to the folder of the terminal, and in the menu you can turn off that the files go along at all.

The file manager can do what the user you log in with can do, not more. If something is only for root, it asks if it should try it with `sudo`, and the shield at the top turns that on and off for everything. It starts the server's own `sftp-server` with sudo, over the same connection, and nothing has to be set up for that. If sudo wants a password, it tries the one you log in with and asks you if that's not it. The word "root" stays at the top as long as you are.

## Disconnecting

The button next to the files ends the connection. It's easy to hit, so there's a question before that. SmoothieSSH looks what's still running in your terminals, the same way it finds out the folder, and shows it: `nano /etc/fstab`, for example, also in a shell of root behind `sudo -i`, and also if you've stopped it with Ctrl+Z and forgot about it. A prompt that only waits for you is nothing to lose, and what runs in tmux or screen goes on without you anyway.

In the settings you choose if it asks always, only if something is still running, or never. Every server can have its own choice, and "Don't ask again for this server" in the question is the short way to that. Telnet and servers without Linux don't tell what's running, so there it asks if you've typed anything.

## Keys and selecting

The keys that phones don't have are in two rows: Esc, Tab, Ctrl, Alt, the arrows as a cross with Home, End, PgUp and PgDn around them, and "Fn" for F1 to F12. Each one always has the same place, so after a while you don't have to look any more. A finger isn't a point, though: if it touches two keys at once, only the first one counts. In the settings you can put them at the top, or have the one row that scrolls.

For selecting, long press → "Select", or tap twice on something. The terminal stands still from then on, whatever the server says meanwhile, and nothing is selected yet. Then:

- Draw over the text, as with a marker. At the edge of the screen it goes on, and two fingers move the text below the pen.
- Or tap on something: you get the whole path, address or name. Another tap takes the line (without the prompt if it's a command), and one more everything the command has said.
- If the text is small, hold your finger still for a moment. A magnifying glass shows which word it's going to be, and you can still move to another one.
- The arrows below move the beginning and the end by one letter. That's for the last one, which is always wrong.

## The editor

Tap a file and choose "Open in the editor", or make a new one with the plus button. It can do what you'd expect: undo, find and replace, go to a line, line numbers, wrapping on or off, colours for the syntax. Tab, arrows and the signs that phone keyboards hide are above the keyboard. It looks like the rest of the app, or give it its own colours, font and text size.

It's careful with your files:

- Saving writes into the file that's there, so its owner, its rights and everything else about it stay as they were. Line ends and encoding, too.
- If the file belongs to root, it offers to save it with `sudo`.
- If somebody else has changed the file in the meantime, it asks before it overwrites anything.
- What isn't saved yet is always kept on the phone. So you can close a file and go on tomorrow, and if the connection breaks or Android ends the app, nothing is gone. It can also save by itself as soon as the connection is back.
- "Save as…" puts it somewhere else on the server, and "Save a copy on this phone" does what it says.

Big files are no problem, a log of 2 GB opens as fast as a small config. The phone doesn't download it. It only gets the lines around the ones you're looking at, and when you scroll on, the next ones come and the others go. Drag the handle on the right to get to another place in the file quickly. Finding something and going to a line work in the whole file. And when you save, only your changes go to the server, which puts the new file together by itself. It needs room for that, about as much as the file has. If a log grows while you have it open, its new lines stay in it. Only replacing everything at once doesn't work from 1 MB on, `sed` in the terminal is better at that.

## Hex

If a file isn't a text, the editor says so and offers to open it in hex. There's the place in the file, the bytes, and next to them what can be read there, also Ą, Ї or ß. Below that is what the byte could mean: as a number with 8, 16 or 32 bits, and as a time if it could be one. It only loads what's on the screen, so a `wtmp` that has grown to 1.3 GB opens at once, and the server does the work when you look for something in it.

It's read only until you tap the pencil. After that there's a keypad for the bytes, with "Ins" to put new ones between the others and "Del" to take some away, and you can write a text over what's there. Undo, saving, sudo and all the rest work the same way as in the editor. A long press on a byte begins a selection, and you can copy that as hex or as text.

A text can be shown in hex, too. It's in the menu of the editor, and good for finding out what that strange space in a config really is.

## Staying connected

When a connection breaks, the programs in its terminal end with it. That's how SSH works. If they should go on, they need something on the server that holds them, and [tmux](https://github.com/tmux/tmux) is made for that. So there's a "Command after login" for every server (Edit server → More options), and a tap fills in `tmux new -A -s phone`. From then on you get back to where you were, no matter if the phone was in a tunnel for a minute or in your pocket until the next morning.

The command is typed into the first terminal of a connection, also after it came back. More terminals are just terminals.

SmoothieSSH asks the server every half minute if it's still there, and right away when the phone gets into another network or when you come back to the app. If it has to log in again, it uses what's saved for this server. A password you only typed in is kept in the phone's memory until you disconnect, but never written down. If there's something else to enter, like a code, it waits until you look at that server. You can turn all of that off in the settings.

## Mosh

[Mosh](https://mosh.org) logs in with SSH, starts its own little server there and then talks to that one over UDP. Change the network, lose it for an hour, put the phone away: the terminal is still there. What you type shows up at once, even on a slow connection.

The server needs `mosh-server` (it's in the package `mosh` nearly everywhere), and its firewall has to let UDP through, usually ports 60000 to 61000. You can choose other ones for a server. If Mosh doesn't start, you get a usual SSH terminal and it says why. If there's a blue line at the top about nothing being received, it's the firewall.

Files and port forwarding still need SSH. That connection stays open next to it and comes back by itself.

Two things that Mosh can't do, wherever you use it: scroll back, and forward the agent. For the first one there's tmux again.

## The terminal of the phone

It's in the menu of the first page. There's a shell with nano, vi, less, grep, sed, awk, tar, diff and about 120 other small tools ([BusyBox](https://busybox.net)), plus everything Android itself has. No root, no packages to install, it's not a Linux distribution. For that, there's [Termux](https://termux.dev).

It has its own folder, and you can get to the files in there from everywhere: in Android's app "Files" and in every file picker it's "This phone's terminal", under SmoothieSSH. If you want it the other way round, so the terminal sees the downloads, photos and so on of the phone, turn on "All files of the phone" in the settings. Android asks you about that, and then they're in `~/storage`.

## Files for other apps

In Android's file picker, SmoothieSSH has a place called "Servers". Pick a file there, and another app can edit it and save it back to the server. That app only gets this one file and never knows anything about the server.

It logs in by itself for that, so the password has to be saved or it has to be a key. When an app saves something, SmoothieSSH takes care of it until it's really on the server, also if the network is gone for a moment. If the server doesn't want it, you get a notification, and the file is in the folder of the phone's terminal, under "Not saved". Nothing gets lost.

With the app lock on, it's locked, too. If you don't want any of that, turn it off in the settings.

## Moving from JuiceSSH

JuiceSSH tells other apps the names and addresses of your servers, but never how you log in there. That's good, but not when you have fifty of them. So there are two ways:

- **With a key of its own.** You pick the servers. JuiceSSH opens them one after another and logs in as always, and SmoothieSSH runs one command there: it adds one line to `~/.ssh/authorized_keys`, the same thing `ssh-copy-id` does. Then it tries to log in by itself and tells you for every server if that works. You see the line before anything happens. Your passwords and keys never leave JuiceSSH, and it notes in its plugin log what was done.
- **You enter the login**, once for all the servers that have the same one.

If you don't want the key on a server any more, delete the line that ends with `SmoothieSSH` from `~/.ssh/authorized_keys` there. JuiceSSH can't run commands over Mosh, so for those servers only the second way works. They're Mosh servers here, too, and the ones with Telnet come along as well.

Your snippets have their own button, on the page "Snippets".

## Backup

It's in the settings. You choose a password and where the file goes, and on a new phone "Bring back a backup" is right on the first page. If there's something on the phone already, you decide if only the missing things are added or if everything is replaced.

You don't need SmoothieSSH to open it. The file is in the [age](https://age-encryption.org) format, and inside is plain JSON:

```sh
age -d smoothiessh-2026-12-25.age > backup.json
jq -r '.hosts[] | "\(.name) \(.user)@\(.address):\(.port)"' backup.json
(umask 077; jq -r '.keys[] | select(.name == "My phone").private' backup.json > id_phone)
```

After that `backup.json` has all your passwords and keys in it for everyone to read, so don't leave it lying around. And if you forget the password of the backup, nobody can help you, that's the point of it.

## Building

First `native/build.sh`, once: it builds BusyBox, nano, the small part that starts them and the native part of the terminal, and fetches Mosh from ConnectBot. It needs Linux and the Android NDK and takes a few minutes. Then `./gradlew assembleDebug`, or open the folder in Android Studio. Every change is tested on emulated phones with Android 8 and 16 and a real SSH server.

## Bugs and ideas

Please open an [issue](https://github.com/Eugeniusz-Gienek/smoothiessh/issues). It helps to know the Android version and what runs on the server (OpenSSH, Dropbear, something else).

## Licence

[Apache License 2.0](LICENSE.txt). SSH and the terminal come from [ConnectBot](https://connectbot.org)'s libraries [cbssh](https://github.com/connectbot/cbssh) and [termlib](https://github.com/connectbot/termlib), and the interface to JuiceSSH from its [plugin library](https://github.com/Sonelli/juicessh-pluginlibrary).

The editor comes with the fonts JetBrains Mono, IBM Plex Mono and VT323, all under the SIL Open Font License.

Three programs that aren't mine are in the APK and run on their own: BusyBox (GPL 2), nano and Mosh (GPL 3). Their sources, with the script that builds them, are attached to every release. See [NOTICE](NOTICE).
