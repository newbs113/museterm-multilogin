package com.museterm.multilogin;

import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Pure Java salted PBKDF2WithHmacSHA256 PIN verifier.
 * Plaintext PINs are never persisted.
 */
public final class PinLock {

    private static final int ITERATIONS = 10000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    public static final class HashPair {
        public final String saltHex;
        public final String hashHex;

        public HashPair(String saltHex, String hashHex) {
            this.saltHex = saltHex;
            this.hashHex = hashHex;
        }
    }

    private PinLock() {
    }

    public static boolean isValidPinFormat(String pin) {
        return pin != null && pin.matches("^\\d{4,8}$");
    }

    public static HashPair create(String pin) {
        if (!isValidPinFormat(pin)) {
            throw new IllegalArgumentException("PIN harus 4-8 digit angka");
        }
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        byte[] hash = derive(pin.toCharArray(), salt);
        return new HashPair(toHex(salt), toHex(hash));
    }

    public static boolean verify(String pin, String saltHex, String expectedHashHex) {
        if (pin == null || saltHex == null || expectedHashHex == null
                || saltHex.isEmpty() || expectedHashHex.isEmpty()) {
            return false;
        }
        try {
            byte[] salt = fromHex(saltHex);
            byte[] expected = fromHex(expectedHashHex);
            byte[] actual = derive(pin.toCharArray(), salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] derive(char[] pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin, salt, ITERATIONS, KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("Gagal menghitung hash PIN", e);
        }
    }

    private static String toHex(byte[] bytes) {
        char[] hexChars = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hexChars[v >>> 4];
            out[i * 2 + 1] = hexChars[v & 0x0F];
        }
        return new String(out);
    }

    private static byte[] fromHex(String hex) {
        if ((hex.length() & 1) != 0) {
            throw new IllegalArgumentException("Invalid hex length");
        }
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("Invalid hex char");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
