package pro.sketchware.connectors;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import pro.sketchware.SketchApplication;

/**
 * Credential protection for the Cloud Connectors.
 *
 * <p>Two jobs:</p>
 * <ol>
 *   <li><b>At rest (design time):</b> connector credentials saved by
 *   {@link ConnectorManager} are sealed with AES-256-GCM under a key derived
 *   from an install-scoped random secret, so other apps or casual file
 *   browsing cannot read them.</li>
 *   <li><b>At build time:</b> credentials baked into a generated APK are never
 *   written as plaintext. {@link #obfuscateForBuild(String, byte[])} produces
 *   layered (XOR + Base64) blobs that only the generated runtime decrypts, and
 *   that runtime derives part of its key from the app's signing certificate —
 *   so repackaging (re-signing) the APK turns every credential into garbage
 *   while the untouched, properly signed app keeps working.</li>
 * </ol>
 */
public final class SecureVault {

    private static final String KEY_FILE = "connectors_vault.key";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;
    private static final int PBKDF2_ITERATIONS = 12000;

    private static volatile byte[] cachedDeviceKey;

    private SecureVault() {
    }

    // ------------------------------------------------------------------
    // Design-time (at rest) protection
    // ------------------------------------------------------------------

    /** @return Base64 of {@code iv || ciphertext || tag}. */
    @NonNull
    public static String encryptForStorage(@NonNull String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, storageKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("Credential encryption failed", e);
        }
    }

    @NonNull
    public static String decryptForStorage(@NonNull String stored) {
        try {
            byte[] all = Base64.decode(stored, Base64.NO_WRAP);
            byte[] iv = Arrays.copyOfRange(all, 0, GCM_IV_BYTES);
            byte[] ciphertext = Arrays.copyOfRange(all, GCM_IV_BYTES, all.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, storageKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Credential decryption failed", e);
        }
    }

    @NonNull
    private static SecretKeySpec storageKey() throws Exception {
        byte[] raw = deviceKey();
        PBEKeySpec spec = new PBEKeySpec(
                new String(Base64.encode(raw, Base64.NO_WRAP), StandardCharsets.UTF_8).toCharArray(),
                raw, PBKDF2_ITERATIONS, 256);
        byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
        return new SecretKeySpec(key, "AES");
    }

    @NonNull
    private static byte[] deviceKey() {
        byte[] local = cachedDeviceKey;
        if (local != null) return local;
        synchronized (SecureVault.class) {
            if (cachedDeviceKey == null) {
                Context context = SketchApplication.getContext();
                File keyFile = new File(context.getFilesDir(), KEY_FILE);
                try {
                    if (keyFile.isFile()) {
                        cachedDeviceKey = Base64.decode(
                                new String(java.nio.file.Files.readAllBytes(keyFile.toPath()), StandardCharsets.UTF_8),
                                Base64.NO_WRAP);
                    } else {
                        byte[] fresh = new byte[32];
                        new SecureRandom().nextBytes(fresh);
                        java.nio.file.Files.write(keyFile.toPath(),
                                Base64.encodeToString(fresh, Base64.NO_WRAP).getBytes(StandardCharsets.UTF_8));
                        cachedDeviceKey = fresh;
                    }
                } catch (Exception e) {
                    // Fall back to an ephemeral key; storage encryption still
                    // works for the current session.
                    byte[] fallback = new byte[32];
                    new SecureRandom().nextBytes(fallback);
                    cachedDeviceKey = fallback;
                }
            }
            return cachedDeviceKey;
        }
    }

    // ------------------------------------------------------------------
    // Build-time obfuscation (values baked into generated APKs)
    // ------------------------------------------------------------------

    /**
     * Layers {@code plaintext} as {@code Base64(XOR(XOR(plain, key), salt))}
     * where {@code key} is the per-build key and {@code salt} is derived from
     * the plaintext position, so no two blobs share the same keystream.
     */
    @NonNull
    public static String obfuscateForBuild(@NonNull String plaintext, @NonNull byte[] buildKey, int slot) {
        byte[] salt = positionSalt(buildKey, slot);
        byte[] data = plaintext.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (data[i] ^ buildKey[i % buildKey.length] ^ salt[i % salt.length]);
        }
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    @NonNull
    static byte[] positionSalt(@NonNull byte[] buildKey, int slot) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(buildKey);
            digest.update((byte) (slot & 0xff));
            digest.update((byte) ((slot >> 8) & 0xff));
            return digest.digest();
        } catch (Exception e) {
            return buildKey.clone();
        }
    }

    /** Generates a random per-build key. */
    @NonNull
    public static byte[] newBuildKey() {
        byte[] key = new byte[24];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /**
     * @return SHA-256 of the app's signing certificate, or {@code null} when it
     * cannot be read. The generated runtime mixes this into its decrypt key so
     * that re-signed (repackaged) builds cannot recover credentials.
     */
    @Nullable
    public static byte[] signingCertDigest(@NonNull Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                info = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null) return null;
                Signature[] signatures = info.signingInfo.getApkContentsSigners();
                if (signatures == null || signatures.length == 0) return null;
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update(signatures[0].toByteArray());
                return digest.digest();
            } else {
                @SuppressWarnings("deprecation")
                PackageInfo legacy = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
                @SuppressWarnings("deprecation")
                Signature[] signatures = legacy.signatures;
                if (signatures == null || signatures.length == 0) return null;
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                digest.update(signatures[0].toByteArray());
                return digest.digest();
            }
        } catch (Exception e) {
            return null;
        }
    }
}
