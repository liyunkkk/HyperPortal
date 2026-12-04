package com.github.leaf.hyperportal.transferdock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TransferDockIoTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        AtomicBoolean uncaught = new AtomicBoolean();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> uncaught.set(true));
        CountDownLatch recovered = new CountDownLatch(1);
        TransferDockIo.execute(() -> { throw new OutOfMemoryError("malformed thumbnail"); });
        TransferDockIo.execute(recovered::countDown);
        check(recovered.await(5, TimeUnit.SECONDS), "A failed preview stopped subsequent tasks");
        check(!uncaught.get(), "A worker error escaped into SystemUI's exception handler");

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        AtomicBoolean queuedRan = new AtomicBoolean();
        TransferDockIo.execute(() -> {
            started.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException expected) { interrupted.countDown(); }
        });
        check(started.await(5, TimeUnit.SECONDS), "Worker did not start");
        TransferDockIo.execute(() -> queuedRan.set(true));
        TransferDockIo.shutdown();
        check(interrupted.await(5, TimeUnit.SECONDS), "Runtime disposal did not interrupt disk work");
        check(!queuedRan.get(), "A retiring runtime ran queued UI work");
        TransferDockIo.execute(() -> queuedRan.set(true));
        check(!queuedRan.get(), "A disposed runtime accepted more work");
        System.out.println("Transfer dock worker regression checks passed");
    }
}
