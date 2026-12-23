package com.softwarefactory.tui;

import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.geom.Rectangle;

import java.util.List;

/** Меню дій. Кожна дія має й гарячу клавішу, яка працює з будь-якого поля. */
class MenuPanel extends Panel {

    record Item(String label, String shortcut, Runnable action) {
    }

    private final List<Item> items;
    private volatile int selected;

    MenuPanel(List<Item> items) {
        super("Меню");
        this.items = items;
    }

    @Override
    boolean onKey(KeyEvent event) {
        if (Keys.isEnter(event)) {
            items.get(selected).action().run();
            return true;
        }
        switch (event.key()) {
            case Key.CursorUp -> selected = Math.floorMod(selected - 1, items.size());
            case Key.CursorDown -> selected = Math.floorMod(selected + 1, items.size());
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    void drawContent(Screen screen, Rectangle area) {
        for (int i = 0; i < Math.min(items.size(), area.height()); i++) {
            Item item = items.get(i);
            boolean active = hasFocus() && i == selected;
            int gap = Math.max(1, area.width() - item.label().length() - item.shortcut().length() - 3);
            write(screen, area.x(), area.y() + i, area.width(),
                    " " + item.label() + " ".repeat(gap) + item.shortcut() + "  ",
                    active ? ACCENT : DEFAULT, active ? INVERSE : PLAIN);
        }
    }
}
