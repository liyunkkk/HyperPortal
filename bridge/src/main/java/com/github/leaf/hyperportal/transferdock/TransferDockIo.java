package com.github.leaf.hyperportal.transferdock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Serial disk work owned by this module runtime, never by the input thread. */
public final class TransferDockIo {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "hyperportal-dock-io");
        thread.setDaemon(true);
        return thread;
    });

    private TransferDockIo() { }

    public static void execute(Runnable task) {
        try {
            WORKER.execute(() -> {
                try { task.run(); }
                catch (Throwable ignored) {
                    // The SystemUI process must survive malformed preview/file work.
                    // Action callers handle their own result and failure UI.
                }
            });
        } catch (RejectedExecutionException ignored) {
            // A disposed runtime cannot enqueue more UI/file work.
        }
    }

    public static void shutdown() {
        WORKER.shutdownNow();
    }
}
