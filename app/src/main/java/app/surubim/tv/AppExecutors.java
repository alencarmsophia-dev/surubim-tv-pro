package app.surubim.tv;

import android.os.Process;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppExecutors {
    private static final ExecutorService IO = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(() -> {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "SurubimIO");
        t.setDaemon(true);
        return t;
    });

    private AppExecutors() {}

    public static void io(Runnable task) {
        if (task != null) IO.execute(task);
    }
}
