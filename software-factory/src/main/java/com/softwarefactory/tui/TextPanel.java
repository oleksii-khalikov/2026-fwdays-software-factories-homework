package com.softwarefactory.tui;

import com.softwarefactory.tui.Text.Row;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.geom.Position;
import org.springframework.shell.jline.tui.geom.Rectangle;

import java.util.List;

/** Поле вводу. Штатний {@code InputView} не приймає пробілів і не має багаторядкового режиму. */
class TextPanel extends Panel {

    /** Незмінний, бо клавіші й малювання обробляють різні потоки. */
    private record Content(String text, int cursor) {
    }

    private final boolean multiline;
    private final String hint;
    private volatile Content content = new Content("", 0);
    private volatile int width = 1;
    private int firstRow;

    TextPanel(String title, String hint, boolean multiline) {
        super(title);
        this.hint = hint;
        this.multiline = multiline;
    }

    String text() {
        return content.text();
    }

    void clear() {
        content = new Content("", 0);
    }

    /** Під час вставлення Tab і Enter є частиною тексту, а не командами. */
    void paste(KeyEvent event) {
        if (event.key() == Key.Tab) {
            insert(multiline ? "    " : " ");
        } else if (Keys.isEnter(event)) {
            insert(multiline ? "\n" : " ");
        } else {
            onKey(event);
        }
    }

    @Override
    boolean onKey(KeyEvent event) {
        String text = content.text();
        int cursor = content.cursor();
        if (Keys.isBackspace(event)) { // перша, бо буває і Unicode-символом
            replace(before(text, cursor), cursor);
        } else if (event.isKey() && event.key() >= Key.Space) {
            insert(Character.toString(event.key()));
        } else if (event.key() == Key.Unicode) {
            insert(event.data());
        } else if (multiline && Keys.isEnter(event)) {
            insert("\n");
        } else {
            switch (event.key()) {
                case Key.Delete -> replace(cursor, after(text, cursor));
                case Key.CursorLeft -> move(before(text, cursor));
                case Key.CursorRight -> move(after(text, cursor));
                case Key.CursorUp -> moveVertically(-1);
                case Key.CursorDown -> moveVertically(1);
                case Keys.HOME -> move(text.lastIndexOf('\n', cursor - 1) + 1);
                case Keys.END -> move(text.indexOf('\n', cursor) < 0 ? text.length() : text.indexOf('\n', cursor));
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    void drawContent(Screen screen, Rectangle area) {
        Content current = content;
        width = Math.max(1, area.width() - 1); // остання колонка для курсора в кінці рядка
        if (current.text().isEmpty() && !hasFocus()) {
            write(screen, area.x(), area.y(), area.width(), hint, MUTED, PLAIN);
            return;
        }
        List<Row> rows;
        int cursorRow;
        if (multiline) {
            rows = Text.wrap(current.text(), width);
            cursorRow = rowOf(rows, current.cursor());
            firstRow = Math.clamp(firstRow, Math.max(0, cursorRow - area.height() + 1), cursorRow);
        } else {
            int start = Math.max(0, current.cursor() - width);
            rows = List.of(new Row(start, Math.min(current.text().length(), start + area.width())));
            cursorRow = 0;
        }
        for (int i = firstRow; i < Math.min(rows.size(), firstRow + area.height()); i++) {
            Row row = rows.get(i);
            write(screen, area.x(), area.y() + i - firstRow, area.width(),
                    current.text().substring(row.start(), row.end()), DEFAULT, PLAIN);
        }
        if (hasFocus()) {
            screen.setShowCursor(true);
            screen.setCursorPosition(new Position(area.x() + current.cursor() - rows.get(cursorRow).start(),
                    area.y() + cursorRow - firstRow));
        }
    }

    private void insert(String data) {
        Content old = content;
        content = new Content(old.text().substring(0, old.cursor()) + data + old.text().substring(old.cursor()),
                old.cursor() + data.length());
    }

    private void replace(int from, int to) {
        content = new Content(content.text().substring(0, from) + content.text().substring(to), from);
    }

    private void move(int cursor) {
        content = new Content(content.text(), cursor);
    }

    private void moveVertically(int step) {
        if (!multiline) {
            return;
        }
        List<Row> rows = Text.wrap(content.text(), width);
        int current = rowOf(rows, content.cursor());
        int target = current + step;
        if (target < 0 || target >= rows.size()) {
            return;
        }
        int column = content.cursor() - rows.get(current).start();
        Row row = rows.get(target);
        // Кінець перенесеного рядка збігається з початком наступного, тож туди курсор не ставимо.
        boolean wrapped = target + 1 < rows.size() && rows.get(target + 1).start() == row.end();
        move(Math.min(row.start() + column, wrapped ? row.end() - 1 : row.end()));
    }

    private static int rowOf(List<Row> rows, int cursor) {
        int index = rows.size() - 1;
        while (rows.get(index).start() > cursor) {
            index--;
        }
        return index;
    }

    private static int before(String text, int cursor) {
        return cursor == 0 ? 0 : text.offsetByCodePoints(cursor, -1);
    }

    private static int after(String text, int cursor) {
        return cursor == text.length() ? cursor : text.offsetByCodePoints(cursor, 1);
    }
}
