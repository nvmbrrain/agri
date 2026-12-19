package com.agri.app.core

import android.util.Base64
import com.agri.app.data.AgriDao
import com.agri.app.data.DeviceBundleDto
import com.agri.app.data.EncryptedEnvelope
import com.agri.app.data.SignalKvEntity
import com.agri.app.data.SignedKeyDto
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class RegistrationKeys(
    val identityKey: String,
    val registrationId: Int,
    val signedPreKey: SignedKeyDto,
    val kyberPreKey: SignedKeyDto,
)

/**
 * Real Signal Protocol sessions powered by the official libsignal-android
 * library: X3DH (with Kyber prekeys) for session setup and Double Ratchet for
 * every message. AGRI does not implement any custom cryptography.
 */
@Singleton
class SignalService @Inject constructor(
    private val dao: AgriDao,
    @ApplicationContext private val context: Context,
) {
    private val locks = ConcurrentHashMap<String, Any>()

    private fun lock(portalId: String): Any = locks.getOrPut(portalId) { Any() }
    private fun store(portalId: String) = RoomSignalStore(dao, portalId)
    private fun k(portalId: String, name: String) = "$portalId:$name"

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String): ByteArray = Base64.decode(text, Base64.DEFAULT)

    /** Device ids on the relay are UUIDs. Signal addresses need a stable small integer per account. */
    fun protocolDeviceId(serverDeviceId: String): Int {
        val hash = serverDeviceId.hashCode() and 0x7fffffff
        return if (hash == 0) 1 else hash
    }

    /** Creates identity, signed prekey and last-resort Kyber prekey once per portal. */
    private fun ensureIdentityLocked(portalId: String): IdentityKeyPair {
        val existing = dao.kvGet(k(portalId, "identity_pair"))
        if (existing != null) return IdentityKeyPair(existing)

        val identity = IdentityKeyPair.generate()
        val registrationId = KeyHelper.generateRegistrationId(false)
        val now = System.currentTimeMillis()

        val signedPair = ECKeyPair.generate()
        val signedSig = identity.privateKey.calculateSignature(signedPair.publicKey.serialize())
        val signedRecord = SignedPreKeyRecord(SIGNED_PREKEY_ID, now, signedPair, signedSig)

        val kyberPair = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kyberSig = identity.privateKey.calculateSignature(kyberPair.publicKey.serialize())
        val kyberRecord = KyberPreKeyRecord(KYBER_PREKEY_ID, now, kyberPair, kyberSig)

        dao.kvPut(SignalKvEntity(k(portalId, "identity_pair"), identity.serialize()))
        dao.kvPut(SignalKvEntity(k(portalId, "registration_id"), registrationId.toString().toByteArray()))
        dao.kvPut(SignalKvEntity(k(portalId, "signedprekey:$SIGNED_PREKEY_ID"), signedRecord.serialize()))
        dao.kvPut(SignalKvEntity(k(portalId, "kyberprekey:$KYBER_PREKEY_ID"), kyberRecord.serialize()))
        return identity
    }

    fun prepareRegistration(portalId: String): RegistrationKeys = synchronized(lock(portalId)) {
        val identity = ensureIdentityLocked(portalId)
        val registrationId = dao.kvGet(k(portalId, "registration_id"))!!.toString(Charsets.UTF_8).toInt()
        val signed = SignedPreKeyRecord(dao.kvGet(k(portalId, "signedprekey:$SIGNED_PREKEY_ID"))!!)
        val kyber = KyberPreKeyRecord(dao.kvGet(k(portalId, "kyberprekey:$KYBER_PREKEY_ID"))!!)
        RegistrationKeys(
            identityKey = b64(identity.publicKey.serialize()),
            registrationId = registrationId,
            signedPreKey = SignedKeyDto(signed.id, b64(signed.keyPair.publicKey.serialize()), b64(signed.signature)),
            kyberPreKey = SignedKeyDto(kyber.id, b64(kyber.keyPair.publicKey.serialize()), b64(kyber.signature)),
        )
    }

    fun localFingerprint(portalId: String): String = synchronized(lock(portalId)) {
        val identity = ensureIdentityLocked(portalId)
        runCatching { identity.publicKey.fingerprint }.getOrElse { PortalCrypto.sha256Hex(b64(identity.publicKey.serialize())).take(30).uppercase() }
    }

    fun fingerprintOf(identityKeyB64: String): String = runCatching {
        val id = IdentityKey(unb64(identityKeyB64))
        id.fingerprint
    }.getOrElse { PortalCrypto.sha256Hex(identityKeyB64).take(30).uppercase() }

    /**
     * Encrypts one plaintext payload for one recipient device. The first message
     * builds a session from the contact's public prekey bundle; later messages
     * advance the Double Ratchet.
     */
    fun encrypt(portalId: String, accountId: String, device: DeviceBundleDto, plaintext: ByteArray): EncryptedEnvelope =
        synchronized(lock(portalId)) {
            val store = store(portalId)
            val address = SignalProtocolAddress(accountId, protocolDeviceId(device.deviceId))
            if (!store.containsSession(address)) {
                val bundle = PreKeyBundle(
                    device.registrationId,
                    protocolDeviceId(device.deviceId),
                    -1,
                    null,
                    device.signedPreKeyId,
                    ECPublicKey(unb64(device.signedPreKeyPublic)),
                    unb64(device.signedPreKeySignature),
                    IdentityKey(unb64(device.identityKey)),
                    device.kyberPreKeyId,
                    KEMPublicKey(unb64(device.kyberPreKeyPublic)),
                    unb64(device.kyberPreKeySignature),
                )
                SessionBuilder(store, address).process(bundle)
            }
            val message = SessionCipher(store, address).encrypt(plaintext)
            EncryptedEnvelope(message.type, b64(message.serialize()))
        }

    fun decrypt(portalId: String, senderAccountId: String, senderDeviceId: String, cipherType: Int, ciphertextB64: String): ByteArray =
        synchronized(lock(portalId)) {
            val store = store(portalId)
            val address = SignalProtocolAddress(senderAccountId, protocolDeviceId(senderDeviceId))
            val cipher = SessionCipher(store, address)
            val bytes = unb64(ciphertextB64)
            if (cipherType == CiphertextMessage.PREKEY_TYPE) cipher.decrypt(PreKeySignalMessage(bytes))
            else cipher.decrypt(SignalMessage(bytes))
        }

    fun hasSession(portalId: String, accountId: String, serverDeviceId: String): Boolean =
        synchronized(lock(portalId)) {
            store(portalId).containsSession(SignalProtocolAddress(accountId, protocolDeviceId(serverDeviceId)))
        }

    companion object {
        const val SIGNED_PREKEY_ID = 1
        const val KYBER_PREKEY_ID = 1001
    }
}
