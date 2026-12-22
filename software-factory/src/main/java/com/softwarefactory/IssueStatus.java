package com.softwarefactory;

import org.springframework.stereotype.Component;

import java.util.Set;

/** Показує стан завдання на issue. Мітка {@link #TRIGGER} запускає завдання, решту ставить фабрика. */
@Component
public class IssueStatus {

    public static final String TRIGGER = "factory";
    private static final String PREFIX = "factory:";

    private final GitHubClient gitHub;

    public IssueStatus(GitHubClient gitHub) {
        this.gitHub = gitHub;
    }

    public void set(String repository, int issueNumber, String status) {
        Set<String> labels = gitHub.issue(repository, issueNumber).labelNames();
        labels.removeIf(label -> label.equals(TRIGGER) || label.startsWith(PREFIX));
        labels.add(PREFIX + status);
        gitHub.replaceLabels(repository, issueNumber, labels);
    }
}
