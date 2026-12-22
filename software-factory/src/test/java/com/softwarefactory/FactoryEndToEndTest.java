package com.softwarefactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Увесь шлях зі справжніми git, Docker і SQLite. GitHub API і Claude Code підмінено.
 * Запуск: зібрати образ {@code software-factory/java:21} і встановити FACTORY_E2E=true.
 */
@SpringBootTest
@DirtiesContext // закриває SQLite до видалення @TempDir: Windows не видаляє відкриті файли
@EnabledIfEnvironmentVariable(named = "FACTORY_E2E", matches = "true")
class FactoryEndToEndTest {

    private static final CommandRunner COMMANDS = new CommandRunner();
    private static final String TOKEN = "test-claude-token";
    /** Не збігається з іменами робочої фабрики, тож тести не чіпають її контейнерів. */
    private static final String CONTAINER_PREFIX = "software-factory-test-" + ProcessHandle.current().pid() + "-";

    @TempDir
    static Path directory;
    static FakeGitHub gitHub;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws Exception {
        gitHub = new FakeGitHub();
        command("docker", "build", "--quiet", "--tag", "software-factory/test-agent", "src/test/docker");

        Path seed = directory.resolve("seed");
        command("git", "init", "--quiet", "--initial-branch=master", seed.toString());
        Files.writeString(seed.resolve("result.txt"), "initial\n");
        command("git", "-C", seed.toString(), "add", ".");
        command("git", "-C", seed.toString(), "-c", "user.name=t", "-c", "user.email=t@example.com",
                "-c", "commit.gpgsign=false", "commit", "--quiet", "--message", "Initial");
        command("git", "clone", "--quiet", "--bare", seed.toString(), origin().toString());

        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + directory.resolve("factory.db"));
        registry.add("factory.work-dir", () -> directory.resolve("work"));
        registry.add("factory.poll-interval", () -> "200ms");
        registry.add("factory.github.api-url", gitHub::url);
        registry.add("factory.github.git-url", directory::toString);
        registry.add("factory.github.token", () -> "test-github-token");
        registry.add("factory.intake.repository", () -> "me/factory");
        registry.add("factory.intake.allowed-authors", () -> "me");
        registry.add("factory.agent.claude-token", () -> TOKEN);
        registry.add("factory.agent.memory", () -> "1g");
        registry.add("factory.agent.cpus", () -> "1");
        registry.add("factory.agent.container-prefix", () -> CONTAINER_PREFIX);
        registry.add("factory.projects.java-dummy.repository", () -> "me/demo");
        registry.add("factory.projects.java-dummy.image", () -> "software-factory/test-agent");
        registry.add("factory.projects.java-dummy.verify-command", () -> "grep fixed result.txt /tmp/override 2>/dev/null || grep fixed result.txt");
    }

    @AfterAll
    static void stop() throws InterruptedException {
        gitHub.stop();
        // Контейнери невдалих завдань фабрика лишає навмисно, тут вони вже не потрібні.
        for (String container : containers("").lines().toList()) {
            command("docker", "rm", "--force", "--volumes", container);
        }
    }

    @Test
    void acceptedChangeBecomesPullRequestAndWorkspaceIsRemoved() throws Exception {
        int issue = gitHub.createIssue("me", "Виправ result.txt");

        awaitLabel(issue, "factory:done");

        Map<String, Object> pullRequest = pullRequestsFor(issue).getFirst();
        String branch = (String) pullRequest.get("head");
        assertThat(pullRequest).containsEntry("base", "master");
        assertThat(command("git", "--git-dir", origin().toString(), "show", branch + ":result.txt")).isEqualTo("fixed");
        assertThat((String) pullRequest.get("body")).contains("me/factory#" + issue)
                .contains(command("git", "--git-dir", origin().toString(), "rev-parse", branch));
        assertThat(gitHub.labels(issue)).containsExactly("bug", "factory:done");
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(containers(taskId(issue) + "(-verify)?$")).isEmpty();
            try (var remaining = Files.list(directory.resolve("work"))) {
                assertThat(remaining.map(path -> path.getFileName().toString())).doesNotContain("task-" + taskId(issue));
            }
        });
    }

    @Test
    void leftoverContainerWithSameNameDoesNotBlockTask() throws Exception {
        long nextId = jdbc.sql("SELECT coalesce(max(id), 0) + 1 FROM task").query(Long.class).single();
        command("docker", "create", "--name", CONTAINER_PREFIX + nextId, "software-factory/test-agent");

        int issue = gitHub.createIssue("me", "Виправ result.txt");

        awaitLabel(issue, "factory:done");
        assertThat(taskId(issue)).isEqualTo(nextId);
    }

    @Test
    void defectIsRejectedByIndependentVerification() throws Exception {
        int issue = gitHub.createIssue("me", "SCENARIO_DEFECT");

        awaitLabel(issue, "factory:failed");

        assertNothingPublished(issue, "Незалежна перевірка");
    }

    @Test
    void leakedTokenIsNotPushed() throws Exception {
        int issue = gitHub.createIssue("me", "SCENARIO_LEAK");

        awaitLabel(issue, "factory:failed");

        assertNothingPublished(issue, "знайдено токен");
        assertThat(gitHub.comments(issue).toString()).doesNotContain(TOKEN);
    }

    @Test
    void emptyResultIsFailure() throws Exception {
        int issue = gitHub.createIssue("me", "SCENARIO_NOTHING");

        awaitLabel(issue, "factory:failed");

        assertNothingPublished(issue, "не зробив змін");
    }

    @Test
    void usageLimitReturnsTaskToQueue() {
        int issue = gitHub.createIssue("me", "SCENARIO_LIMIT");

        await().atMost(Duration.ofSeconds(60)).until(() -> state(issue).equals("QUEUED waiting"));
        assertThat(gitHub.comments(issue)).isEmpty();
    }

    @Test
    void strangersCannotStartAgent() {
        int issue = gitHub.createIssue("stranger", "Виправ result.txt");

        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5))
                .until(() -> gitHub.labels(issue).equals(List.of("factory", "bug")));
    }

    private String state(int issue) {
        return jdbc.sql("SELECT state || CASE WHEN not_before > 0 THEN ' waiting' ELSE '' END FROM task WHERE issue_number = ?")
                .param(issue).query(String.class).optional().orElse("");
    }

    private long taskId(int issue) {
        return jdbc.sql("SELECT id FROM task WHERE issue_number = ?").param(issue).query(Long.class).single();
    }

    private static String containers(String nameSuffix) throws InterruptedException {
        return command("docker", "ps", "--all", "--quiet", "--filter", "name=^" + CONTAINER_PREFIX + nameSuffix);
    }

    private void assertNothingPublished(int issue, String reason) throws InterruptedException {
        await().atMost(Duration.ofSeconds(5)).until(() -> !gitHub.comments(issue).isEmpty());
        assertThat(gitHub.comments(issue)).singleElement().asString().contains(reason);
        assertThat(pullRequestsFor(issue)).isEmpty();
        assertThat(command("git", "--git-dir", origin().toString(), "branch", "--list", "factory/issue-" + issue + "-*")).isEmpty();
    }

    private static List<Map<String, Object>> pullRequestsFor(int issue) {
        return gitHub.pullRequests().stream()
                .filter(pullRequest -> ((String) pullRequest.get("head")).startsWith("factory/issue-" + issue + "-")).toList();
    }

    private static void awaitLabel(int issue, String label) {
        await().atMost(Duration.ofSeconds(90)).until(() -> gitHub.labels(issue).contains(label));
    }

    private static Path origin() {
        return directory.resolve("me/demo.git");
    }

    private static String command(String... command) throws InterruptedException {
        return COMMANDS.runChecked(List.of(command), Map.of(), Duration.ofMinutes(2));
    }
}
