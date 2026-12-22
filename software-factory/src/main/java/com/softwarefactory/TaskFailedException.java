package com.softwarefactory;

/** Завдання не можна завершити. Текст побачить автор issue. */
public class TaskFailedException extends RuntimeException {

    public TaskFailedException(String message) {
        super(message);
    }
}
