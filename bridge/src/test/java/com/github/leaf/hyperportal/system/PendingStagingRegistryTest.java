// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.system;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

public class PendingStagingRegistryTest {

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void normalShowThenStageThenCommitUnblocksWaiterAndRenamesAtomically() throws Exception {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        String name = "portal_1.png";
        File partFile = new File(tempFolder.getRoot(), name + PendingStagingRegistry.STAGING_PART_SUFFIX);
        File finalFile = new File(tempFolder.getRoot(), name);

        assertTrue(registry.registerPending(name, 10123));
        assertTrue(registry.markWritingStarted(name, 10123));
        assertTrue(registry.isProtectedPartFile(partFile, 60_000L, System.currentTimeMillis()));

        CountDownLatch waiterStarted = new CountDownLatch(1);
        AtomicBoolean awaitResult = new AtomicBoolean(false);
        Thread waiter = new Thread(() -> {
            waiterStarted.countDown();
            awaitResult.set(registry.awaitReady(name, 2000L));
        });
        waiter.start();
        assertTrue(waiterStarted.await(1, TimeUnit.SECONDS));

        try (FileOutputStream fos = new FileOutputStream(partFile)) {
            fos.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4});
        }
        assertTrue(registry.commitFile(name, 10123, partFile, finalFile, "image/png"));

        waiter.join(2000L);
        assertFalse(waiter.isAlive());
        assertTrue(awaitResult.get());
        assertEquals(PendingStagingRegistry.State.READY, registry.getState(name));
        assertEquals("image/png", registry.getResolvedMime(name));
        assertFalse(partFile.exists());
        assertTrue(finalFile.isFile());
        assertEquals(8L, finalFile.length());
    }

    @Test
    public void fastCommitBeforeActionShowDoesNotRegressToPending() throws Exception {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        String name = "portal_fast.gif";
        File partFile = new File(tempFolder.getRoot(), name + PendingStagingRegistry.STAGING_PART_SUFFIX);
        File finalFile = new File(tempFolder.getRoot(), name);

        assertTrue(registry.markWritingStarted(name, 10456));
        try (FileOutputStream fos = new FileOutputStream(partFile)) {
            fos.write("GIF89a...".getBytes(StandardCharsets.US_ASCII));
        }
        assertTrue(registry.commitFile(name, 10456, partFile, finalFile, "image/gif"));

        // Out-of-order ACTION_SHOW arrives after writer already finished.
        assertTrue(registry.registerPending(name, 10456));
        assertEquals(PendingStagingRegistry.State.READY, registry.getState(name));
        assertTrue(registry.awaitReady(name, 10L));
        assertEquals("image/gif", registry.getResolvedMime(name));
    }

    @Test
    public void unauthorizedUidCannotCommitOrFailForeignEntry() throws Exception {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        String name = "portal_sec.png";
        File partFile = new File(tempFolder.getRoot(), name + PendingStagingRegistry.STAGING_PART_SUFFIX);
        File finalFile = new File(tempFolder.getRoot(), name);
        try (FileOutputStream fos = new FileOutputStream(partFile)) {
            fos.write(new byte[]{1, 2, 3});
        }

        assertTrue(registry.registerPending(name, 10001));
        assertFalse(registry.markWritingStarted(name, 20002));
        assertFalse(registry.commitFile(name, 20002, partFile, finalFile, "image/png"));
        assertFalse(registry.fail(name, 20002, partFile));
        assertEquals(PendingStagingRegistry.State.PENDING, registry.getState(name));
        assertFalse(finalFile.exists());
        assertTrue(partFile.exists());
    }

    @Test
    public void failUnblocksWaiterImmediatelyAndCleansPartFile() throws Exception {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        String name = "portal_fail.png";
        File partFile = new File(tempFolder.getRoot(), name + PendingStagingRegistry.STAGING_PART_SUFFIX);
        try (FileOutputStream fos = new FileOutputStream(partFile)) {
            fos.write(new byte[]{1, 2});
        }
        assertTrue(registry.registerPending(name, 10777));

        AtomicBoolean awaitResult = new AtomicBoolean(true);
        CountDownLatch waiterDone = new CountDownLatch(1);
        long startNanos = System.nanoTime();
        Thread waiter = new Thread(() -> {
            awaitResult.set(registry.awaitReady(name, 2500L));
            waiterDone.countDown();
        });
        waiter.start();
        Thread.sleep(30L);

        assertTrue(registry.fail(name, 10777, partFile));
        assertTrue(waiterDone.await(1, TimeUnit.SECONDS));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertFalse(awaitResult.get());
        assertTrue("Expected quick failure wakeup, took " + elapsedMs + "ms", elapsedMs < 1000L);
        assertFalse(partFile.exists());
    }

    @Test
    public void timeoutMarksPendingFailedAndUnregisteredReturnsImmediately() {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        assertTrue(registry.awaitReady("not_staged.png", 10L));

        assertTrue(registry.registerPending("never_finished.png", 10888));
        long start = System.nanoTime();
        assertFalse(registry.awaitReady("never_finished.png", 60L));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue("Expected ~60ms wait, got " + elapsedMs + "ms", elapsedMs >= 45L);
        assertEquals(PendingStagingRegistry.State.FAILED, registry.getState("never_finished.png"));
    }

    @Test
    public void commitRejectsEmptyPartFile() throws Exception {
        PendingStagingRegistry registry = new PendingStagingRegistry();
        String name = "portal_empty.png";
        File partFile = new File(tempFolder.getRoot(), name + PendingStagingRegistry.STAGING_PART_SUFFIX);
        File finalFile = new File(tempFolder.getRoot(), name);
        assertTrue(partFile.createNewFile());

        assertTrue(registry.markWritingStarted(name, 10999));
        assertFalse(registry.commitFile(name, 10999, partFile, finalFile, "image/png"));
        assertEquals(PendingStagingRegistry.State.FAILED, registry.getState(name));
        assertFalse(partFile.exists());
        assertFalse(finalFile.exists());
    }

    @Test
    public void detectImageMimeFromHeaderHandlesHeicAvifBmpAndStandardFormats() {
        byte[] weiboHeic = new byte[]{
                0x00, 0x00, 0x00, 0x18,
                'f', 't', 'y', 'p', 'h', 'e', 'i', 'c',
                0x00, 0x00, 0x00, 0x00,
                'm', 'i', 'f', '1', 'h', 'e', 'i', 'c'
        };
        assertEquals("image/heic",
                PendingStagingRegistry.detectImageMimeFromHeader(weiboHeic, weiboHeic.length));

        byte[] mifHeic = new byte[]{
                0x00, 0x00, 0x00, 0x18,
                'f', 't', 'y', 'p', 'm', 'i', 'f', '1',
                0x00, 0x00, 0x00, 0x00,
                'm', 'i', 'f', '1', 'h', 'e', 'i', 'c'
        };
        assertEquals("image/heic",
                PendingStagingRegistry.detectImageMimeFromHeader(mifHeic, mifHeic.length));

        byte[] avif = new byte[]{
                0x00, 0x00, 0x00, 0x10,
                'f', 't', 'y', 'p', 'a', 'v', 'i', 'f',
                0x00, 0x00, 0x00, 0x00
        };
        assertEquals("image/avif",
                PendingStagingRegistry.detectImageMimeFromHeader(avif, avif.length));

        assertEquals("image/png", PendingStagingRegistry.detectImageMimeFromHeader(
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 8));
        assertEquals("image/jpeg", PendingStagingRegistry.detectImageMimeFromHeader(
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, 3));
        assertEquals("image/gif", PendingStagingRegistry.detectImageMimeFromHeader(
                "GIF89a".getBytes(StandardCharsets.US_ASCII), 6));
        assertEquals("image/webp", PendingStagingRegistry.detectImageMimeFromHeader(
                new byte[]{'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P'}, 12));
        assertEquals("image/bmp", PendingStagingRegistry.detectImageMimeFromHeader(
                new byte[]{'B', 'M', 0x36, 0, 0, 0, 0, 0, 0, 0, 0x36, 0, 0, 0}, 14));

        byte[] mp4 = new byte[]{
                0x00, 0x00, 0x00, 0x14,
                'f', 't', 'y', 'p', 'i', 's', 'o', 'm',
                0x00, 0x00, 0x02, 0x00,
                'i', 's', 'o', 'm'
        };
        assertNull(PendingStagingRegistry.detectImageMimeFromHeader(mp4, mp4.length));
    }
}
