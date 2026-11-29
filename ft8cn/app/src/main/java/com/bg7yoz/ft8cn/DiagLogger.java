package com.bg7yoz.ft8cn;
/**
 * 한국어판: 무전기 연결(Wi-Fi·USB·블루투스)·오디오·시리얼에서 생기는 오류와 끊김을
 * 한 줄씩 남기는 가벼운 기록기.
 *
 * - 앱 내부 저장소(/data/data/&lt;패키지&gt;/files/ft8cn_diag.txt)에 한 줄씩 덧붙인다.
 *   공용 폴더 권한이 필요 없고, 공간을 거의 쓰지 않는다.
 * - 파일이 200KB 를 넘으면 앞쪽(오래된 기록)을 잘라내 최근 150KB 만 남긴다.
 * - 무전기 통신처럼 자주 도는 곳에서 부르므로 어떤 이유로도 예외를 밖으로 던지지 않는다.
 *
 * @author DS2YTO (한국어판)
 */

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class DiagLogger {
    public static final String FILE_NAME = "ft8cn_diag.txt";
    private static final String TAG = "DiagLogger";
    private static final long MAX_BYTES = 200 * 1024;//이 크기를 넘으면
    private static final long KEEP_BYTES = 150 * 1024;//최근 이만큼만 남긴다

    private static final Object LOCK = new Object();
    private static volatile Context appContext = null;

    private DiagLogger() {
    }

    /**
     * 앱이 시작될 때 한 번 부른다.
     */
    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appContext = (app != null) ? app : context;
    }

    public static Context getContext() {
        return appContext;
    }

    /**
     * 앱 컨텍스트로 기록한다. (init 이 끝난 뒤부터 쓸 수 있다)
     *
     * @param tag     구분자 (RIG, AUDIO, SERIAL, WIFI, BT, APP …)
     * @param message 내용
     */
    public static void log(String tag, String message) {
        log(appContext, tag, message);
    }

    /**
     * 한 줄을 남긴다. 어떤 이유로도 예외를 밖으로 던지지 않는다.
     *
     * @param context 컨텍스트
     * @param tag     구분자
     * @param message 내용
     */
    public static void log(Context context, String tag, String message) {
        Context app = appContext;
        if (context != null) {
            Context c = context.getApplicationContext();
            app = (c != null) ? c : context;
            if (appContext == null) {
                appContext = app;
            }
        }
        if (app == null) {
            return;
        }
        try {
            String line = nowStamp() + " | " + safe(tag) + " | " + oneLine(message) + "\n";
            appendInternal(app, line);
        } catch (Throwable e) {
            Log.e(TAG, "diag log failed: " + e.getMessage());
        }
    }

    /**
     * 지금까지의 기록을 한 번 내보낸다. (앱이 꺼지기 직전에 부른다)
     */
    public static void flushNow(Context context) {
        Context app = appContext;
        if (context != null) {
            Context c = context.getApplicationContext();
            app = (c != null) ? c : context;
        }
        if (app == null) {
            return;
        }
        try {
            File file = internalFile(app);
            trimIfNeeded(file);
        } catch (Throwable e) {
            Log.e(TAG, "diag flush failed: " + e.getMessage());
        }
    }

    /**
     * 앱 내부 파일에 한 줄을 덧붙인다. 파일이 너무 커지면 앞쪽을 잘라낸다.
     */
    private static void appendInternal(Context context, String line) {
        File file = internalFile(context);
        synchronized (LOCK) {
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(file, true);
                out.write(line.getBytes("UTF-8"));
                out.flush();
            } catch (Exception e) {
                Log.e(TAG, "internal write failed: " + e.getMessage());
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            trimIfNeeded(file);
        }
    }

    private static File internalFile(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    /**
     * 200KB 를 넘으면 최근 150KB 만 남긴다. (줄 중간에서 자르지 않는다)
     */
    private static void trimIfNeeded(File file) {
        try {
            long length = file.length();
            if (length <= MAX_BYTES) {
                return;
            }
            byte[] all = readAll(file);
            if (all == null || all.length <= KEEP_BYTES) {
                return;
            }
            int start = (int) (all.length - KEEP_BYTES);
            //줄 첫머리까지 밀어 올린다
            while (start < all.length && all[start] != '\n') {
                start++;
            }
            if (start >= all.length) {
                start = (int) (all.length - KEEP_BYTES);
            }
            int count = all.length - start;
            FileOutputStream out = new FileOutputStream(file, false);
            try {
                out.write(all, start, count);
                out.flush();
            } finally {
                out.close();
            }
        } catch (Exception e) {
            Log.e(TAG, "trim failed: " + e.getMessage());
        }
    }

    private static byte[] readAll(File file) {
        FileInputStream in = null;
        try {
            if (!file.exists()) {
                return null;
            }
            in = new FileInputStream(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream((int) Math.max(1024, file.length()));
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 예) 2026-11-30 05:12:33
     */
    private static String nowStamp() {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(new Date());
        } catch (Exception e) {
            return String.valueOf(System.currentTimeMillis());
        }
    }

    private static String safe(String tag) {
        return (tag == null || tag.length() == 0) ? "-" : tag;
    }

    /**
     * 여러 줄짜리 내용은 한 줄로 눌러 둔다. (한 줄 = 한 사건)
     */
    private static String oneLine(String message) {
        if (message == null) {
            return "";
        }
        String s = message.replace('\r', ' ').replace('\n', ' ');
        if (s.length() > 800) {
            s = s.substring(0, 800) + " …";
        }
        return s;
    }
}
