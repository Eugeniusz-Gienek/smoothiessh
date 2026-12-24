#!/usr/bin/env python3
"""The pretended JuiceSSH of the tests has no SSH of its own. This runs its commands here as sshd would do it: in the
shell of the user, at home. It gets the user and the command in a line each, and answers with "1 " and a line of what
the command says, or "0 " and how it ended."""
import pwd
import socketserver
import subprocess


class Command(socketserver.StreamRequestHandler):
    def handle(self):
        user = pwd.getpwnam(self.rfile.readline().decode().strip())
        command = self.rfile.readline().decode().rstrip("\n")
        process = subprocess.Popen(
            [user.pw_shell, "-c", command], cwd=user.pw_dir, user=user.pw_uid, group=user.pw_gid, extra_groups=[],
            env={"HOME": user.pw_dir, "USER": user.pw_name, "LOGNAME": user.pw_name, "SHELL": user.pw_shell, "PATH": "/usr/bin:/bin"},
            stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
        )
        for line in process.stdout:
            self.wfile.write(b"1 " + line.rstrip(b"\n") + b"\n")
        self.wfile.write(b"0 %d\n" % process.wait())


socketserver.ThreadingTCPServer.allow_reuse_address = True
socketserver.ThreadingTCPServer(("127.0.0.1", 2223), Command).serve_forever()
