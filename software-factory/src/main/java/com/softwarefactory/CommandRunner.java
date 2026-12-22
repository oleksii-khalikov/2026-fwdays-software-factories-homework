package com.softwarefactory;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Запускає git і docker. Аргументи передаються списком, без shell. */
@Component
public class CommandRunner {

    public static final int TIMED_OUT = -1;

    public Result run(List<String> command, Map<String, String> environment, Duration timeout) throws InterruptedException {
        try {
            // Файли замість pipe: інакше процес із великим виводом заблокується.
            Path out = Files.createTempFile("factory-", ".out");
            Path err = Files.createTempFile("factory-", ".err");
            try {
                ProcessBuilder builder = new ProcessBuilder(command)
                        .redirectOutput(out.toFile())
                        .redirectError(err.toFile());
                builder.environment().putAll(environment);
                Process process = builder.start();
                process.getOutputStream().close();
                boolean finished;
                try {
                    finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
                } finally {
                    if (process.isAlive()) {
                        process.destroyForcibly().onExit().join();
                    }
                }
                return new Result(finished ? process.exitValue() : TIMED_OUT, read(out), read(err));
            } finally {
                Files.deleteIfExists(out);
                Files.deleteIfExists(err);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Те саме, але ненульовий код завершення є помилкою. */
    public String runChecked(List<String> command, Map<String, String> environment, Duration timeout) throws InterruptedException {
        Result result = run(command, environment, timeout);
        if (result.exitCode() != 0) {
            throw new TaskFailedException("Команда %s %s завершилася з кодом %d: %s"
                    .formatted(command.get(0), command.get(1), result.exitCode(), result.stderr().strip()));
        }
        return result.stdout().strip();
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    public record Result(int exitCode, String stdout, String stderr) {
    }
}
