/*
 * Hermes Mobile — StatusText 行为测试（纯 JVM，不需要设备）
 * Copyright (c) 2026 aaiuh
 */
package app.hermesmobile;

import app.hermesmobile.StatusText;
import app.hermesmobile.StatusText.Level;

/** 覆盖顶栏状态优先级：连接态 > 审批 > 回答 > 活动中 > 已停止 > 空闲。 */
public final class StatusTextTest {

    private static int pass, fail;

    public static void main(String[] args) {
        // resolve(connReady, connDown, hasSession, approval, clarify, running, stoppedMs)
        eq("连接中（既未就绪也未断开）", Level.CONNECTING,
                StatusText.resolve(false, false, true, false, false, false, 0));
        eq("连接中优先级高于待审批", Level.CONNECTING,
                StatusText.resolve(false, false, true, true, true, true, 0));
        eq("已断开", Level.DISCONNECTED,
                StatusText.resolve(false, true, true, false, false, false, 0));
        eq("断开优先级高于待审批", Level.DISCONNECTED,
                StatusText.resolve(false, true, true, true, false, false, 0));
        eq("无会话", Level.NO_SESSION,
                StatusText.resolve(true, false, false, false, false, false, 0));
        eq("待审批", Level.PENDING_APPROVAL,
                StatusText.resolve(true, false, true, true, false, false, 0));
        eq("审批优先于回答", Level.PENDING_APPROVAL,
                StatusText.resolve(true, false, true, true, true, false, 0));
        eq("待回答", Level.PENDING_CLARIFY,
                StatusText.resolve(true, false, true, false, true, false, 0));
        eq("活动中", Level.RUNNING,
                StatusText.resolve(true, false, true, false, false, true, 0));
        eq("刚停止（3 秒内）", Level.JUST_STOPPED,
                StatusText.resolve(true, false, true, false, false, false, 3000));
        eq("停止已过 5 秒回到空闲", Level.IDLE,
                StatusText.resolve(true, false, true, false, false, false, 5001));
        eq("空闲", Level.IDLE,
                StatusText.resolve(true, false, true, false, false, false, 0));

        // 文案
        eqStr("文案-连接中", "连接中…", StatusText.label(Level.CONNECTING));
        eqStr("文案-断开", "未连接 · 重连中", StatusText.label(Level.DISCONNECTED));
        eqStr("文案-空闲", "空闲", StatusText.label(Level.IDLE));
        eqStr("文案-待审批", "待审批", StatusText.label(Level.PENDING_APPROVAL));

        // 强调色：待处理的事要提醒
        ok("活动中用强调色", StatusText.isEmphasized(Level.RUNNING));
        ok("待审批用强调色", StatusText.isEmphasized(Level.PENDING_APPROVAL));
        ok("空闲不用强调色", !StatusText.isEmphasized(Level.IDLE));

        // 圆点颜色的「分档」判定。
        // 注意：具体色值来自 TdUi（依赖 android.graphics.Color），纯 JVM 下无法初始化，
        // 所以这里只验证分类结果，颜色值由设备实测覆盖。
        eqStr("圆点分档-空闲", "GOOD", StatusText.dotTier("空闲"));
        eqStr("圆点分档-已连接", "GOOD", StatusText.dotTier("已连接"));
        eqStr("圆点分档-连接中", "WARN", StatusText.dotTier("连接中…"));
        eqStr("圆点分档-重连中", "WARN", StatusText.dotTier("未连接 · 重连中"));
        eqStr("圆点分档-已停止", "WARN", StatusText.dotTier("已停止"));
        eqStr("圆点分档-待审批", "BAD", StatusText.dotTier("待审批"));
        eqStr("圆点分档-null", "BAD", StatusText.dotTier(null));

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        if (fail > 0) System.exit(1);
    }

    private static void eq(String label, Level expect, Level actual) {
        if (expect == actual) { pass++; System.out.println("  [OK]   " + label); }
        else { fail++; System.out.println("  [FAIL] " + label + "  期望=" + expect + " 实际=" + actual); }
    }

    private static void eqStr(String label, String expect, String actual) {
        if (expect.equals(actual)) { pass++; System.out.println("  [OK]   " + label); }
        else { fail++; System.out.println("  [FAIL] " + label + "  期望=" + expect + " 实际=" + actual); }
    }

    private static void ok(String label, boolean cond) {
        if (cond) { pass++; System.out.println("  [OK]   " + label); }
        else { fail++; System.out.println("  [FAIL] " + label); }
    }
}
