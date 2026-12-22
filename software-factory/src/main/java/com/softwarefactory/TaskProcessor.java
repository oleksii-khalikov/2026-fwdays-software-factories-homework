package com.softwarefactory;

import com.softwarefactory.FactoryProperties.Project;
import com.softwarefactory.GitHubClient.PullRequest;
import com.softwarefactory.TaskRunner.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/** Веде одне завдання від клонування до pull request і прибирання. */
@Component
public class TaskProcessor {

    private static final Logger log = LoggerFactory.getLogger(TaskProcessor.class);
    private static final int MAX_SUMMARY = 10_000;

    private final FactoryProperties properties;
    private final ProjectResolver projects;
    private final GitWorkspace git;
    private final TaskRunner runner;
    private final GitHubClient gitHub;
    private final IssueStatus status;
    private final TaskRepository tasks;

    public TaskProcessor(FactoryProperties properties, ProjectResolver projects, GitWorkspace git, TaskRunner runner,
                         GitHubClient gitHub, IssueStatus status, TaskRepository tasks) {
        this.properties = properties;
        this.projects = projects;
        this.git = git;
        this.runner = runner;
        this.gitHub = gitHub;
        this.status = status;
        this.tasks = tasks;
    }

    /** @throws InterruptedException фабрика зупиняється, завдання повернеться в чергу після запуску */
    public void process(Task task) throws InterruptedException {
        log.info("Завдання {} (issue #{}) почато", task.id(), task.issueNumber());
        try {
            report(task, "running", null);
            Project project = projects.resolve(task);
            // PR уже може існувати, якщо фабрика впала одразу після його створення.
            Optional<PullRequest> existing = gitHub.findOpenPullRequest(project.repository(), task.branch());
            if (existing.isPresent()) {
                complete(task, existing.get());
                return;
            }
            execute(task, project);
        } catch (RuntimeException e) {
            log.error("Завдання {} не виконано", task.id(), e);
            fail(task, e instanceof TaskFailedException ? e.getMessage() : e.toString());
        }
    }

    public void cleanUp(Task task) throws InterruptedException {
        runner.cleanUp(task.id());
        deleteDirectory(directory(task));
    }

    private void execute(Task task, Project project) throws InterruptedException {
        cleanUp(task); // залишки попередньої спроби
        Path directory = directory(task);
        Path input = createDirectory(directory.resolve("input"));
        Path output = createDirectory(directory.resolve("output"));

        GitWorkspace.Source source = git.prepare(project.repository(), directory, input.resolve("input.bundle"));
        write(input.resolve("prompt.md"), prompt(task, project));

        switch (runner.run(task.id(), project, input, output)) {
            case Outcome.Success success -> {
                String commit = git.accept(source, success.bundle(), task.branch());
                Path verifyInput = createDirectory(directory.resolve("verify"));
                git.export(source, task.branch(), verifyInput.resolve("input.bundle"));
                runner.verify(task.id(), project, verifyInput);
                git.push(source, commit, task.branch());
                PullRequest pullRequest = gitHub.createPullRequest(project.repository(), task.title(), task.branch(),
                        source.branch(), pullRequestBody(task, project, commit, success.summary()));
                complete(task, pullRequest);
            }
            case Outcome.Failure failure -> fail(task, failure.reason());
            case Outcome.UsageLimit limit -> {
                tasks.postpone(task.id(), properties.usageLimitPause());
                log.warn("Завдання {} відкладено на {}: {}", task.id(), properties.usageLimitPause(), limit.message());
                report(task, "queued", null);
            }
        }
    }

    private void complete(Task task, PullRequest pullRequest) throws InterruptedException {
        tasks.done(task.id(), pullRequest.htmlUrl());
        log.info("Завдання {} готове: {}", task.id(), pullRequest.htmlUrl());
        report(task, "done", "Готово, pull request чекає на перегляд: " + pullRequest.htmlUrl());
        try {
            cleanUp(task);
        } catch (RuntimeException e) {
            log.warn("PR створено, але контейнер або теку завдання {} не вдалося прибрати", task.id(), e);
        }
    }

    private void fail(Task task, String reason) {
        String safe = properties.redact(reason);
        tasks.failed(task.id(), safe);
        report(task, "failed", """
                Завдання не виконано.

                ```
                %s
                ```

                Щоб повторити, знову додайте мітку `%s`.""".formatted(safe.replace("```", "'''"), IssueStatus.TRIGGER));
    }

    /** Стан в issue лише інформаційний: збій GitHub тут не має змінювати результат завдання. */
    private void report(Task task, String label, String comment) {
        try {
            status.set(task.repository(), task.issueNumber(), label);
            if (comment != null) {
                gitHub.comment(task.repository(), task.issueNumber(), comment);
            }
        } catch (RuntimeException e) {
            log.warn("Не вдалося оновити issue #{}", task.issueNumber(), e);
        }
    }

    private static String prompt(Task task, Project project) {
        return """
                Виконай завдання в цьому репозиторії. Ти працюєш автономно: уточнити щось ні в кого.

                Правила:
                - Роби лише те, що описано в завданні, і дотримуйся стилю проєкту.
                - Додай або онови тести, якщо змінюєш поведінку.
                - Перед завершенням запусти `%s` і виправ помилки.
                - Зроби commit зі зрозумілим повідомленням. Push і pull request зробить фабрика.
                - Наприкінці коротко опиши, що змінено і що варто перевірити. Цей текст стане описом pull request.

                # %s

                %s
                """.formatted(project.verifyCommand(), task.title(), task.body());
    }

    private String pullRequestBody(Task task, Project project, String commit, String summary) {
        String safe = properties.redact(summary);
        return """
                %s

                ---
                Завдання: %s#%d
                Перевірка в окремому контейнері: `%s` пройшла для %s.
                """.formatted(safe.substring(0, Math.min(safe.length(), MAX_SUMMARY)),
                task.repository(), task.issueNumber(), project.verifyCommand(), commit);
    }

    private Path directory(Task task) {
        return properties.workDir().toAbsolutePath().normalize().resolve("task-" + task.id());
    }

    private static Path createDirectory(Path directory) {
        try {
            return Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String text) {
        try {
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteDirectory(Path directory) {
        if (!Files.exists(directory)) {
            return;
        }
        try {
            // Git позначає об'єкти read-only, а Windows такі файли не видаляє.
            try (Stream<Path> files = Files.walk(directory)) {
                files.filter(Files::isRegularFile).forEach(file -> file.toFile().setWritable(true));
            }
            FileSystemUtils.deleteRecursively(directory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
