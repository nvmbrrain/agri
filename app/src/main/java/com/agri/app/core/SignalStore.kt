package com.agri.app.core

import com.agri.app.data.AgriDao
import com.agri.app.data.SignalKvEntity
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.KyberPreKeyStore
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyStore
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SessionStore
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyStore
import java.util.UUID

/**
 * Signal Protocol store. Every record is serialized by libsignal and saved in
 * the SQLCipher-encrypted Room database. Records are namespaced by portal id so
 * one device can hold fully separate identities for separate portals.
 */
class RoomSignalStore(private val dao: AgriDao, private val portalId: String) : SignalProtocolStore {
    private fun key(name: String) = "$portalId:$name"

    private fun get(name: String): ByteArray? = dao.kvGet(key(name))
    private fun put(name: String, value: ByteArray) = dao.kvPut(SignalKvEntity(key(name), value))
    private fun remove(name: String) = dao.kvDelete(key(name))

    override fun getIdentityKeyPair(): IdentityKeyPair {
        val bytes = get("identity_pair") ?: error("Signal identity is not initialized")
        return IdentityKeyPair(bytes)
    }

    override fun getLocalRegistrationId(): Int =
        get("registration_id")?.toString(Charsets.UTF_8)?.toIntOrNull() ?: 0

    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val name = "identity:${address.name}:${address.deviceId}"
        val old = get(name)
        val newBytes = identityKey.serialize()
        if (old == null) {
            put(name, newBytes)
            return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        }
        if (old.contentEquals(newBytes)) return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        put(name, newBytes)
        return IdentityKeyStore.IdentityChange.REPLACED_EXISTING
    }

    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction,
    ): Boolean {
        val old = get("identity:${address.name}:${address.deviceId}") ?: return true
        return old.contentEquals(identityKey.serialize())
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? =
        get("identity:${address.name}:${address.deviceId}")?.let { IdentityKey(it) }

    override fun loadPreKey(preKeyId: Int): PreKeyRecord {
        val bytes = get("prekey:$preKeyId") ?: throw InvalidKeyIdException("No prekey $preKeyId")
        return PreKeyRecord(bytes)
    }

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) = put("prekey:$preKeyId", record.serialize())
    override fun containsPreKey(preKeyId: Int): Boolean = get("prekey:$preKeyId") != null
    override fun removePreKey(preKeyId: Int) = remove("prekey:$preKeyId")

    private fun sessionKey(address: SignalProtocolAddress) = "session:${address.name}:${address.deviceId}"

    override fun loadSession(address: SignalProtocolAddress): SessionRecord =
        get(sessionKey(address))?.let { SessionRecord(it) } ?: SessionRecord()

    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> {
        return addresses.map { address ->
            val bytes = get(sessionKey(address)) ?: throw NoSessionException(address, "No session for ${address.name}")
            SessionRecord(bytes)
        }
    }

    override fun getSubDeviceSessions(name: String): List<Int> {
        val prefix = key("session:$name:")
        return dao.kvKeys(prefix).mapNotNull { it.removePrefix(prefix).toIntOrNull() }
    }

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) =
        put(sessionKey(address), record.serialize())

    override fun containsSession(address: SignalProtocolAddress): Boolean = get(sessionKey(address)) != null
    override fun deleteSession(address: SignalProtocolAddress) = remove(sessionKey(address))

    override fun deleteAllSessions(name: String) {
        val prefix = key("session:$name:")
        dao.kvKeys(prefix).forEach { dao.kvDelete(it) }
    }

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord {
        val bytes = get("signedprekey:$signedPreKeyId") ?: throw InvalidKeyIdException("No signed prekey $signedPreKeyId")
        return SignedPreKeyRecord(bytes)
    }

    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
        dao.kvKeys(key("signedprekey:")).mapNotNull { runCatching { SignedPreKeyRecord(dao.kvGet(it)!!) }.getOrNull() }

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) =
        put("signedprekey:$signedPreKeyId", record.serialize())

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean = get("signedprekey:$signedPreKeyId") != null
    override fun removeSignedPreKey(signedPreKeyId: Int) = remove("signedprekey:$signedPreKeyId")

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord {
        val bytes = get("kyberprekey:$kyberPreKeyId") ?: throw InvalidKeyIdException("No kyber prekey $kyberPreKeyId")
        return KyberPreKeyRecord(bytes)
    }

    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
        dao.kvKeys(key("kyberprekey:")).mapNotNull { runCatching { KyberPreKeyRecord(dao.kvGet(it)!!) }.getOrNull() }

    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) =
        put("kyberprekey:$kyberPreKeyId", record.serialize())

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean = get("kyberprekey:$kyberPreKeyId") != null

    /**
     * AGRI's signed Kyber prekey is a last-resort key. It stays available so a
     * friend who was offline can still start a session. Reuse of the same base
     * key with the same prekeys is rejected, which keeps replay protection.
     */
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val usedKey = "used_kyber:$kyberPreKeyId:$signedPreKeyId:${PortalCrypto.hex(baseKey.serialize())}"
        if (get(usedKey) != null) throw ReusedBaseKeyException()
        put(usedKey, byteArrayOf(1))
    }

    // AGRI messages are pairwise one-to-one; group sender keys are stored only to satisfy the interface.
    private fun senderKeyName(address: SignalProtocolAddress, distributionId: UUID) =
        "senderkey:${address.name}:${address.deviceId}:$distributionId"

    override fun storeSenderKey(address: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) =
        put(senderKeyName(address, distributionId), record.serialize())

    override fun loadSenderKey(address: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        get(senderKeyName(address, distributionId))?.let { SenderKeyRecord(it) }
}
