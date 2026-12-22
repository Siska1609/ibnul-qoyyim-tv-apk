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

    private View rootContainer;
    private TextView tvClock, tvDate, tvCountdownNext, tvRunningText;
    private TextView tvMasjidName, tvMasjidAddress, tvSaldoKas, tvMainInfo;
    private TextView tvKasTitle, tvKasPeriod, tvKasIncome, tvKasExpense, tvKasBalance;
    private TextView tvHadithArabic, tvHadithText;

    private SupabaseSync supabaseSync;
    private PrayerOverlayController overlayController;
    private PrayerTimeCalculator.Schedule todaySchedule;

    private int lastDayOfYear = -1;
    private int lastNextIdx = -1;
    private int slideIndex = 0;
    private String currentTheme = "emerald";

    private String baseMutationLine =
            "▼ MASUK: Muhadaro Ahad (+Rp 418.000)   •   ▼ MASUK 18 Des: Infaq Jum'at (+Rp 1.152.000)   •   ▲ KELUAR 14 Des";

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

            int nextIdx = findNextPrayerIndex(cal);
            updateCountdownNext(cal, nextIdx);
            updateActiveCardHighlight(nextIdx);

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
                int nextIdx = findNextPrayerIndex(cal);
                switch (slideIndex % 3) {
                    case 0:
                        tvMainInfo.setText(baseMutationLine);
                        break;
                    case 1:
                        if (todaySchedule != null) {
                            tvMainInfo.setText("Sholat berikutnya: " + prayerNames[nextIdx]
                                    + " pukul " + todaySchedule.formatted[nextIdx] + " WIT");
                        }
                        break;
                    case 2:
                    default:
                        if (cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) {
                            tvMainInfo.setText("Hari Jumat Mubarak • Harap segera merapat ke shaf & menyimak khutbah");
                        } else {
                            tvMainInfo.setText("Luruskan & rapatkan shaf • Mohon nonaktifkan atau heningkan ponsel");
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

        rootContainer = findViewById(R.id.rootContainer);
        tvMasjidName = findViewById(R.id.tvMasjidName);
        tvMasjidAddress = findViewById(R.id.tvMasjidAddress);
        tvSaldoKas = findViewById(R.id.tvSaldoKas);
        tvClock = findViewById(R.id.tvClock);
        tvDate = findViewById(R.id.tvDate);
        tvCountdownNext = findViewById(R.id.tvCountdownNext);
        tvRunningText = findViewById(R.id.tvRunningText);
        tvMainInfo = findViewById(R.id.tvMainInfo);

        tvKasTitle = findViewById(R.id.tvKasTitle);
        tvKasPeriod = findViewById(R.id.tvKasPeriod);
        tvKasIncome = findViewById(R.id.tvKasIncome);
        tvKasExpense = findViewById(R.id.tvKasExpense);
        tvKasBalance = findViewById(R.id.tvKasBalance);

        tvHadithArabic = findViewById(R.id.tvHadithArabic);
        tvHadithText = findViewById(R.id.tvHadithText);

        View overlayRoot = findViewById(R.id.overlayPrayerRoot);
        if (overlayRoot != null) {
            overlayController = new PrayerOverlayController(overlayRoot);
            overlayRoot.setOnClickListener(v -> overlayController.dismiss());
        }

        if (tvRunningText != null) tvRunningText.setSelected(true);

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

    private int findNextPrayerIndex(Calendar cal) {
        if (todaySchedule == null) return 1;
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        for (int i = 0; i < todaySchedule.minutes.length; i++) {
            if (i == 0 || i == 2) continue; // Lewati Imsak & Syuruq
            if (nowMin < todaySchedule.minutes[i]) {
                return i;
            }
        }
        return 1; // Default Subuh besok jika Isya sudah lewat
    }

    private void updateCountdownNext(Calendar nowCal, int nextIdx) {
        if (todaySchedule == null || tvCountdownNext == null) return;
        int nowSecOfDay = nowCal.get(Calendar.HOUR_OF_DAY) * 3600
                + nowCal.get(Calendar.MINUTE) * 60
                + nowCal.get(Calendar.SECOND);

        int targetSecOfDay = todaySchedule.minutes[nextIdx] * 60;
        int diffSec = targetSecOfDay - nowSecOfDay;
        if (diffSec < 0) {
            diffSec += 24 * 3600;
        }

        int h = diffSec / 3600;
        int m = (diffSec % 3600) / 60;
        int s = diffSec % 60;

        String label = "Syuruq".equals(prayerNames[nextIdx]) ? "Terbit" : prayerNames[nextIdx];
        tvCountdownNext.setText(String.format(Locale.US, "Menuju %s: -%02d:%02d:%02d", label, h, m, s));
    }

    private void updateActiveCardHighlight(int nextIdx) {
        if (todaySchedule == null || nextIdx == lastNextIdx) return;
        lastNextIdx = nextIdx;

        boolean isEmerald = "emerald".equalsIgnoreCase(currentTheme);
        int activeBg = isEmerald ? R.drawable.bg_card_emerald_active : R.drawable.bg_prayer_card_active;
        int normalBg = isEmerald ? R.drawable.bg_card_emerald : R.drawable.bg_prayer_card;

        for (int i = 0; i < cardIds.length; i++) {
            View card = findViewById(cardIds[i]);
            if (card == null) continue;
            TextView tvName = card.findViewById(R.id.tvPrayerName);
            TextView tvTime = card.findViewById(R.id.tvPrayerTime);
            if (i == nextIdx) {
                card.setBackgroundResource(activeBg);
                tvName.setTextColor(Color.parseColor("#0F172A"));
                tvTime.setTextColor(Color.parseColor("#0F172A"));
            } else {
                card.setBackgroundResource(normalBg);
                tvName.setTextColor(Color.parseColor(isEmerald ? "#86EFAC" : "#F5B82E"));
                tvTime.setTextColor(Color.parseColor("#FFFFFF"));
            }
        }
    }

    private void applySettings(JSONObject s) {
        if (s == null) return;

        setIfPresent(tvMasjidName, s.optString("name", ""));
        setIfPresent(tvMasjidAddress, s.optString("address", ""));

        String running = s.optString("running_text", "");
        if (!running.isEmpty() && tvRunningText != null) {
            tvRunningText.setText(running + "   •   " + running + "   •   ");
            tvRunningText.setSelected(true);
        }

        String saldo = s.optString("saldo_kas", "");
        if (!saldo.isEmpty()) {
            if (tvSaldoKas != null) tvSaldoKas.setText("Saldo Kas: " + saldo);
            setIfPresent(tvKasBalance, saldo);
        }

        setIfPresent(tvKasTitle, s.optString("kas_title", ""));
        setIfPresent(tvKasPeriod, s.optString("kas_period", ""));
        setIfPresent(tvKasIncome, s.optString("kas_income", ""));
        setIfPresent(tvKasExpense, s.optString("kas_expense", ""));
        setIfPresent(tvKasBalance, s.optString("kas_balance", ""));

        String mutation = s.optString("kas_mutation", s.optString("announcement", ""));
        if (!mutation.isEmpty()) {
            baseMutationLine = mutation;
            if (tvMainInfo != null && slideIndex % 3 == 0) {
                tvMainInfo.setText(baseMutationLine);
            }
        }

        setIfPresent(tvHadithArabic, s.optString("hadith_arabic", ""));
        setIfPresent(tvHadithText, s.optString("hadith_text", ""));

        String theme = s.optString("active_theme", "emerald");
        applyTheme(theme);
    }

    private void setIfPresent(TextView view, String value) {
        if (view != null && value != null && !value.isEmpty()) {
            view.setText(value);
        }
    }

    private void applyTheme(String theme) {
        currentTheme = (theme == null || theme.isEmpty()) ? "emerald" : theme.toLowerCase(Locale.ROOT);
        lastNextIdx = -1;

        if (rootContainer == null) return;
        switch (currentTheme) {
            case "obsidian":
            case "dark":
                rootContainer.setBackgroundColor(Color.parseColor("#09090B"));
                break;
            case "royal":
            case "navy":
                rootContainer.setBackgroundResource(R.drawable.bg_main_gradient);
                break;
            case "emerald":
            default:
                currentTheme = "emerald";
                rootContainer.setBackgroundResource(R.drawable.bg_emerald_gradient);
                break;
        }
    }

    private void setPrayerCard(int cardId, String name, String time) {
        View card = findViewById(cardId);
        if (card == null) return;
        TextView tvName = card.findViewById(R.id.tvPrayerName);
        TextView tvTime = card.findViewById(R.id.tvPrayerTime);
        tvName.setText("Syuruq".equals(name) ? "TERBIT" : name.toUpperCase(Locale.ROOT));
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
        if (tvRunningText != null) tvRunningText.setSelected(true);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (overlayController != null) overlayController.release();
        if (supabaseSync != null) supabaseSync.shutdown();
        super.onDestroy();
    }
}