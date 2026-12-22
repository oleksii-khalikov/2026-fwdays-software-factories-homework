package com.softwarefactory;

import com.softwarefactory.FactoryProperties.Project;

import java.nio.file.Path;

/** Ізольоване середовище агента. Реалізацію можна замінити, наприклад на Docker Sandboxes. */
public interface TaskRunner {

    /**
     * Запускає агента.
     *
     * @param input  тека з {@code input.bundle} і {@code prompt.md}
     * @param output тека, куди потраплять результати
     */
    Outcome run(long taskId, Project project, Path input, Path output) throws InterruptedException;

    /**
     * Перевіряє коміти в новому середовищі, до якого агент не мав доступу.
     *
     * @param input тека з {@code input.bundle}
     * @throws TaskFailedException перевірка не пройшла
     */
    void verify(long taskId, Project project, Path input) throws InterruptedException;

    void cleanUp(long taskId) throws InterruptedException;

    sealed interface Outcome {
        /** Коміти агента лежать у {@code bundle}, їх ще не перевірено. */
        record Success(Path bundle, String summary) implements Outcome {
        }

        record Failure(String reason) implements Outcome {
        }

        record UsageLimit(String message) implements Outcome {
        }
    }
}
