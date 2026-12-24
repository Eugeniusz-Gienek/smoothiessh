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
- **Coming from JuiceSSH?** It can bring your servers over. JuiceSSH keeps the logins to itself, so you say once who you are for all the servers that have the same one
- A long press is the right mouse button: paste, copy, select
- Ctrl, Alt, Esc, Tab, arrows and F1 to F12 above the keyboard. Volume keys change the text size
- If the connection breaks, one tap brings it back, and what was in the terminal is still there to read
- Asks if a server is new and warns you if it's suddenly another one

There are no ads, no accounts, and nothing goes anywhere except to your servers. Passwords and keys are encrypted with a key that stays in the phone's own safe (Android Keystore). See [PRIVACY.md](PRIVACY.md).

## How it knows the folder

Nothing is typed into your terminal and nothing gets installed on the server. SmoothieSSH runs a small command next to the terminal over the same connection, and Linux tells it where your shell is. It works with OpenSSH and BusyBox. With `sudo -i` or `su` the terminal belongs to another user and Linux keeps that to itself, so you get the folder where you started that.

The file manager can do what the user you log in with can do, not more.

## Building

`./gradlew assembleDebug`, or open the folder in Android Studio. It needs Android 8 or newer.

## Licence

[Apache License 2.0](LICENSE.txt). SSH and the terminal come from [ConnectBot](https://connectbot.org)'s libraries [cbssh](https://github.com/connectbot/cbssh) and [termlib](https://github.com/connectbot/termlib), see [NOTICE](NOTICE).
