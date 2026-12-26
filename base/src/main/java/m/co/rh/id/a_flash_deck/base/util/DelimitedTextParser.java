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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses delimited text (CSV / TSV / plain text) into flash card rows.
 * <p>
 * Pure JVM utility with no Android dependencies so it can be unit tested on
 * the JVM. Parsing rules:
 * <ul>
 *     <li>Line endings: \r\n, \n and \r are all treated as row separators
 *     (mixed endings are supported).</li>
 *     <li>A leading UTF-8 BOM ({@code \uFEFF}) is stripped.</li>
 *     <li>Quoted fields follow RFC-4180: a field starting with {@code "}
 *     spans until the closing quote, {@code ""} inside quotes is a literal
 *     quote, and quoted fields may contain the delimiter and line breaks.</li>
 *     <li>All cells are trimmed (matches scripts/build_deck.py behavior).</li>
 *     <li>Blank lines are skipped and counted.</li>
 *     <li>Anki compatibility: leading {@code #} lines are skipped as
 *     comments; a {@code #separator:<value>} directive overrides the
 *     delimiter for the whole parse.</li>
 * </ul>
 */
public class DelimitedTextParser {

    /** Maximum number of {@link Problem} entries kept in a {@link ParseResult}. */
    public static final int MAX_PROBLEMS = 100;

    /** ~5 MB guard: input larger than this many chars is rejected. */
    public static final long MAX_INPUT_CHARS = 5_000_000L;

    /** Number of leading chars scanned by {@link #suggestDelimiter(String, String)}. */
    private static final int SUGGEST_SCAN_CHARS = 4096;

    private static final char BOM_CHAR = '\uFEFF';
    private static final String SEPARATOR_DIRECTIVE_PREFIX = "#separator:";

    /** Codes for the problems found while parsing. */
    public enum ProblemCode {
        /** Row with a single non-empty field (no delimiter found). */
        NO_SEPARATOR,
        /** Question empty after trim (or the header lacks a question column). */
        MISSING_QUESTION,
        /** Answer empty after trim. */
        MISSING_ANSWER,
        /** Reversible column value is not true/false. */
        INVALID_REVERSIBLE,
        /** Input exceeds {@link #MAX_INPUT_CHARS}. */
        INPUT_TOO_LARGE,
        /** Input is null or empty. */
        EMPTY_INPUT
    }

    /** A problem found while parsing, capped by {@link #MAX_PROBLEMS}. */
    public static class Problem {
        public final int sourceLine;
        public final ProblemCode code;

        public Problem(int sourceLine, ProblemCode code) {
            this.sourceLine = sourceLine;
            this.code = code;
        }
    }

    /** A valid card row produced by {@link #parse(String, char, boolean)}. */
    public static class Row {
        public final String question;
        public final String answer;
        public final boolean reversible;
        public final int sourceLine;

        public Row(String question, String answer, boolean reversible, int sourceLine) {
            this.question = question;
            this.answer = answer;
            this.reversible = reversible;
            this.sourceLine = sourceLine;
        }
    }

    /** Outcome of {@link #parse(String, char, boolean)}, never null. */
    public static class ParseResult {
        /** Valid rows only, in input order. */
        public final List<Row> rows;
        /** Problems found, capped at {@link #MAX_PROBLEMS} entries. */
        public final List<Problem> problems;
        /** Total number of problems, may exceed {@link #problems}.size(). */
        public final int problemCount;
        /** Unknown header columns plus duplicate rows skipped. */
        public final int warningCount;
        /** Rows skipped because their trimmed question+answer repeated an earlier valid row. */
        public final int duplicateRowsSkipped;
        /** Blank (empty or all-whitespace) lines skipped. */
        public final int blankLinesSkipped;

        public ParseResult(List<Row> rows, List<Problem> problems, int problemCount,
                           int warningCount, int duplicateRowsSkipped, int blankLinesSkipped) {
            this.rows = Collections.unmodifiableList(
                    rows == null ? new ArrayList<>() : rows);
            this.problems = Collections.unmodifiableList(
                    problems == null ? new ArrayList<>() : problems);
            this.problemCount = problemCount;
            this.warningCount = warningCount;
            this.duplicateRowsSkipped = duplicateRowsSkipped;
            this.blankLinesSkipped = blankLinesSkipped;
        }
    }

    /** One raw row as split from the text, before column mapping. */
    private static final class RawRow {
        final List<String> cells;
        final int startLine;

        RawRow(List<String> cells, int startLine) {
            this.cells = cells;
            this.startLine = startLine;
        }
    }

    /** Result of the raw row splitting pass. */
    private static final class SplitResult {
        final List<RawRow> rows;
        final int blankLinesSkipped;

        SplitResult(List<RawRow> rows, int blankLinesSkipped) {
            this.rows = rows;
            this.blankLinesSkipped = blankLinesSkipped;
        }
    }

    /** The leading region of the input after consuming Anki {@code #} header lines. */
    private static final class HeaderRegion {
        final String text;
        final char delimiter;
        final int startLine;
        final int blankLinesSkipped;

        HeaderRegion(String text, char delimiter, int startLine, int blankLinesSkipped) {
            this.text = text;
            this.delimiter = delimiter;
            this.startLine = startLine;
            this.blankLinesSkipped = blankLinesSkipped;
        }
    }

    /**
     * Parses the given text into card rows. Never throws for invalid content:
     * problems are reported in the returned {@link ParseResult} (for
     * {@link ProblemCode#EMPTY_INPUT} / {@link ProblemCode#INPUT_TOO_LARGE}
     * the result carries a single problem and zero rows).
     *
     * @param text       raw delimited text, null treated as empty
     * @param delimiter  field delimiter, may be overridden by a leading
     *                   {@code #separator:} Anki directive
     * @param hasHeader  true when the first data row contains column names
     *                   (question/answer/reversible, case-insensitive)
     */
    public ParseResult parse(String text, char delimiter, boolean hasHeader) {
        if (text == null || text.isEmpty()) {
            return singleProblemResult(ProblemCode.EMPTY_INPUT);
        }
        // strip UTF-8 BOM, desktop editors may save the file with one
        if (text.charAt(0) == BOM_CHAR) {
            text = text.substring(1);
            if (text.isEmpty()) {
                return singleProblemResult(ProblemCode.EMPTY_INPUT);
            }
        }
        if (text.length() > MAX_INPUT_CHARS) {
            return singleProblemResult(ProblemCode.INPUT_TOO_LARGE);
        }

        HeaderRegion headerRegion = consumeHeaderRegion(text, delimiter);
        text = headerRegion.text;
        delimiter = headerRegion.delimiter;

        SplitResult splitResult = splitRows(text, delimiter, headerRegion.startLine);
        List<RawRow> rawRows = splitResult.rows;

        List<Row> rows = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        int problemCount = 0;
        int warningCount = 0;
        int duplicateRowsSkipped = 0;

        // header-less positional mapping: column 0 = question,
        // column 1 = answer, column 2 (if present) = reversible
        int questionIndex = 0;
        int answerIndex = 1;
        int reversibleIndex = 2;
        int firstDataRow = 0;
        if (hasHeader && !rawRows.isEmpty()) {
            firstDataRow = 1;
            RawRow headerRow = rawRows.get(0);
            Integer questionColumn = null;
            Integer answerColumn = null;
            Integer reversibleColumn = null;
            // distinct unknown columns, counted once regardless of row count
            Set<String> unknownColumns = new LinkedHashSet<>();
            for (int i = 0; i < headerRow.cells.size(); i++) {
                String column = headerRow.cells.get(i).toLowerCase(Locale.US);
                switch (column) {
                    case "question":
                        if (questionColumn == null) {
                            questionColumn = i;
                        }
                        break;
                    case "answer":
                        if (answerColumn == null) {
                            answerColumn = i;
                        }
                        break;
                    case "reversible":
                        if (reversibleColumn == null) {
                            reversibleColumn = i;
                        }
                        break;
                    default:
                        if (!column.isEmpty()) {
                            unknownColumns.add(column);
                        }
                        break;
                }
            }
            warningCount += unknownColumns.size();
            if (questionColumn == null || answerColumn == null) {
                // header lacks a required column, report it on the header line
                // and continue with header-less positional parsing
                problemCount++;
                if (problems.size() < MAX_PROBLEMS) {
                    problems.add(new Problem(headerRow.startLine, ProblemCode.MISSING_QUESTION));
                }
            } else {
                questionIndex = questionColumn;
                answerIndex = answerColumn;
                reversibleIndex = reversibleColumn == null ? -1 : reversibleColumn;
            }
        }

        Set<String> seenQuestions = new HashSet<>();
        for (int i = firstDataRow; i < rawRows.size(); i++) {
            RawRow rawRow = rawRows.get(i);
            int nonEmptyCells = 0;
            for (int c = 0; c < rawRow.cells.size(); c++) {
                if (!rawRow.cells.get(c).isEmpty()) {
                    nonEmptyCells++;
                }
            }
            if (nonEmptyCells == 1) {
                problemCount++;
                if (problems.size() < MAX_PROBLEMS) {
                    problems.add(new Problem(rawRow.startLine, ProblemCode.NO_SEPARATOR));
                }
                continue;
            }
            String question = cellAt(rawRow, questionIndex);
            String answer = cellAt(rawRow, answerIndex);
            boolean valid = true;
            if (question.isEmpty()) {
                problemCount++;
                if (problems.size() < MAX_PROBLEMS) {
                    problems.add(new Problem(rawRow.startLine, ProblemCode.MISSING_QUESTION));
                }
                valid = false;
            }
            if (answer.isEmpty()) {
                problemCount++;
                if (problems.size() < MAX_PROBLEMS) {
                    problems.add(new Problem(rawRow.startLine, ProblemCode.MISSING_ANSWER));
                }
                valid = false;
            }
            boolean reversible = false;
            if (valid && reversibleIndex >= 0) {
                String reversibleCell = cellAt(rawRow, reversibleIndex);
                if (reversibleCell.isEmpty()) {
                    reversible = false;
                } else if ("true".equalsIgnoreCase(reversibleCell)) {
                    reversible = true;
                } else if ("false".equalsIgnoreCase(reversibleCell)) {
                    reversible = false;
                } else {
                    problemCount++;
                    if (problems.size() < MAX_PROBLEMS) {
                        problems.add(new Problem(rawRow.startLine, ProblemCode.INVALID_REVERSIBLE));
                    }
                    valid = false;
                }
            }
            if (!valid) {
                continue;
            }
            // skip rows duplicating an earlier valid row of this input
            String duplicateKey = question + "\u001F" + answer;
            if (!seenQuestions.add(duplicateKey)) {
                duplicateRowsSkipped++;
                warningCount++;
                continue;
            }
            rows.add(new Row(question, answer, reversible, rawRow.startLine));
        }
        return new ParseResult(rows, problems, problemCount, warningCount,
                duplicateRowsSkipped,
                headerRegion.blankLinesSkipped + splitResult.blankLinesSkipped);
    }

    /**
     * @return true when the given file name has a delimited-text extension
     * (.csv / .tsv / .txt, case-insensitive)
     */
    public static boolean isDelimitedTextFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lowerFileName = fileName.toLowerCase(Locale.US);
        return lowerFileName.endsWith(".csv")
                || lowerFileName.endsWith(".tsv")
                || lowerFileName.endsWith(".txt");
    }

    /**
     * Guesses the delimiter of the given text: {@code '\t'} for .tsv file
     * names, otherwise the most frequent char of {@code ,} {@code ;} and
     * {@code '\t'} within the first 4096 chars, falling back to {@code ','}
     * when none appears.
     */
    public static char suggestDelimiter(String text, String fileName) {
        if (fileName != null && fileName.toLowerCase(Locale.US).endsWith(".tsv")) {
            return '\t';
        }
        int limit = text == null ? 0 : Math.min(text.length(), SUGGEST_SCAN_CHARS);
        int commaCount = 0;
        int semicolonCount = 0;
        int tabCount = 0;
        for (int i = 0; i < limit; i++) {
            char current = text.charAt(i);
            if (current == ',') {
                commaCount++;
            } else if (current == ';') {
                semicolonCount++;
            } else if (current == '\t') {
                tabCount++;
            }
        }
        int maxCount = Math.max(commaCount, Math.max(semicolonCount, tabCount));
        if (maxCount <= 0) {
            return ',';
        }
        // ties resolve in declaration order: comma, semicolon, tab
        if (commaCount == maxCount) {
            return ',';
        }
        if (semicolonCount == maxCount) {
            return ';';
        }
        return '\t';
    }

    /**
     * @return true when any cell of the given first line, trimmed and
     * lowercased, equals "question" or "answer" (a heuristic for callers to
     * detect a header row)
     */
    public static boolean looksLikeHeader(String firstLine, char delimiter) {
        if (firstLine == null || firstLine.isEmpty()) {
            return false;
        }
        int length = firstLine.length();
        int start = 0;
        while (start <= length) {
            int end = firstLine.indexOf(delimiter, start);
            String cell = end < 0
                    ? firstLine.substring(start)
                    : firstLine.substring(start, end);
            cell = trimWrappingQuotes(cell.trim()).toLowerCase(Locale.US);
            if (cell.equals("question") || cell.equals("answer")) {
                return true;
            }
            if (end < 0) {
                break;
            }
            start = end + 1;
        }
        return false;
    }

    /**
     * Reads the whole file as UTF-8 text and strips a leading BOM.
     *
     * @throws IOException when the file cannot be read or its content exceeds
     *                     {@link #MAX_INPUT_CHARS} chars
     */
    public static String readFile(File file) throws IOException {
        StringBuilder stringBuilder = new StringBuilder();
        char[] buffer = new char[8192];
        long totalChars = 0;
        try (Reader reader = new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8)) {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                totalChars += read;
                if (totalChars > MAX_INPUT_CHARS) {
                    throw new IOException("Input is too large: file exceeds the maximum of "
                            + MAX_INPUT_CHARS + " characters");
                }
                stringBuilder.append(buffer, 0, read);
            }
        }
        String text = stringBuilder.toString();
        if (text.startsWith(String.valueOf(BOM_CHAR))) {
            text = text.substring(1);
        }
        return text;
    }

    /**
     * Returns the given text with the leading Anki {@code #} header region
     * removed (comment lines, {@code #separator:<value>} directives and blank
     * lines before the first data line). {@code #} lines after the first data
     * line are kept, they are parsed as data, never honored. Null and empty
     * input are returned as-is.
     */
    public static String stripAnkiHeaderLines(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        // the delimiter argument is irrelevant for stripping, it only matters
        // for reading the #separator: directive which is discarded here
        return consumeHeaderRegion(text, ',').text;
    }

    /**
     * Consumes leading {@code #} header lines (Anki compatibility): comment
     * lines are skipped, a {@code #separator:<value>} directive overrides the
     * given delimiter. Blank lines between header lines are allowed. Stops at
     * the first non-{@code #}, non-blank line, so {@code #} lines after the
     * first data line are parsed as data, never honored.
     */
    private static HeaderRegion consumeHeaderRegion(String text, char delimiter) {
        int length = text.length();
        int index = 0;
        int line = 1;
        int blankLinesSkipped = 0;
        while (index < length) {
            int eol = index;
            while (eol < length && text.charAt(eol) != '\n' && text.charAt(eol) != '\r') {
                eol++;
            }
            String lineContent = text.substring(index, eol);
            int nextIndex = eol;
            if (nextIndex < length) {
                if (text.charAt(nextIndex) == '\r') {
                    nextIndex++;
                }
                if (nextIndex < length && text.charAt(nextIndex) == '\n') {
                    nextIndex++;
                }
            }
            String trimmedLine = lineContent.trim();
            if (trimmedLine.startsWith("#")) {
                char overrideDelimiter = parseSeparatorDirective(trimmedLine);
                if (overrideDelimiter != 0) {
                    delimiter = overrideDelimiter;
                }
                index = nextIndex;
                line++;
                continue;
            }
            if (trimmedLine.isEmpty()) {
                blankLinesSkipped++;
                index = nextIndex;
                line++;
                continue;
            }
            break;
        }
        return new HeaderRegion(text.substring(index), delimiter, line, blankLinesSkipped);
    }

    /**
     * Parses the value of a {@code #separator:<value>} directive line.
     * Matches the names comma/semicolon/tab/space/pipe/colon
     * case-insensitively and also accepts any literal single char.
     *
     * @return the delimiter char, or 0 when the directive is absent/invalid
     */
    private static char parseSeparatorDirective(String trimmedLine) {
        if (!trimmedLine.toLowerCase(Locale.US).startsWith(SEPARATOR_DIRECTIVE_PREFIX)) {
            return 0;
        }
        String value = trimmedLine.substring(SEPARATOR_DIRECTIVE_PREFIX.length()).trim();
        if (value.isEmpty()) {
            return 0;
        }
        switch (value.toLowerCase(Locale.US)) {
            case "comma":
                return ',';
            case "semicolon":
                return ';';
            case "tab":
                return '\t';
            case "space":
                return ' ';
            case "pipe":
                return '|';
            case "colon":
                return ':';
            default:
                return value.length() == 1 ? value.charAt(0) : 0;
        }
    }

    /**
     * Splits the text into raw rows with an RFC-4180 state machine: a quote
     * at the start of a field opens a quoted field which may contain the
     * delimiter, {@code ""} escapes a quote, and line breaks inside quotes do
     * not end the row. Cells are trimmed, all-whitespace rows are counted as
     * blank lines and skipped.
     *
     * @param startLine physical line number of the first row (lines consumed
     *                  by the Anki header region already passed)
     */
    private static SplitResult splitRows(String text, char delimiter, int startLine) {
        List<RawRow> rawRows = new ArrayList<>();
        int blankLinesSkipped = 0;
        int length = text.length();
        int line = startLine;
        int rowStartLine = startLine;
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean fieldStarted = false;
        boolean inQuotes = false;
        int i = 0;
        while (i < length) {
            char currentChar = text.charAt(i);
            if (inQuotes) {
                if (currentChar == '"') {
                    if (i + 1 < length && text.charAt(i + 1) == '"') {
                        // escaped quote ""
                        current.append('"');
                        i += 2;
                    } else {
                        // closing quote
                        inQuotes = false;
                        i++;
                    }
                } else if (currentChar == '\r') {
                    current.append(currentChar);
                    if (i + 1 < length && text.charAt(i + 1) == '\n') {
                        current.append('\n');
                        i++;
                    }
                    line++;
                    i++;
                } else if (currentChar == '\n') {
                    current.append(currentChar);
                    line++;
                    i++;
                } else {
                    current.append(currentChar);
                    i++;
                }
                continue;
            }
            if (currentChar == '"' && !fieldStarted) {
                // quote at field start opens a quoted field
                inQuotes = true;
                fieldStarted = true;
                i++;
                continue;
            }
            if (currentChar == delimiter) {
                cells.add(current.toString());
                current.setLength(0);
                fieldStarted = false;
                i++;
                continue;
            }
            if (currentChar == '\r' || currentChar == '\n') {
                if (currentChar == '\r' && i + 1 < length && text.charAt(i + 1) == '\n') {
                    i++;
                }
                i++;
                line++;
                cells.add(current.toString());
                current.setLength(0);
                fieldStarted = false;
                blankLinesSkipped = finalizeRow(cells, rawRows, rowStartLine, blankLinesSkipped);
                cells = new ArrayList<>();
                rowStartLine = line;
                continue;
            }
            current.append(currentChar);
            fieldStarted = true;
            i++;
        }
        // final row without a trailing line break
        if (fieldStarted || !cells.isEmpty() || current.length() > 0) {
            cells.add(current.toString());
            blankLinesSkipped = finalizeRow(cells, rawRows, rowStartLine, blankLinesSkipped);
        }
        return new SplitResult(rawRows, blankLinesSkipped);
    }

    /**
     * Trims all cells of a finished row and either counts it as a blank line
     * or appends it to {@code outRows}.
     *
     * @return the updated blank line count
     */
    private static int finalizeRow(List<String> rawCells, List<RawRow> outRows,
                                   int rowStartLine, int blankLinesSkipped) {
        List<String> cells = new ArrayList<>(rawCells.size());
        boolean allEmpty = true;
        for (int i = 0; i < rawCells.size(); i++) {
            String cell = rawCells.get(i).trim();
            cells.add(cell);
            if (!cell.isEmpty()) {
                allEmpty = false;
            }
        }
        if (allEmpty) {
            return blankLinesSkipped + 1;
        }
        outRows.add(new RawRow(cells, rowStartLine));
        return blankLinesSkipped;
    }

    private static String cellAt(RawRow rawRow, int index) {
        if (index < 0 || index >= rawRow.cells.size()) {
            return "";
        }
        return rawRow.cells.get(index);
    }

    private static String trimWrappingQuotes(String cell) {
        if (cell.length() >= 2 && cell.charAt(0) == '"' && cell.charAt(cell.length() - 1) == '"') {
            return cell.substring(1, cell.length() - 1);
        }
        return cell;
    }

    private static ParseResult singleProblemResult(ProblemCode problemCode) {
        List<Problem> problems = new ArrayList<>(1);
        problems.add(new Problem(0, problemCode));
        return new ParseResult(new ArrayList<>(), problems, 1, 0, 0, 0);
    }
}
