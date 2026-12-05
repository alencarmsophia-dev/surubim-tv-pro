package app.surubim.tv;

import android.os.Process;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppExecutors {
    private static final boolean LOW_SPEC = detectLowSpec();
    private static final int IO_THREADS = LOW_SPEC ? 3 : 6;

    private static final ExecutorService IO = Executors.newFixedThreadPool(IO_THREADS, r -> {
        Thread t = new Thread(() -> {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "SurubimIO");
        t.setDaemon(true);
        return t;
    });

    private AppExecutors() {}

    private static boolean detectLowSpec() {
        try {
            long maxMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
            int cores = Runtime.getRuntime().availableProcessors();
            return maxMb <= 160L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isLowMemoryDevice() {
        return LOW_SPEC;
    }

    public static void io(Runnable task) {
        if (task != null) IO.execute(task);
    }
}
