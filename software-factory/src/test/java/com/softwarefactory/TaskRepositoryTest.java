package com.softwarefactory;

import com.softwarefactory.GitHubClient.Issue;
import com.softwarefactory.GitHubClient.Label;
import com.softwarefactory.GitHubClient.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TaskRepositoryTest {

    @TempDir
    Path directory;
    private TaskRepository tasks;

    @BeforeEach
    void createDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:sqlite:" + directory.resolve("test.db"));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
        tasks = new TaskRepository(JdbcClient.create(dataSource), Clock.systemDefaultZone());
    }

    @Test
    void claimsOldestTaskOnce() {
        tasks.enqueue("me/factory", issue(1));
        tasks.enqueue("me/factory", issue(2));

        Task first = tasks.claimNext().orElseThrow();
        assertThat(first.issueNumber()).isEqualTo(1);
        assertThat(first.labels()).containsExactly("factory", "project:shop");
        assertThat(tasks.claimNext().orElseThrow().issueNumber()).isEqualTo(2);
        assertThat(tasks.claimNext()).isEmpty();
    }

    @Test
    void activeTaskIsNotQueuedAgainButFinishedIs() {
        assertThat(tasks.enqueue("me/factory", issue(1))).isTrue();
        assertThat(tasks.enqueue("me/factory", issue(1))).isFalse();
        Task task = tasks.claimNext().orElseThrow();
        assertThat(tasks.enqueue("me/factory", issue(1))).isFalse();

        tasks.failed(task.id(), "помилка");
        assertThat(tasks.enqueue("me/factory", issue(1))).isTrue();
        assertThat(tasks.claimNext().orElseThrow().id()).isEqualTo(task.id());
    }

    @Test
    void postponedTaskWaits() {
        tasks.enqueue("me/factory", issue(1));
        long id = tasks.claimNext().orElseThrow().id();

        tasks.postpone(id, Duration.ofHours(1));
        assertThat(tasks.claimNext()).isEmpty();
        tasks.postpone(id, Duration.ZERO);
        assertThat(tasks.claimNext()).isPresent();
    }

    @Test
    void interruptedTaskKeepsItsBranchAfterRestart() {
        tasks.enqueue("me/factory", issue(1));
        String branch = tasks.claimNext().orElseThrow().branch();

        assertThat(tasks.requeueInterrupted()).isEqualTo(1);
        assertThat(tasks.claimNext().orElseThrow().branch()).isEqualTo(branch);
    }

    private static Issue issue(int number) {
        return new Issue(number, "Завдання", null, new User("me"), List.of(new Label("factory"), new Label("project:shop")), null);
    }
}
