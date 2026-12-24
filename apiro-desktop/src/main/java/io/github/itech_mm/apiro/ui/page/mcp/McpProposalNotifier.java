package io.github.itech_mm.apiro.ui.page.mcp;

import io.github.itech_framework.java_fx.utils.notification.AppNotification;
import io.github.itech_framework.java_fx.utils.notification.NotificationCenter;
import io.github.itech_framework.java_fx.utils.notification.SystemNotificationService;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.assist.FileProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.settings.McpLicenseAccess;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.stage.Window;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Watches the local proposals directory with NIO WatchService (zero idle CPU,
 * no polling timer) and routes newly created PENDING MCP proposals through
 * java-fx's NotificationCenter:
 * - App active/focused: opens ProposalReviewDialog immediately.
 * - App unfocused/minimized: shows an OS tray notification; clicking brings
 *   Apiro Desktop to the front and opens ProposalReviewDialog.
 */
public final class McpProposalNotifier {

    private static final Logger LOG = LogManager.getLogger(McpProposalNotifier.class);
    private static final String NOTIFICATION_PREFIX = "mcp-proposal:";
    private static final String AUTO_APPLIED_PREFIX = "mcp-auto-applied:";

    private final Path home;
    private final FileProposalStore proposalStore;
    private final Supplier<Window> ownerSupplier;
    private final ProjectSession session;
    private final AppStatus status;
    private final Runnable onProposalsChanged;

    private final Set<String> seenIds = ConcurrentHashMap.newKeySet();
    private final Set<Path> watchedDirs = new HashSet<>();
    private final Deque<ProposalSet> pendingQueue = new ArrayDeque<>();
    private final Map<String, ProposalSet> queuedById = new HashMap<>();

    private volatile boolean stopped;
    private WatchService watchService;
    private Thread watchThread;
    private ProposalReviewDialog activeDialog;

    public McpProposalNotifier(
            Supplier<Window> ownerSupplier,
            ProjectSession session,
            AppStatus status,
            Runnable onProposalsChanged) {
        this.home = ProjectRegistry.standard().home();
        this.proposalStore = FileProposalStore.at(home);
        this.ownerSupplier = ownerSupplier;
        this.session = session;
        this.status = status;
        this.onProposalsChanged = onProposalsChanged;
    }

    public void start() {
        if (watchThread != null || stopped) {
            return;
        }
        NotificationCenter.getInstance().setInAppHandler(this::handleInAppNotification);
        snapshotExistingProposals();

        try {
            watchService = FileSystems.getDefault().newWatchService();
            registerWatches();
        } catch (IOException error) {
            LOG.warn("Could not start MCP proposal watcher", error);
            closeWatchService();
            return;
        }

        watchThread = new Thread(this::watchLoop, "apiro-mcp-proposal-watch");
        watchThread.setDaemon(true);
        watchThread.start();
    }

    public void stop() {
        stopped = true;
        NotificationCenter.getInstance().setInAppHandler(null);
        closeWatchService();
        if (watchThread != null) {
            watchThread.interrupt();
            watchThread = null;
        }
        Platform.runLater(() -> {
            pendingQueue.clear();
            queuedById.clear();
            if (activeDialog != null) {
                activeDialog.closeImmediately();
                activeDialog = null;
            }
        });
    }

    private void handleInAppNotification(AppNotification notification) {
        if (stopped || notification == null || notification.id() == null) {
            return;
        }
        if (notification.id().startsWith(NOTIFICATION_PREFIX) && notification.onClick() != null) {
            notification.onClick().run();
        }
    }

    private void snapshotExistingProposals() {
        try {
            for (ProposalSet set : proposalStore.list(null, null)) {
                seenIds.add(set.id());
            }
        } catch (RuntimeException error) {
            LOG.debug("Could not snapshot existing proposals: {}", error.getMessage());
        }
    }

