package com.softwarefactory.tui;

import ch.qos.logback.classic.Level;
import com.softwarefactory.tui.LogBuffer.Entry;
import com.softwarefactory.tui.Text.Row;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.geom.Rectangle;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Логи фабрики. Прокручування вгору зупиняє стрічку, повернення в кінець продовжує її. */
class LogPanel extends Panel {

    private record Line(String time, String text, int color) {
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final int TIME_WIDTH = 9;

    private final LogBuffer logs;
    private List<Entry> paused; // null, коли стрічка жива
    private int offset; // рядків від кінця
    private int page = 1;

    LogPanel(LogBuffer logs) {
        super("Логи фабрики");
        this.logs = logs;
    }

    synchronized void scrollPages(int pages) {
        scroll(pages * page);
    }

    /** @param lines додатне число прокручує до старіших записів */
    synchronized void scroll(int lines) {
        if (paused == null) {
            paused = logs.entries();
        }
        offset += lines;
        if (offset <= 0) {
            follow();
        }
    }

    private void follow() {
        offset = 0;
        paused = null;
    }

    @Override
    synchronized String title() {
        return paused == null ? super.title() : super.title() + " · пауза, End — до кінця";
    }

    @Override
    synchronized boolean onKey(KeyEvent event) {
        switch (event.key()) {
            case Key.CursorUp -> scroll(1);
            case Key.CursorDown -> scroll(-1);
            case Keys.END -> follow();
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    synchronized void drawContent(Screen screen, Rectangle area) {
        page = Math.max(1, area.height() - 1);
        List<Entry> entries = paused == null ? logs.entries() : paused;
        Deque<Line> lines = new ArrayDeque<>();
        for (int i = entries.size() - 1; i >= 0 && lines.size() < offset + area.height(); i--) {
            prepend(lines, entries.get(i), area.width() - TIME_WIDTH);
        }
        offset = Math.clamp(offset, 0, Math.max(0, lines.size() - area.height()));
        if (offset == 0) {
            follow(); // усе вміщується, прокручувати нічого
        }

        List<Line> all = List.copyOf(lines);
        int end = all.size() - offset;
        int start = Math.max(0, end - area.height());
        for (int i = start; i < end; i++) {
            Line line = all.get(i);
            int y = area.y() + i - start;
            write(screen, area.x(), y, area.width(), line.time(), MUTED, PLAIN);
            write(screen, area.x() + TIME_WIDTH, y, area.width() - TIME_WIDTH, line.text(), line.color(), PLAIN);
        }
    }

    private static void prepend(Deque<Line> lines, Entry entry, int width) {
        int color = entry.level().isGreaterOrEqual(Level.ERROR) ? ERROR
                : entry.level().isGreaterOrEqual(Level.WARN) ? WARNING : DEFAULT;
        List<Row> rows = Text.wrap(entry.text(), width);
        for (int i = rows.size() - 1; i >= 0; i--) {
            lines.addFirst(new Line(i == 0 ? TIME.format(entry.time()) : "",
                    entry.text().substring(rows.get(i).start(), rows.get(i).end()), color));
        }
    }
}
