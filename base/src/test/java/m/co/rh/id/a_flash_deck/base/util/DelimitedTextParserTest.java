/*
 *     Copyright (C) 2021-present Ruby Hartono
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package m.co.rh.id.a_flash_deck.base.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser.ParseResult;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser.Problem;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser.ProblemCode;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser.Row;

public class DelimitedTextParserTest {

    private static ParseResult parse(String text, char delimiter, boolean hasHeader) {
        return new DelimitedTextParser().parse(text, delimiter, hasHeader);
    }

    private static int countProblems(ParseResult result, ProblemCode code) {
        int count = 0;
        for (Problem problem : result.problems) {
            if (problem.code == code) {
                count++;
            }
        }
        return count;
    }

    // Delimiter basics

    @Test
    public void parse_tabDelimiter_basicTwoRows() {
        ParseResult result = parse("q1\ta1\nq2\ta2", '\t', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(1, result.rows.get(0).sourceLine);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
        assertEquals(2, result.rows.get(1).sourceLine);
        assertEquals(0, result.problemCount);
        assertEquals(0, result.warningCount);
    }

    @Test
    public void parse_commaDelimiter_basicTwoRows() {
        ParseResult result = parse("q1,a1\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
    }

    @Test
    public void parse_semicolonDelimiter_basicTwoRows() {
        ParseResult result = parse("q1;a1\nq2;a2", ';', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
    }

    @Test
    public void parse_pipeDelimiter_basicTwoRows() {
        ParseResult result = parse("q1|a1\nq2|a2", '|', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
    }

    // Quoted fields (RFC-4180)

    @Test
    public void quotedField_containsDelimiter() {
        ParseResult result = parse("\"q,with,commas\",a1", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q,with,commas", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void quotedField_containsNewline() {
        ParseResult result = parse("\"line1\nline2\",a1\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("line1\nline2", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        // the quoted newline is a physical line: next row starts at line 3
        assertEquals(1, result.rows.get(0).sourceLine);
        assertEquals(3, result.rows.get(1).sourceLine);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void quotedField_containsEscapedQuotes() {
        ParseResult result = parse("\"say \"\"hi\"\" now\",a1", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("say \"hi\" now", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    // BOM and line endings

    @Test
    public void bom_stripped() {
        ParseResult result = parse("\uFEFFq1,a1\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void lineEnding_lf() {
        ParseResult result = parse("q1,a1\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals(0, result.problemCount);
    }

    @Test
    public void lineEnding_crlf() {
        ParseResult result = parse("q1,a1\r\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals(2, result.rows.get(1).sourceLine);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void lineEnding_cr() {
        ParseResult result = parse("q1,a1\rq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals(2, result.rows.get(1).sourceLine);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void lineEnding_mixed() {
        ParseResult result = parse("q1,a1\nq2,a2\r\nq3,a3\rq4,a4", ',', false);
        assertEquals(4, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("q3", result.rows.get(2).question);
        assertEquals("q4", result.rows.get(3).question);
        assertEquals(0, result.problemCount);
    }

    // Blank lines

    @Test
    public void blankLines_skippedAndCounted() {
        ParseResult result = parse("q1,a1\n\n   \nq2,a2\n", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals(2, result.blankLinesSkipped);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void blankLines_beforeData_counted() {
        ParseResult result = parse("\n\nq1,a1", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals(2, result.blankLinesSkipped);
        assertEquals(0, result.problemCount);
    }

    // Row problems

    @Test
    public void singleFieldRow_reportsNoSeparator() {
        ParseResult result = parse("q1,a1\nonlyquestion", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals(1, result.problemCount);
        assertEquals(1, countProblems(result, ProblemCode.NO_SEPARATOR));
        assertEquals(2, result.problems.get(0).sourceLine);
    }

    @Test
    public void emptyQuestion_reportsMissingQuestion() {
        // header maps question to the third column, left empty by the row
        ParseResult result = parse("answer,extra,question\na1,x,", ',', true);
        assertEquals(0, result.rows.size());
        assertEquals(1, result.problemCount);
        assertEquals(1, countProblems(result, ProblemCode.MISSING_QUESTION));
        assertEquals(2, result.problems.get(0).sourceLine);
    }

    @Test
    public void emptyQuestionAndAnswer_positional_reportsBothProblems() {
        ParseResult result = parse(",,a,b", ',', false);
        assertEquals(0, result.rows.size());
        assertEquals(2, result.problemCount);
        assertEquals(1, countProblems(result, ProblemCode.MISSING_QUESTION));
        assertEquals(1, countProblems(result, ProblemCode.MISSING_ANSWER));
    }

    @Test
    public void emptyAnswer_reportsMissingAnswer() {
        ParseResult result = parse("question,reversible,answer\nq1,x,", ',', true);
        assertEquals(0, result.rows.size());
        assertEquals(1, result.problemCount);
        assertEquals(1, countProblems(result, ProblemCode.MISSING_ANSWER));
        assertEquals(2, result.problems.get(0).sourceLine);
    }

    // Reversible column

    @Test
    public void invalidReversible_reportsProblem() {
        ParseResult result = parse("q1,a1,maybe\nq2,a2,true", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q2", result.rows.get(0).question);
        assertTrue(result.rows.get(0).reversible);
        assertEquals(1, result.problemCount);
        assertEquals(1, countProblems(result, ProblemCode.INVALID_REVERSIBLE));
        assertEquals(1, result.problems.get(0).sourceLine);
    }

    @Test
    public void reversible_caseInsensitiveTrueFalse() {
        ParseResult result = parse("q1,a1,TRUE\nq2,a2,False", ',', false);
        assertEquals(2, result.rows.size());
        assertTrue(result.rows.get(0).reversible);
        assertFalse(result.rows.get(1).reversible);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void reversible_positionalThirdColumn() {
        ParseResult result = parse("q1,a1,true\nq2,a2,false", ',', false);
        assertEquals(2, result.rows.size());
        assertTrue(result.rows.get(0).reversible);
        assertFalse(result.rows.get(1).reversible);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void reversible_emptyCellDefaultsFalse() {
        ParseResult result = parse("q1,a1,", ',', false);
        assertEquals(1, result.rows.size());
        assertFalse(result.rows.get(0).reversible);
        assertEquals(0, result.problemCount);
    }

    // Header mapping

    @Test
    public void header_mappedByName_differentColumnOrder() {
        ParseResult result = parse("answer,reversible,question\na1,true,q1", ',', true);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertTrue(result.rows.get(0).reversible);
        assertEquals(0, result.problemCount);
        assertEquals(0, result.warningCount);
    }

    @Test
    public void header_unknownColumns_countedAsWarnings() {
        ParseResult result = parse("question,answer,extra1,extra2\nq1,a1,x,y", ',', true);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(2, result.warningCount);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void header_missingRequiredColumn_fallsBackToPositional() {
        ParseResult result = parse("question,extra\nq1,a1\nq2,a2", ',', true);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
        assertEquals(1, result.problemCount);
        assertEquals(ProblemCode.MISSING_QUESTION, result.problems.get(0).code);
        assertEquals(1, result.problems.get(0).sourceLine);
    }

    @Test
    public void headerLess_positionalMapping() {
        ParseResult result = parse("q1,a1,true\nq2,a2", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertTrue(result.rows.get(0).reversible);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals("a2", result.rows.get(1).answer);
        assertFalse(result.rows.get(1).reversible);
        assertEquals(0, result.problemCount);
    }

    // Anki leading '#' headers

    @Test
    public void ankiHeader_separatorTab_overridesDelimiter() {
        ParseResult result = parse("#separator:tab\nq1\ta1", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(2, result.rows.get(0).sourceLine);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void ankiHeader_separatorNamedCaseInsensitive() {
        ParseResult result = parse("#separator:Comma\nq1,a1", '\t', false);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void ankiHeader_separatorLiteralPipe() {
        ParseResult result = parse("#separator:|\nq1|a1", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    @Test
    public void ankiHeader_otherDirectiveLinesSkipped() {
        ParseResult result = parse(
                "#html:true\n#tags column:3\n#separator:vertical\n#separator:tab\n\nq1\ta1",
                ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("a1", result.rows.get(0).answer);
        // invalid "vertical" directive ignored, the later valid one wins
        assertEquals(0, result.problemCount);
        // blank lines inside the header region are allowed and counted
        assertEquals(1, result.blankLinesSkipped);
    }

    @Test
    public void ankiHeader_midFileSeparatorNotHonored() {
        ParseResult result = parse("q1,a1\n#separator:tab\nq2\ta2", ',', false);
        // the directive after the first data line is data, not a header
        assertEquals(1, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals(2, result.problemCount);
        assertEquals(2, countProblems(result, ProblemCode.NO_SEPARATOR));
        assertEquals(2, result.problems.get(0).sourceLine);
        assertEquals(3, result.problems.get(1).sourceLine);
    }

    // Duplicates

    @Test
    public void duplicateRows_skippedAndCounted() {
        ParseResult result = parse("q1,a1\nq2,a2\nq1,a1\nq1,a1", ',', false);
        assertEquals(2, result.rows.size());
        assertEquals("q1", result.rows.get(0).question);
        assertEquals("q2", result.rows.get(1).question);
        assertEquals(2, result.duplicateRowsSkipped);
        assertEquals(2, result.warningCount);
        assertEquals(0, result.problemCount);
    }

    // Problem cap

    @Test
    public void problems_cappedAtMaxWhileProblemCountTotalled() {
        StringBuilder stringBuilder = new StringBuilder();
        for (int i = 0; i < 150; i++) {
            if (i > 0) {
                stringBuilder.append('\n');
            }
            stringBuilder.append("solo").append(i);
        }
        ParseResult result = parse(stringBuilder.toString(), ',', false);
        assertEquals(0, result.rows.size());
        assertEquals(DelimitedTextParser.MAX_PROBLEMS, result.problems.size());
        assertEquals(150, result.problemCount);
        // the capped list keeps the first MAX_PROBLEMS entries
        assertEquals(100, result.problems.get(99).sourceLine);
    }

    // suggestDelimiter

    @Test
    public void suggestDelimiter_tsvFileReturnsTab() {
        assertEquals('\t', DelimitedTextParser.suggestDelimiter("a,b\nc,d", "file.tsv"));
        assertEquals('\t', DelimitedTextParser.suggestDelimiter("a\tb", "FILE.TSV"));
    }

    @Test
    public void suggestDelimiter_commaMajority() {
        assertEquals(',', DelimitedTextParser.suggestDelimiter("a,b,c\nd,e,f", "file.csv"));
    }

    @Test
    public void suggestDelimiter_semicolonMajority() {
        assertEquals(';', DelimitedTextParser.suggestDelimiter("a;b;c", "file.csv"));
    }

    @Test
    public void suggestDelimiter_noDelimiterFallsBackToComma() {
        assertEquals(',', DelimitedTextParser.suggestDelimiter("plain text only", "notes.txt"));
        assertEquals(',', DelimitedTextParser.suggestDelimiter(null, "notes.txt"));
    }

    // looksLikeHeader

    @Test
    public void looksLikeHeader_questionAnswerTrue() {
        assertTrue(DelimitedTextParser.looksLikeHeader("question\tanswer", '\t'));
        assertTrue(DelimitedTextParser.looksLikeHeader("Answer,Question", ','));
        assertTrue(DelimitedTextParser.looksLikeHeader("\"question\",\"answer\"", ','));
    }

    @Test
    public void looksLikeHeader_fooBarFalse() {
        assertFalse(DelimitedTextParser.looksLikeHeader("foo\tbar", '\t'));
        assertFalse(DelimitedTextParser.looksLikeHeader(null, ','));
        assertFalse(DelimitedTextParser.looksLikeHeader("", ','));
    }

    // EMPTY_INPUT / INPUT_TOO_LARGE

    @Test
    public void emptyInput_returnsSingleProblem() {
        ParseResult nullResult = parse(null, ',', false);
        assertEquals(0, nullResult.rows.size());
        assertEquals(1, nullResult.problemCount);
        assertEquals(ProblemCode.EMPTY_INPUT, nullResult.problems.get(0).code);

        ParseResult emptyResult = parse("", ',', false);
        assertEquals(0, emptyResult.rows.size());
        assertEquals(1, emptyResult.problemCount);
        assertEquals(ProblemCode.EMPTY_INPUT, emptyResult.problems.get(0).code);

        // a BOM-only input is empty as well
        ParseResult bomOnlyResult = parse("\uFEFF", ',', false);
        assertEquals(0, bomOnlyResult.rows.size());
        assertEquals(1, bomOnlyResult.problemCount);
        assertEquals(ProblemCode.EMPTY_INPUT, bomOnlyResult.problems.get(0).code);
    }

    @Test
    public void inputTooLarge_returnsSingleProblem() {
        String oversized = new String(
                new char[(int) DelimitedTextParser.MAX_INPUT_CHARS + 1]);
        ParseResult result = parse(oversized, ',', false);
        assertEquals(0, result.rows.size());
        assertEquals(1, result.problemCount);
        assertEquals(ProblemCode.INPUT_TOO_LARGE, result.problems.get(0).code);
    }

    @Test
    public void inputExactlyAtLimit_notTooLarge() {
        char[] chars = new char[(int) DelimitedTextParser.MAX_INPUT_CHARS];
        java.util.Arrays.fill(chars, ' ');
        ParseResult result = parse(new String(chars), ',', false);
        assertEquals(0, result.rows.size());
        assertEquals(1, result.blankLinesSkipped);
        assertEquals(0, result.problemCount);
    }

    // Trim policy

    @Test
    public void cells_trimmed() {
        ParseResult result = parse(" foo , bar ", ',', false);
        assertEquals(1, result.rows.size());
        assertEquals("foo", result.rows.get(0).question);
        assertEquals("bar", result.rows.get(0).answer);
        assertEquals(0, result.problemCount);
    }

    // isDelimitedTextFileName

    @Test
    public void isDelimitedTextFileName_matchesExtensions() {
        assertTrue(DelimitedTextParser.isDelimitedTextFileName("deck.csv"));
        assertTrue(DelimitedTextParser.isDelimitedTextFileName("deck.CSV"));
        assertTrue(DelimitedTextParser.isDelimitedTextFileName("cards.tsv"));
        assertTrue(DelimitedTextParser.isDelimitedTextFileName("notes.TXT"));
        assertFalse(DelimitedTextParser.isDelimitedTextFileName("deck.apkg"));
        assertFalse(DelimitedTextParser.isDelimitedTextFileName("deck.json"));
        assertFalse(DelimitedTextParser.isDelimitedTextFileName("csv"));
        assertFalse(DelimitedTextParser.isDelimitedTextFileName(null));
    }

    // readFile

    @Test
    public void readFile_stripsBomAndReadsUtf8() throws IOException {
        File file = File.createTempFile("delimited_test", ".csv");
        file.deleteOnExit();
        try (FileOutputStream outputStream = new FileOutputStream(file)) {
            outputStream.write("\uFEFFq1,a1\nq2,a2".getBytes(StandardCharsets.UTF_8));
        }
        String text = DelimitedTextParser.readFile(file);
        assertEquals("q1,a1\nq2,a2", text);
    }

    @Test
    public void readFile_oversized_throwsIOException() throws IOException {
        File file = File.createTempFile("delimited_test", ".csv");
        file.deleteOnExit();
        try (FileOutputStream outputStream = new FileOutputStream(file)) {
            byte[] oversized = new byte[(int) DelimitedTextParser.MAX_INPUT_CHARS + 1];
            java.util.Arrays.fill(oversized, (byte) 'a');
            outputStream.write(oversized);
        }
        try {
            DelimitedTextParser.readFile(file);
            fail("Expected IOException for oversized file");
        } catch (IOException expected) {
            // expected
        }
    }

    // stripAnkiHeaderLines

    @Test
    public void stripAnkiHeaderLines_removesDirectiveAndCommentLines() {
        String stripped = DelimitedTextParser.stripAnkiHeaderLines(
                "#separator:Comma\n#html:false\nq1,a1\nq2,a2");
        assertEquals("q1,a1\nq2,a2", stripped);
    }

    @Test
    public void stripAnkiHeaderLines_keepsHashLinesAfterFirstDataRow() {
        String stripped = DelimitedTextParser.stripAnkiHeaderLines(
                "#separator:Tab\nq1\ta1\n#not a comment");
        assertEquals("q1\ta1\n#not a comment", stripped);
    }

    @Test
    public void stripAnkiHeaderLines_allowsBlankLinesInHeaderRegion() {
        String stripped = DelimitedTextParser.stripAnkiHeaderLines(
                "#separator:Pipe\n\nq1|a1");
        assertEquals("q1|a1", stripped);
    }

    @Test
    public void stripAnkiHeaderLines_nullAndEmptyUntouched() {
        assertNull(DelimitedTextParser.stripAnkiHeaderLines(null));
        assertEquals("", DelimitedTextParser.stripAnkiHeaderLines(""));
    }
}
