package com.shilapi.xcertplay.pioneer;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;
import java.util.concurrent.Executors;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Host JNI harness: the same native symbols as production, checked against the JDK provider. */
public final class PioneerNativeCrypto {
    static native byte[] transform(boolean seal, byte[] key, byte[] nonce, byte[] input, byte[] aad) throws AEADBadTagException;
    static native byte[] transformSlice(boolean seal, byte[] key, byte[] nonce, byte[] input, byte[] aad, int offset, int length) throws AEADBadTagException;
    static void equal(byte[] a, byte[] b) { if (!Arrays.equals(a, b)) throw new AssertionError("bytes differ"); }
    static byte[] bytes(Random random, int length) { byte[] data = new byte[length]; random.nextBytes(data); return data; }
    static void check(int seed) throws Exception {
        Random random = new Random(seed);
        for (int size : new int[] {0, 1, 63, 64, 65, 1400, 200000, 600000, 7, 0}) {
            byte[] key = bytes(random, 32), nonce = bytes(random, 12), aad = bytes(random, seed % 2 == 0 ? 0 : 12);
            byte[] plain = bytes(random, size);
            Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce));
            cipher.updateAAD(aad);
            byte[] sealed = transform(true, key, nonce, plain, aad);
            equal(cipher.doFinal(plain), sealed);
            byte[] padded = new byte[sealed.length + 20];
            System.arraycopy(sealed, 0, padded, 12, sealed.length);
            byte[] opened = transformSlice(false, key, nonce, padded, aad, 12, sealed.length);
            equal(plain, opened);
            padded[12 + sealed.length - 1] ^= 1;
            try { transformSlice(false, key, nonce, padded, aad, 12, sealed.length); throw new AssertionError("bad tag accepted"); }
            catch (AEADBadTagException expected) {}
            equal(plain, transform(false, key, nonce, sealed, aad));
            equal(plain, opened); // Subsequent scratch use cannot overwrite the Java result.
        }
    }
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        byte[] key = HexFormat.of().parseHex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f");
        byte[] nonce = HexFormat.of().parseHex("070000004041424344454647");
        byte[] aad = HexFormat.of().parseHex("50515253c0c1c2c3c4c5c6c7");
        byte[] plain = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] sealed = transform(true, key, nonce, plain, aad);
        equal(HexFormat.of().parseHex("1ae10b594f09e26a7e902ecbd0600691"), Arrays.copyOfRange(sealed, sealed.length - 16, sealed.length));
        equal(plain, transform(false, key, nonce, sealed, aad));
        for (int[] range : new int[][] {{-1, 16}, {0, -1}, {1, sealed.length}, {Integer.MAX_VALUE, 16}}) {
            try { transformSlice(false, key, nonce, sealed, aad, range[0], range[1]); throw new AssertionError("bad slice accepted"); }
            catch (IllegalArgumentException expected) {}
        }
        try (var pool = Executors.newFixedThreadPool(6)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 12; i++) {
                final int seed = i;
                futures.add(pool.submit(() -> { try { check(seed); } catch (Exception e) { throw new RuntimeException(e); } }));
            }
            for (var future : futures) future.get();
        }
        System.out.println("JNI crypto: RFC8439, JDK parity, offsets, bad tags, scratch growth and 6-thread isolation passed");
    }
}
