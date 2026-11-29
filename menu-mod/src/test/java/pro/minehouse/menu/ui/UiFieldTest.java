package pro.minehouse.menu.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UiFieldTest {
	@Test
	void typesAtTheCaretAndStopsAtMax() {
		UiField f = new UiField("ab", 4, false);
		assertEquals(2, f.cursor);
		f.left(false);
		f.insert("XYZ");
		assertEquals("aXYb", f.text);
		assertEquals(3, f.cursor);
	}

	@Test
	void digitsOnlyWithAMinusInFront() {
		UiField f = new UiField("", 8, true);
		f.insert("-1a2 3");
		assertEquals("-123", f.text);
		f.insert("-4");
		assertEquals("-1234", f.text);
	}

	@Test
	void lineBreaksAreLeftOut() {
		UiField f = new UiField("", 32, false);
		f.insert("one\ntwo\tthree");
		assertEquals("onetwothree", f.text);
	}

	@Test
	void backspaceAndDeleteByWord() {
		UiField f = new UiField("hello big world", 64, false);
		f.backspace(true);
		assertEquals("hello big ", f.text);
		f.home();
		f.delete(true);
		assertEquals(" big ", f.text);
		f.backspace(false);
		assertEquals(" big ", f.text);
	}

	@Test
	void scrollKeepsTheCaretInTheBox() {
		UiField f = new UiField("0123456789", 64, false);
		f.scrollTo(30, s -> s.length() * 6);
		assertEquals(10, f.cursor);
		assertEquals(6, f.scroll);
		f.home();
		f.scrollTo(30, s -> s.length() * 6);
		assertEquals(0, f.scroll);
	}

	@Test
	void clickPutsTheCaretInTheNearestGap() {
		UiField f = new UiField("abcdef", 64, false);
		f.clickAt(13, s -> s.length() * 6);
		assertEquals(2, f.cursor);
		f.clickAt(500, s -> s.length() * 6);
		assertEquals(6, f.cursor);
	}

	@Test
	void severalLinesKeepBreaksAndWrapAtSpaces() {
		UiField f = new UiField("", 100, false, true);
		f.insert("aaa bbb ccc\r\ndd");
		assertEquals("aaa bbb ccc\ndd", f.text);
		var lines = f.wrap(42, s -> s.length() * 6);
		assertEquals(3, lines.size());
		assertEquals("aaa bbb", f.text.substring(lines.get(0)[0], lines.get(0)[1]));
		assertEquals("ccc", f.text.substring(lines.get(1)[0], lines.get(1)[1]));
		assertEquals("dd", f.text.substring(lines.get(2)[0], lines.get(2)[1]));
		assertEquals(2, UiField.lineOf(lines, f.cursor));
		f.vertical(-1, lines, s -> s.length() * 6);
		assertEquals(10, f.cursor);
		f.vertical(-1, lines, s -> s.length() * 6);
		assertEquals(2, f.cursor);
	}

	@Test
	void aLongWordBreaksAnywhere() {
		UiField f = new UiField("abcdefghij", 100, false, true);
		var lines = f.wrap(24, s -> s.length() * 6);
		assertEquals(3, lines.size());
		assertEquals(4, lines.get(0)[1]);
	}

	@Test
	void oneLineFieldsDropLineBreaks() {
		UiField f = new UiField("", 100, false, false);
		f.insert("a\nb");
		assertEquals("ab", f.text);
	}

	@Test
	void selectAllThenTypingReplacesEverything() {
		UiField f = new UiField("hello", 64, false);
		f.selectAll();
		assertEquals("hello", f.selected());
		f.insert("x");
		assertEquals("x", f.text);
		assertEquals(1, f.cursor);
		assertEquals(false, f.hasSelection());
	}

	@Test
	void shiftArrowsSelectAndBackspaceDeletesTheSelection() {
		UiField f = new UiField("hello big world", 64, false);
		f.left(true, true);
		assertEquals("world", f.selected());
		f.left(true, true);
		assertEquals("big world", f.selected());
		f.right(false, true);
		assertEquals("ig world", f.selected());
		f.backspace(false);
		assertEquals("hello b", f.text);
		f.home(true);
		assertEquals(0, f.selStart());
		f.right(false);
		// Right with a selection goes to its end, without moving further.
		assertEquals(7, f.cursor);
		assertEquals(false, f.hasSelection());
	}

	@Test
	void cutTakesOnlyTheSelection() {
		UiField f = new UiField("one two", 64, false);
		assertEquals("", f.cut());
		f.left(true, true);
		assertEquals("two", f.cut());
		assertEquals("one ", f.text);
		f.paste("a\nb");
		assertEquals("one a b", f.text);
	}

	@Test
	void undoAndRedo() {
		UiField f = new UiField("", 64, false);
		f.insert("a");
		f.insert("b");
		f.insert("c");
		f.insert(" ");
		f.insert("d");
		assertEquals("abc d", f.text);
		f.undo();
		assertEquals("abc ", f.text);
		f.undo();
		assertEquals("", f.text);
		f.redo();
		assertEquals("abc ", f.text);
		f.selectAll();
		f.backspace(false);
		assertEquals("", f.text);
		f.undo();
		assertEquals("abc ", f.text);
		f.redo();
		assertEquals("", f.text);
	}

	@Test
	void theServerValueIsNotUndone() {
		UiField f = new UiField("start", 64, false);
		assertEquals(false, f.undo());
		assertEquals("start", f.text);
	}

	@Test
	void doubleClickSelectsTheWord() {
		UiField f = new UiField("hello big world", 64, false);
		f.moveTo(7, false);
		f.selectWord();
		assertEquals("big", f.selected());
	}

	@Test
	void homeEndOfTheLineAndShiftDownInSeveralLines() {
		UiField f = new UiField("aaa\nbbbb\ncc", 100, false, true);
		var lines = f.wrap(500, s -> s.length() * 6);
		f.moveTo(6, false);
		f.lineHome(lines, false);
		assertEquals(4, f.cursor);
		f.lineEnd(lines, true);
		assertEquals("bbbb", f.selected());
		f.vertical(1, lines, s -> s.length() * 6, true);
		assertEquals("bbbb\ncc", f.selected());
		f.backspaceLine();
		assertEquals("aaa\n", f.text);
	}

	@Test
	void dragFromRightToLeftSelects() {
		UiField f = new UiField("abcdef", 64, false);
		f.clickAt(30, s -> s.length() * 6);
		f.clickAt(6, s -> s.length() * 6, true);
		assertEquals("bcde", f.selected());
	}
}
