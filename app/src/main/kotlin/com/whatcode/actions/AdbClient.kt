package com.whatcode.actions

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.crypto.params.AsymmetricKeyParameter
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.CertificateEntry
import org.bouncycastle.tls.CertificateRequest
import org.bouncycastle.tls.DefaultTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.SignatureAndHashAlgorithm
import org.bouncycastle.tls.TlsAuthentication
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.TlsCredentials
import org.bouncycastle.tls.TlsServerCertificate
import org.bouncycastle.tls.crypto.TlsCryptoParameters
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCertificate
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/** The key that the phone learns in pairing. It stays in the app's own storage and is not backed up. */
class AdbKey private constructor(
    val privateKey: AsymmetricKeyParameter,
    val certificate: ByteArray,
    val modulus: BigInteger,
    val exponent: BigInteger,
) {
    companion object {
        @Synchronized
        fun of(context: Context): AdbKey {
            val keyFile = File(context.noBackupFilesDir, "adb_key")
            val certificateFile = File(context.noBackupFilesDir, "adb_certificate")
            if (!keyFile.exists() || !certificateFile.exists()) {
                val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val name = X500Name("CN=WhatCode")
                val day = 86_400_000L
                val now = System.currentTimeMillis()
                val certificate = JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(now - day), Date(now + 36_500 * day), name, pair.public)
                    .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
                keyFile.writeBytes(pair.private.encoded)
                certificateFile.writeBytes(certificate.encoded)
            }
            val encoded = keyFile.readBytes()
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encoded)) as RSAPrivateCrtKey
            return AdbKey(PrivateKeyFactory.createKey(encoded), certificateFile.readBytes(), key.modulus, key.publicExponent)
        }
    }
}

/**
 * TLS 1.3 with the key as the client's certificate. Bouncy Castle's own TLS, because pairing needs exported keying
 * material, which Android does not let apps have. adb's certificate is self-signed and not checked: the pairing code
 * is what proves the other side during pairing.
 */
private class AdbTlsClient(private val crypto13: BcTlsCrypto, private val key: AdbKey) : DefaultTlsClient(crypto13) {

    var exported: ByteArray = ByteArray(0)

    override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.TLSv13.only()

    override fun getAuthentication(): TlsAuthentication {
        val tls = context
        return object : TlsAuthentication {
            override fun notifyServerCertificate(serverCertificate: TlsServerCertificate) {}

            override fun getClientCredentials(certificateRequest: CertificateRequest): TlsCredentials {
                val chain = Certificate(
                    certificateRequest.certificateRequestContext,
                    arrayOf(CertificateEntry(BcTlsCertificate(crypto13, key.certificate), null)),
                )
                return BcDefaultTlsCredentialedSigner(
                    TlsCryptoParameters(tls), crypto13, key.privateKey, chain, SignatureAndHashAlgorithm.rsa_pss_rsae_sha256,
                )
            }
        }
    }

    override fun notifyHandshakeComplete() {
        super.notifyHandshakeComplete()
        // The label ends in a zero byte, as in adb.
        exported = context.exportKeyingMaterial("adb-label\u0000", null, 64)
    }
}

/** The two things done with the phone's own adb: pairing, and running one shell command. Blocking. */
object AdbClient {

    private class Tls(val input: DataInputStream, val output: OutputStream, val exported: ByteArray)

    private fun tls(input: InputStream, output: OutputStream, key: AdbKey): Tls {
        val client = AdbTlsClient(BcTlsCrypto(SecureRandom()), key)
        val protocol = TlsClientProtocol(input, output)
        protocol.connect(client)
        return Tls(DataInputStream(protocol.inputStream), protocol.outputStream, client.exported)
    }

    private fun <T> local(port: Int, use: (Socket) -> T): T = Socket().use { socket ->
        socket.connect(InetSocketAddress("127.0.0.1", port), 5_000)
        socket.soTimeout = 15_000
        use(socket)
    }

    fun pair(port: Int, code: String, key: AdbKey) = local(port) { socket ->
        val tls = tls(socket.getInputStream(), socket.getOutputStream(), key)
        val random = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val exchange = AdbSpake2(true, code.toByteArray() + tls.exported, random)
        AdbWire.writePairing(tls.output, AdbWire.SPAKE2_MSG, exchange.message)
        val cipher = AdbPairingCipher(exchange.key(AdbWire.readPairing(tls.input, AdbWire.SPAKE2_MSG)))
        val info = AdbWire.peerInfo(AdbWire.publicKey(key.modulus, key.exponent), "whatcode@phone")
        AdbWire.writePairing(tls.output, AdbWire.PEER_INFO, cipher.encrypt(info))
        // With a wrong code the answer does not decrypt, or there is none.
        cipher.decrypt(AdbWire.readPairing(tls.input, AdbWire.PEER_INFO))
        Unit
    }

    /** Runs [command] on the Wireless debugging [port] and returns when it has finished. */
    fun shell(port: Int, command: String, key: AdbKey) = local(port) { socket ->
        val plain = DataInputStream(socket.getInputStream())
        AdbWire.write(socket.getOutputStream(), AdbWire.CNXN, AdbWire.VERSION, AdbWire.MAX_DATA, "host::\u0000".toByteArray())
        check(AdbWire.read(plain).command == AdbWire.STLS) { "This is not Wireless debugging." }
        AdbWire.write(socket.getOutputStream(), AdbWire.STLS, AdbWire.TLS_VERSION, 0)
        val tls = tls(plain, socket.getOutputStream(), key)
        // A key that is no longer paired is turned away here.
        check(AdbWire.read(tls.input).command == AdbWire.CNXN) { "The phone does not accept the pairing." }
        AdbWire.write(tls.output, AdbWire.OPEN, 1, 0, "shell:$command\u0000".toByteArray())
        while (true) {
            val message = AdbWire.read(tls.input)
            if (message.command == AdbWire.CLSE) break
            if (message.command == AdbWire.WRTE) AdbWire.write(tls.output, AdbWire.OKAY, 1, message.arg0)
        }
    }
}
