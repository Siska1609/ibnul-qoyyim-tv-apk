package com.ibnulqoyyim.tv;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;

public class PrayerOverlayController {

    public enum Mode {
        IDLE, ADZAN, IQOMAH, SHALAT
    }

    private final View root;
    private final TextView tvMode, tvPrayerName, tvCountdown, tvSubtitle;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Mode currentMode = Mode.IDLE;
    private String activePrayer = "";
    private long phaseEndMs = 0L;
    private String lastTriggeredKey = "";

    private static final long ADZAN_DURATION_MS = 4 * 60_000L;
    private static final long IQOMAH_DEFAULT_MS = 10 * 60_000L;
    private static final long SHALAT_DEFAULT_MS = 12 * 60_000L;
    private static final long JUMAT_SHALAT_MS = 35 * 60_000L;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (currentMode == Mode.IDLE) return;

            long remaining = phaseEndMs - System.currentTimeMillis();
            if (remaining <= 0L) {
                advancePhase();
                return;
            }

            if (currentMode == Mode.IQOMAH) {
                long totalSec = remaining / 1000L;
                tvCountdown.setText(String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60));
                if (totalSec <= 5 && totalSec > 0) {
                    playBeep(ToneGenerator.TONE_PROP_BEEP);
                }
            } else if (currentMode == Mode.SHALAT) {
                long totalSec = remaining / 1000L;
                tvCountdown.setText(String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60));
            }

            handler.postDelayed(this, 1000L);
        }
    };

    public PrayerOverlayController(View overlayRoot) {
        this.root = overlayRoot;
        this.tvMode = overlayRoot.findViewById(R.id.tvOverlayMode);
        this.tvPrayerName = overlayRoot.findViewById(R.id.tvOverlayPrayerName);
        this.tvCountdown = overlayRoot.findViewById(R.id.tvOverlayCountdown);
        this.tvSubtitle = overlayRoot.findViewById(R.id.tvOverlaySubtitle);
    }

    public void checkSchedule(Calendar nowWit, PrayerTimeCalculator.Schedule schedule, String[] prayerNames) {
        if (schedule == null || currentMode != Mode.IDLE) return;

        int nowMin = nowWit.get(Calendar.HOUR_OF_DAY) * 60 + nowWit.get(Calendar.MINUTE);
        int dayKey = nowWit.get(Calendar.DAY_OF_YEAR);

        // Indeks sholat fardhu: 1=Subuh, 3=Dzuhur, 4=Ashar, 5=Maghrib, 6=Isya
        int[] fardhuIdx = {1, 3, 4, 5, 6};
        for (int idx : fardhuIdx) {
            if (schedule.minutes[idx] == nowMin) {
                String triggerKey = dayKey + "-" + idx;
                if (!triggerKey.equals(lastTriggeredKey)) {
                    lastTriggeredKey = triggerKey;
                    boolean isFriday = nowWit.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY && idx == 3;
                    startAdzan(isFriday ? "Jumat" : prayerNames[idx], isFriday);
                }
                break;
            }
        }
    }

    public void startAdzan(String prayerName, boolean isFriday) {
        activePrayer = prayerName.toUpperCase(Locale.ROOT);
        currentMode = Mode.ADZAN;
        phaseEndMs = System.currentTimeMillis() + (isFriday ? 2 * 60_000L : ADZAN_DURATION_MS);

        root.setVisibility(View.VISIBLE);
        tvMode.setText(isFriday ? "PANGGILAN JUMAT" : "ADZAN");
        tvPrayerName.setText(activePrayer);
        tvCountdown.setText("••:••");
        tvSubtitle.setText("Harap tenang dan menyimak adzan");

        playBeep(ToneGenerator.TONE_PROP_BEEP2);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void advancePhase() {
        handler.removeCallbacks(ticker);
        if (currentMode == Mode.ADZAN) {
            boolean isFriday = "JUMAT".equals(activePrayer);
            currentMode = Mode.IQOMAH;
            long iqomahMs = isFriday ? 5 * 60_000L : IQOMAH_DEFAULT_MS;
            phaseEndMs = System.currentTimeMillis() + iqomahMs;

            tvMode.setText(isFriday ? "MENUJU KHUTBAH" : "MENUJU IQOMAH");
            tvSubtitle.setText("Luruskan dan rapatkan shaf");
            playBeep(ToneGenerator.TONE_PROP_BEEP);
            handler.post(ticker);
        } else if (currentMode == Mode.IQOMAH) {
            boolean isFriday = "JUMAT".equals(activePrayer);
            currentMode = Mode.SHALAT;
            long shalatMs = isFriday ? JUMAT_SHALAT_MS : SHALAT_DEFAULT_MS;
            phaseEndMs = System.currentTimeMillis() + shalatMs;

            root.setAlpha(0.65f);
            tvMode.setText(isFriday ? "SHALAT JUMAT BERLANGSUNG" : "SHALAT BERLANGSUNG");
            tvSubtitle.setText("Mohon heningkan ponsel selama di dalam masjid");
            handler.post(ticker);
        } else {
            dismiss();
        }
    }

    public void dismiss() {
        handler.removeCallbacks(ticker);
        currentMode = Mode.IDLE;
        root.setAlpha(1f);
        root.setVisibility(View.GONE);
    }

    public void release() {
        handler.removeCallbacks(ticker);
    }

    private void playBeep(int toneType) {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85);
            tg.startTone(toneType, 350);
            handler.postDelayed(tg::release, 500L);
        } catch (Exception ignored) {
        }
    }
}