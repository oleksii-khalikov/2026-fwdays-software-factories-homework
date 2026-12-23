package com.softwarefactory.tui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextTest {

    @Test
    void wrapsByWordsAndBreaksLongOnes() {
        assertThat(rows("один два три", 8)).containsExactly("один ", "два три");
        assertThat(rows("абвгґдеє", 3)).containsExactly("абв", "гґд", "еє");
        assertThat(rows("a\n\nb", 5)).containsExactly("a", "", "b");
        assertThat(rows("", 5)).containsExactly("");
    }

    @Test
    void unsafeCharactersKeepLength() {
        assertThat(Text.printable("ї\t\033[2J🚀")).isEqualTo("ї □[2J□□");
    }

    private static List<String> rows(String text, int width) {
        return Text.wrap(text, width).stream().map(row -> text.substring(row.start(), row.end())).toList();
    }
}
