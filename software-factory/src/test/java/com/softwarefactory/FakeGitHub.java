package com.softwarefactory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Мінімальний GitHub API у пам'яті: issues, мітки, коментарі, pull requests. */
class FakeGitHub {

    private final JsonMapper json = new JsonMapper();
    private final Map<Integer, Map<String, Object>> issues = new TreeMap<>();
    private final Map<Integer, List<String>> comments = new TreeMap<>();
    private final List<Map<String, Object>> pullRequests = new ArrayList<>();
    private final HttpServer server;

    FakeGitHub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    URI url() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    void stop() {
        server.stop(0);
    }

    synchronized int createIssue(String author, String body) {
        return addIssue(author, "Завдання " + (issues.size() + 1), body, List.of("factory", "bug"));
    }

    private int addIssue(String author, String title, String body, List<String> labels) {
        int number = issues.size() + 1;
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("number", number);
        issue.put("title", title);
        issue.put("body", body);
        issue.put("user", Map.of("login", author));
        issue.put("labels", labels.stream().map(label -> Map.of("name", label)).toList());
        issues.put(number, issue);
        return number;
    }

    synchronized Map<String, Object> issue(int number) {
        return Map.copyOf(issues.get(number));
    }

    synchronized List<String> labels(int number) {
        return json.valueToTree(issues.get(number)).path("labels").findValuesAsString("name");
    }

    synchronized List<String> comments(int number) {
        return List.copyOf(comments.getOrDefault(number, List.of()));
    }

    synchronized List<Map<String, Object>> pullRequests() {
        return List.copyOf(pullRequests);
    }

    private synchronized void handle(HttpExchange exchange) throws IOException {
        String[] path = exchange.getRequestURI().getPath().split("/"); // /repos/{owner}/{repo}/{kind}/{number}/{action}
        boolean read = exchange.getRequestMethod().equals("GET");
        JsonNode body = read ? null : json.readTree(exchange.getRequestBody().readAllBytes());
        Object response;
        if (path[4].equals("pulls") && read) {
            String head = exchange.getRequestURI().getQuery().replaceAll(".*head=[^:]+:", "");
            response = pullRequests.stream().filter(pullRequest -> pullRequest.get("head").equals(head)).toList();
        } else if (path[4].equals("pulls")) {
            Map<String, Object> pullRequest = new LinkedHashMap<>();
            body.properties().forEach(field -> pullRequest.put(field.getKey(), field.getValue().asString()));
            pullRequest.put("number", pullRequests.size() + 100);
            pullRequest.put("html_url", "https://github.example/pull/" + pullRequest.get("number"));
            pullRequests.add(pullRequest);
            response = pullRequest;
        } else if (path.length == 5 && !read) {
            List<String> labels = new ArrayList<>();
            body.path("labels").forEach(label -> labels.add(label.asString()));
            response = issues.get(addIssue("me", body.path("title").asString(), body.path("body").asString(), labels));
        } else if (path.length == 5) {
            response = issues.entrySet().stream().filter(issue -> labels(issue.getKey()).contains("factory"))
                    .map(Map.Entry::getValue).toList();
        } else if (path.length == 6) {
            response = issues.get(Integer.parseInt(path[5]));
        } else if (path[6].equals("labels")) {
            List<Map<String, String>> labels = new ArrayList<>();
            body.path("labels").forEach(label -> labels.add(Map.of("name", label.asString())));
            issues.get(Integer.parseInt(path[5])).put("labels", labels);
            response = labels;
        } else {
            comments.computeIfAbsent(Integer.parseInt(path[5]), number -> new ArrayList<>()).add(body.path("body").asString());
            response = Map.of();
        }
        byte[] bytes = json.writeValueAsBytes(response);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
