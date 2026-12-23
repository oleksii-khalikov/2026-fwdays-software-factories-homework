package com.softwarefactory.tui;

import org.jline.keymap.KeyMap;
import org.springframework.shell.jline.tui.component.view.TerminalUI;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.KeyMask;
import org.springframework.util.Assert;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * Клавіші, яких не знає {@link TerminalUI}. Без прив'язки, наприклад, PageUp потрапляє в поле вводу як текст {@code [5~}.
 */
final class Keys {

    static final int HOME = 0x100100;
    static final int END = 0x100101;
    static final int PAGE_UP = 0x100102;
    static final int PAGE_DOWN = 0x100103;
    static final int PASTE_START = 0x100104;
    static final int PASTE_END = 0x100105;
    private static final int IGNORED = 0x100106;

    static final int CTRL_Q = Key.q | KeyMask.CtrlMask;
    private static final int CTRL_H = Key.h | KeyMask.CtrlMask;
    private static final int CTRL_J = Key.j | KeyMask.CtrlMask;

    private static final Map<Character, Integer> LETTERS = Map.of(
            'A', Key.CursorUp, 'B', Key.CursorDown, 'C', Key.CursorRight, 'D', Key.CursorLeft, 'H', HOME, 'F', END);
    private static final Map<Integer, Integer> NUMBERS = Map.of(
            1, HOME, 3, Key.Delete, 4, END, 5, PAGE_UP, 6, PAGE_DOWN, 7, HOME, 8, END);

    private Keys() {
    }

    /** Викликати до {@link TerminalUI#run()}: власні прив'язки TerminalUI додає пізніше, і вони мають перевагу. */
    @SuppressWarnings("unchecked")
    static void bind(TerminalUI ui) {
        // Публічного способу розширити розкладку в Spring Shell 4.0 немає.
        Field field = ReflectionUtils.findField(TerminalUI.class, "keyMap");
        Assert.state(field != null, "У цій версії Spring Shell немає TerminalUI.keyMap");
        ReflectionUtils.makeAccessible(field);
        KeyMap<Integer> keys = (KeyMap<Integer>) ReflectionUtils.getField(field, ui);

        keys.bind(IGNORED, "\033");
        for (char letter = 'A'; letter <= 'Z'; letter++) {
            if (letter == 'M') {
                continue; // ESC [ M лише починає послідовність
            }
            int key = LETTERS.getOrDefault(letter, IGNORED);
            keys.bind(key, "\033[" + letter);
            keys.bind(key, "\033O" + letter);
            for (int modifier = 2; modifier <= 8; modifier++) {
                keys.bind(IGNORED, "\033[1;" + modifier + letter);
            }
        }
        for (int number = 1; number <= 34; number++) {
            keys.bind(NUMBERS.getOrDefault(number, IGNORED), "\033[" + number + "~");
            for (int modifier = 2; modifier <= 8; modifier++) {
                keys.bind(IGNORED, "\033[" + number + ";" + modifier + "~");
            }
        }
        keys.bind(PASTE_START, "\033[200~");
        keys.bind(PASTE_END, "\033[201~");
    }

    /** У Windows Backspace надходить як Ctrl+H або U+FFFF: так JLine 3.30 розкладає {@code ^?} з опису термінала. */
    static boolean isBackspace(KeyEvent event) {
        return event.key() == Key.Backspace || event.key() == CTRL_H
                || event.key() == Key.Unicode && "\uFFFF".equals(event.data());
    }

    static boolean isEnter(KeyEvent event) {
        return event.key() == Key.Enter || event.key() == CTRL_J;
    }
}
