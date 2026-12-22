package com.softwarefactory;

import java.util.List;

public record Task(long id, String repository, int issueNumber, String title, String body,
                   List<String> labels, String branch, State state) {

    public enum State {QUEUED, RUNNING, DONE, FAILED}
}
