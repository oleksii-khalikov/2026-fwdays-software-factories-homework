package com.softwarefactory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Validated
@ConfigurationProperties("factory")
public record FactoryProperties(
        @NotNull Path workDir,
        @NotNull Duration pollInterval,
        @Min(1) int maxParallel,
        @NotNull Duration failedRetention,
        @NotNull Duration usageLimitPause,
        @Valid @NotNull GitHub github,
        @Valid @NotNull Intake intake,
        @Valid @NotNull Agent agent,
        @Valid @NotEmpty Map<String, Project> projects) {

    public record GitHub(@NotNull URI apiUrl, @NotBlank String gitUrl, @NotBlank String token) {
        @Override
        public String toString() {
            return "GitHub[apiUrl=%s, gitUrl=%s]".formatted(apiUrl, gitUrl);
        }
    }

    public record Intake(@NotBlank String repository, @NotEmpty List<String> allowedAuthors) {
    }

    /**
     * @param containerPrefix початок імен контейнерів, має бути свій у кожної фабрики на одному Docker
     * @param dockerArgs      додаткові аргументи {@code docker create}, наприклад {@code --runtime=sysbox-runc}
     */
    public record Agent(@NotBlank String claudeToken, @NotNull Duration timeout, @NotBlank String memory,
                        @NotBlank String cpus, @NotBlank String containerPrefix,
                        @DefaultValue List<String> dockerArgs) {
        @Override
        public String toString() {
            return "Agent[timeout=%s, memory=%s, cpus=%s]".formatted(timeout, memory, cpus);
        }
    }

    public record Project(@NotBlank String repository, @NotBlank String image, @NotBlank String verifyCommand) {
    }

    /** Прибирає токени з тексту, який потрапить у GitHub, базу або лог. */
    public String redact(String text) {
        return text.replace(github.token(), "***").replace(agent.claudeToken(), "***");
    }
}
