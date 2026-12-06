package com.rankedfinance.sync;

/**
 * Lets the Sandbox tool (another package) build the real cipher, whose class is package-private.
 * Test sources only; never ships.
 */
public final class SandboxCipher {

    private SandboxCipher() {}

    public static TokenCipher create(String base64Key, int keyVersion) {
        return new AesGcmTokenCipher(new EncryptionProperties(base64Key, keyVersion));
    }
}
