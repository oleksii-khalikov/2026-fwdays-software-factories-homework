package com.softwarefactory.tui;

import com.softwarefactory.tui.Text.Row;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.geom.Rectangle;

import java.util.List;

/** Результат останньої дії. Фокуса не отримує. */
class StatusPanel extends Panel {

    private record Message(String text, int color) {
    }

    private volatile Message message;

    StatusPanel(String text) {
        super("Стан");
        show(text, MUTED);
    }

    void show(String text, int color) {
        message = new Message(text, color);
    }

    @Override
    void drawContent(Screen screen, Rectangle area) {
        Message current = message;
        List<Row> rows = Text.wrap(current.text(), area.width());
        for (int i = 0; i < Math.min(rows.size(), area.height()); i++) {
            write(screen, area.x(), area.y() + i, area.width(),
                    current.text().substring(rows.get(i).start(), rows.get(i).end()), current.color(), PLAIN);
        }
    }
}
