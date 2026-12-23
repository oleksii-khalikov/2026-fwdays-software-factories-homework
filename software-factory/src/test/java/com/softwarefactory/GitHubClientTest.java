package com.softwarefactory;

import com.softwarefactory.FactoryProperties.GitHub;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GitHubClientTest {

    @Test
    void createdIssueIsVisibleToIntake() throws Exception {
        FakeGitHub gitHub = new FakeGitHub();
        try {
            FactoryProperties properties = mock(FactoryProperties.class);
            when(properties.github()).thenReturn(new GitHub(gitHub.url(), "unused", "token"));
            GitHubClient client = new GitHubClient(RestClient.builder(), properties);

            GitHubClient.Issue created = client.createIssue("me/factory", "Назва", "Опис\nдругий рядок",
                    List.of(IssueStatus.TRIGGER, "project:java-dummy"));

            assertThat(gitHub.issue(created.number())).containsEntry("title", "Назва").containsEntry("body", "Опис\nдругий рядок");
            assertThat(client.openIssues("me/factory", IssueStatus.TRIGGER)).singleElement()
                    .satisfies(issue -> assertThat(issue.labelNames()).containsExactly("factory", "project:java-dummy"));
        } finally {
            gitHub.stop();
        }
    }
}
