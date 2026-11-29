package pro.minehouse.menu.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class UiSuggestTest {
	private static final List<String> NAMES = List.of("Kirill_2010", "kirka", "Steve", "Alex_Kir", "P5ina", "Kir");

	@Test
	void prefixFirstThenInside() {
		assertEquals(List.of("Kirill_2010", "kirka", "Alex_Kir"), UiSuggest.match(NAMES, "kir", 6));
		assertEquals(List.of("Kirill_2010", "kirka"), UiSuggest.match(NAMES, "KIR", 2));
	}

	@Test
	void nothingForEmptyOrExactOnly() {
		assertEquals(List.of(), UiSuggest.match(NAMES, "", 6));
		assertEquals(List.of(), UiSuggest.match(NAMES, "steve", 6));
		assertEquals(List.of(), UiSuggest.match(NAMES, "zzz", 6));
	}
}
