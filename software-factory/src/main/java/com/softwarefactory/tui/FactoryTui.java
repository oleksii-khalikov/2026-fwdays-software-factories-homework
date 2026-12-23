package com.softwarefactory.tui;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import com.softwarefactory.FactoryProperties;
import com.softwarefactory.GitHubClient;
import com.softwarefactory.IssueStatus;
import com.softwarefactory.ProjectResolver;
import org.jline.reader.EndOfFileException;
import org.jline.terminal.Terminal;
import org.jline.terminal.Terminal.MouseTracking;
import org.jline.terminal.Terminal.Signal;
import org.jline.terminal.Terminal.SignalHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.shell.jline.tui.component.message.ShellMessageBuilder;
import org.springframework.shell.jline.tui.component.view.TerminalUI;
import org.springframework.shell.jline.tui.component.view.TerminalUIBuilder;
import org.springframework.shell.jline.tui.component.view.control.View;
import org.springframework.shell.jline.tui.geom.Rectangle;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/**
 * Інтерфейс у терміналі, з якого запущено фабрику. Ім'я біна замінює стандартний runner Spring Shell,
 * який відкрив би командний рядок. Коли {@link #run} завершується, {@code spring.shell.context.close} зупиняє фабрику.
 */
@Component("springShellApplicationRunner")
@Profile("tui")
class FactoryTui implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FactoryTui.class);
    private static final String BRACKETED_PASTE = "\033[?2004";

    private final TerminalUIBuilder builder;
    private final Terminal terminal;
    private final LogBuffer logs;
    private final FactoryProperties properties;
    private final GitHubClient gitHub;

    FactoryTui(TerminalUIBuilder builder, Terminal terminal, LogBuffer logs, FactoryProperties properties, GitHubClient gitHub) {
        this.builder = builder;
        this.terminal = terminal;
        this.logs = logs;
        this.properties = properties;
        this.gitHub = gitHub;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (terminal.getType().startsWith(Terminal.TYPE_DUMB)) {
            throw new IllegalStateException("Профіль tui потребує справжнього термінала. "
                    + "Запустіть фабрику в Windows Terminal чи PowerShell, а не в консолі IDE, або без профілю tui.");
        }
        TerminalUI ui = builder.build();
        Keys.bind(ui);
        FactoryScreen screen = new FactoryScreen(logs, properties.projects(), this::createIssue,
                () -> ui.getEventLoop().dispatch(ShellMessageBuilder.ofInterrupt()),
                this::inputPending);
        screen.attachTo(ui);
        ui.setFullScreenViewRect(screenArea());

        // Консоль і екран пишуть в один термінал. Вимикаємо її лише тепер, щоб помилки запуску було видно.
        List<Appender<ILoggingEvent>> console = detachConsole();
        ScheduledExecutorService redraw = redrawOnChange(ui, screen);
        try {
            write(BRACKETED_PASTE + "h");
            ui.run();
        } catch (EndOfFileException e) {
            log.info("Термінал закрито");
        } finally {
            redraw.shutdownNow();
            write(BRACKETED_PASTE + "l");
            terminal.handle(Signal.INT, SignalHandler.SIG_DFL); // Ctrl+C знову перериває процес, якщо зупинка затягнеться
            Thread.interrupted();
            console.forEach(LogBuffer.root()::addAppender);
        }
    }

    private GitHubClient.Issue createIssue(FactoryScreen.Draft draft) {
        GitHubClient.Issue issue = gitHub.createIssue(properties.intake().repository(), draft.title(), draft.body(),
                List.of(IssueStatus.TRIGGER, ProjectResolver.LABEL_PREFIX + draft.project()));
        log.info("Issue #{} створено з термінала: {}", issue.number(), issue.title());
        return issue;
    }

    /**
     * Крайні колонки порожні: у терміналах Windows JLine під час часткового малювання затирає першу колонку пробілом.
     * <p>TerminalUI вмикає мишу на початку {@code run()}, тож вимикаємо її під час першого малювання. У Windows JLine
     * розбирає її події хибно, і клік вписував би сміття в поле. До того ж без цього не можна виділити текст.
     */
    private static BiFunction<Terminal, View, Rectangle> screenArea() {
        AtomicBoolean first = new AtomicBoolean(true);
        return (terminal, view) -> {
            if (first.getAndSet(false)) {
                terminal.trackMouse(MouseTracking.Off);
            }
            return new Rectangle(1, 0, Math.max(0, terminal.getWidth() - 2), terminal.getHeight());
        };
    }

    /** Саме peek: {@code available()} у частини рідерів JLine завжди повертає 0. */
    private boolean inputPending() {
        try {
            return terminal.reader().peek(1) >= 0;
        } catch (InterruptedIOException e) {
            Thread.currentThread().interrupt(); // Ctrl+C має дійти до циклу подій
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    /** Не малюємо з самого appender: перемальовування блокує потік, який пише лог, і саме пише в лог. */
    private ScheduledExecutorService redrawOnChange(TerminalUI ui, FactoryScreen screen) {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("tui-redraw").factory());
        long[] drawn = {-1};
        executor.scheduleWithFixedDelay(() -> {
            long version = logs.version() + screen.version();
            if (version != drawn[0]) {
                try {
                    ui.redraw();
                    drawn[0] = version;
                } catch (IllegalStateException e) {
                    log.debug("Цикл подій ще не запущено або вже зупинено", e);
                }
            }
        }, 200, 100, TimeUnit.MILLISECONDS);
        return executor;
    }

    private static List<Appender<ILoggingEvent>> detachConsole() {
        List<Appender<ILoggingEvent>> console = new ArrayList<>();
        LogBuffer.root().iteratorForAppenders().forEachRemaining(appender -> {
            if (appender instanceof ConsoleAppender) {
                console.add(appender);
            }
        });
        console.forEach(LogBuffer.root()::detachAppender);
        return console;
    }

    private void write(String sequence) {
        terminal.writer().write(sequence);
        terminal.flush();
    }
}
