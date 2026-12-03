/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * API 23+ 的 AES/GCM 加解密，密钥生成在 AndroidKeyStore 里（不出 TEE）。
 * 单独一个类，保证 API 21/22 上只要不调用就不会加载这些 API 23 才有的类型。
 */
final class SecureStore23 {

    private static final String KEY_ALIAS = "hermes_login_key";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";

    private SecureStore23() {
    }

    static String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + "."
                + Base64.encodeToString(ct, Base64.NO_WRAP);
    }

    /** 密文被篡改（GCM 校验失败）时抛出，和「密钥失效」区分开，便于界面告警。 */
    static final class TamperedException extends Exception {
        private static final long serialVersionUID = 1L;

        TamperedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static String decrypt(String packed) throws Exception {
        int dot = packed.indexOf('.');
        if (dot <= 0) throw new IllegalArgumentException("bad payload");
        byte[] iv = Base64.decode(packed.substring(0, dot), Base64.NO_WRAP);
        byte[] ct = Base64.decode(packed.substring(dot + 1), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        try {
            return new String(c.doFinal(ct), "UTF-8");
        } catch (javax.crypto.AEADBadTagException e) {
            // GCM 认证失败 = 密文或 IV 被改过（也可能 IV 复用了旧密钥），单独上报
            throw new TamperedException("凭据密文校验失败", e);
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }
}
