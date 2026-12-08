package com.trustmesh.crypto;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CryptoUtilsTest {

    @Test
    void sha256ProducesDeterministic64CharHex() {
        String h1 = CryptoUtils.sha256("trustmesh".getBytes(StandardCharsets.UTF_8));
        String h2 = CryptoUtils.sha256("trustmesh".getBytes(StandardCharsets.UTF_8));
        String h3 = CryptoUtils.sha256("trustmesh-modified".getBytes(StandardCharsets.UTF_8));

        assertEquals(64, h1.length());
        assertEquals(h1, h2);
        assertNotEquals(h1, h3);
    }

    @Test
    void computeMerkleRootIsDeterministicRegardlessOfOrder() {
        String a = CryptoUtils.sha256("a".getBytes(StandardCharsets.UTF_8));
        String b = CryptoUtils.sha256("b".getBytes(StandardCharsets.UTF_8));
        String c = CryptoUtils.sha256("c".getBytes(StandardCharsets.UTF_8));

        String root1 = CryptoUtils.computeMerkleRoot(List.of(a, b, c));
        String root2 = CryptoUtils.computeMerkleRoot(List.of(c, a, b));

        assertEquals(64, root1.length());
        assertEquals(root1, root2);
    }

    @Test
    void verifyRsaSignatureValidatesAndRejectsTamperedData() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();

        byte[] payload = "model-weights-sha256-digest".getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(payload);
        String base64Signature = Base64.getEncoder().encodeToString(signer.sign());

        String pemPublicKey = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----";

        assertTrue(CryptoUtils.verifyRsaSignature(payload, base64Signature, pemPublicKey));
        assertFalse(CryptoUtils.verifyRsaSignature(
                "tampered-payload".getBytes(StandardCharsets.UTF_8),
                base64Signature,
                pemPublicKey
        ));
        assertFalse(CryptoUtils.verifyRsaSignature(payload, "invalid-sig", pemPublicKey));
    }
}
