package com.softwarefactory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class FactoryApplication {

    public static void main(String[] args) throws IOException, InterruptedException {
        switchWindowsConsoleToUtf8();
        Files.createDirectories(Path.of("data")); // SQLite не створює батьківську теку
        SpringApplication.run(FactoryApplication.class, args);
    }

    /**
     * Логи пишуться в UTF-8, а консоль Windows типово має іншу кодову сторінку. Дочірній процес ділить консоль
     * із фабрикою, тож chcp діє й для неї, хоч би з якої оболонки її запустили.
     */
    private static void switchWindowsConsoleToUtf8() throws IOException, InterruptedException {
        if (System.getProperty("os.name").startsWith("Windows")) {
            new ProcessBuilder("cmd.exe", "/c", "chcp 65001 >nul").inheritIO().start().waitFor();
        }
    }

    @Bean
    Clock clock() {
        return Clock.systemDefaultZone();
    }
}
