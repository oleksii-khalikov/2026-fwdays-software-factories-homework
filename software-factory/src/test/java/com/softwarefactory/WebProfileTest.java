package com.softwarefactory;

import org.jline.terminal.Terminal;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.shell.core.ShellRunner;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Без профілю фабрика працює як раніше: Spring Shell не чіпає консоль. */
@SpringBootTest
@DirtiesContext // закриває SQLite до видалення @TempDir: Windows не видаляє відкриті файли
class WebProfileTest {

    @TempDir
    static Path directory;
    static FakeGitHub gitHub;

    @Autowired
    ApplicationContext context;
    @Autowired
    Environment environment;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws Exception {
        gitHub = new FakeGitHub();
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + directory.resolve("factory.db"));
        registry.add("factory.github.api-url", gitHub::url);
        registry.add("factory.github.token", () -> "test-github-token");
        registry.add("factory.agent.claude-token", () -> "test-claude-token");
    }

    @AfterAll
    static void stop() {
        gitHub.stop();
    }

    @Test
    void shellIsOffByDefault() {
        assertThat(environment.getDefaultProfiles()).containsExactly("web");
        assertThat(context.getBeanProvider(ShellRunner.class)).isEmpty();
        assertThat(context.getBeanProvider(Terminal.class)).isEmpty();
        assertThat(context.containsBean("springShellApplicationRunner")).isFalse();
    }
}
