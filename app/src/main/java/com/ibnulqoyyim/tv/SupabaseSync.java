package com.ibnulqoyyim.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SupabaseSync {

    private static final String SUPABASE_URL = "https://uiscphllsoqcukebwtph.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_GPENOzwMPjoGSvoRH-Ul2A_CWkgQdeo";
    private static final String TABLE_SETTINGS = "masjid_settings";

    private static final String PREF_NAME = "ibnul_qoyyim_cache";
    private static final String KEY_SETTINGS_JSON = "settings_json";
    private static final String KEY_TABLE_PREFIX = "table_json_";

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSettingsLoaded(JSONObject settings);
    }

    public interface TableCallback {
        void onLoaded(JSONArray rows);
    }

    public interface BitmapCallback {
        void onBitmapLoaded(Bitmap bitmap);
    }

    public SupabaseSync(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = this.appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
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

    public JSONArray loadCachedTable(String tableName) {
        String raw = prefs.getString(KEY_TABLE_PREFIX + tableName, null);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return new JSONArray(raw);
        } catch (Exception e) {
            return null;
        }
    }

    public void fetchSettings(Callback callback) {
        executor.execute(() -> {
            JSONObject obj = fetchSingleRowSync(TABLE_SETTINGS, "*");
            if (obj != null) {
                prefs.edit().putString(KEY_SETTINGS_JSON, obj.toString()).apply();
                if (callback != null) {
                    mainHandler.post(() -> callback.onSettingsLoaded(obj));
                }
            }
        });
    }

    public void fetchTableArray(String tableName, String queryParams, TableCallback callback) {
        executor.execute(() -> {
            JSONArray rows = fetchArraySync(tableName, queryParams);
            if (rows != null) {
                prefs.edit().putString(KEY_TABLE_PREFIX + tableName, rows.toString()).apply();
                if (callback != null) {
                    mainHandler.post(() -> callback.onLoaded(rows));
                }
            }
        });
    }

    public void loadImageSource(String source, String cacheKey, BitmapCallback callback) {
        if (source == null || source.trim().isEmpty()) {
            if (callback != null) mainHandler.post(() -> callback.onBitmapLoaded(null));
            return;
        }

        executor.execute(() -> {
            Bitmap bmp = null;
            String trimmed = source.trim();

            try {
                if (trimmed.startsWith("data:image")) {
                    int commaIdx = trimmed.indexOf(',');
                    if (commaIdx > 0) {
                        String b64 = trimmed.substring(commaIdx + 1);
                        byte[] decoded = Base64.decode(b64, Base64.DEFAULT);
                        bmp = BitmapFactory.decodeByteArray(decoded, 0, decoded.length);
                    }
                } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    File cacheFile = getImageCacheFile(cacheKey);
                    bmp = downloadAndCacheBitmap(trimmed, cacheFile);
                    if (bmp == null && cacheFile.exists()) {
                        bmp = BitmapFactory.decodeFile(cacheFile.getAbsolutePath());
                    }
                }
            } catch (Exception ignored) {
                File cacheFile = getImageCacheFile(cacheKey);
                if (cacheFile.exists()) {
                    bmp = BitmapFactory.decodeFile(cacheFile.getAbsolutePath());
                }
            }

            Bitmap finalBmp = bmp;
            if (callback != null) {
                mainHandler.post(() -> callback.onBitmapLoaded(finalBmp));
            }
        });
    }

    private JSONObject fetchSingleRowSync(String tableName, String selectCols) {
        try {
            String encodedSelect = URLEncoder.encode(selectCols, StandardCharsets.UTF_8.name());
            JSONArray arr = fetchArraySync(tableName, "select=" + encodedSelect + "&limit=1");
            if (arr != null && arr.length() > 0) {
                return arr.getJSONObject(0);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private JSONArray fetchArraySync(String tableName, String queryParams) {
        HttpURLConnection conn = null;
        try {
            String qs = (queryParams == null || queryParams.isEmpty()) ? "select=*" : queryParams;
            URL url = new URL(SUPABASE_URL + "/rest/v1/" + tableName + "?" + qs);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("apikey", SUPABASE_KEY);
            conn.setRequestProperty("Authorization", "Bearer " + SUPABASE_KEY);
            conn.setRequestProperty("Accept", "application/json");

            if (conn.getResponseCode() == 200) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                reader.close();
                return new JSONArray(sb.toString());
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private File getImageCacheFile(String cacheKey) {
        File dir = new File(appContext.getCacheDir(), "tv_images");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String safeName = (cacheKey == null ? "img" : cacheKey.replaceAll("[^a-zA-Z0-9_-]", "_")) + ".jpg";
        return new File(dir, safeName);
    }

    private Bitmap downloadAndCacheBitmap(String imageUrl, File outFile) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(imageUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("Accept", "image/*");

            if (conn.getResponseCode() == 200) {
                InputStream in = conn.getInputStream();
                FileOutputStream out = new FileOutputStream(outFile);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.flush();
                out.close();
                in.close();
                return BitmapFactory.decodeFile(outFile.getAbsolutePath());
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}