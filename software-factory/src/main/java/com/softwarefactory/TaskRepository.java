package com.softwarefactory;

import com.softwarefactory.Task.State;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

@Repository
public class TaskRepository {

    private static final DateTimeFormatter BRANCH_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final JdbcClient jdbc;
    private final Clock clock;

    public TaskRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Ставить issue в чергу. Повертає false, якщо воно вже чекає або виконується. */
    public boolean enqueue(String repository, GitHubClient.Issue issue) {
        String branch = "factory/issue-%d-%s".formatted(issue.number(), LocalDateTime.now(clock).format(BRANCH_TIME));
        return jdbc.sql("""
                        INSERT INTO task (repository, issue_number, title, body, labels, branch, state, updated_at)
                        VALUES (:repository, :number, :title, :body, :labels, :branch, 'QUEUED', :now)
                        ON CONFLICT (repository, issue_number) DO UPDATE SET
                            title = excluded.title, body = excluded.body, labels = excluded.labels,
                            branch = excluded.branch, state = 'QUEUED', not_before = 0,
                            pr_url = NULL, error = NULL, updated_at = excluded.updated_at
                        WHERE task.state IN ('DONE', 'FAILED')
                        """)
                .param("repository", repository)
                .param("number", issue.number())
                .param("title", issue.title())
                .param("body", issue.body() == null ? "" : issue.body())
                .param("labels", String.join("\n", issue.labelNames()))
                .param("branch", branch)
                .param("now", clock.millis())
                .update() > 0;
    }

    /** Атомарно забирає найстаріше готове завдання. */
    public Optional<Task> claimNext() {
        return jdbc.sql("""
                        UPDATE task SET state = 'RUNNING', updated_at = :now
                        WHERE id = (SELECT id FROM task WHERE state = 'QUEUED' AND not_before <= :now ORDER BY id LIMIT 1)
                        RETURNING *
                        """)
                .param("now", clock.millis())
                .query(TaskRepository::map).optional();
    }

    public void done(long id, String prUrl) {
        finish(id, State.DONE, prUrl, null);
    }

    public void failed(long id, String error) {
        finish(id, State.FAILED, null, error);
    }

    public void postpone(long id, Duration pause) {
        jdbc.sql("UPDATE task SET state = 'QUEUED', not_before = :until, updated_at = :now WHERE id = :id")
                .param("until", clock.millis() + pause.toMillis())
                .param("now", clock.millis())
                .param("id", id)
                .update();
    }

    /** Після перезапуску повертає в чергу завдання, які обірвалися разом із процесом. */
    public int requeueInterrupted() {
        return jdbc.sql("UPDATE task SET state = 'QUEUED', updated_at = :now WHERE state = 'RUNNING'")
                .param("now", clock.millis())
                .update();
    }

    public List<Task> failedBefore(Duration age) {
        return jdbc.sql("SELECT * FROM task WHERE state = 'FAILED' AND updated_at < :before")
                .param("before", clock.millis() - age.toMillis())
                .query(TaskRepository::map).list();
    }

    private void finish(long id, State state, String prUrl, String error) {
        jdbc.sql("UPDATE task SET state = :state, pr_url = :prUrl, error = :error, updated_at = :now WHERE id = :id")
                .param("state", state.name())
                .param("prUrl", prUrl)
                .param("error", error)
                .param("now", clock.millis())
                .param("id", id)
                .update();
    }

    private static Task map(ResultSet rs, int row) throws SQLException {
        return new Task(rs.getLong("id"), rs.getString("repository"), rs.getInt("issue_number"),
                rs.getString("title"), rs.getString("body"), rs.getString("labels").lines().toList(),
                rs.getString("branch"), State.valueOf(rs.getString("state")));
    }
}
