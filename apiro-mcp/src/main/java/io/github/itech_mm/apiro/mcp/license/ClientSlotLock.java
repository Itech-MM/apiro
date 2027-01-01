package io.github.itech_mm.apiro.mcp.license;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ClientSlotLock implements AutoCloseable {

    private static final String CLIENTS_DIR = "clients";
    private static final Set<Path> IN_PROCESS_SLOTS = ConcurrentHashMap.newKeySet();

    private final Path slotFile;
    private final FileChannel channel;
    private final FileLock lock;
    private final int slotIndex;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private ClientSlotLock(Path slotFile, FileChannel channel, FileLock lock, int slotIndex) {
        this.slotFile = slotFile;
        this.channel = channel;
        this.lock = lock;
        this.slotIndex = slotIndex;
    }

    public static ClientSlotLock noop() {
        return new ClientSlotLock(null, null, null, -1);
    }

    public static ClientSlotLock acquire(Path workspaceHome, Integer maxClients) {
        if (workspaceHome == null || maxClients == null) {
            return noop();
        }
        if (maxClients <= 0) {
            throw new IllegalStateException("License allows 0 concurrent MCP clients.");
        }
        Path dir = workspaceHome.toAbsolutePath().normalize().resolve(CLIENTS_DIR);
        try {
            Files.createDirectories(dir);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to prepare MCP client slot directory.", error);
        }
        for (int index = 0; index < maxClients; index++) {
            Path candidate = dir.resolve("slot-" + index + ".lock").toAbsolutePath().normalize();
            if (!IN_PROCESS_SLOTS.add(candidate)) {
                continue;
            }
            FileChannel channel = null;
            try {
                channel = FileChannel.open(candidate, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock lock = channel.tryLock();
                if (lock != null) {
                    return new ClientSlotLock(candidate, channel, lock, index);
                }
            } catch (OverlappingFileLockException | IOException ignored) {
            }
            closeQuietly(channel);
            IN_PROCESS_SLOTS.remove(candidate);
        }
        throw new IllegalStateException(
                "License allows at most " + maxClients
                        + " concurrent MCP client(s). Close another client session and retry.");
    }

    public int slotIndex() {
        return slotIndex;
    }

    public boolean isHeld() {
        return slotFile != null && !closed.get();
    }

    @Override
    public void close() {
        if (slotFile == null || !closed.compareAndSet(false, true)) {
            return;
        }
        try {
            if (lock != null && lock.isValid()) {
                lock.release();
            }
        } catch (IOException ignored) {
        } finally {
            closeQuietly(channel);
            IN_PROCESS_SLOTS.remove(slotFile);
        }
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException ignored) {
        }
    }
}
