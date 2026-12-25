#!/usr/bin/env python3
"""Opens a file with age, which only takes a password from somebody who types it"""
import os
import pty
import sys
import tempfile

file, password = sys.argv[1:]
out = os.path.join(tempfile.mkdtemp(), "out")
process, terminal = pty.fork()
if process == 0:
    os.execvp("age", ["age", "-d", "-o", out, file])
said = b""
while b":" not in said:
    said += os.read(terminal, 1000)
os.write(terminal, password.encode() + b"\n")
try:
    while os.read(terminal, 1000):
        pass
except OSError:
    pass  # It has ended
if os.waitstatus_to_exitcode(os.waitpid(process, 0)[1]) == 0:
    sys.stdout.write(open(out).read())
