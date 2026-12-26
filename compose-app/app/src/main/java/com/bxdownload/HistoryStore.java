package com.bxdownload;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 下载历史（v4.3）：把添加过的下载任务记到本机 SharedPreferences（只存链接、文件名、来源、状态、时间）。
 * 顶栏「历史」可查看，点一条可把链接重新填回输入框。
 */
public final class HistoryStore {
    private static final String PREF = "xldl_history";
    private static final String KEY = "items";
    private static final int MAX = 120;

    public static final class Item {
        public String url = "";
        public String name = "";
        public String source = "";
        public String state = "";
        public long time;
    }

    private HistoryStore() {}

    private static synchronized JSONArray load(Context c) {
        try {
            String s = c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]");
            return new JSONArray(s == null ? "[]" : s);
        } catch (Throwable e) {
            return new JSONArray();
        }
    }

    private static synchronized void save(Context c, JSONArray arr) {
        try {
            c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putString(KEY, arr.toString()).apply();
        } catch (Throwable ignore) {
        }
    }

    public static synchronized void record(Context c, String url, String name, String source) {
        if (url == null || url.isEmpty()) return;
        JSONArray arr = load(c);
        try {
            JSONObject o = new JSONObject();
            o.put("url", url);
            o.put("name", name == null ? "" : name);
            o.put("source", source == null ? "" : source);
            o.put("state", "ADDED");
            o.put("time", System.currentTimeMillis());
            // 新记录放最前面
            JSONArray next = new JSONArray();
            next.put(o);
            for (int i = 0; i < arr.length() && i < MAX - 1; i++) next.put(arr.get(i));
            save(c, next);
        } catch (Throwable ignore) {
        }
    }

    /** 任务状态变化（解析出文件名 / 完成 / 失败）时更新最近一条对应链接的记录。 */
    public static synchronized void updateState(Context c, String url, String name, String state) {
        if (url == null || url.isEmpty()) return;
        JSONArray arr = load(c);
        boolean changed = false;
        for (int i = 0; i < arr.length(); i++) {
            try {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || !url.equals(o.optString("url"))) continue;
                if (name != null && !name.isEmpty()) o.put("name", name);
                if (state != null && !state.isEmpty()) o.put("state", state);
                changed = true;
                break;
            } catch (Throwable ignore) {
            }
        }
        if (changed) save(c, arr);
    }

    public static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        JSONArray arr = load(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.url = o.optString("url", "");
            it.name = o.optString("name", "");
            it.source = o.optString("source", "");
            it.state = o.optString("state", "");
            it.time = o.optLong("time", 0);
            if (!it.url.isEmpty()) out.add(it);
        }
        return out;
    }

    public static synchronized void clear(Context c) {
        save(c, new JSONArray());
    }
}