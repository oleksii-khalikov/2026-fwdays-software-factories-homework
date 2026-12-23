package com.softwarefactory.tui;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Останні записи логу для екрана. {@link BeanFactoryPostProcessor} створюється раніше за решту бінів,
 * тож сюди потрапляють і записи про запуск фабрики.
 */
@Component
@Profile("tui")
class LogBuffer extends AppenderBase<ILoggingEvent> implements BeanFactoryPostProcessor, DisposableBean {

    record Entry(Instant time, Level level, String text) {
    }

    private static final int CAPACITY = 2_000;

    private final Deque<Entry> entries = new ArrayDeque<>();
    private long version;

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        setContext(root().getLoggerContext());
        start();
        root().addAppender(this);
    }

    @Override
    public void destroy() {
        root().detachAppender(this);
        stop();
    }

    synchronized List<Entry> entries() {
        return List.copyOf(entries);
    }

    /** Зростає з кожним записом. */
    synchronized long version() {
        return version;
    }

    @Override
    protected synchronized void append(ILoggingEvent event) {
        String text = event.getFormattedMessage();
        IThrowableProxy error = event.getThrowableProxy();
        if (error != null) {
            text += "\n" + (error.getMessage() == null ? error.getClassName() : error.getMessage());
        }
        if (entries.size() == CAPACITY) {
            entries.removeFirst();
        }
        entries.addLast(new Entry(event.getInstant(), event.getLevel(), text.replace("\r", "").stripTrailing()));
        version++;
    }

    static Logger root() {
        return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }
}
