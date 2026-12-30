package app.surubim.tv;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppExecutors {
    private static final long LOW_TOTAL_RAM_BYTES = 2300L * 1024L * 1024L; // 1 GB, 1.5 GB e 2 GB TVs (TCL/Android TV)
    private static volatile boolean lowSpec = detectHeapLowSpec();
    private static volatile ExecutorService ioPool;

    private AppExecutors() {}

    /**
     * Inicializado no SurubimTvApp.onCreate() antes de qualquer Activity ou cache de imagem.
     * Detecta RAM fisica real (ActivityManager.isLowRamDevice + totalMem <= 2.25 GB)
     * para evitar que TCLs de 1.5 GB / 2 GB rodem em modo pesado por reportarem heap > 160 MB.
     */
    public static void init(Context ctx) {
        boolean detected = detectHeapLowSpec();
        if (ctx != null) {
            try {
                ActivityManager am = (ActivityManager) ctx.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    if (am.isLowRamDevice()) {
                        detected = true;
                    } else {
                        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                        am.getMemoryInfo(mi);
                        if (mi.totalMem > 0L && mi.totalMem <= LOW_TOTAL_RAM_BYTES) {
                            detected = true;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        lowSpec = detected;
    }

    private static boolean detectHeapLowSpec() {
        try {
            long maxMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
            return maxMb <= 160L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ExecutorService getIoPool() {
        ExecutorService pool = ioPool;
        if (pool == null) {
            synchronized (AppExecutors.class) {
                pool = ioPool;
                if (pool == null) {
                    int threads = lowSpec ? 3 : 6;
                    pool = Executors.newFixedThreadPool(threads, r -> {
                        Thread t = new Thread(() -> {
                            try { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
                            r.run();
                        }, "SurubimIO");
                        t.setDaemon(true);
                        return t;
                    });
                    ioPool = pool;
                }
            }
        }
        return pool;
    }

    public static boolean isLowMemoryDevice() {
        return lowSpec;
    }

    public static void io(Runnable task) {
        if (task != null) getIoPool().execute(task);
    }

    /**
     * Libera todos os caches de bitmaps em RAM de forma segura (Home, TMDB e ImageLoader).
     * Chamado no onTrimMemory/onLowMemory global e antes de baixar/instalar atualizacoes APK.
     */
    public static void trimAllMemoryCaches() {
        try { ProCinemaHomeHelper.trimMemoryCaches(); } catch (Throwable ignored) {}
        try { TmdbClient.trimMemoryCaches(); } catch (Throwable ignored) {}
        try { ImageLoader.trimMemoryIfInitialized(); } catch (Throwable ignored) {}
    }
}
