package com.softwarefactory.tui;

import org.springframework.shell.jline.tui.component.view.control.BoxView;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyHandler;
import org.springframework.shell.jline.tui.component.view.screen.Screen;
import org.springframework.shell.jline.tui.component.view.screen.ScreenItem;
import org.springframework.shell.jline.tui.geom.Rectangle;

/** Рамка із заголовком. Панель у фокусі виділено кольором. */
abstract class Panel extends BoxView {

    // Кольори читаються і на темному, і на світлому тлі термінала.
    static final int DEFAULT = -1;
    static final int ACCENT = 0x2A9D8F;
    static final int MUTED = 0x808080;
    static final int WARNING = 0xC7851A;
    static final int ERROR = 0xD64550;

    static final int PLAIN = -1;
    static final int BOLD = ScreenItem.STYLE_BOLD;
    static final int INVERSE = ScreenItem.STYLE_BOLD | ScreenItem.STYLE_INVERSE;

    private final String title;

    Panel(String title) {
        this.title = title;
        setShowBorder(true); // враховується в getInnerRect
    }

    /** @return true, якщо панель обробила клавішу */
    boolean onKey(KeyEvent event) {
        return false;
    }

    abstract void drawContent(Screen screen, Rectangle area);

    String title() {
        return title;
    }

    @Override
    public KeyHandler getKeyHandler() {
        return args -> KeyHandler.resultOf(args.event(), onKey(args.event()), null);
    }

    @Override
    protected void drawBackground(Screen screen) {
        // лишається тло термінала
    }

    @Override
    protected void drawInternal(Screen screen) {
        Rectangle rect = getRect();
        if (rect.width() < 4 || rect.height() < 3) {
            return;
        }
        int color = hasFocus() ? ACCENT : MUTED;
        String line = "─".repeat(rect.width() - 2);
        write(screen, rect.x(), rect.y(), rect.width(), "┌" + line + "┐", color, PLAIN);
        for (int y = rect.y() + 1; y < rect.y() + rect.height() - 1; y++) {
            write(screen, rect.x(), y, 1, "│", color, PLAIN);
            write(screen, rect.x() + rect.width() - 1, y, 1, "│", color, PLAIN);
        }
        write(screen, rect.x(), rect.y() + rect.height() - 1, rect.width(), "└" + line + "┘", color, PLAIN);
        drawContent(screen, getInnerRect()); // до заголовка, бо вміст може його змінити
        write(screen, rect.x() + 1, rect.y(), rect.width() - 2, " " + title() + " ",
                hasFocus() ? ACCENT : DEFAULT, BOLD);
    }

    /** Пише не далі {@code width}: сам Spring Shell обрізає текст лише за краєм екрана. */
    static void write(Screen screen, int x, int y, int width, String text, int color, int style) {
        String visible = Text.printable(text.length() > width ? text.substring(0, Math.max(0, width)) : text);
        screen.writerBuilder().color(color).style(style).build().text(visible, x, y);
    }
}
