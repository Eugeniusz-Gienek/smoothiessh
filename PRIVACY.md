# Privacy policy

SmoothieSSH connects you to your own servers. It doesn't collect anything about you, and there's nobody it could send it to.

## What stays on the phone

- The servers you save: address, user name, and the password if you want it to be remembered.
- Your keys, and their passphrases if you want them to be remembered.
- The fingerprints of servers you've accepted.
- Groups of servers, snippets, and a few settings.
- What you do in the terminal of the phone itself: its files and the last commands (`~/.history`), in a folder of the app.
- Text files you've changed in the editor but not saved on the server yet (of big ones, only what you've changed). They're deleted when you save them or discard the changes.
- If other apps used SmoothieSSH: which ones, when, on which server, and their commands. The last 300 of these, so you can look at them.

Servers, passwords, keys, fingerprints, groups and snippets are in one file that's encrypted with a key in the Android Keystore. That key can't leave the phone. None of it goes into Android's cloud backup or to a new phone.

A password or passphrase that you type in but don't want to be remembered stays in the phone's memory while you're connected to that server, so a connection that breaks can come back by itself. It's gone when you disconnect or when the app ends.

If you turn on the app lock, Android checks your fingerprint, face or PIN and only tells SmoothieSSH if it was right.

When you open a file or send it to another app, a copy of it is made for that app. The copies are deleted the next time SmoothieSSH starts.

## Where it connects to

Only to the servers you add, when you tap on them or on a widget, when another app opens a file there that you've chosen, and again if such a connection breaks. They see what any server sees: your address in the network, the user name, and what you do there.

To find out which folder your terminal is in, SmoothieSSH runs a small command on the server while a terminal is opened and when you open the file manager. It only looks and changes nothing.

When you edit a file that's bigger than 1 MB, the server is asked to count lines, to find something and to put the new file together, with small commands like `head`, `tail` and `grep`. For that, a temporary folder is made next to the file, and removed again.

With Telnet, nothing is encrypted. That's how Telnet is, and the app says so when you choose it.

Port forwarding only opens the ports you add. All apps on your phone can use the ones that are open there, that's how ports work. Other devices can't, unless you turn on "For other devices, too".

If you let JuiceSSH leave a key for SmoothieSSH, one command runs on each server you picked for that. It adds the key to `~/.ssh/authorized_keys` and reads the user name and the public keys of the server, so SmoothieSSH recognizes it. Nothing else is read or changed.

## Backups

A backup is only made when you tell it to, and it goes to the place you choose. If that's a folder of a cloud app, that app gets the file. It contains everything SmoothieSSH has saved, including passwords and private keys, encrypted with the password you choose for it (age format, scrypt and ChaCha20-Poly1305). That password isn't saved anywhere. If your phone has a screen lock, you have to unlock it once more before a backup is made.

## Other apps

Another app can only see the names, addresses, ports and groups of your servers if you allow that when Android asks you. If it wants to log in to one of them through SmoothieSSH, you're asked again. Then it can run commands on that server and gets what they say. It never gets user names, passwords or keys.

Android's file picker shows the names of your servers and the folder of the phone's terminal. An app only gets the files or folders you choose there, and can read and change those. You can turn that off for the servers, and with the app lock on it's locked, too. What another app saves on a server is kept on the phone until it has arrived there. If the server doesn't take it, it goes into the folder of the phone's terminal.

A widget shows the names and addresses of your servers on your home screen, for everybody who looks at it.

If you allow a server to use your keys (agent forwarding), it gets the public parts of all keys in SmoothieSSH that don't have to be unlocked, and signatures made with them while you're connected. The keys themselves stay on the phone. This is off for every server until you turn it on.

## Permissions

- Internet: for the connections.
- See network connections: to notice when the phone gets into another network, so a connection can come back.
- Biometrics: for the app lock, if you turn it on.
- Foreground service and notifications: so a connection stays open while you use another app, and you can see that and end it.
- Read JuiceSSH's connections, groups and snippets: only if you have JuiceSSH on the phone and want to bring them over from there. Android asks you before that. JuiceSSH never gives out user names, passwords or keys.
- Vibrate: for the terminal bell, if you choose that.
- Open connections in JuiceSSH: only if you want it to leave a key on your servers. Android asks you before that, too.

- All files: only if you turn on "All files of the phone" for the terminal of the phone. Nothing else in the app uses it. Without that, the app only gets the files you pick or share.

## Contact

Questions go to the issue tracker: https://github.com/Eugeniusz-Gienek/smoothiessh/issues
