package com.softwarefactory.tui;

import com.softwarefactory.FactoryProperties.Project;
import com.softwarefactory.GitHubClient.Issue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.shell.jline.tui.component.view.TerminalUI;
import org.springframework.shell.jline.tui.component.view.control.GridView;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent;
import org.springframework.shell.jline.tui.component.view.event.KeyEvent.Key;
import org.springframework.shell.jline.tui.component.view.event.KeyHandler;
import org.springframework.shell.jline.tui.component.view.screen.Screen;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Екран, поділений вертикально: ліворуч логи, праворуч форма нового issue, меню і стан. */
class FactoryScreen extends GridView {

    record Draft(String project, String title, String body) {
    }

    private static final Logger log = LoggerFactory.getLogger(FactoryScreen.class);
    private static final int MIN_WIDTH = 60; // разом із порожніми крайніми колонками
    private static final int MIN_HEIGHT = 18;

    private final Function<Draft, Issue> createIssue;
    private final Runnable quit;
    private final BooleanSupplier inputPending;

    private final LogPanel logs;
    private final ProjectPanel project;
    private final TextPanel title = new TextPanel("Заголовок", "Що треба зробити", false);
    private final TextPanel body = new TextPanel("Опис", "Деталі, приклади, критерії готовності", true);
    private final MenuPanel menu = new MenuPanel(List.of(
            new MenuPanel.Item("Створити issue", "F2", this::submit),
            new MenuPanel.Item("Очистити форму", "F8", this::confirmClear),
            new MenuPanel.Item("Зупинити фабрику й вийти", "F10", this::confirmQuit)));
    private final StatusPanel status = new StatusPanel("Tab — наступне поле, PgUp/PgDn — прокрутити логи");
    private final List<Panel> focusOrder;

    private final AtomicBoolean submitting = new AtomicBoolean();
    private Runnable awaitingConfirmation;
    private boolean pasting;
    private boolean moreInput;
    private volatile long version;

    /**
     * @param createIssue  виконується у власному потоці, щоб мережа не блокувала екран
     * @param inputPending чи є в терміналі ще не прочитані символи
     */
    FactoryScreen(LogBuffer logBuffer, Map<String, Project> projects, Function<Draft, Issue> createIssue, Runnable quit,
                  BooleanSupplier inputPending) {
        this.createIssue = createIssue;
        this.quit = quit;
        this.inputPending = inputPending;
        this.logs = new LogPanel(logBuffer);
        this.project = new ProjectPanel(projects);
        this.focusOrder = List.of(project, title, body, menu, logs);

        setColumnSize(0, 0); // дві рівні половини
        setRowSize(3, 3, 0, 5, 4);
        addItem(logs, 0, 0, 5, 1, 0, 0);
        addItem(project, 0, 1, 1, 1, 0, 0);
        addItem(title, 1, 1, 1, 1, 0, 0);
        addItem(body, 2, 1, 1, 1, 0, 0);
        addItem(menu, 3, 1, 1, 1, 0, 0);
        addItem(status, 4, 1, 1, 1, 0, 0);
    }

    void attachTo(TerminalUI ui) {
        ui.configure(this);
        focusOrder.forEach(ui::configure);
        ui.configure(status);
        ui.setRoot(this, true);
        ui.setFocus(title);
    }

    /** Змінюється, коли екран треба перемалювати. */
    long version() {
        return version;
    }

    /** Усі клавіші проходять тут першими. Гарячі клавіші не змінюють фокуса. */
    @Override
    public KeyHandler getHotKeyHandler() {
        return args -> KeyHandler.resultOf(args.event(), onHotKey(args.event()), null);
    }

    @Override
    public KeyHandler getKeyHandler() {
        return super.getKeyHandler().thenIfNotConsumed(args -> {
            boolean enter = Keys.isEnter(args.event());
            if (enter) {
                moveFocus(1);
            }
            return KeyHandler.resultOf(args.event(), enter, null);
        });
    }

    @Override
    protected void drawBackground(Screen screen) {
        // лишається тло термінала
    }

