package com.bxdownload;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 下载设置（存 SharedPreferences "xldl"，key "conn_mode"）：
 *   0 = 自动（按网盘选择线程数）：夸克 32 · UC 16 · 百度 8 · 迅雷网盘 16 · 直链/其他云盘 16
 *   1..11 = 手动指定 4 / 8 / 12 / 16 / 24 / 32 / 48 / 64 / 128 / 256 / 512 个连接
 * 旧版本（v4.1 及以前）存的是 1..4 = 8/16/24/32，读取时按 conn_mode_v=2 自动换算成新档位。
 */
public final class DownloadPrefs {
    private static final String PREF = "xldl";
    private static final String KEY_MODE = "conn_mode";
    private static final String KEY_VER = "conn_mode_v";
    private static final int VER = 2;

    public static final String[] MODE_LABELS = {
            "自动", "4", "8", "12", "16", "24", "32", "48", "64", "128", "256", "512"
    };
    public static final int[] MODE_VALUES = {0, 4, 8, 12, 16, 24, 32, 48, 64, 128, 256, 512};

    /** 自动模式下的默认值：直链 / 其他云盘。 */
    public static final int DIRECT_CONNECTIONS = 16;

    private DownloadPrefs() {}

    /** 旧档位索引（1..4 → 8/16/24/32）换算成新档位索引。 */
    private static int migrateOld(int oldIdx) {
        int v;
        switch (oldIdx) {
            case 1: v = 8; break;
            case 2: v = 16; break;
            case 3: v = 24; break;
            case 4: v = 32; break;
            default: return 0;
        }
        for (int i = 0; i < MODE_VALUES.length; i++) if (MODE_VALUES[i] == v) return i;
        return 0;
    }

    public static int getMode(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            int m = sp.getInt(KEY_MODE, 0);
            if (sp.getInt(KEY_VER, 1) < VER) {
                if (m >= 1 && m <= 4) m = migrateOld(m);
                sp.edit().putInt(KEY_MODE, m).putInt(KEY_VER, VER).apply();
            }
            if (m < 0 || m >= MODE_LABELS.length) m = 0;
            return m;
        } catch (Throwable e) {
            return 0;
        }
    }

    public static void setMode(Context c, int mode) {
        if (mode < 0 || mode >= MODE_LABELS.length) mode = 0;
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putInt(KEY_MODE, mode).putInt(KEY_VER, VER).apply();
    }

    /** 算出这次任务实际用的连接数。driveId 为 quark / uc / baidu / xunlei / direct / 其他。 */
    public static int connectionsFor(Context c, String driveId) {
        int mode = getMode(c);
        if (mode > 0) return MODE_VALUES[mode];
        return autoConnections(driveId);
    }

    private static int autoConnections(String driveId) {
        if ("quark".equals(driveId)) return 32;
        if ("uc".equals(driveId)) return 16;
        if ("baidu".equals(driveId)) return 8;
        if ("xunlei".equals(driveId)) return 16;
        return DIRECT_CONNECTIONS;
    }

    /** 当前模式下，这次任务会用多少个连接（弹窗里预览用）。 */
    public static int previewConnections(Context c, int mode, String driveId) {
        if (mode > 0 && mode < MODE_VALUES.length) return MODE_VALUES[mode];
        return autoConnections(driveId);
    }

    /** 弹窗里“自动”选项的说明文字，例如：自动（按网盘选择：本次 32 个连接）。 */
    public static String autoOptionLabel(Context c, String driveId) {
        return "自动（按网盘选择）· 本次 " + autoConnections(driveId) + " 个连接";
    }

    /** 下载页上显示的一句话说明。 */
    public static String describe(Context c) {
        int mode = getMode(c);
        if (mode <= 0) {
            return "自动：夸克 32 · UC 16 · 百度 8 · 迅雷 16 · 直链 16";
        }
        return "已手动指定：" + MODE_VALUES[mode] + " 个连接（所有任务都用这个值）";
    }

    public static String sourceName(String driveId) {
        if ("quark".equals(driveId)) return "夸克网盘";
        if ("uc".equals(driveId)) return "UC网盘";
        if ("baidu".equals(driveId)) return "百度网盘";
        if ("xunlei".equals(driveId)) return "迅雷网盘";
        return "";
    }
}
