package com.softwarefactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Переносить issues з міткою {@code factory} у чергу. */
@Component
public class IntakePoller {

    private static final Logger log = LoggerFactory.getLogger(IntakePoller.class);

    private final FactoryProperties.Intake intake;
    private final GitHubClient gitHub;
    private final IssueStatus status;
    private final TaskRepository tasks;

    public IntakePoller(FactoryProperties properties, GitHubClient gitHub, IssueStatus status, TaskRepository tasks) {
        this.intake = properties.intake();
        this.gitHub = gitHub;
        this.status = status;
        this.tasks = tasks;
    }

    @Scheduled(fixedDelayString = "${factory.poll-interval}")
    public void poll() {
        for (GitHubClient.Issue issue : gitHub.openIssues(intake.repository(), IssueStatus.TRIGGER)) {
            if (intake.allowedAuthors().stream().noneMatch(issue.user().login()::equalsIgnoreCase)) {
                log.warn("Issue #{} пропущено: автор {} не в allowed-authors", issue.number(), issue.user().login());
                continue;
            }
            // Мітку знімаємо до запису в чергу: якщо GitHub недоступний, завдання не запуститься двічі.
            status.set(intake.repository(), issue.number(), "queued");
            if (tasks.enqueue(intake.repository(), issue)) {
                log.info("Issue #{} додано в чергу: {}", issue.number(), issue.title());
            }
        }
    }
}
