/* Added by SmoothieSSH. Android doesn't start any file an app has made itself, not even a script. And up to version 8 it
 * would look for things like /bin/sh and /usr/bin/env, but it doesn't have them. But a shell can read a script, so it's
 * treated like the ones without a first line that says what they're for. Only if they want to have a shell */
static int is_shell_script(const char *name)
{
	char line[128], *end;
	struct stat about;
	int fd = open(name, O_RDONLY), got = 0;
	if (fd < 0) return 0;
	/* Whoever has forgotten chmod +x should hear about it, as always */
	if (fstat(fd, &about) == 0 && (about.st_mode & 0111)) got = read(fd, line, sizeof(line) - 1);
	close(fd);
	if (got < 2 || line[0] != '#' || line[1] != '!') return 0;
	line[got] = '\0';
	line[strcspn(line, "\r\n")] = '\0';
	/* "#!/usr/bin/env bash", "#! /bin/sh", "#!/bin/sh -e" */
	for (end = strtok(line + 2, " \t"); end; end = strtok(NULL, " \t")) {
		char *base = strrchr(end, '/');
		base = base ? base + 1 : end;
		if (strcmp(base, "env") == 0) continue;
		return strcmp(base, "sh") == 0 || strcmp(base, "ash") == 0 || strcmp(base, "bash") == 0 || strcmp(base, "dash") == 0;
	}
	return 0;
}

