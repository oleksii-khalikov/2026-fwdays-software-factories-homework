package com.softwarefactory;

import com.softwarefactory.FactoryProperties.Project;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Одноразовий контейнер на завдання. Файли передаються через {@code docker cp}, без монтування тек хоста,
 * тому на Windows і Linux усе працює однаково. Токена GitHub у контейнері немає.
 */
@Component
public class DockerTaskRunner implements TaskRunner {

    // Коди завершення docker/entrypoint.sh
    private static final int OK = 0;
    private static final int AGENT_FAILED = 10;
    private static final int NO_CHANGES = 11;

    private static final Duration DOCKER_TIMEOUT = Duration.ofMinutes(5);
    private static final int LOG_TAIL = 3000;
    /** Тексти з https://code.claude.com/docs/en/errors, окремого поля для ліміту підписки там не описано. */
    private static final Pattern USAGE_LIMIT = Pattern.compile("hit your .{0,30}limit|usage limit reached", Pattern.CASE_INSENSITIVE);

    private final CommandRunner commands;
    private final FactoryProperties.Agent agent;
    private final JsonMapper json;

    public DockerTaskRunner(CommandRunner commands, FactoryProperties properties, JsonMapper json) {
        this.commands = commands;
        this.agent = properties.agent();
        this.json = json;
    }

    @Override
    public Outcome run(long taskId, Project project, Path input, Path output) throws InterruptedException {
        String container = container(taskId);
        // Токен береться із середовища процесу, щоб не світитися в аргументах.
        CommandRunner.Result result = execute(container, project, input, "work",
                List.of("--env", "CLAUDE_CODE_OAUTH_TOKEN"), Map.of("CLAUDE_CODE_OAUTH_TOKEN", agent.claudeToken()));
        if (result.exitCode() == CommandRunner.TIMED_OUT) {
            return new Outcome.Failure("Агент не вклався в ліміт часу " + agent.timeout());
        }

        docker("cp", container + ":/out/.", output.toString());
        String answer = readAnswer(output.resolve("agent.json"));
        return switch (result.exitCode()) {
            case OK -> new Outcome.Success(regularFile(output.resolve("result.bundle")), answer);
            case AGENT_FAILED -> USAGE_LIMIT.matcher(answer).find()
                    ? new Outcome.UsageLimit(answer)
                    : new Outcome.Failure("Агент завершився з помилкою: " + answer + "\n" + tail(read(output.resolve("agent.err"))));
            case NO_CHANGES -> new Outcome.Failure("Агент не зробив змін. Його відповідь:\n" + answer);
            default -> new Outcome.Failure("Контейнер завершився з кодом " + result.exitCode() + ":\n" + tail(result.stderr()));
        };
    }

    @Override
    public void verify(long taskId, Project project, Path input) throws InterruptedException {
        CommandRunner.Result result = execute(verifier(taskId), project, input, "verify", List.of(), Map.of());
        if (result.exitCode() == CommandRunner.TIMED_OUT) {
            throw new TaskFailedException("Перевірка не вклалася в ліміт часу " + agent.timeout());
        }
        if (result.exitCode() != OK) {
            throw new TaskFailedException("Незалежна перевірка `%s` не пройшла, код %d:\n%s".formatted(
                    project.verifyCommand(), result.exitCode(), tail(result.stdout() + result.stderr())));
        }
    }

    @Override
    public void cleanUp(long taskId) throws InterruptedException {
        docker("rm", "--force", "--volumes", container(taskId), verifier(taskId));
    }

    private CommandRunner.Result execute(String container, Project project, Path input, String mode,
                                         List<String> options, Map<String, String> environment) throws InterruptedException {
        List<String> create = new ArrayList<>(List.of("docker", "create", "--name", container, "--init",
                "--memory", agent.memory(), "--cpus", agent.cpus(), "--pids-limit", "4096",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--env", "VERIFY_COMMAND=" + project.verifyCommand()));
        create.addAll(options);
        create.addAll(agent.dockerArgs());
        create.add(project.image());
        create.add(mode);
        commands.runChecked(create, environment, DOCKER_TIMEOUT);
        docker("cp", input + "/.", container + ":/task");
        try {
            CommandRunner.Result result = commands.run(
                    List.of("docker", "start", "--attach", container), Map.of(), agent.timeout());
            if (result.exitCode() == CommandRunner.TIMED_OUT) {
                kill(container);
            }
            return result;
        } catch (InterruptedException e) {
            kill(container);
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    private void kill(String container) {
        try {
            commands.run(List.of("docker", "kill", container), Map.of(), DOCKER_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void docker(String... arguments) throws InterruptedException {
        List<String> command = new ArrayList<>(List.of("docker"));
        command.addAll(List.of(arguments));
        commands.runChecked(command, Map.of(), DOCKER_TIMEOUT);
    }

    private String readAnswer(Path file) {
        String text = read(file);
        try {
            return json.readTree(text).path("result").asString("");
        } catch (JacksonException e) {
            return tail(text);
        }
    }

    /** Вміст /out контролює агент, тож символьні посилання на файли хоста не читаємо. */
    private static Path regularFile(Path file) {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new TaskFailedException("Контейнер не повернув файл " + file.getFileName());
        }
        return file;
    }

    private static String tail(String text) {
        return text.substring(Math.max(0, text.length() - LOG_TAIL)).strip();
    }

    private static String read(Path file) {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return "";
        }
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String container(long taskId) {
        return "software-factory-task-" + taskId;
    }

    private static String verifier(long taskId) {
        return container(taskId) + "-verify";
    }
}
