package com.ibnulqoyyim.tv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class MainActivity extends AppCompatActivity {

    private static final long SYNC_INTERVAL_MS = 30_000L;
    private static final long DEFAULT_SLIDE_MS = 10_000L;

    private View rootContainer;
    private TextView tvLogoBadge, tvClock, tvDate, tvHijriDate, tvCountdownNext, tvRunningText;
    private TextView tvMasjidName, tvMasjidAddress, tvSaldoKas, tvMainInfo;
    private TextView tvKasTitle, tvKasPeriod, tvKasIncome, tvKasExpense, tvKasBalance;
    private TextView tvHadithArabic, tvHadithText;
    private ImageView ivQris;

    private SupabaseSync supabaseSync;
    private PrayerOverlayController overlayController;
    private PrayerTimeCalculator.Schedule todaySchedule;

    private int lastDayOfYear = -1;
    private int lastNextIdx = -1;
    private int slideIndex = 0;
    private long slideIntervalMs = DEFAULT_SLIDE_MS;
    private String currentTheme = "emerald_gold";
    private String lastQrisSource = "";
    private String lastLogoSource = "";
    private long lastHandledTestAt = 0L;

    private final List<String> dynamicSlides = new ArrayList<>();
    private String jumatSummary = "";
    private String ramadhanSummary = "";
    private String financeMutationLine = "";
    private boolean ramadhanMode = false;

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
            supabaseSync.fetchTableArray(
                    "transactions",
                    "select=type,category,description,amount,status,transaction_date,created_at&order=transaction_date.desc,created_at.desc&limit=100",
                    MainActivity.this::applyTransactions
            );
            handler.postDelayed(this, SYNC_INTERVAL_MS);
        }
    };

    private final Runnable slideTick = new Runnable() {
        @Override
        public void run() {
            renderNextSlide();
            handler.postDelayed(this, slideIntervalMs);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        hideSystemBars();

        rootContainer = findViewById(R.id.rootContainer);
        tvLogoBadge = findViewById(R.id.tvLogoBadge);
        tvMasjidName = findViewById(R.id.tvMasjidName);
        tvMasjidAddress = findViewById(R.id.tvMasjidAddress);
        tvSaldoKas = findViewById(R.id.tvSaldoKas);
        tvClock = findViewById(R.id.tvClock);
        tvDate = findViewById(R.id.tvDate);
        tvHijriDate = findViewById(R.id.tvHijriDate);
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
        ivQris = findViewById(R.id.ivQris);

        View overlayRoot = findViewById(R.id.overlayPrayerRoot);
        if (overlayRoot != null) {
            overlayController = new PrayerOverlayController(overlayRoot);
            overlayRoot.setOnClickListener(v -> overlayController.dismiss());
        }

        if (tvRunningText != null) tvRunningText.setSelected(true);

        supabaseSync = new SupabaseSync(this);

        JSONObject cachedSettings = supabaseSync.loadCachedSettings();
        if (cachedSettings != null) {
            applySettings(cachedSettings);
        } else {
            rebuildSlides(null);
            renderNextSlide();
        }

        JSONArray cachedTx = supabaseSync.loadCachedTable("transactions");
        if (cachedTx != null) {
            applyTransactions(cachedTx);
        }

        updatePrayerSchedule();
        handler.post(clockTick);
        handler.post(syncTask);
        handler.postDelayed(slideTick, slideIntervalMs);
    }

    private void applyTransactions(JSONArray rows) {
        if (rows == null) return;

        TimeZone tz = TimeZone.getTimeZone("Asia/Jayapura");
        Calendar cal = Calendar.getInstance(tz);
        SimpleDateFormat ymFmt = new SimpleDateFormat("yyyy-MM", Locale.US);
        ymFmt.setTimeZone(tz);
        String activeYm = ymFmt.format(cal.getTime());

        SimpleDateFormat monthTitleFmt = new SimpleDateFormat("MMMM yyyy", new Locale("id", "ID"));
        monthTitleFmt.setTimeZone(tz);
        String monthTitle = monthTitleFmt.format(cal.getTime()).toUpperCase(Locale.ROOT);

        double totalIncome = 0.0;
        double totalExpense = 0.0;
        List<String> mutationItems = new ArrayList<>();

        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;

            String status = row.optString("status", "").trim().toLowerCase(Locale.ROOT);
            if ("void".equals(status) || "cancelled".equals(status) || "canceled".equals(status) || "rejected".equals(status)) {
                continue;
            }

            String txDate = row.optString("transaction_date", "");
            if (txDate.isEmpty()) txDate = row.optString("created_at", "");
            if (!txDate.startsWith(activeYm)) {
                continue;
            }

            double amount = row.optDouble("amount", 0.0);
            String type = row.optString("type", "").trim().toLowerCase(Locale.ROOT);
            boolean isExpense = type.contains("expense") || type.contains("keluar") || type.contains("out") || type.contains("debit");
            boolean isIncome = !isExpense && (type.contains("income") || type.contains("masuk") || type.contains("in") || type.contains("credit") || amount >= 0);

            if (isExpense) {
                totalExpense += Math.abs(amount);
            } else if (isIncome) {
                totalIncome += Math.abs(amount);
            }

            if (mutationItems.size() < 4) {
                String label = firstNonEmpty(row, "category", "description");
                if (label.isEmpty()) label = isExpense ? "Pengeluaran" : "Pemasukan";
                String shortDate = txDate.length() >= 10 ? txDate.substring(8, 10) + "/" + txDate.substring(5, 7) : "";
                String sign = isExpense ? "▲ KELUAR" : "▼ MASUK";
                String prefixAmt = isExpense ? "-Rp " : "+Rp ";
                String item = sign + (shortDate.isEmpty() ? "" : " " + shortDate)
                        + ": " + label + " (" + prefixAmt + formatRupiahNumber(Math.abs(amount)) + ")";
                mutationItems.add(item);
            }
        }

        double balance = totalIncome - totalExpense;
        String formattedIncome = "Rp " + formatRupiahNumber(totalIncome);
        String formattedExpense = "Rp " + formatRupiahNumber(totalExpense);
        String formattedBalance = "Rp " + formatRupiahNumber(balance);

        if (tvKasTitle != null) tvKasTitle.setText("LAPORAN KAS MASJID • " + monthTitle);
        if (tvKasPeriod != null) tvKasPeriod.setText("Periode: " + monthTitle);
        if (tvKasIncome != null) tvKasIncome.setText(formattedIncome);
        if (tvKasExpense != null) tvKasExpense.setText(formattedExpense);
        if (tvKasBalance != null) tvKasBalance.setText(formattedBalance);
        if (tvSaldoKas != null) tvSaldoKas.setText("Saldo Kas: " + formattedBalance);

        if (!mutationItems.isEmpty()) {
            financeMutationLine = joinWith(mutationItems, "   •   ");
            rebuildSlides(supabaseSync.loadCachedSettings());
            renderNextSlide();
        }
    }

    private String formatRupiahNumber(double value) {
        NumberFormat nf = NumberFormat.getNumberInstance(new Locale("id", "ID"));
        nf.setMaximumFractionDigits(0);
        return nf.format(Math.round(value));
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

        int intervalSec = s.optInt("slide_interval_seconds", 10);
        if (intervalSec >= 4 && intervalSec <= 120) {
            slideIntervalMs = intervalSec * 1000L;
        }

        boolean showFinance = s.optBoolean("show_finance_on_tv", true);
        View panelKas = findViewById(R.id.panelKasMain);
        if (panelKas != null) {
            panelKas.setVisibility(showFinance ? View.VISIBLE : View.GONE);
        }
        if (tvSaldoKas != null) {
            tvSaldoKas.setVisibility(showFinance ? View.VISIBLE : View.GONE);
        }

        ramadhanMode = s.optBoolean("ramadhan_mode", false);
        int hijriOffset = s.optInt("hijri_offset", 0);
        if (tvHijriDate != null) {
            String baseHijri = "13 Rajab 1448 H";
            if (hijriOffset != 0) {
                tvHijriDate.setText(baseHijri + " (" + (hijriOffset > 0 ? "+" : "") + hijriOffset + " hr)");
            } else {
                tvHijriDate.setText(baseHijri);
            }
        }

        String khatib = s.optString("jumat_khatib", "").trim();
        String imam = s.optString("jumat_imam", "").trim();
        String muadzin = s.optString("jumat_muadzin", "").trim();
        String jumatJsonText = extractJsonSummary(s.opt("jumat_schedule"), "Jadwal Jum'at");

        List<String> jumatParts = new ArrayList<>();
        if (!khatib.isEmpty()) jumatParts.add("Khatib: " + khatib);
        if (!imam.isEmpty()) jumatParts.add("Imam: " + imam);
        if (!muadzin.isEmpty()) jumatParts.add("Muadzin: " + muadzin);
        if (!jumatJsonText.isEmpty()) jumatParts.add(jumatJsonText);
        jumatSummary = jumatParts.isEmpty() ? "" : ("SHOLAT JUM'AT • " + joinWith(jumatParts, " | "));

        String ramadhanStart = s.optString("ramadhan_start_date", "");
        String ramadhanJsonText = extractJsonSummary(s.opt("ramadhan_schedule"), "Tarawih & Kultum");
        if (ramadhanMode) {
            String prefix = ramadhanStart.isEmpty() ? "MODE RAMADHAN" : ("RAMADHAN (Mulai " + ramadhanStart + ")");
            ramadhanSummary = ramadhanJsonText.isEmpty() ? prefix : (prefix + " • " + ramadhanJsonText);
        } else {
            ramadhanSummary = "";
        }

        String qrisSource = s.optString("qris_url", "").trim();
        if (!qrisSource.equals(lastQrisSource)) {
            lastQrisSource = qrisSource;
            loadQrisImage(qrisSource);
        }

        String logoSource = s.optString("logo_url", "").trim();
        if (!logoSource.equals(lastLogoSource)) {
            lastLogoSource = logoSource;
            loadLogoBadge(logoSource);
        }

        String testMode = s.optString("test_mode", "none").trim().toLowerCase(Locale.ROOT);
        long testAt = s.optLong("test_mode_at", 0L);
        handleTestMode(testMode, testAt);

        applyTheme(s.optString("active_theme", "emerald_gold"));

        rebuildSlides(s);
        renderNextSlide();
    }

    private void rebuildSlides(JSONObject s) {
        dynamicSlides.clear();

        if (!financeMutationLine.isEmpty()) {
            dynamicSlides.add(financeMutationLine);
        }

        if (s != null) {
            appendListFromJsonField(dynamicSlides, s.opt("announcements"), "PENGUMUMAN");
            appendListFromJsonField(dynamicSlides, s.opt("kajian_schedule"), "KAJIAN");
        }

        if (!jumatSummary.isEmpty()) {
            dynamicSlides.add(jumatSummary);
        }
        if (ramadhanMode && !ramadhanSummary.isEmpty()) {
            dynamicSlides.add(ramadhanSummary);
        }

        if (dynamicSlides.isEmpty()) {
            dynamicSlides.add("Menunggu data transaksi kas & pengumuman masjid...");
        }
    }

    private void renderNextSlide() {
        if (tvMainInfo == null) return;
        if (dynamicSlides.isEmpty()) {
            rebuildSlides(null);
        }
        String text = dynamicSlides.get(slideIndex % dynamicSlides.size());
        tvMainInfo.setText(text);
        slideIndex++;
    }

    private void appendListFromJsonField(List<String> out, Object raw, String prefix) {
        if (raw == null || raw == JSONObject.NULL) return;
        try {
            if (raw instanceof JSONArray) {
                JSONArray arr = (JSONArray) raw;
                for (int i = 0; i < arr.length(); i++) {
                    String line = formatItem(arr.get(i));
                    if (!line.isEmpty()) out.add(prefix + " • " + line);
                }
            } else if (raw instanceof String) {
                String str = ((String) raw).trim();
                if (str.startsWith("[")) {
                    appendListFromJsonField(out, new JSONArray(str), prefix);
                } else if (!str.isEmpty()) {
                    out.add(prefix + " • " + str);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private String extractJsonSummary(Object raw, String fallbackLabel) {
        if (raw == null || raw == JSONObject.NULL) return "";
        try {
            if (raw instanceof JSONObject) return formatItem(raw);
            if (raw instanceof JSONArray) {
                JSONArray arr = (JSONArray) raw;
                List<String> items = new ArrayList<>();
                for (int i = 0; i < Math.min(arr.length(), 3); i++) {
                    String s = formatItem(arr.get(i));
                    if (!s.isEmpty()) items.add(s);
                }
                return items.isEmpty() ? "" : (fallbackLabel + ": " + joinWith(items, " / "));
            }
            if (raw instanceof String) {
                String str = ((String) raw).trim();
                if (str.startsWith("{")) return formatItem(new JSONObject(str));
                if (str.startsWith("[")) return extractJsonSummary(new JSONArray(str), fallbackLabel);
                return str;
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private String formatItem(Object item) {
        if (item == null || item == JSONObject.NULL) return "";
        if (item instanceof String) return ((String) item).trim();
        if (item instanceof JSONObject) {
            JSONObject obj = (JSONObject) item;
            String title = firstNonEmpty(obj, "title", "judul", "topic", "tema", "name", "nama");
            String speaker = firstNonEmpty(obj, "ustadz", "pemateri", "khatib", "imam", "kultum");
            String time = firstNonEmpty(obj, "time", "waktu", "jam", "hari", "date", "tanggal", "malam");
            String body = firstNonEmpty(obj, "content", "isi", "description", "deskripsi", "text");

            List<String> parts = new ArrayList<>();
            if (!title.isEmpty()) parts.add(title);
            if (!speaker.isEmpty()) parts.add(speaker);
            if (!time.isEmpty()) parts.add("(" + time + ")");
            if (parts.isEmpty() && !body.isEmpty()) parts.add(body);
            return joinWith(parts, " - ");
        }
        return String.valueOf(item);
    }

    private String firstNonEmpty(JSONObject obj, String... keys) {
        for (String k : keys) {
            String v = obj.optString(k, "").trim();
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) return v;
        }
        return "";
    }

    private String joinWith(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private void loadQrisImage(String source) {
        if (ivQris == null) return;
        if (source == null || source.isEmpty()) {
            ivQris.setImageDrawable(null);
            return;
        }
        supabaseSync.loadImageSource(source, "qris_tv", bitmap -> {
            if (bitmap != null && ivQris != null) {
                ivQris.setImageBitmap(bitmap);
            }
        });
    }

    private void loadLogoBadge(String source) {
        if (tvLogoBadge == null || source == null || source.isEmpty()) return;
        supabaseSync.loadImageSource(source, "logo_tv", bitmap -> {
            if (bitmap != null && tvLogoBadge != null) {
                tvLogoBadge.setText("DKM");
            }
        });
    }

    private void handleTestMode(String testMode, long testAt) {
        if (overlayController == null) return;
        if ("none".equals(testMode) || testMode.isEmpty()) {
            if (lastHandledTestAt != 0L) {
                overlayController.dismiss();
                lastHandledTestAt = 0L;
            }
            return;
        }
        if (testAt > 0L && testAt == lastHandledTestAt) return;
        lastHandledTestAt = testAt;

        if ("adzan".equals(testMode) || "khutbah".equals(testMode)) {
            overlayController.startAdzan("khutbah".equals(testMode) ? "Jumat" : "Simulasi", "khutbah".equals(testMode));
        }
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
            if (i == 0 || i == 2) continue;
            if (nowMin < todaySchedule.minutes[i]) return i;
        }
        return 1;
    }

    private void updateCountdownNext(Calendar nowCal, int nextIdx) {
        if (todaySchedule == null || tvCountdownNext == null) return;
        int nowSecOfDay = nowCal.get(Calendar.HOUR_OF_DAY) * 3600
                + nowCal.get(Calendar.MINUTE) * 60
                + nowCal.get(Calendar.SECOND);

        int targetSecOfDay = todaySchedule.minutes[nextIdx] * 60;
        int diffSec = targetSecOfDay - nowSecOfDay;
        if (diffSec < 0) diffSec += 24 * 3600;

        int h = diffSec / 3600;
        int m = (diffSec % 3600) / 60;
        int s = diffSec % 60;

        String label = "Syuruq".equals(prayerNames[nextIdx]) ? "Terbit" : prayerNames[nextIdx];
        tvCountdownNext.setText(String.format(Locale.US, "Menuju %s: -%02d:%02d:%02d", label, h, m, s));
    }

    private void updateActiveCardHighlight(int nextIdx) {
        if (todaySchedule == null || nextIdx == lastNextIdx) return;
        lastNextIdx = nextIdx;

        boolean isEmerald = currentTheme.startsWith("emerald") || "emerald".equals(currentTheme);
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

    private void applyTheme(String theme) {
        String normalized = (theme == null || theme.isEmpty()) ? "emerald_gold" : theme.toLowerCase(Locale.ROOT);
        if (!normalized.equals(currentTheme)) {
            currentTheme = normalized;
            lastNextIdx = -1;
        }

        if (rootContainer == null) return;
        switch (currentTheme) {
            case "minimalist_dark":
            case "obsidian":
            case "dark":
                rootContainer.setBackgroundColor(Color.parseColor("#09090B"));
                break;
            case "midnight_sapphire":
            case "royal":
            case "navy":
                rootContainer.setBackgroundResource(R.drawable.bg_main_gradient);
                break;
            case "emerald_gold":
            case "emerald":
            default:
                rootContainer.setBackgroundResource(R.drawable.bg_emerald_gradient);
                break;
        }
    }

    private void setIfPresent(TextView view, String value) {
        if (view != null && value != null && !value.trim().isEmpty()) {
            view.setText(value.trim());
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