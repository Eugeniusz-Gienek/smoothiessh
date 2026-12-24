# Privacy policy

SmoothieSSH connects you to your own servers. It doesn't collect anything about you, and there's nobody it could send it to.

## What stays on the phone

- The servers you save: address, user name, and the password if you want it to be remembered.
- Your keys, and their passphrases if you want them to be remembered.
- The fingerprints of servers you've accepted.
- A few settings.

Servers, passwords, keys and fingerprints are in one file that's encrypted with a key in the Android Keystore. That key can't leave the phone. None of it goes into Android's cloud backup or to a new phone.

When you open a file or send it to another app, a copy of it is made for that app. The copies are deleted the next time SmoothieSSH starts.

## Where it connects to

Only to the servers you add, when you tap on them. They see what any server sees: your address in the network, the user name, and what you do there.

To find out which folder your terminal is in, SmoothieSSH runs a small command on the server while a terminal is opened and when you open the file manager. It only looks and changes nothing.

If you let JuiceSSH leave a key for SmoothieSSH, one command runs on each server you picked for that. It adds the key to `~/.ssh/authorized_keys` and reads the user name and the public keys of the server, so SmoothieSSH recognizes it. Nothing else is read or changed.

## Permissions

- Internet: for the connections.
- Foreground service and notifications: so a connection stays open while you use another app, and you can see that and end it.
- Read JuiceSSH's connections and groups: only if you have JuiceSSH on the phone and want to bring your servers over from there. Android asks you before that. JuiceSSH never gives out user names, passwords or keys.
- Open connections in JuiceSSH: only if you want it to leave a key on your servers. Android asks you before that, too.

It has no permission for the files on your phone. It gets the ones you pick or share, and nothing else.

## Contact

Questions go to the issue tracker: https://github.com/Eugeniusz-Gienek/smoothiessh/issues
