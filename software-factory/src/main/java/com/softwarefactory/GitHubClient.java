package com.softwarefactory;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class GitHubClient {

    private final RestClient http;

    public GitHubClient(RestClient.Builder builder, FactoryProperties properties) {
        this.http = builder
                .baseUrl(properties.github().apiUrl().toString())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.github().token())
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .build();
    }

    /** Відкриті issues з міткою, від найстаріших. Pull requests відкинуто: цей API повертає і їх. */
    public List<Issue> openIssues(String repository, String label) {
        List<Issue> issues = http.get()
                .uri("/repos/" + repository + "/issues?state=open&sort=created&direction=asc&per_page=100&labels={label}", label)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return issues.stream().filter(issue -> issue.pullRequest() == null).toList();
    }

    public Issue issue(String repository, int number) {
        return http.get().uri("/repos/" + repository + "/issues/{number}", number).retrieve().body(Issue.class);
    }

    public Issue createIssue(String repository, String title, String body, List<String> labels) {
        return http.post().uri("/repos/" + repository + "/issues")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", title, "body", body, "labels", labels))
                .retrieve().body(Issue.class);
    }

    public void replaceLabels(String repository, int number, Set<String> labels) {
        http.put().uri("/repos/" + repository + "/issues/{number}/labels", number)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("labels", labels))
                .retrieve().toBodilessEntity();
    }

    public void comment(String repository, int number, String body) {
        http.post().uri("/repos/" + repository + "/issues/{number}/comments", number)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("body", body))
                .retrieve().toBodilessEntity();
    }

    public Optional<PullRequest> findOpenPullRequest(String repository, String branch) {
        String owner = repository.substring(0, repository.indexOf('/'));
        List<PullRequest> found = http.get()
                .uri("/repos/" + repository + "/pulls?state=open&head={head}", owner + ":" + branch)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return found.stream().findFirst();
    }

    public PullRequest createPullRequest(String repository, String title, String head, String base, String body) {
        return http.post().uri("/repos/" + repository + "/pulls")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", title, "head", head, "base", base, "body", body))
                .retrieve().body(PullRequest.class);
    }

    public record Issue(int number, String title, String body, User user, List<Label> labels,
                        @JsonProperty("pull_request") Object pullRequest) {

        public Set<String> labelNames() {
            Set<String> names = new LinkedHashSet<>();
            labels.forEach(label -> names.add(label.name()));
            return names;
        }
    }

    public record User(String login) {
    }

    public record Label(String name) {
    }

    public record PullRequest(int number, @JsonProperty("html_url") String htmlUrl) {
    }
}
