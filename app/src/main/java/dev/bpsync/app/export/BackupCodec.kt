package dev.bpsync.app.export

import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDateTime
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupProfile(
    val id: Long, val name: String, val color: Int, val userSlot: Int?,
    val birthYear: Int? = null, val targetSys: Int? = null, val targetDia: Int? = null,
    val usualArm: String? = null,
)

@Serializable
data class BackupReading(
    val deviceId: String, val userSlot: Int, val profileId: Long, val measuredAt: String, val zoneId: String,
    val systolic: Int, val diastolic: Int, val pulse: Int, val irregularHeartbeat: Boolean, val bodyMovement: Boolean,
    val raw: String? = null, val source: String, val note: String? = null, val tags: String? = null,
    val excluded: Boolean = false, val syncedAt: Long,
    /** Deleted in the app; kept so a restore doesn't bring it back. */
    val deleted: Boolean = false,
)

@Serializable
data class BackupMedication(val profileId: Long, val startedOn: String, val medicines: String, val note: String? = null)

@Serializable
data class BackupPairing(val deviceAddress: String, val deviceName: String?, val keyHex: String)

@Serializable
data class Backup(
    val format: String = FORMAT,
    val version: Int = 1,
    val createdAt: String,
    val app: String = "BP Sync",
    val profiles: List<BackupProfile>,
    val readings: List<BackupReading>,
    val settings: Settings? = null,
    /** Only present in password-protected backups. */
    val pairing: BackupPairing? = null,
    val medications: List<BackupMedication> = emptyList(),
) {
    companion object { const val FORMAT = "bpsync-backup" }
}

@Serializable
data class EncryptedBackup(
    val format: String = FORMAT,
    val version: Int = 1,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int,
    val salt: String,
    val iv: String,
    val ciphertext: String,
) {
    companion object { const val FORMAT = "bpsync-backup-encrypted" }
}

class WrongPasswordException : Exception("Wrong password, or the file is damaged")

/** Backup file: JSON, optionally sealed with a password (PBKDF2-SHA256 → AES-256-GCM). */
object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private const val ITERATIONS = 210_000
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    fun toBackup(
        profiles: List<ProfileEntity>, readings: List<ReadingEntity>, settings: Settings?, pairing: BackupPairing?,
        medications: List<dev.bpsync.app.data.MedicationChange> = emptyList(),
    ) = Backup(
        medications = medications.map { BackupMedication(it.profileId, it.startedOn.toString(), it.medicines, it.note) },
        createdAt = LocalDateTime.now().toString(),
        profiles = profiles.map { BackupProfile(it.id, it.name, it.color, it.userSlot, it.birthYear, it.targetSys, it.targetDia, it.usualArm) },
        readings = readings.map {
            BackupReading(
                it.deviceId, it.userSlot, it.profileId, it.measuredAt.toString(), it.zoneId, it.systolic, it.diastolic,
                it.pulse, it.irregularHeartbeat, it.bodyMovement, it.raw?.let(b64::encodeToString), it.source,
                it.note, it.tags, it.excluded, it.syncedAt.toEpochMilli(), it.deleted,
            )
        },
        settings = settings,
        pairing = pairing,
    )

    fun profilesOf(b: Backup) = b.profiles.map { ProfileEntity(it.id, it.name, it.color, it.userSlot, it.birthYear, it.targetSys, it.targetDia, it.usualArm) }

    fun medicationsOf(b: Backup) = b.medications.map {
        dev.bpsync.app.data.MedicationChange(profileId = it.profileId, startedOn = java.time.LocalDate.parse(it.startedOn), medicines = it.medicines, note = it.note)
    }

    fun readingsOf(b: Backup) = b.readings.map {
        ReadingEntity(
            deviceId = it.deviceId, userSlot = it.userSlot, profileId = it.profileId,
            measuredAt = LocalDateTime.parse(it.measuredAt), zoneId = it.zoneId, systolic = it.systolic,
            diastolic = it.diastolic, pulse = it.pulse, irregularHeartbeat = it.irregularHeartbeat,
            bodyMovement = it.bodyMovement, raw = it.raw?.let(b64d::decode), source = it.source, note = it.note,
            tags = it.tags, excluded = it.excluded, syncedAt = Instant.ofEpochMilli(it.syncedAt), deleted = it.deleted,
        )
    }

    fun encode(backup: Backup, password: String?): ByteArray {
        val plain = json.encodeToString(Backup.serializer(), backup).toByteArray()
        if (password.isNullOrEmpty()) return plain
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        c.updateAAD(EncryptedBackup.FORMAT.toByteArray())
        val env = EncryptedBackup(
            iterations = ITERATIONS, salt = b64.encodeToString(salt), iv = b64.encodeToString(iv),
            ciphertext = b64.encodeToString(c.doFinal(plain)),
        )
        return json.encodeToString(EncryptedBackup.serializer(), env).toByteArray()
    }

    fun isEncrypted(bytes: ByteArray): Boolean = runCatching {
        json.parseToJsonElement(bytes.decodeToString()).jsonObject["format"]?.jsonPrimitive?.content == EncryptedBackup.FORMAT
    }.getOrDefault(false)

    fun decode(bytes: ByteArray, password: String?): Backup {
        val text = bytes.decodeToString()
        val format = runCatching { json.parseToJsonElement(text).jsonObject["format"]?.jsonPrimitive?.content }.getOrNull()
        return when (format) {
            Backup.FORMAT -> json.decodeFromString(Backup.serializer(), text)
            EncryptedBackup.FORMAT -> {
                val env = json.decodeFromString(EncryptedBackup.serializer(), text)
                if (password.isNullOrEmpty()) throw WrongPasswordException()
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, derive(password, b64d.decode(env.salt), env.iterations), GCMParameterSpec(128, b64d.decode(env.iv)))
                c.updateAAD(EncryptedBackup.FORMAT.toByteArray())
                val plain = runCatching { c.doFinal(b64d.decode(env.ciphertext)) }.getOrElse { throw WrongPasswordException() }
                json.decodeFromString(Backup.serializer(), plain.decodeToString())
            }
            else -> throw IllegalArgumentException("This isn't a BP Sync backup file")
        }
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded
        return SecretKeySpec(k, "AES")
    }
}
