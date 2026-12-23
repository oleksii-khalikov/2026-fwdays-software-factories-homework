package com.softwarefactory.tui;

import org.jline.utils.WCWidth;

import java.util.ArrayList;
import java.util.List;

/** Розкладає текст на клітинки екрана: один {@code char} завжди займає одну клітинку. */
final class Text {

    /** Рядок екрана: межі в початковому тексті, {@code end} не включно. */
    record Row(int start, int end) {
    }

    private Text() {
    }

    /**
     * Замінює символи, які зсунули б решту рядка (emoji, ієрогліфи) або керували б терміналом (ESC).
     * Довжина не змінюється, тому позиції курсора збігаються з початковим текстом.
     */
    static String printable(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            if (c == '\t') {
                result.append(' ');
            } else {
                result.append(Character.isSurrogate(c) || WCWidth.wcwidth(c) != 1 ? '□' : c);
            }
        }
        return result.toString();
    }

    /** Переносить за словами, а довші за рядок слова розриває. Рядки покривають увесь текст, крім {@code \n}. */
    static List<Row> wrap(String text, int width) {
        int limit = Math.max(1, width);
        List<Row> rows = new ArrayList<>();
        int start = 0;
        while (true) {
            int newLine = text.indexOf('\n', start);
            int end = newLine < 0 ? text.length() : newLine;
            while (end - start > limit) {
                int space = text.lastIndexOf(' ', start + limit - 1);
                int next = space >= start ? space + 1 : start + limit;
                rows.add(new Row(start, next));
                start = next;
            }
            rows.add(new Row(start, end));
            if (newLine < 0) {
                return rows;
            }
            start = newLine + 1;
        }
    }
}
