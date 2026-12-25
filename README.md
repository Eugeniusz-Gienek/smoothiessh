[![Build](https://github.com/Eugeniusz-Gienek/smoothiessh/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/smoothiessh/actions/workflows/build.yml)
# [WIP] SmoothieSSH

An SSH client for Android with a file manager built in.

> **Work in progress.** It works already, but things still change from day to day and there's no release yet.

I've used JuiceSSH for years and it did its job, but nobody works on it any more. And two things always bothered me: pasting a config into nano made a mess of it, and there was no way to get a file from the server to the phone, even though SSH can do that by itself.

## What it does

- **Pasting that works**: a config with twenty lines ends up in nano or vim as it was, no strange commands, no staircase. It doesn't matter if it comes from the paste button or from the clipboard of your keyboard, and there's nothing to set up
- **Files right where you are**: one tap opens the file manager in the folder your terminal is in, even inside of tmux. Save files to the phone, open them, send them to another app, or put files from the phone there. Other apps can share to SmoothieSSH, too
- **One login for everything**: several terminals and the files share the same connection
- **Keys**: make one on the phone or import what you have (OpenSSH or PEM, with or without a passphrase)
- **Coming from JuiceSSH?** It brings your servers over, and JuiceSSH can open the door for it: see [below](#moving-from-juicessh)
- **Groups** for your servers, and one server can be in several of them. The ones from JuiceSSH come along
- A long press is the right mouse button: paste, copy, select
- Ctrl, Alt, Esc, Tab, arrows and F1 to F12 above the keyboard. Volume keys change the text size
- Some servers want another terminal type (`linux`, `vt100` and so on), so you can choose one for all or only for that server. There's a bell that vibrates or shows a notification, and a margin if your screen protector covers the edges
- It comes in raspberry, blueberry, kiwi, mango, blackcurrant, liquorice or the colours of your wallpaper, light, dark or really black, and the text can be bigger or smaller
- Agent forwarding: a server you trust can use the keys of your phone to log in to the next one. It's off until you allow it for that server
- [Other apps](docs/OTHER-APPS.md) can log in through SmoothieSSH, the way plugins do with JuiceSSH. It asks you first, never tells them how it logs in, and writes down what they did
- **It comes back by itself**: out of the Wi-Fi, into the tunnel, server restarted, it logs in again as soon as that's possible, and what was in the terminal is still there to read. With tmux you don't even notice, see [below](#staying-connected)
- **App lock**: fingerprint, face or the PIN of your phone, at once or after a while in other apps. Connections stay open meanwhile
- Search in your servers, by name, address, user or group
- It speaks several languages, and it doesn't have to be the one of your phone
- **Backup**: servers, passwords, keys, groups and settings in one file that's locked with your password, see [below](#backup)
- Asks if a server is new and warns you if it's suddenly another one

There are no ads, no accounts, and nothing goes anywhere except to your servers. Passwords and keys are encrypted with a key that stays in the phone's own safe (Android Keystore). See [PRIVACY.md](PRIVACY.md).

## How it knows the folder

Nothing is typed into your terminal and nothing gets installed on the server. SmoothieSSH runs a small command next to the terminal over the same connection, and Linux tells it where your shell is. It works with OpenSSH and BusyBox. With `sudo -i` or `su` the terminal belongs to another user and Linux keeps that to itself, so you get the folder where you started that.

The file manager can do what the user you log in with can do, not more.

## Staying connected

When a connection breaks, the programs in its terminal end with it. That's how SSH works. If they should go on, they need something on the server that holds them, and [tmux](https://github.com/tmux/tmux) is made for that. So there's a "Command after login" for every server (Edit server → More options), and a tap fills in `tmux new -A -s phone`. From then on you get back to where you were, no matter if the phone was in a tunnel for a minute or in your pocket until the next morning.

The command is typed into the first terminal of a connection, also after it came back. More terminals are just terminals.

SmoothieSSH asks the server every half minute if it's still there, and right away when the phone gets into another network or when you come back to the app. If it has to log in again, it uses what's saved for this server. A password you only typed in is kept in the phone's memory until you disconnect, but never written down. If there's something else to enter, like a code, it waits until you look at that server. You can turn all of that off in the settings.

## Moving from JuiceSSH

JuiceSSH tells other apps the names and addresses of your servers, but never how you log in there. That's good, but not when you have fifty of them. So there are two ways:

- **With a key of its own.** You pick the servers. JuiceSSH opens them one after another and logs in as always, and SmoothieSSH runs one command there: it adds one line to `~/.ssh/authorized_keys`, the same thing `ssh-copy-id` does. Then it tries to log in by itself and tells you for every server if that works. You see the line before anything happens. Your passwords and keys never leave JuiceSSH, and it notes in its plugin log what was done.
- **You enter the login**, once for all the servers that have the same one.

If you don't want the key on a server any more, delete the line that ends with `SmoothieSSH` from `~/.ssh/authorized_keys` there. JuiceSSH can't run commands over Mosh, so for those servers only the second way works.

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

`./gradlew assembleDebug`, or open the folder in Android Studio. It needs Android 8 or newer, and every change is tested on Android 8 and 16.

## Licence

[Apache License 2.0](LICENSE.txt). SSH and the terminal come from [ConnectBot](https://connectbot.org)'s libraries [cbssh](https://github.com/connectbot/cbssh) and [termlib](https://github.com/connectbot/termlib), and the interface to JuiceSSH from its [plugin library](https://github.com/Sonelli/juicessh-pluginlibrary), see [NOTICE](NOTICE).
