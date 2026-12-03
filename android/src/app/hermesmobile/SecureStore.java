/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

/**
 * 登录口令的本地存储。
 *
 * 统一交给 {@link SecureStore23}（系统 Keystore 里的 AES 密钥，密钥不出 TEE）加密后落盘。
 *
 * 策略：
 * - 加密失败**不降级明文**：宁可这次不记住，也不能让用户在不知情下退回明文；
 * - 旧版本留下的明文值（`plain:` 前缀或裸明文）读到后**立刻重新加密并抹掉明文**（1.13 起）；
 * - 解密失败区分「密钥失效」和「密文被篡改」，后者单独记标记。
 */
final class SecureStore {

    private static final String TAG = "SecureStore";
    private static final String PREFIX_ENC = "enc1:";
    private static final String PREFIX_CENC = "cenc1:";
    private static final String PREFIX_PLAIN = "plain:";
    /** 加密后的 cookie 罐（登录态本身，等于凭据，必须和口令同级保护）。 */
    private static final String KEY_COOKIES = "auth_cookies";

    /** true = 这台设备只能用明文保存口令（Android 5.x），界面据此提示。 */
    static final String KEY_PLAIN_WARN = "cred_plain_warn";
    /** true = 上次加密保存失败（Keystore 异常），已拒绝落盘。 */
    static final String KEY_ENCRYPT_FAILED = "cred_encrypt_failed";
    /** true = 已保存的密文解密失败（密钥被重置或被篡改）。 */
    static final String KEY_DECRYPT_FAILED = "cred_decrypt_failed";

    private SecureStore() {
    }

    /** 保存口令；返回是否真的保存成功（false = 已拒绝写入，界面应提示）。 */
    static boolean savePassword(Context ctx, String password) {
        SharedPreferences p = ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE);
        String value = password == null ? "" : password;
        if (value.isEmpty()) {
            p.edit().remove(LoginActivity.KEY_PASS)
                    .remove(KEY_ENCRYPT_FAILED)
                    .remove(KEY_DECRYPT_FAILED)
                    .apply();
            return true;
        }

        if (Build.VERSION.SDK_INT >= 23) {
            String stored;
            try {
                // 类只在真正需要时才被加载，API 21/22 上不会碰到 Keystore 相关的类
                stored = PREFIX_ENC + SecureStore23.encrypt(value);
            } catch (Throwable e) {
                // 关键：加密失败**不退回明文**
                p.edit().remove(LoginActivity.KEY_PASS)
                        .putBoolean(KEY_ENCRYPT_FAILED, true)
                        .apply();
                Log.w(TAG, "凭据加密失败，已拒绝保存明文", e);
                return false;
            }
            p.edit().putString(LoginActivity.KEY_PASS, stored)
                    .remove(KEY_ENCRYPT_FAILED)
                    .remove(KEY_DECRYPT_FAILED)
                    .remove(KEY_PLAIN_WARN)
                    .apply();
            return true;
        }

