/*
 * Hermes Mobile — OutboxStore 行为测试（纯 JVM，不需要设备）
 * Copyright (c) 2026 aaiuh
 */
package app.hermesmobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用内存版 SharedPreferences 验证队列落盘：
 * 覆盖「排队消息刷新后丢失」的修复（逐条存、删短清理、旧格式迁移、会话隔离）。
 */
public final class OutboxStoreTest {

    private static int pass, fail;

    /** 最小可用的内存 Preferences。 */
    static final class MemPrefs implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();
        public Map<String, ?> getAll() { return map; }
        public String getString(String k, String d) { Object v = map.get(k); return v == null ? d : (String) v; }
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String k, Set<String> d) { Object v = map.get(k); return v == null ? d : (Set<String>) v; }
        public int getInt(String k, int d) { Object v = map.get(k); return v == null ? d : (Integer) v; }
        public long getLong(String k, long d) { Object v = map.get(k); return v == null ? d : (Long) v; }
        public float getFloat(String k, float d) { Object v = map.get(k); return v == null ? d : (Float) v; }
        public boolean getBoolean(String k, boolean d) { Object v = map.get(k); return v == null ? d : (Boolean) v; }
        public boolean contains(String k) { return map.containsKey(k); }
        public SharedPreferences.Editor edit() { return new MemEditor(this); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        public void clearAll() { map.clear(); }
    }

    static final class MemEditor implements SharedPreferences.Editor {
        private final MemPrefs p;
        private final Map<String, Object> pending = new HashMap<>();
        private final List<String> removed = new ArrayList<>();
        MemEditor(MemPrefs p) { this.p = p; }
        public SharedPreferences.Editor putString(String k, String v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor putStringSet(String k, Set<String> v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor putInt(String k, int v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor putLong(String k, long v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor putFloat(String k, float v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
        public SharedPreferences.Editor remove(String k) { removed.add(k); return this; }
        public SharedPreferences.Editor clear() { p.map.clear(); return this; }
        public boolean commit() { apply(); return true; }
        public void apply() {
            for (Map.Entry<String, Object> e : pending.entrySet()) p.map.put(e.getKey(), e.getValue());
            for (String k : removed) p.map.remove(k);
            pending.clear(); removed.clear();
        }
    }

    /** 用恒定的 Context 替身拿到同一份 MemPrefs（OutboxStore 内部走 getSharedPreferences）。 */
    public static void main(String[] args) {
        MemPrefs mem = new MemPrefs();
        OutboxStore store = new OutboxStore(null) {
            @Override SharedPreferences prefs() { return mem; }
        };

        String sid = "sess-A";
        store.save(sid, Arrays.asList("第一条", "第二条", "第三条"));
        ok("存 3 条后读回 3 条", store.load(sid).size() == 3, store.load(sid).toString());
        ok("顺序与内容正确",
                store.load(sid).equals(Arrays.asList("第一条", "第二条", "第三条")), store.load(sid).toString());

        // 删短后不能残留
        store.save(sid, Arrays.asList("只留一条"));
        List<String> after = store.load(sid);
        ok("删短后只剩 1 条", after.size() == 1, after.toString());
        ok("残留序号已清理", !mem.map.containsKey("outbox_" + sid + "_1"), null);

        // 清空
        store.save(sid, new ArrayList<String>());
        ok("清空后读回 0 条", store.load(sid).isEmpty(), store.load(sid).toString());

        // 会话隔离
        store.save("sess-B", Arrays.asList("B 的消息"));
        ok("A 清空不影响 B", store.load(sid).isEmpty() && store.load("sess-B").size() == 1, null);

        // 旧格式迁移（\u0001 拼接）
        mem.clearAll();
        String legacySid = "sess-L";
        mem.map.put("outbox_" + legacySid, "旧一\u0001旧二\u0001旧三");
        List<String> migrated = store.load(legacySid);
        ok("旧格式能读出来", migrated.size() == 3, migrated.toString());
        ok("旧键已删除", !mem.map.containsKey("outbox_" + legacySid), null);
        ok("已迁移为新格式", store.load(legacySid).equals(migrated), store.load(legacySid).toString());

        // 特殊字符不再冲垮整队（原来用 \u0001 拼接会在这里炸）
        mem.clearAll();
        store.save("sess-C", Arrays.asList("含分隔符\u0001的消息", "普通消息"));
        ok("含分隔符的消息独立成条", store.load("sess-C").size() == 2, store.load("sess-C").toString());

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        if (fail > 0) System.exit(1);
    }

    private static void ok(String label, boolean cond, String actual) {
        if (cond) { pass++; System.out.println("  [OK]   " + label); }
        else { fail++; System.out.println("  [FAIL] " + label + (actual == null ? "" : "  实际=" + actual)); }
    }
}
