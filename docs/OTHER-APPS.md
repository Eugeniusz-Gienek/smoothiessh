# Using SmoothieSSH from another app

JuiceSSH lets other apps (it calls them plugins) see the list of servers, log in through it and run commands. SmoothieSSH does the same, in the same way: if your app can talk to JuiceSSH, it only needs other names. So you can also move away from SmoothieSSH one day, just like it helps people to move away from JuiceSSH.

## What your app gets, and what it never gets

- Names, addresses, ports and groups of the servers, if the user allows that in Android.
- A session on a server, if the user says yes to that. SmoothieSSH asks every time, unless they tick "don't ask again" for your app. That lasts until SmoothieSSH is closed.
- What your commands say on that session, and how they ended.

It never gets user names, passwords or keys, and it can't change anything in SmoothieSSH. The user sees an open session in the notification and can end it. Every login and every command is written down in the settings under "Other apps".

## Names

| | JuiceSSH | SmoothieSSH |
|---|---|---|
| Package | `com.sonelli.juicessh` | `io.github.eugeniusz_gienek.smoothiessh` |
| Content provider | `com.sonelli.juicessh.api.v1` | `io.github.eugeniusz_gienek.smoothiessh.api.v1` |
| Permission to read | `….permission.READ_CONNECTIONS`, `….permission.READ_CONNECTION_GROUPS` | `io.github.eugeniusz_gienek.smoothiessh.api.v1.permission.READ_CONNECTIONS` for both |
| Permission to log in | `….permission.OPEN_SESSIONS` | `io.github.eugeniusz_gienek.smoothiessh.api.v1.permission.OPEN_SESSIONS` |
| Service for sessions | `com.sonelli.juicessh.connectionpluginservice` | `io.github.eugeniusz_gienek.smoothiessh.connectionpluginservice` |
| Service for commands | `com.sonelli.juicessh.pluginservice` | `io.github.eugeniusz_gienek.smoothiessh.pluginservice` |
| Page that logs in | `ACTION_VIEW` with `ssh://ID` | `io.github.eugeniusz_gienek.smoothiessh.CONNECT` with `ssh://ID` |

Both permissions are of the kind Android asks the user about, so request them first. Your manifest needs them and, since Android 11, this:

```xml
<queries>
    <package android:name="io.github.eugeniusz_gienek.smoothiessh" />
</queries>
```

## The servers

`content://io.github.eugeniusz_gienek.smoothiessh.api.v1/` has three tables, only for reading:

- `connections`: `id`, `modified`, `nickname`, `address`, `port`, `type` (always 0, SSH; servers with Telnet are left out, as nobody can run commands there). `modified` is always 0.
- `connectiongroups`: `id`, `modified`, `name`
- `connectiongroupmemberships`: `id`, `modified`, `group_id`, `connection_id`

## Logging in and running commands

1. Bind both services. The interfaces are the ones from [JuiceSSH's library](https://github.com/Sonelli/juicessh-pluginlibrary/tree/master/src/main/aidl/com/sonelli/juicessh/pluginlibrary), with the same package names.
2. Start the page with `startActivityForResult`, otherwise SmoothieSSH doesn't know who's asking and doesn't answer. The user is asked there, also for a password if one is needed.
3. With `RESULT_OK` you get `session_id` (int) and `session_key` (String). They only work for your app.
4. `executeCommandOnSession` runs a command, and you get its output line by line, then how it ended (-1 if the server doesn't say). What it writes to stderr isn't passed on, so add `2>&1` if you want that. As many commands as you like can run at the same time.
5. `disconnect` when you're done. If your app goes away and doesn't come back, SmoothieSSH does that after five minutes.

`attach` and `writeToSession` don't work here, because a session like this has no terminal.

[Visitor.java](../app/src/androidTest/java/io/github/eugeniusz_gienek/smoothiessh/Visitor.java) in the tests is a small app that does all of this.
