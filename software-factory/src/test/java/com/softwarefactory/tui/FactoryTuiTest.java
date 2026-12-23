package com.softwarefactory.tui;

import com.softwarefactory.FactoryProperties;
import com.softwarefactory.FactoryProperties.Intake;
import com.softwarefactory.FactoryProperties.Project;
import com.softwarefactory.GitHubClient;
import com.softwarefactory.GitHubClient.Issue;
import org.jline.builtins.ScreenTerminal;
import org.jline.terminal.Size;
import org.jline.terminal.impl.DumbTerminal;
import org.jline.terminal.impl.ExternalTerminal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.shell.jline.tui.component.view.TerminalUIBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Повний цикл TerminalUI: клавіші надходять як байти термінала, а перевіряється те, що видно на екрані.
 * JLine малює на терміналах Windows і xterm по-різному, тому перевіряємо обидва.
 */
@ParameterizedClass
@ValueSource(strings = {"windows-vtp", "xterm-256color"})
class FactoryTuiTest {

    private static final Logger log = LoggerFactory.getLogger(FactoryTuiTest.class);
    private static final int WIDTH = 100;
    private static final int HEIGHT = 30;

    private static final String F2 = "\033OQ";
    private static final String F8 = "\033[19~";
    private static final String F10 = "\033[21~";
    private static final String UP = "\033[A";
    private static final String LEFT = "\033[D";
    private static final String RIGHT = "\033[C";
    private static final String HOME = "\033[H";
    private static final String PAGE_UP = "\033[5~";

    @Parameter
    private String terminalType;

    private final GitHubClient gitHub = mock(GitHubClient.class);
    private final FactoryProperties properties = mock(FactoryProperties.class);
    private final LogBuffer logs = new LogBuffer();
    private final ScreenTerminal screen = new ScreenTerminal(WIDTH, HEIGHT);
    private final StringBuffer output = new StringBuffer();
    private ExternalTerminal terminal;
    private Writer keyboard;
    private Thread ui;

    @BeforeEach
    void start() throws IOException {
        Map<String, Project> projects = new LinkedHashMap<>();
        projects.put("shop", new Project("me/shop", "image", "verify"));
        projects.put("site", new Project("me/site", "image", "verify"));
        when(properties.projects()).thenReturn(projects);
        when(properties.intake()).thenReturn(new Intake("me/factory", List.of("me")));
        when(gitHub.createIssue(anyString(), anyString(), anyString(), any()))
                .thenAnswer(call -> new Issue(42, call.getArgument(1), "", null, List.of(), null));

        PipedOutputStream keys = new PipedOutputStream();
        keyboard = new OutputStreamWriter(keys, StandardCharsets.UTF_8);
        terminal = new ExternalTerminal("test", terminalType, new PipedInputStream(keys, 8192),
                new ScreenOutput(), StandardCharsets.UTF_8);
        terminal.setSize(new Size(WIDTH, HEIGHT));
        logs.postProcessBeanFactory(null);
        ui = Thread.ofPlatform().start(() -> tui().run(null));
        awaitScreen("Логи фабрики");
    }

    @AfterEach
    void stop() throws Exception {
        terminal.raise(org.jline.terminal.Terminal.Signal.INT);
        ui.join(Duration.ofSeconds(5));
        assertThat(ui.isAlive()).isFalse();
        logs.destroy();
        terminal.close();
    }

    @Test
    void logsAreOnTheLeftAndControlsOnTheRight() {
        log.info("Подія фабрики");

        awaitScreen("Подія фабрики");
        String[] rows = screen.toString().split("\n");
        assertThat(rows[0]).hasSize(WIDTH);
        assertThat(rows[0].substring(2)).startsWith(" Логи фабрики ");
        assertThat(rows[0].substring(WIDTH / 2 + 1)).startsWith(" Проєкт ");
        assertThat(column(0)).contains("Подія фабрики").doesNotContain("Заголовок");
        assertThat(column(1)).contains("Заголовок", "Опис", "Меню", "Стан").doesNotContain("Подія");
    }

    @Test
    void partialRedrawKeepsFrame() throws Exception {
        type("\t", "рядок", "\t"); // зміна фокуса перемальовує лише праву половину

        awaitScreen("рядок");
        assertThat(screen.toString().lines().map(row -> row.substring(0, 2).strip())).hasSize(HEIGHT).doesNotContain("");
    }

    @Test
    void createsIssueFromForm() throws Exception {
        type("Додай кнопку \"Їжак\"", "\t", "Перший рядок", "\r", "другий рядок");
        awaitScreen("другий рядок");
        type(F2);

        awaitScreen("Issue #42 створено.");
        verify(gitHub).createIssue("me/factory", "Додай кнопку \"Їжак\"", "Перший рядок\nдругий рядок",
                List.of("factory", "project:shop"));
        assertThat(column(1)).doesNotContain("другий рядок");
        assertThat(column(0)).contains("Issue #42 створено з термінала");
    }

    @Test
    void createsIssueFromMenuForChosenProject() throws Exception {
        type("\033[Z" + RIGHT); // Shift+Tab до проєкту
        awaitScreen("‹ site ›");
        type("\t", "Назва", "\t", "\t", "\r");

        awaitScreen("Issue #42 створено.");
        verify(gitHub).createIssue("me/factory", "Назва", "", List.of("factory", "project:site"));
    }

    @Test
    void editsTextWithAnyBackspaceCode() throws Exception {
        type("aabcX\u007fY\bZ\uFFFF" + HOME + "\033[3~" + RIGHT + "-" + LEFT + LEFT + "!");

        awaitScreen("!a-bc   ");
    }