    private void registerWatches() {
        Path proposalsRoot = proposalStore.rootDir();
        if (proposalsRoot == null) {
            return;
        }
        if (Files.isDirectory(proposalsRoot)) {
            registerDir(proposalsRoot);
            try (Stream<Path> dirs = Files.list(proposalsRoot)) {
                dirs.filter(Files::isDirectory).forEach(this::registerDir);
            } catch (IOException error) {
                LOG.debug("Could not list proposal directories: {}", error.getMessage());
            }
        } else if (Files.isDirectory(home)) {
            registerDir(home);
        }
    }

    private void registerDir(Path dir) {
        WatchService ws = watchService;
        if (ws == null || dir == null || watchedDirs.contains(dir) || !Files.isDirectory(dir)) {
            return;
        }
        try {
            dir.register(ws,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY);
            watchedDirs.add(dir);
        } catch (IOException error) {
            LOG.debug("Could not watch {}: {}", dir, error.getMessage());
        }
    }

    private void watchLoop() {
        while (!stopped) {
            WatchService ws = watchService;
            if (ws == null) {
                return;
            }
            WatchKey key;
            try {
                key = ws.take();
            } catch (InterruptedException | ClosedWatchServiceException ignored) {
                return;
            }

            boolean relevant = false;
            Path dir = key.watchable() instanceof Path path ? path : null;
            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                    relevant = true;
                    continue;
                }
                if (!(event.context() instanceof Path relative) || dir == null) {
                    continue;
                }
                Path changed = dir.resolve(relative);
                Path proposalsRoot = proposalStore.rootDir();
                if (proposalsRoot != null && changed.equals(proposalsRoot) && Files.isDirectory(changed)) {
                    registerWatches();
                    relevant = true;
                } else if (proposalsRoot != null && dir.equals(proposalsRoot) && Files.isDirectory(changed)) {
                    registerDir(changed);
                    relevant = true;
                } else if (proposalsRoot != null && dir.startsWith(proposalsRoot)
                        && relative.toString().endsWith(".json")) {
                    relevant = true;
                }
            }

