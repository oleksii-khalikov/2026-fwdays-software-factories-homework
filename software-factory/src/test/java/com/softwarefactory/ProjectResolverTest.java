package com.softwarefactory;

import com.softwarefactory.FactoryProperties.Project;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProjectResolverTest {

    private static final Project SHOP = new Project("me/shop", "image", "verify");
    private static final Project SHOP_UI = new Project("me/shop-ui", "image", "verify");

    @Test
    void labelWinsOverMention() {
        assertThat(resolver(Map.of("shop", SHOP, "ui", SHOP_UI)).resolve(task("me/shop", "project:ui"))).isEqualTo(SHOP_UI);
    }

    @Test
    void mentionMatchesWholeRepositoryName() {
        ProjectResolver resolver = resolver(Map.of("shop", SHOP, "ui", SHOP_UI));

        assertThat(resolver.resolve(task("https://github.com/Me/Shop-UI/issues"))).isEqualTo(SHOP_UI);
        assertThat(resolver.resolve(task("Виправ me/shop."))).isEqualTo(SHOP);
    }

    @Test
    void singleProjectIsDefault() {
        assertThat(resolver(Map.of("shop", SHOP)).resolve(task("Виправ помилку"))).isEqualTo(SHOP);
    }

    @Test
    void refusesToGuess() {
        ProjectResolver resolver = resolver(Map.of("shop", SHOP, "ui", SHOP_UI));

        assertThatThrownBy(() -> resolver.resolve(task("Виправ помилку"))).isInstanceOf(TaskFailedException.class);
        assertThatThrownBy(() -> resolver.resolve(task("me/shop і me/shop-ui"))).isInstanceOf(TaskFailedException.class);
        assertThatThrownBy(() -> resolver.resolve(task("me/shop", "project:unknown"))).isInstanceOf(TaskFailedException.class);
    }

    private static ProjectResolver resolver(Map<String, Project> projects) {
        FactoryProperties properties = mock(FactoryProperties.class);
        when(properties.projects()).thenReturn(projects);
        return new ProjectResolver(properties);
    }

    private static Task task(String body, String... labels) {
        return new Task(1, "me/factory", 1, "Завдання", body, List.of(labels), "branch", Task.State.QUEUED);
    }
}
