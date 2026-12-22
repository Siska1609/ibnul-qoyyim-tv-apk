package com.ibnulqoyyim.tv;

import java.util.Calendar;
import java.util.TimeZone;

public class PrayerTimeCalculator {

    // Koordinat Timika, Papua Tengah & Zona Waktu WIT (UTC+9)
    public static final double TIMIKA_LAT = -4.5446;
    public static final double TIMIKA_LNG = 136.8872;
    public static final double TIMEZONE_WIT = 9.0;

    // Sudut Kemenag RI (Subuh 20°, Isya 18°), plus ihtiyath +2 menit
    private static final double FAJR_ANGLE = 20.0;
    private static final double ISHA_ANGLE = 18.0;
    private static final int IHTIYATH_MIN = 2;

    public static class Schedule {
        public final int[] minutes; // [Imsak, Subuh, Syuruq, Dzuhur, Ashar, Maghrib, Isya]
        public final String[] formatted;

        public Schedule(int[] minutes) {
            this.minutes = minutes;
            this.formatted = new String[minutes.length];
            for (int i = 0; i < minutes.length; i++) {
                this.formatted[i] = formatMinutes(minutes[i]);
            }
        }
    }

    public static Schedule calculateToday() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jayapura"));
        int year = cal.get(Calendar.YEAR);
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        return calculate(year, month, day, TIMIKA_LAT, TIMIKA_LNG, TIMEZONE_WIT);
    }

    public static Schedule calculate(int year, int month, int day, double lat, double lng, double tz) {
        double jd = julianDate(year, month, day) - lng / (15.0 * 24.0);
        double[] sun = sunPosition(jd);
        double decl = sun[0];
        double eqTime = sun[1];

        double dhuhr = 12.0 + tz - lng / 15.0 - eqTime / 60.0;
        double sunrise = dhuhr - hourAngle(lat, decl, 0.833) / 15.0;
        double sunset = dhuhr + hourAngle(lat, decl, 0.833) / 15.0;
        double fajr = dhuhr - hourAngle(lat, decl, FAJR_ANGLE) / 15.0;
        double isha = dhuhr + hourAngle(lat, decl, ISHA_ANGLE) / 15.0;

        // Ashar (Mazhab Syafi'i / standar Kemenag: bayangan = 1 + tan(|lat - decl|))
        double asrAlt = Math.toDegrees(Math.atan(1.0 / (1.0 + Math.tan(Math.toRadians(Math.abs(lat - decl))))));
        double asr = dhuhr + hourAngle(lat, decl, -asrAlt) / 15.0;

        int mSubuh = toMinutes(fajr) + IHTIYATH_MIN;
        int mImsak = mSubuh - 10;
        int mSyuruq = toMinutes(sunrise);
        int mDzuhur = toMinutes(dhuhr) + IHTIYATH_MIN;
        int mAshar = toMinutes(asr) + IHTIYATH_MIN;
        int mMaghrib = toMinutes(sunset) + IHTIYATH_MIN;
        int mIsya = toMinutes(isha) + IHTIYATH_MIN;

        return new Schedule(new int[]{mImsak, mSubuh, mSyuruq, mDzuhur, mAshar, mMaghrib, mIsya});
    }

    private static int toMinutes(double hours) {
        double h = fixHour(hours);
        return (int) Math.round(h * 60.0) % 1440;
    }

    public static String formatMinutes(int totalMinutes) {
        int m = ((totalMinutes % 1440) + 1440) % 1440;
        int h = m / 60;
        int min = m % 60;
        return String.format("%02d:%02d", h, min);
    }

    private static double hourAngle(double lat, double decl, double angle) {
        double num = -Math.sin(Math.toRadians(angle))
                - Math.sin(Math.toRadians(lat)) * Math.sin(Math.toRadians(decl));
        double den = Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(decl));
        double cosH = Math.max(-1.0, Math.min(1.0, num / den));
        return Math.toDegrees(Math.acos(cosH));
    }

    private static double[] sunPosition(double jd) {
        double D = jd - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * D);
        double q = fixAngle(280.459 + 0.98564736 * D);
        double L = fixAngle(q + 1.915 * Math.sin(Math.toRadians(g))
                + 0.020 * Math.sin(Math.toRadians(2 * g)));
        double e = 23.439 - 0.00000036 * D;
        double RA = Math.toDegrees(Math.atan2(
                Math.cos(Math.toRadians(e)) * Math.sin(Math.toRadians(L)),
                Math.cos(Math.toRadians(L))
        )) / 15.0;
        double decl = Math.toDegrees(Math.asin(
                Math.sin(Math.toRadians(e)) * Math.sin(Math.toRadians(L))
        ));
        double eqTime = (q / 15.0 - fixHour(RA)) * 60.0;
        return new double[]{decl, eqTime};
    }

    private static double julianDate(int year, int month, int day) {
        if (month <= 2) {
            year -= 1;
            month += 12;
        }
        int A = year / 100;
        int B = 2 - A + A / 4;
        return Math.floor(365.25 * (year + 4716))
                + Math.floor(30.6001 * (month + 1)) + day + B - 1524.5;
    }

    private static double fixAngle(double a) {
        a = a - 360.0 * Math.floor(a / 360.0);
        return a < 0 ? a + 360.0 : a;
    }

    private static double fixHour(double h) {
        h = h - 24.0 * Math.floor(h / 24.0);
        return h < 0 ? h + 24.0 : h;
    }
}