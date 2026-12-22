package com.softwarefactory;

import com.softwarefactory.FactoryProperties.Project;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Визначає проєкт: мітка {@code project:<ключ>}, потім згадка {@code owner/repo}, потім єдиний налаштований проєкт. */
@Component
public class ProjectResolver {

    private static final String LABEL_PREFIX = "project:";

    private final Map<String, Project> projects;

    public ProjectResolver(FactoryProperties properties) {
        this.projects = properties.projects();
    }

    public Project resolve(Task task) {
        List<String> keys = task.labels().stream()
                .filter(label -> label.startsWith(LABEL_PREFIX))
                .map(label -> label.substring(LABEL_PREFIX.length()))
                .toList();
        if (keys.size() == 1 && projects.containsKey(keys.getFirst())) {
            return projects.get(keys.getFirst());
        }
        if (!keys.isEmpty()) {
            throw new TaskFailedException("Мітка project: має вказувати на один із проєктів: " + projects.keySet());
        }

        String text = (task.title() + "\n" + task.body()).toLowerCase(Locale.ROOT);
        List<Project> mentioned = projects.values().stream().filter(p -> mentions(text, p.repository())).toList();
        if (mentioned.size() == 1) {
            return mentioned.getFirst();
        }
        if (mentioned.isEmpty() && projects.size() == 1) {
            return projects.values().iterator().next();
        }
        throw new TaskFailedException("Не вдалося визначити проєкт. Додайте мітку project:<ключ>, де ключ один із " + projects.keySet());
    }

    private static boolean mentions(String text, String repository) {
        String name = Pattern.quote(repository.toLowerCase(Locale.ROOT));
        return Pattern.compile("(?<![\\w.-])" + name + "(?![\\w-])").matcher(text).find();
    }
}
