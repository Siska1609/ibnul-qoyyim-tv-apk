package com.ibnulqoyyim.tv;

import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class MainActivity extends AppCompatActivity {

    private static final long SYNC_INTERVAL_MS = 60_000L;
    private static final long SLIDE_INTERVAL_MS = 12_000L;

    private View rootLayout;
    private TextView tvClock, tvDate, tvRunningText, tvMasjidName, tvMasjidAddress, tvMainInfo;
    private SupabaseSync supabaseSync;
    private PrayerOverlayController overlayController;
    private PrayerTimeCalculator.Schedule todaySchedule;
    private int lastDayOfYear = -1;
    private int lastNextIdx = -1;
    private int slideIndex = 0;

    private String baseAnnouncement =
            "Luruskan dan rapatkan shaf.\nMohon nonaktifkan atau heningkan ponsel selama di dalam masjid.";

    private final int[] cardIds = {
            R.id.cardImsak, R.id.cardSubuh, R.id.cardSyuruq,
            R.id.cardDzuhur, R.id.cardAshar, R.id.cardMaghrib, R.id.cardIsya
    };
    private final String[] prayerNames = {
            "Imsak", "Subuh", "Syuruq", "Dzuhur", "Ashar", "Maghrib", "Isya"
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("id", "ID"));

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            TimeZone tz = TimeZone.getTimeZone("Asia/Jayapura");
            timeFmt.setTimeZone(tz);
            dateFmt.setTimeZone(tz);

            Calendar cal = Calendar.getInstance(tz);
            Date now = cal.getTime();
            tvClock.setText(timeFmt.format(now));
            String dateStr = dateFmt.format(now).replaceFirst("(?i)^Minggu\\b", "Ahad");
            tvDate.setText(dateStr);

            int dayOfYear = cal.get(Calendar.DAY_OF_YEAR);
            if (dayOfYear != lastDayOfYear) {
                lastDayOfYear = dayOfYear;
                updatePrayerSchedule();
            }

            int nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            updateActiveCardHighlight(nowMinutes);

            if (overlayController != null) {
                overlayController.checkSchedule(cal, todaySchedule, prayerNames);
            }

            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable syncTask = new Runnable() {
        @Override
        public void run() {
            supabaseSync.fetchSettings(MainActivity.this::applySettings);
            handler.postDelayed(this, SYNC_INTERVAL_MS);
        }
    };

    private final Runnable slideTick = new Runnable() {
        @Override
        public void run() {
            if (tvMainInfo != null) {
                Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jayapura"));
                boolean isFriday = cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY;

                switch (slideIndex % 3) {
                    case 0:
                        tvMainInfo.setText(baseAnnouncement);
                        break;
                    case 1:
                        if (todaySchedule != null) {
                            int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
                            int nextIdx = 1;
                            for (int i = 1; i < todaySchedule.minutes.length; i++) {
                                if (i == 2) continue;
                                if (nowMin < todaySchedule.minutes[i]) {
                                    nextIdx = i;
                                    break;
                                }
                            }
                            tvMainInfo.setText("Waktu Sholat Berikutnya\n"
                                    + prayerNames[nextIdx] + " • " + todaySchedule.formatted[nextIdx] + " WIT");
                        }
                        break;
                    case 2:
                    default:
                        if (isFriday) {
                            tvMainInfo.setText("Hari Jumat Mubarak\nHarap segera merapat ke shaf & menyimak khutbah");
                        } else {
                            tvMainInfo.setText("Masjid Ibnul Qoyyim Timika\nMenjaga ketenangan & kekhusyukan jamaah");
                        }
                        break;
                }
                slideIndex++;
            }
            handler.postDelayed(this, SLIDE_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        hideSystemBars();

        rootLayout = findViewById(android.R.id.content);
        tvMasjidName = findViewById(R.id.tvMasjidName);
        tvMasjidAddress = findViewById(R.id.tvMasjidAddress);
        tvClock = findViewById(R.id.tvClock);
        tvDate = findViewById(R.id.tvDate);
        tvRunningText = findViewById(R.id.tvRunningText);
        tvMainInfo = findViewById(R.id.tvMainInfo);

        View overlayRoot = findViewById(R.id.overlayPrayerRoot);
        if (overlayRoot != null) {
            overlayController = new PrayerOverlayController(overlayRoot);
            overlayRoot.setOnClickListener(v -> overlayController.dismiss());
        }

        tvRunningText.setSelected(true);

        supabaseSync = new SupabaseSync(this);
        JSONObject cached = supabaseSync.loadCachedSettings();
        if (cached != null) {
            applySettings(cached);
        }

        updatePrayerSchedule();
        handler.post(clockTick);
        handler.post(syncTask);
        handler.post(slideTick);
    }

    private void updatePrayerSchedule() {
        todaySchedule = PrayerTimeCalculator.calculateToday();
        for (int i = 0; i < cardIds.length; i++) {
            setPrayerCard(cardIds[i], prayerNames[i], todaySchedule.formatted[i]);
        }
        lastNextIdx = -1;
    }

    private void updateActiveCardHighlight(int nowMinutes) {
        if (todaySchedule == null) return;
        int nextIdx = 1; // Default Subuh besok jika Isya sudah lewat
        for (int i = 0; i < todaySchedule.minutes.length; i++) {
            if (i == 0 || i == 2) continue; // Lewati Imsak & Syuruq
            if (nowMinutes < todaySchedule.minutes[i]) {
                nextIdx = i;
                break;
            }
        }
        if (nextIdx == lastNextIdx) return;
        lastNextIdx = nextIdx;

        for (int i = 0; i < cardIds.length; i++) {
            View card = findViewById(cardIds[i]);
            if (card == null) continue;
            TextView tvName = card.findViewById(R.id.tvPrayerName);
            TextView tvTime = card.findViewById(R.id.tvPrayerTime);
            if (i == nextIdx) {
                card.setBackgroundResource(R.drawable.bg_prayer_card_active);
                tvName.setTextColor(Color.parseColor("#0F172A"));
                tvTime.setTextColor(Color.parseColor("#0F172A"));
            } else {
                card.setBackgroundResource(R.drawable.bg_prayer_card);
                tvName.setTextColor(Color.parseColor("#F5B82E"));
                tvTime.setTextColor(Color.parseColor("#FFFFFF"));
            }
        }
    }

    private void applySettings(JSONObject s) {
        if (s == null) return;
        String name = s.optString("name", "");
        if (!name.isEmpty()) tvMasjidName.setText(name);

        String address = s.optString("address", "");
        if (!address.isEmpty()) tvMasjidAddress.setText(address);

        String running = s.optString("running_text", "");
        if (!running.isEmpty()) {
            tvRunningText.setText(running + "   •   " + running + "   •   ");
            tvRunningText.setSelected(true);
        }

        String ann = s.optString("announcement", "");
        if (ann.isEmpty()) ann = s.optString("info_text", "");
        if (!ann.isEmpty()) {
            baseAnnouncement = ann;
            if (tvMainInfo != null && slideIndex % 3 == 0) {
                tvMainInfo.setText(baseAnnouncement);
            }
        }

        String theme = s.optString("active_theme", "");
        applyTheme(theme);
    }

    private void applyTheme(String theme) {
        if (rootLayout == null) return;
        if (theme == null) theme = "";
        switch (theme.toLowerCase(Locale.ROOT)) {
            case "emerald":
                rootLayout.setBackgroundColor(Color.parseColor("#04221B"));
                break;
            case "obsidian":
            case "dark":
                rootLayout.setBackgroundColor(Color.parseColor("#09090B"));
                break;
            case "royal":
            case "navy":
            default:
                rootLayout.setBackgroundResource(R.drawable.bg_main_gradient);
                break;
        }
    }

    private void setPrayerCard(int cardId, String name, String time) {
        View card = findViewById(cardId);
        if (card == null) return;
        TextView tvName = card.findViewById(R.id.tvPrayerName);
        TextView tvTime = card.findViewById(R.id.tvPrayerTime);
        tvName.setText(name);
        tvTime.setText(time);
    }

    private void hideSystemBars() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        tvRunningText.setSelected(true);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (overlayController != null) overlayController.release();
        if (supabaseSync != null) supabaseSync.shutdown();
        super.onDestroy();
    }
}