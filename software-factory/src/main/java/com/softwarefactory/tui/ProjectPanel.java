package com.softwarefactory.tui;

import com.softwarefactory.FactoryProperties.Project;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.geom.Rectangle;

import java.util.List;
import java.util.Map;

/** Вибір одного з налаштованих проєктів стрілками ліворуч і праворуч. */
class ProjectPanel extends Panel {

    private final Map<String, Project> projects;
    private final List<String> keys;
    private volatile int selected;

    ProjectPanel(Map<String, Project> projects) {
        super("Проєкт");
        this.projects = projects;
        this.keys = List.copyOf(projects.keySet());
    }

    String selectedKey() {
        return keys.get(selected);
    }

    @Override
    boolean onKey(KeyEvent event) {
        switch (event.key()) {
            case Key.CursorLeft -> selected = Math.floorMod(selected - 1, keys.size());
            case Key.CursorRight -> selected = Math.floorMod(selected + 1, keys.size());
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    void drawContent(Screen screen, Rectangle area) {
        String choice = keys.size() == 1 ? selectedKey() : "‹ " + selectedKey() + " ›";
        write(screen, area.x(), area.y(), area.width(), choice, DEFAULT, BOLD);
        int x = choice.length() + 2;
        write(screen, area.x() + x, area.y(), area.width() - x, projects.get(selectedKey()).repository(), MUTED, PLAIN);
    }
}
