package com.softwarefactory;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Git на боці фабрики. Клон bare, тож файли проєкту на хост не потрапляють, а хуки й конфіг,
 * які міг змінити агент, тут не діють: з контейнера приймаються лише коміти в bundle.
 */
@Component
public class GitWorkspace {

    /** Посилання, під яким entrypoint.sh кладе результат у bundle. */
    private static final String RESULT_REF = "refs/heads/factory-result";
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    private final CommandRunner commands;
    private final FactoryProperties properties;

    public GitWorkspace(CommandRunner commands, FactoryProperties properties) {
        this.commands = commands;
        this.properties = properties;
    }

    /** Клонує репозиторій і пакує його в bundle для контейнера. */
    public Source prepare(String repository, Path directory, Path bundle) throws InterruptedException {
        Path clone = directory.resolve("repo.git");
        git("clone", "--bare", "--quiet", properties.github().gitUrl() + "/" + repository + ".git", clone.toString());
        String branch = in(clone, "symbolic-ref", "--short", "HEAD");
        String commit = in(clone, "rev-parse", "HEAD");
        in(clone, "bundle", "create", "--quiet", bundle.toString(), "refs/heads/" + branch);
        return new Source(clone, branch, commit);
    }

    /** Приймає коміти агента в чистий клон, перевіряє їх і повертає SHA версії-кандидата. */
    public String accept(Source source, Path bundle, String branch) throws InterruptedException {
        Path repository = source.repository();
        in(repository, "-c", "fetch.fsckObjects=true", "fetch", "--quiet", "--no-tags", bundle.toString(),
                "+" + RESULT_REF + ":refs/heads/" + branch);
        if (!in(repository, "merge-base", source.commit(), branch).equals(source.commit())) {
            throw new TaskFailedException("Агент переписав історію базової гілки, push скасовано");
        }
        String changes = in(repository, "log", "--patch", "--text", "--format=%an %ae %B", source.commit() + ".." + branch);
        if (!properties.redact(changes).equals(changes)) {
            throw new TaskFailedException("У комітах агента знайдено токен, push скасовано");
        }
        return in(repository, "rev-parse", branch);
    }

    /** Пакує прийняту гілку для перевірки в окремому контейнері. */
    public void export(Source source, String branch, Path bundle) throws InterruptedException {
        in(source.repository(), "bundle", "create", "--quiet", bundle.toString(), "refs/heads/" + branch);
    }

    /** Відправляє саме той commit, який пройшов перевірку. */
    public void push(Source source, String commit, String branch) throws InterruptedException {
        // Гілка належить лише цьому завданню, тож force безпечний і дозволяє повтор після збою.
        in(source.repository(), "push", "--quiet", "--force", "origin", commit + ":refs/heads/" + branch);
    }

    private String in(Path clone, String... arguments) throws InterruptedException {
        List<String> command = new ArrayList<>(List.of("--git-dir", clone.toString()));
        command.addAll(Arrays.asList(arguments));
        return git(command.toArray(String[]::new));
    }

    private String git(String... arguments) throws InterruptedException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(Arrays.asList(arguments));
        return commands.runChecked(command, environment(), TIMEOUT);
    }

    /** Токен іде через змінні середовища: його не видно в аргументах процесу й у .git/config. */
    private Map<String, String> environment() {
        String credentials = Base64.getEncoder().encodeToString(
                ("x-access-token:" + properties.github().token()).getBytes(StandardCharsets.UTF_8));
        Map<String, String> environment = new HashMap<>();
        environment.put("GIT_TERMINAL_PROMPT", "0");
        environment.put("GIT_CONFIG_COUNT", "1");
        environment.put("GIT_CONFIG_KEY_0", "http." + properties.github().gitUrl() + "/.extraHeader");
        environment.put("GIT_CONFIG_VALUE_0", "Authorization: Basic " + credentials);
        return environment;
    }

    public record Source(Path repository, String branch, String commit) {
    }
}