    @Test
    void unknownKeysDoNotLeakIntoText() throws Exception {
        type("a" + PAGE_UP + "\033[2~\033[1;5H\033[24~\033[15;2~b");

        awaitScreen("ab   ");
    }

    @Test
    void pastedTextDoesNotTriggerActions() throws Exception {
        type("Назва", "\t", "\033[200~один\r\tдва\t\r\r\033[201~");

        assertPastedAsText();
    }

    /** Так вставлення виглядає в консолі Windows. */
    @Test
    void unmarkedPasteDoesNotTriggerActions() throws Exception {
        type("Назва", "\t", "один\r\tдва\t\r\r");

        assertPastedAsText();
    }

    private void assertPastedAsText() {
        awaitScreen("    два");
        assertThat(column(1)).contains("Назва", "один");
        verify(gitHub, never()).createIssue(any(), any(), any(), any());
    }

    @Test
    void mouseIsLeftToTerminal() {
        // Опис windows-vtp цих послідовностей не має: там мишу вимикає режим консолі.
        assertThat(output.lastIndexOf("\033[?1000l")).isGreaterThanOrEqualTo(output.lastIndexOf("\033[?1000h"));
    }

    @Test
    void titleIsRequired() throws Exception {
        type(F2);

        awaitScreen("Заповніть заголовок");
        verify(gitHub, never()).createIssue(any(), any(), any(), any());
    }

    @Test
    void failedRequestKeepsTextAndShowsReason() throws Exception {
        when(gitHub.createIssue(anyString(), anyString(), anyString(), any())).thenThrow(new IllegalStateException("GitHub недоступний"));
        type("Назва" + F2);

        awaitScreen("Issue не створено");
        awaitScreen("GitHub недоступний");
        assertThat(column(1)).contains("Назва");
    }

    @Test
    void repeatedSubmitDoesNotDuplicateIssue() throws Exception {
        CountDownLatch response = new CountDownLatch(1);
        when(gitHub.createIssue(anyString(), anyString(), anyString(), any())).thenAnswer(call -> {
            response.await();
            return new Issue(42, "Назва", "", null, List.of(), null);
        });
        type("Назва" + F2 + F2 + F2 + "!");
        awaitScreen("Назва!"); // екран не заблоковано запитом
        response.countDown();

        awaitScreen("Issue #42 створено.");
        verify(gitHub, times(1)).createIssue(any(), any(), any(), any());
        assertThat(column(1)).contains("Назва!"); // дописане під час запиту не стерто
    }

    @Test
    void clearNeedsConfirmation() throws Exception {
        type("Назва" + F8);
        awaitScreen("Стерти введений текст?");
        assertThat(column(1)).contains("Назва");

        type(F8);
        awaitScreen("Форму очищено");
        assertThat(column(1)).doesNotContain("Назва");
    }

    @Test
    void scrollingPausesLogs() throws Exception {
        for (int i = 1; i <= 60; i++) {
            log.info("Запис-{};", i);
        }
        awaitScreen("Запис-60;");
        type(PAGE_UP);
        awaitScreen("пауза");
        assertThat(column(0)).doesNotContain("Запис-60;").contains("Запис-30;");

        type("\033[Z\033[Z" + UP + "\033[F"); // Shift+Tab до логів, End
        awaitScreen("Запис-60;");
        assertThat(column(0)).doesNotContain("пауза");
    }

    @Test
    void shortLogIsNotPaused() throws Exception {
        type(PAGE_UP);
        log.info("Новий запис");

        awaitScreen("Новий запис");
        assertThat(column(0)).doesNotContain("пауза");
    }

    @Test
    void adaptsToWindowSize() {
        terminal.setSize(new Size(40, 10));
        terminal.raise(org.jline.terminal.Terminal.Signal.WINCH);

        awaitScreen("Збільште вікно");
    }

    @Test
    void quitNeedsConfirmation() throws Exception {
        type(F10);
        awaitScreen("Зупинити фабрику?");
        assertThat(ui.isAlive()).isTrue();

        type(F10);
        assertThat(ui.join(Duration.ofSeconds(5))).isTrue();
    }

    @Test
    void refusesDumbTerminal() throws Exception {
        try (DumbTerminal dumb = new DumbTerminal(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream())) {
            FactoryTui tui = new FactoryTui(new TerminalUIBuilder(dumb), dumb, logs, properties, gitHub);

            assertThatThrownBy(() -> tui.run(null)).hasMessageContaining("справжнього термінала");
        }
    }

    private FactoryTui tui() {
        return new FactoryTui(new TerminalUIBuilder(terminal), terminal, logs, properties, gitHub);
    }

    /** Кожен аргумент надходить окремо, як натискання клавіш, а символи всередині нього — суцільним потоком. */
    private void type(String... portions) throws IOException, InterruptedException {
        for (String portion : portions) {
            keyboard.write(portion);
            keyboard.flush();
            Thread.sleep(150);
        }
    }

    private void awaitScreen(String text) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(screen.toString()).contains(text));
    }

    /** Половина екрана: 0 ліворуч, 1 праворуч. */
    private String column(int index) {
        StringBuilder result = new StringBuilder();
        screen.toString().lines().forEach(row -> result.append(row, index * WIDTH / 2, (index + 1) * WIDTH / 2).append('\n'));
        return result.toString();
    }

    /** Передає вивід емулятору лише цілими символами UTF-8. */
    private class ScreenOutput extends OutputStream {

        private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int b) {
            pending.write(b);
        }

        @Override
        public synchronized void flush() {
            String text = pending.toString(StandardCharsets.UTF_8);
            output.append(text);
            screen.write(text);
            pending.reset();
        }
    }
}
