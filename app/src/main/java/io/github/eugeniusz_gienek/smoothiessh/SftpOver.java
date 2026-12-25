package io.github.eugeniusz_gienek.smoothiessh;

import kotlin.coroutines.Continuation;
import org.connectbot.sshlib.SftpClient;
import org.connectbot.sshlib.SftpResult;
import org.connectbot.sshlib.SshSession;
import org.connectbot.sshlib.client.sftp.SftpClientImpl;

/**
 * SFTP with a program that was started by a command, and not by the SSH server itself. The library can do that, but only
 * for its own use, and Kotlin keeps to that. It's only here because of that.
 */
final class SftpOver {
    private SftpOver() {
    }

    /** Suspends */
    @SuppressWarnings("KotlinInternalInJava")
    static Object open(SshSession session, long timeout, Continuation<? super SftpResult<? extends SftpClient>> next) {
        return SftpClientImpl.Companion.create(session, timeout, next);
    }
}
