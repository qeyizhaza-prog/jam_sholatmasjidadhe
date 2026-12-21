package com.masjiddigital.tv.pairing

import android.content.Context
import android.os.Build
import com.masjiddigital.shared.*
import com.masjiddigital.tv.data.MasjidDatabaseHelper
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class PendingApprovalRequest(
    val sessionId: String,
    val adminDeviceId: String,
    val adminDeviceName: String,
    val tvName: String,
    val connectionMethod: String,
    val verificationCode: String,
    val expiresAt: Long
)

class PairingSessionManager(
    context: Context,
    private val dbHelper: MasjidDatabaseHelper,
    private val onApprovalRequested: (PendingApprovalRequest) -> Unit
) {
    private val prefs = context.getSharedPreferences("masjid_tv_identity", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    val deviceId: String = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("device_id", it).apply()
    }

    val tvName: String
        get() = prefs.getString("tv_name", null) ?: "TV ${Build.MODEL}"

    private data class ActiveQr(
        val pairingToken: String,
        val nonce: String,
        val pairingCode: String,
        val expiresAt: Long,
        var used: Boolean = false
    )

    private data class SessionRecord(
        val sessionId: String,
        val adminDeviceId: String,
        val adminDeviceName: String,
        val connectionMethod: String,
        val verificationCode: String,
        var status: String, // PENDING, APPROVED, REJECTED, EXPIRED
        var sessionToken: String? = null,
        var expiresAt: Long
    )

    @Volatile
    private var currentQr: ActiveQr? = null
    private val sessions = ConcurrentHashMap<String, SessionRecord>()
    private val validBearerTokens = ConcurrentHashMap<String, SessionRecord>()

    fun generateQrPayload(
        hostIp: String,
        port: Int,
        bluetoothSupported: Boolean,
        btAddress: String?,
        connectionModel: String = ConnectionMethod.HOTSPOT,
        hotspotSsid: String? = null,
        hotspotPassword: String? = null
    ): PairingQrPayload {
        val now = System.currentTimeMillis()
        val token = generateSecureToken(24)
        val nonce = generateSecureToken(12)
        val pairingCode = String.format("%06d", random.nextInt(1_000_000))
        val expiresAt = now + ProtocolConstants.PAIRING_QR_TTL_MS
        currentQr = ActiveQr(token, nonce, pairingCode, expiresAt, used = false)

        return PairingQrPayload(
            protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
            deviceId = deviceId,
            tvName = tvName,
            hostIp = hostIp,
            port = port,
            pairingToken = token,
            nonce = nonce,
            expiresAt = expiresAt,
            bluetoothAddress = btAddress,
            bluetoothSupported = bluetoothSupported,
            connectionModel = connectionModel,
            hotspotSsid = hotspotSsid,
            hotspotPassword = hotspotPassword,
            pairingCode = pairingCode
        )
    }

    @Synchronized
    fun handlePairRequest(req: PairRequestBody): PairRequestResponse {
        val qr = currentQr
        val now = System.currentTimeMillis()

        val matchesQrToken = qr != null && qr.pairingToken == req.pairingToken && qr.nonce == req.nonce
        val matchesShortCode = qr != null && req.pairingToken == "CODE:${qr.pairingCode}"

        if (qr == null || qr.used || now > qr.expiresAt || (!matchesQrToken && !matchesShortCode)) {
            return PairRequestResponse(
                sessionId = "",
                verificationCode = "",
                status = "EXPIRED",
                message = "QR / Kode Pairing sudah kedaluwarsa atau tidak cocok. Muat ulang QR di layar TV."
            )
        }

        // Single-use pairing token
        qr.used = true

        val sessionId = UUID.randomUUID().toString()
        val verificationCode = String.format("%06d", random.nextInt(1_000_000))
        val approvalExpiresAt = now + ProtocolConstants.APPROVAL_TIMEOUT_MS

        val record = SessionRecord(
            sessionId = sessionId,
            adminDeviceId = req.adminDeviceId,
            adminDeviceName = req.adminDeviceName.ifBlank { "HP Admin" },
            connectionMethod = req.connectionMethod,
            verificationCode = verificationCode,
            status = "PENDING",
            expiresAt = approvalExpiresAt
        )
        sessions[sessionId] = record

        dbHelper.recordTransferSession(
            sessionId = sessionId,
            adminDeviceId = record.adminDeviceId,
            adminDeviceName = record.adminDeviceName,
            method = record.connectionMethod,
            verificationCode = verificationCode,
            status = "PENDING",
            expiresAt = approvalExpiresAt
        )

        // Trigger mandatory approval dialog on TV screen
        onApprovalRequested(
            PendingApprovalRequest(
                sessionId = sessionId,
                adminDeviceId = record.adminDeviceId,
                adminDeviceName = record.adminDeviceName,
                tvName = tvName,
                connectionMethod = record.connectionMethod,
                verificationCode = verificationCode,
                expiresAt = approvalExpiresAt
            )
        )

        return PairRequestResponse(
            sessionId = sessionId,
            verificationCode = verificationCode,
            status = "PENDING",
            message = "Menunggu persetujuan di layar TV."
        )
    }

    /**
     * Bluetooth RFCOMM pairing request (already authenticated by Android Bluetooth bonding + mandatory TV approval dialog).
     */
    @Synchronized
    fun handleBluetoothPairRequest(req: PairRequestBody): PairRequestResponse {
        val now = System.currentTimeMillis()
        val sessionId = UUID.randomUUID().toString()
        val verificationCode = String.format("%06d", random.nextInt(1_000_000))
        val approvalExpiresAt = now + ProtocolConstants.APPROVAL_TIMEOUT_MS

        val record = SessionRecord(
            sessionId = sessionId,
            adminDeviceId = req.adminDeviceId,
            adminDeviceName = req.adminDeviceName.ifBlank { "HP Admin (BT)" },
            connectionMethod = ConnectionMethod.BLUETOOTH,
            verificationCode = verificationCode,
            status = "PENDING",
            expiresAt = approvalExpiresAt
        )
        sessions[sessionId] = record
        dbHelper.recordTransferSession(
            sessionId = sessionId,
            adminDeviceId = record.adminDeviceId,
            adminDeviceName = record.adminDeviceName,
            method = ConnectionMethod.BLUETOOTH,
            verificationCode = verificationCode,
            status = "PENDING",
            expiresAt = approvalExpiresAt
        )

        onApprovalRequested(
            PendingApprovalRequest(
                sessionId = sessionId,
                adminDeviceId = record.adminDeviceId,
                adminDeviceName = record.adminDeviceName,
                tvName = tvName,
                connectionMethod = ConnectionMethod.BLUETOOTH,
                verificationCode = verificationCode,
                expiresAt = approvalExpiresAt
            )
        )

        return PairRequestResponse(
            sessionId = sessionId,
            verificationCode = verificationCode,
            status = "PENDING",
            message = "Menunggu persetujuan koneksi Bluetooth di layar TV."
        )
    }

    @Synchronized
    fun approveSession(sessionId: String): Boolean {
        val record = sessions[sessionId] ?: return false
        val now = System.currentTimeMillis()
        if (record.status != "PENDING" || now > record.expiresAt) {
            record.status = "EXPIRED"
            dbHelper.updateTransferSessionStatus(sessionId, "EXPIRED")
            return false
        }
        val token = generateSecureToken(32)
        val tokenExpiry = now + ProtocolConstants.SESSION_TOKEN_TTL_MS
        record.status = "APPROVED"
        record.sessionToken = token
        record.expiresAt = tokenExpiry
        validBearerTokens[token] = record
        dbHelper.updateTransferSessionStatus(sessionId, "APPROVED")
        return true
    }

    @Synchronized
    fun rejectSession(sessionId: String) {
        val record = sessions[sessionId] ?: return
        record.status = "REJECTED"
        dbHelper.updateTransferSessionStatus(sessionId, "REJECTED")
    }

    fun getPairStatus(sessionId: String): PairStatusResponse {
        val record = sessions[sessionId]
            ?: return PairStatusResponse(sessionId = sessionId, status = "EXPIRED")

        val now = System.currentTimeMillis()
        if (record.status == "PENDING" && now > record.expiresAt) {
            record.status = "EXPIRED"
            dbHelper.updateTransferSessionStatus(sessionId, "EXPIRED")
        }

        return PairStatusResponse(
            sessionId = record.sessionId,
            status = record.status,
            sessionToken = if (record.status == "APPROVED") record.sessionToken else null,
            expiresAt = if (record.status == "APPROVED") record.expiresAt else null,
            tvName = tvName,
            deviceId = deviceId
        )
    }

    fun validateBearerToken(authHeader: String?): Boolean {
        if (authHeader.isNullOrBlank() || !authHeader.startsWith("Bearer ")) return false
        val token = authHeader.removePrefix("Bearer ").trim()
        val record = validBearerTokens[token] ?: return false
        if (System.currentTimeMillis() > record.expiresAt || record.status != "APPROVED") {
            validBearerTokens.remove(token)
            return false
        }
        return true
    }

    private fun generateSecureToken(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
