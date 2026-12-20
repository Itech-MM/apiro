package io.github.itech_mm.apiro.mcp.license;

import java.io.IOException;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SystemDeviceFingerprint implements DeviceFingerprintProvider {

    public static final String PREFIX = "apiro-device:";

    private static final Pattern WINDOWS_GUID = Pattern.compile("MachineGuid\\s+REG_SZ\\s+(\\S+)");
    private static final Pattern MAC_UUID = Pattern.compile("\"IOPlatformUUID\"\\s*=\\s*\"([^\"]+)\"");
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(5);
    private static final List<Path> LINUX_MACHINE_IDS = List.of(
            Path.of("/etc/machine-id"),
            Path.of("/var/lib/dbus/machine-id"));

    private volatile String cached;

    @Override
    public String current() {
        String value = cached;
        if (value == null) {
            value = compute();
            cached = value;
        }
        return value;
    }

    public static String hash(String machineId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((PREFIX + machineId).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String compute() {
        String machineId = readMachineId();
        return hash(machineId == null ? macAddresses() : machineId);
    }

    private static String readMachineId() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return match(WINDOWS_GUID, run("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid"));
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return match(MAC_UUID, run("ioreg", "-rd1", "-c", "IOPlatformExpertDevice"));
        }
        for (Path path : LINUX_MACHINE_IDS) {
            try {
                if (Files.isReadable(path)) {
                    String id = Files.readString(path, StandardCharsets.UTF_8).trim();
                    if (!id.isEmpty()) {
                        return id;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private static String match(Pattern pattern, String output) {
        if (output == null) {
            return null;
        }
        Matcher matcher = pattern.matcher(output);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String run(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(COMMAND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return null;
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            return null;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static String macAddresses() {
        List<String> macs = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
            while (nics != null && nics.hasMoreElements()) {
                NetworkInterface nic = nics.nextElement();
                if (nic.isLoopback() || nic.isVirtual() || nic.isPointToPoint()) {
                    continue;
                }
                byte[] mac = nic.getHardwareAddress();
                if (mac != null && mac.length > 0) {
                    macs.add(HexFormat.of().formatHex(mac));
                }
            }
        } catch (IOException error) {
            return "unknown";
        }
        Collections.sort(macs);
        return String.join("|", macs);
    }
}
