package com.ibnulqoyyim.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SupabaseSync {

    private static final String SUPABASE_URL = "https://uiscphllsoqcukebwtph.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_GPENOzwMPjoGSvoRH-Ul2A_CWkgQdeo";
    private static final String TABLE_NAME = "masjid_settings";
    private static final String SELECT_COLUMNS = "*";

    private static final String PREF_NAME = "ibnul_qoyyim_cache";
    private static final String KEY_SETTINGS_JSON = "settings_json";

    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSettingsLoaded(JSONObject settings);
    }

    public SupabaseSync(Context context) {
        this.prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public JSONObject loadCachedSettings() {
        String raw = prefs.getString(KEY_SETTINGS_JSON, null);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    public void fetchSettings(Callback callback) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(
                        SUPABASE_URL + "/rest/v1/" + TABLE_NAME
                                + "?select=" + SELECT_COLUMNS
                                + "&limit=1"
                );
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("apikey", SUPABASE_KEY);
                conn.setRequestProperty("Authorization", "Bearer " + SUPABASE_KEY);
                conn.setRequestProperty("Accept", "application/json");

                if (conn.getResponseCode() == 200) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    reader.close();

                    JSONArray arr = new JSONArray(sb.toString());
                    if (arr.length() > 0) {
                        JSONObject obj = arr.getJSONObject(0);
                        prefs.edit().putString(KEY_SETTINGS_JSON, obj.toString()).apply();
                        if (callback != null) {
                            mainHandler.post(() -> callback.onSettingsLoaded(obj));
                        }
                    }
                }
            } catch (Exception ignored) {
                // Jika offline, UI tetap memakai data cache dari SharedPreferences
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}