            if (!key.reset()) {
                if (dir != null) {
                    watchedDirs.remove(dir);
                }
            }
            if (relevant && !stopped) {
                checkForNewProposals();
            }
        }
    }

    private void checkForNewProposals() {
        boolean unlocked;
        try {
            unlocked = McpLicenseAccess.isUnlocked();
        } catch (RuntimeException error) {
            LOG.debug("Could not check MCP license status: {}", error.getMessage());
            return;
        }
        if (!unlocked) {
            return;
        }
        for (ProposalSet set : proposalStore.list(null, ProposalSet.Status.PENDING)) {
            if (!seenIds.add(set.id())) {
                continue;
            }
            Platform.runLater(this::notifyProposalsChanged);
            publishProposalNotification(set);
        }
        for (ProposalSet set : proposalStore.list(null, ProposalSet.Status.AUTO_APPLIED)) {
            if (!seenIds.add(set.id())) {
                continue;
            }
            Platform.runLater(() -> handleAutoApplied(set));
        }
    }

    private void handleAutoApplied(ProposalSet set) {
        if (stopped || set == null) {
            return;
        }
        reloadOpenProjectIfChanged(set.project());
        notifyProposalsChanged();
        int count = set.changes().size();
        String baseTitle = set.title().isBlank() ? "MCP changes" : set.title();
        String summary = "AI applied " + count + (count == 1 ? " change" : " changes")
                + " to " + (set.project().isBlank() ? "project" : set.project()) + " (" + baseTitle + ").";
        if (status != null) {
            status.show(summary + " Open MCP → Proposals to undo.");
        }
        AppNotification notification = new AppNotification(
                AUTO_APPLIED_PREFIX + set.id(),
                set.project().isBlank() ? "AI Applied Changes" : "AI Applied Changes · " + set.project(),
                baseTitle + " (" + count + (count == 1 ? " change" : " changes") + ") — click to review or undo",
                SystemNotificationService.Type.INFO,
                () -> Platform.runLater(() -> openAutoAppliedReview(set)));
        NotificationCenter.getInstance().publish(notification);
    }

    private void reloadOpenProjectIfChanged(String projectName) {
        if (session == null || projectName == null || projectName.isBlank()) {
            return;
        }
        try {
            ProposalReviewDialog.TargetProject resolved = ProposalReviewDialog.resolveTarget(session, projectName);
            OpenProject open = resolved.openProject();
            Path file = resolved.file();
            if (open == null || file == null || !Files.isRegularFile(file)) {
                return;
            }
            ProjectStore.Opened latest = ProjectStore.open(file);
            if (!ProposalValidator.projectHash(open.project()).equals(ProposalValidator.projectHash(latest.project()))) {
                open.updateProject(current -> latest.project());
            }
        } catch (IOException | RuntimeException error) {
            LOG.debug("Could not reload auto-applied project '{}': {}", projectName, error.getMessage());
        }
    }

    private void openAutoAppliedReview(ProposalSet set) {
        if (stopped || set == null || !McpLicenseAccess.isUnlocked()) {
            return;
        }
        Optional<ProposalSet> found = proposalStore.find(set.project(), set.id());
        if (found.isEmpty()) {
            return;
        }
        showDialog(found.get());
    }

    private void publishProposalNotification(ProposalSet set) {
        String title = set.project().isBlank()
                ? "New MCP Proposal"
                : "New MCP Proposal · " + set.project();
        String baseTitle = set.title().isBlank() ? "Review proposed changes" : set.title();
        int count = set.changes().size();
        String message = baseTitle + " (" + count + (count == 1 ? " change" : " changes") + ")";
        AppNotification notification = new AppNotification(
                NOTIFICATION_PREFIX + set.id(),
                title,
                message,
                SystemNotificationService.Type.INFO,
                () -> Platform.runLater(() -> openOrQueue(set, true)));
        NotificationCenter.getInstance().publish(notification);
    }

    private void openOrQueue(ProposalSet proposal, boolean fromClick) {
        if (stopped || proposal == null || !McpLicenseAccess.isUnlocked()) {
            return;
        }
        ProposalSet latest = resolveStillPending(proposal);
        if (latest == null) {
            notifyProposalsChanged();
            return;
        }
        if (activeDialog != null) {
            if (!activeDialog.proposal().id().equals(latest.id()) && !queuedById.containsKey(latest.id())) {
                pendingQueue.addLast(latest);
                queuedById.put(latest.id(), latest);
            }
            if (fromClick) {
                activeDialog.getStage().toFront();
                activeDialog.getStage().requestFocus();
            }
            return;
        }
        showDialog(latest);
    }

    private void showDialog(ProposalSet proposal) {
        Window owner = ownerSupplier == null ? null : ownerSupplier.get();
        activeDialog = ProposalReviewDialog.openAsync(
                owner,
                proposal,
                proposalStore,
                session,
                status,
                this::notifyProposalsChanged,
                this::onDialogClosed);
    }

    private void onDialogClosed() {
        activeDialog = null;
        if (stopped) {
            return;
        }
        while (!pendingQueue.isEmpty()) {
            ProposalSet next = pendingQueue.pollFirst();
            queuedById.remove(next.id());
            ProposalSet latest = resolveStillPending(next);
            if (latest != null && McpLicenseAccess.isUnlocked()) {
                showDialog(latest);
                return;
            }
        }
    }

    private ProposalSet resolveStillPending(ProposalSet proposal) {
        Optional<ProposalSet> found = proposalStore.find(proposal.project(), proposal.id());
        if (found.isEmpty() || found.get().status() != ProposalSet.Status.PENDING) {
            return null;
        }
        return found.get();
    }

    private void notifyProposalsChanged() {
        if (onProposalsChanged != null) {
            onProposalsChanged.run();
        }
    }

    private void closeWatchService() {
        WatchService ws = watchService;
        watchService = null;
        watchedDirs.clear();
        if (ws != null) {
            try {
                ws.close();
            } catch (IOException ignored) {
            }
        }
    }
}
