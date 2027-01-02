package lk.saralanka.desktop.ui;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChoiceFieldTest {

    private final List<ChoiceField.Choice> items = List.of(new ChoiceField.Choice("", "-- සියලුම --"), new ChoiceField.Choice("KZC", "KZC - කොච්චි"),
        new ChoiceField.Choice("RAA", "RAA - රතු ලූනු"), new ChoiceField.Choice("ZAR", "ZAR - RAA"));

    private String found(String typed) {
        return ChoiceField.matches(items, typed).stream().map(ChoiceField.Choice::toString).collect(Collectors.joining(", "));
    }

    @Test
    void findsCodesAndNamesWithTheCodeThatStartsFirst() {
        assertEquals("RAA - රතු ලූනු, ZAR - RAA", found("raa"));
        assertEquals("KZC - කොච්චි", found("කොච්"));
        assertEquals("", found("xyz"));
        assertEquals(items.size(), ChoiceField.matches(items, " ").size());
    }
}