    @Override
    protected void drawInternal(Screen screen) {
        if (getRect().width() < MIN_WIDTH - 2 || getRect().height() < MIN_HEIGHT) {
            Panel.write(screen, getRect().x(), 0, getRect().width(),
                    "Збільште вікно до " + MIN_WIDTH + "×" + MIN_HEIGHT, Panel.WARNING, Panel.BOLD);
            return;
        }
        super.drawInternal(screen);
    }

    private boolean onHotKey(KeyEvent event) {
        changed();
        int key = event.key();
        if (key == Keys.PASTE_START || key == Keys.PASTE_END) {
            pasting = key == Keys.PASTE_START;
            return true;
        }
        // Консоль Windows не позначає вставлений текст, зате він надходить суцільним потоком, а не по клавіші.
        boolean burst = moreInput;
        moreInput = inputPending.getAsBoolean();
        burst |= moreInput;
        if (pasting || burst && (key == Key.Tab || Keys.isEnter(event))) {
            // Tab і Enter у вставленому тексті не мають перемикати поля чи запускати пункти меню.
            if (title.hasFocus()) {
                title.paste(event);
            } else if (body.hasFocus()) {
                body.paste(event);
            }
            return true;
        }
        Runnable confirmation = awaitingConfirmation;
        switch (key) {
            case Key.Tab -> moveFocus(1);
            case Key.Backtab -> moveFocus(-1);
            case Keys.PAGE_UP -> logs.scrollPages(1);
            case Keys.PAGE_DOWN -> logs.scrollPages(-1);
            case Key.f2 -> submit();
            case Key.f8 -> confirmClear();
            case Key.f10, Keys.CTRL_Q -> confirmQuit();
            default -> {
                if (confirmation != null && !(menu.hasFocus() && Keys.isEnter(event))) {
                    awaitingConfirmation = null;
                    show("Скасовано", Panel.MUTED);
                }
                return false;
            }
        }
        return true;
    }

    private void moveFocus(int step) {
        int current = 0;
        for (int i = 0; i < focusOrder.size(); i++) {
            if (focusOrder.get(i).hasFocus()) {
                current = i;
            }
        }
        getViewService().setFocus(focusOrder.get(Math.floorMod(current + step, focusOrder.size())));
    }

    private Draft draft() {
        return new Draft(project.selectedKey(), title.text().strip(), body.text().strip());
    }

    private void submit() {
        awaitingConfirmation = null;
        Draft draft = draft();
        if (draft.title().isEmpty()) {
            show("Заповніть заголовок", Panel.WARNING);
            getViewService().setFocus(title);
            return;
        }
        if (!submitting.compareAndSet(false, true)) {
            return; // попередній запит ще триває: друге натискання не створює дубль
        }
        show("Створюю issue…", Panel.MUTED);
        Thread.startVirtualThread(() -> {
            try {
                Issue issue = createIssue.apply(draft);
                if (draft.equals(draft())) { // не стираємо те, що дописали під час запиту
                    clear();
                }
                show("Issue #" + issue.number() + " створено. Фабрика візьме його після наступного опитування GitHub.", Panel.ACCENT);
            } catch (RuntimeException e) {
                log.warn("Не вдалося створити issue", e);
                show("Issue не створено, текст збережено у формі. Причина в логах.", Panel.ERROR);
            } finally {
                submitting.set(false);
            }
        });
    }

    private void confirmClear() {
        if (!title.text().isEmpty() || !body.text().isEmpty()) {
            confirm(clear, "Стерти введений текст? Повторіть дію, щоб підтвердити.");
        }
    }

    private void confirmQuit() {
        confirm(quitNow, "Зупинити фабрику? Повторіть дію, щоб підтвердити.");
    }

    private final Runnable clear = () -> {
        clear();
        show("Форму очищено", Panel.MUTED);
    };
    private final Runnable quitNow = this::quit;

    private void quit() {
        show("Зупиняю фабрику…", Panel.MUTED);
        quit.run();
    }

    private void confirm(Runnable action, String question) {
        if (awaitingConfirmation == action) {
            awaitingConfirmation = null;
            action.run();
        } else {
            awaitingConfirmation = action;
            show(question, Panel.WARNING);
        }
    }

    private void clear() {
        title.clear();
        body.clear();
    }

    private void show(String text, int color) {
        status.show(text, color);
        changed();
    }

    private synchronized void changed() {
        version++;
    }
}
