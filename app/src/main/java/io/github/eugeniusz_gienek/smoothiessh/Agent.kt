package io.github.eugeniusz_gienek.smoothiessh

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.AgentIdentity
import org.connectbot.sshlib.AgentProvider
import org.connectbot.sshlib.AgentResult
import org.connectbot.sshlib.AgentSignatureFlags
import org.connectbot.sshlib.AgentSigningContext
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.util.Base64

/** Lets a server log in to others with the keys of this phone. The keys stay here, the server only gets signatures */
class Agent(private val app: App) : AgentProvider {
    /** Nobody is asked for a passphrase in between */
    private val keys get() = app.store.saved.value?.keys.orEmpty().filter { !it.locked || it.passphrase != null }

    override suspend fun getIdentities(): AgentResult<List<AgentIdentity>> =
        AgentResult.Success(keys.map { AgentIdentity(Base64.getDecoder().decode(it.public), it.name) })

    override suspend fun signData(context: AgentSigningContext): AgentResult<ByteArray?> {
        val public = Base64.getEncoder().encodeToString(context.publicKeyBlob)
        val key = keys.find { it.public == public } ?: return AgentResult.Success(null)
        val algorithm = when {
            key.type != "ssh-rsa" -> key.type
            context.flags and AgentSignatureFlags.RSA_SHA2_512 != 0 -> "rsa-sha2-512"
            context.flags and AgentSignatureFlags.RSA_SHA2_256 != 0 -> "rsa-sha2-256"
            else -> key.type
        }
        return try {
            withContext(Dispatchers.Default) {
                AgentResult.Success(SshSigning.signWithKeyPair(algorithm, SshKeys.decodePemPrivateKey(key.private, key.passphrase), context.dataToSign))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(Connection.TAG, "The agent can't sign", e)
            AgentResult.Failure("Can't sign with this key", e)
        }
    }
}
