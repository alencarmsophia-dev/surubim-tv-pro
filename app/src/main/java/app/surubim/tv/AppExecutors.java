package app.surubim.tv;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppExecutors {
    private static final ExecutorService IO = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "SurubimIO");
        t.setDaemon(true);
        return t;
    });

    private AppExecutors() {}

    public static void io(Runnable task) {
        if (task != null) IO.execute(task);
    }
}
