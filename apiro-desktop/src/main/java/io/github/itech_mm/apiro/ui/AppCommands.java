package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.core.annotations.components.levels.Service;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import java.util.EnumMap;
import java.util.Map;

@Service
public class AppCommands {

    public enum Command {
        NEW_PROJECT("Shortcut+Shift+N"),
        OPEN_PROJECT("Shortcut+O"),
        IMPORT_PROJECT,
        EXPORT_PROJECT,
        NEW_REQUEST("Shortcut+N"),
        NEW_FOLDER,
        COLLAPSE_ALL,
        TOGGLE_SIDEBAR(new KeyCodeCombination(KeyCode.BACK_SLASH, KeyCombination.SHORTCUT_DOWN)),
        TOGGLE_SPLIT(new KeyCodeCombination(KeyCode.L, KeyCombination.SHORTCUT_DOWN, KeyCombination.ALT_DOWN)),
        SAVE("Shortcut+S"),
        SEARCH("Shortcut+K"),
        COMMAND_PALETTE("Shortcut+Shift+P"),
        KEYBOARD_SHORTCUTS(new KeyCodeCombination(KeyCode.SLASH, KeyCombination.SHORTCUT_DOWN)),
        START_TOUR,
        LOAD_SAMPLE_PROJECT,
        VIEW_LOGS,
        CHECK_UPDATES;

        private final KeyCombination combination;

        Command() {
            this.combination = null;
        }
        
        Command(String shortcut) {
            this.combination = shortcut == null ? null : KeyCombination.keyCombination(shortcut);
        }

        Command(KeyCombination combination) {
            this.combination = combination;
        }

        public KeyCombination keyCombination() {
            return combination;
        }

        public String shortcutText() {
            return combination == null ? "" : combination.getDisplayText();
        }
    }

    private final Map<Command, Runnable> handlers = new EnumMap<>(Command.class);

    public void register(Command command, Runnable handler) {
        handlers.put(command, handler);
    }

    public void unregister(Command command, Runnable handler) {
        handlers.remove(command, handler);
    }

    public void run(Command command) {
        Runnable handler = handlers.get(command);
        if (handler != null) {
            handler.run();
        }
    }
}
