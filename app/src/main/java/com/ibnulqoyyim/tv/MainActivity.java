package com.ibnulqoyyim.tv;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private TextView tvClock, tvDate, tvRunningText;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("id", "ID"));

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            Date now = new Date();
            tvClock.setText(timeFmt.format(now));
            String dateStr = dateFmt.format(now).replaceFirst("(?i)^Minggu\\b", "Ahad");
            tvDate.setText(dateStr);
            clockHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        hideSystemBars();

        tvClock = findViewById(R.id.tvClock);
        tvDate = findViewById(R.id.tvDate);
        tvRunningText = findViewById(R.id.tvRunningText);

        // Wajib agar marquee native Android langsung berjalan
        tvRunningText.setSelected(true);

        // Isi sementara 7 kartu jadwal sholat (Tahap 2 nanti otomatis dari perhitungan/Supabase)
        setPrayerCard(R.id.cardImsak, "Imsak", "04:15");
        setPrayerCard(R.id.cardSubuh, "Subuh", "04:25");
        setPrayerCard(R.id.cardSyuruq, "Syuruq", "05:45");
        setPrayerCard(R.id.cardDzuhur, "Dzuhur", "11:55");
        setPrayerCard(R.id.cardAshar, "Ashar", "15:18");
        setPrayerCard(R.id.cardMaghrib, "Maghrib", "18:02");
        setPrayerCard(R.id.cardIsya, "Isya", "19:15");

        clockHandler.post(clockTick);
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        tvRunningText.setSelected(true);
    }

    @Override
    protected void onDestroy() {
        clockHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}