        // minSdk 26 起不存在「无 Keystore」的设备：走到这里说明版本判断异常，按加密失败处理
        p.edit().remove(LoginActivity.KEY_PASS).putBoolean(KEY_ENCRYPT_FAILED, true).apply();
        Log.w(TAG, "设备不支持 Keystore AES，已拒绝保存口令");
        return false;
    }

    static String loadPassword(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE);
        String raw = p.getString(LoginActivity.KEY_PASS, "");
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith(PREFIX_ENC)) {
            if (Build.VERSION.SDK_INT < 23) return "";
            try {
                return SecureStore23.decrypt(raw.substring(PREFIX_ENC.length()));
            } catch (SecureStore23.TamperedException e) {
                // 密文被改过：记标记并清掉，界面提示重新登录
                p.edit().remove(LoginActivity.KEY_PASS).putBoolean(KEY_DECRYPT_FAILED, true).apply();
                Log.w(TAG, "凭据密文校验失败（可能被篡改）");
                return "";
            } catch (Throwable e) {
                // 密钥被重置（换机 / 清过密钥库）：正常失效路径
                p.edit().remove(LoginActivity.KEY_PASS).apply();
                Log.w(TAG, "凭据解密失败，已清除", e);
                return "";
            }
        }
        if (raw.startsWith(PREFIX_PLAIN)) {
            // 旧版（Android 5.x 分支）留下的明文：读到就迁移成密文，别让它继续躺在盘上
            return migrateLegacyPlaintext(p, raw.substring(PREFIX_PLAIN.length()));
        }
        // 更早版本留下的裸明文（没有前缀）
        return migrateLegacyPlaintext(p, raw);
    }

    /**
     * 把遗留明文就地升级为 Keystore 密文：成功则抹掉明文；失败则删掉明文并记标记，
     * 让用户重新输入一次口令，而不是继续用明文跑下去。
     */
    private static String migrateLegacyPlaintext(SharedPreferences p, String plain) {
        if (plain == null || plain.isEmpty()) {
            p.edit().remove(LoginActivity.KEY_PASS).apply();
            return "";
        }
        if (Build.VERSION.SDK_INT < 23) {
            // 理论上 minSdk 26 不会走到；保持 fail-closed：不保留明文
            p.edit().remove(LoginActivity.KEY_PASS).putBoolean(KEY_ENCRYPT_FAILED, true).apply();
            return "";
        }
        try {
            String enc = PREFIX_ENC + SecureStore23.encrypt(plain);
            p.edit().putString(LoginActivity.KEY_PASS, enc)
                    .remove(KEY_PLAIN_WARN)
                    .remove(KEY_DECRYPT_FAILED)
                    .remove(KEY_ENCRYPT_FAILED)
                    .apply();
            Log.i(TAG, "已把遗留明文凭据升级为 Keystore 密文");
            return plain;
        } catch (Throwable e) {
            p.edit().remove(LoginActivity.KEY_PASS)
                    .remove(KEY_PLAIN_WARN)
                    .putBoolean(KEY_ENCRYPT_FAILED, true)
                    .apply();
            Log.w(TAG, "遗留明文凭据升级失败，已删除并要求重新输入", e);
            return "";
        }
    }


    /**
     * 保存 cookie 罐（加密）。cookie 等价于登录凭据，明文落盘等于把口令写进磁盘。
     * 返回 false 表示没存成（界面据此提示下次可能要重新登录），绝不降级明文。
     */
    static boolean saveCookies(Context ctx, java.util.Map<String, String> cookies) {
        SharedPreferences p = ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE);
        if (cookies == null || cookies.isEmpty()) {
            p.edit().remove(KEY_COOKIES).apply();
            return true;
        }
        if (Build.VERSION.SDK_INT < 23) return false;
        try {
            String json = app.hermesmobile.core.Json.str(new java.util.LinkedHashMap<String, Object>(cookies));
            p.edit().putString(KEY_COOKIES, PREFIX_CENC + SecureStore23.encrypt(json)).apply();
            return true;
        } catch (Throwable e) {
            p.edit().remove(KEY_COOKIES).apply();
            Log.w(TAG, "cookie 加密失败，已丢弃（不写明文）", e);
            return false;
        }
    }

    /** 读取 cookie 罐；解密失败/被篡改一律清掉并返回空表。 */
    static java.util.Map<String, String> loadCookies(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE);
        String raw = p.getString(KEY_COOKIES, "");
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        if (!raw.startsWith(PREFIX_CENC)) {          // 不是本格式就丢掉，别信任未知内容
            p.edit().remove(KEY_COOKIES).apply();
            return out;
        }
        if (Build.VERSION.SDK_INT < 23) return out;
        try {
            String json = SecureStore23.decrypt(raw.substring(PREFIX_CENC.length()));
            java.util.Map<String, Object> obj = app.hermesmobile.core.Json.obj(json);
            for (java.util.Map.Entry<String, Object> e : obj.entrySet()) {
                if (e.getValue() != null) out.put(e.getKey(), String.valueOf(e.getValue()));
            }
        } catch (Throwable e) {
            p.edit().remove(KEY_COOKIES).apply();
            Log.w(TAG, "cookie 解密失败，已清除", e);
            out.clear();
        }
        return out;
    }

    static void clearCookies(Context ctx) {
        ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_COOKIES).apply();
    }

    /** 明文保存风险（仅旧版本遗留值；minSdk 26 起不再产生）。 */
    static boolean plaintextWarning(Context ctx) {
        return ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_PLAIN_WARN, false);
    }

    /** 上次加密保存失败过。 */
    static boolean encryptFailed(Context ctx) {
        return ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENCRYPT_FAILED, false);
    }

    /** 已保存的凭据被检测到篡改。 */
    static boolean decryptFailed(Context ctx) {
        return ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DECRYPT_FAILED, false);
    }

    static void clear(Context ctx) {
        ctx.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .edit().remove(LoginActivity.KEY_PASS)
                .remove(KEY_ENCRYPT_FAILED)
                .remove(KEY_DECRYPT_FAILED)
                .remove(KEY_PLAIN_WARN)
                .apply();
    }
}
