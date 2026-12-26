# Flash Deck native import/export format (`Decks.json`)

This document describes the app's native deck file format so you can author
decks on a computer and import them via the app's **Import** feature.
`scripts/build_deck.py` (standard-library-only Python 3.9+) builds and fixes
these files for you — see [Usage](#usage) at the bottom.

For plain card content (no media) there is also a quick path: the app imports
delimited text and exports Anki-style CSV directly — see
[In-app delimited text import/export](#in-app-delimited-text-importexport).

## Container

A native export is a ZIP file containing:

```
Decks.zip
├── Decks.json                      <- required, exact name (case-sensitive)
└── media/                          <- optional, only when media is attached
    ├── image/question/<fileName>   <- card question images
    ├── image/answer/<fileName>     <- card answer images
    ├── voice/question/<fileName>   <- card question voice recordings
    └── voice/answer/<fileName>     <- card answer voice recordings
```

- The JSON entry must be named exactly `Decks.json` — the importer looks it up
  with a case-sensitive equality check (`ExportImportCmd.java`, line 226,
  constant defined at line 70). A different casing such as `decks.json` is
  **not** found, and a ZIP without this entry silently imports 0 decks.
- The ZIP entries are plain (stored or deflated) ZIP bytes — **not** gzip. A
  gzip-compressed `Decks.json` renamed to `.zip` fails with a parse error.
- A plain (non-ZIP) `.json` file in this same format is also accepted: if the
  import file is not a valid ZIP, the importer falls back to parsing the file
  directly as the JSON below.

## `Decks.json` content

A JSON **array of deck objects**, written as UTF-8.

> **Version note:** releases up to and including 2.0.0 parse only the **first
> line** of the JSON (`getDeckModelsFromJson` used
> `new BufferedReader(...).readLine()`), so any pretty-printing / newline inside
> the JSON breaks the import there with `Unterminated array at character 1 of [`.
> For those versions the JSON must be on a **single line** (a single trailing
> newline after `]` is fine) or built with the helper script. The fix relaxing
> this lands in the next release.

### Deck object

| Field             | Type   | Required            | Notes |
|-------------------|--------|---------------------|-------|
| `serialVersionUID`| number | No                  | Written on export as the constant `-8121772616636312403` but **never read on import** — purely informational. (The value exceeds JavaScript's safe integer range; a JS tool warning about that is harmless.) |
| `deck`            | object | Yes                 | The deck itself, see below. |
| `cardList`        | array  | No                  | Array of card objects. The exporter **omits the key entirely** when a deck has no cards; the importer accepts both an absent and an empty `cardList`. |

### `deck` object

| Field             | Type   | Required | Notes |
|-------------------|--------|----------|-------|
| `id`              | number | Yes      | Any positive number works — **all ids are discarded and reassigned on import**. Cards reference decks by this value (matching `card.deckId` is conventional, not enforced). |
| `name`            | string | Yes      | Deck display name. |
| `createdDateTime` | string | Yes      | A **string** containing epoch **milliseconds**, e.g. `"1789240551008"` (the key must exist; an empty string is tolerated). |
| `updatedDateTime` | string | Yes      | Same format as `createdDateTime`. |
| `newCardsPerDay`  | number | No       | Daily cap of new (never studied) cards introduced per day for this deck. Defaults to `0` = **unlimited** when the key is missing, so old export files import as unlimited. |
| `maxReviewsPerDay`| number | No       | Daily cap of review (not new) cards answered per day for this deck. Defaults to `0` = **unlimited** when the key is missing, so old export files import as unlimited. |

### Card object (`cardList` items)

| Field             | Type    | Required | Notes |
|-------------------|---------|----------|-------|
| `id`              | number  | Yes      | Discarded and reassigned on import. |
| `deckId`          | number  | Yes      | Required number; the value is discarded on import (cards are re-linked to the newly assigned deck id), but matching the enclosing `deck.id` keeps files self-consistent. |
| `ordinal`         | number  | Yes      | 0-based card position within the deck. |
| `question`        | string  | Yes      | Card front (supports Markdown/LaTeX). |
| `questionImage`   | string  | No       | File name of the question image inside `media/image/question/` in the same ZIP. Empty string `""` = none. |
| `questionVoice`   | string  | No       | File name inside `media/voice/question/`. Empty string `""` = none. |
| `answer`          | string  | Yes      | Card back. |
| `answerImage`     | string  | No       | File name inside `media/image/answer/`. Empty string `""` = none. |
| `answerVoice`     | string  | No       | File name inside `media/voice/answer/`. Empty string `""` = none. |
| `isReversibleQA`  | boolean | No       | `true` = the card can be tested in both directions. Defaults to `false`. |
| `isReversed`      | boolean | No       | Runtime-only state; the exporter always writes `false`. Harmless to include or omit. |

Media fields hold only the **file name** — the actual bytes must be present as
sibling ZIP entries under the matching `media/...` directory listed above.

## Complete minimal example

Readable form (for humans — releases up to and including 2.0.0 cannot import
it pretty-printed, see the version note above):

```json
[
  {
    "serialVersionUID": -8121772616636312403,
    "deck": {
      "id": 1,
      "name": "test deck",
      "createdDateTime": "1789240551008",
      "updatedDateTime": "1789240551008"
    },
    "cardList": [
      {
        "id": 1,
        "deckId": 1,
        "ordinal": 0,
        "question": "What is the capital of France?",
        "questionImage": "",
        "questionVoice": "",
        "answer": "Paris",
        "answerImage": "",
        "answerVoice": "",
        "isReversibleQA": false,
        "isReversed": false
      }
    ]
  }
]
```

What actually goes into the ZIP entry — minified form (maximum compatibility):

```
[{"serialVersionUID":-8121772616636312403,"deck":{"id":1,"name":"test deck","createdDateTime":"1789240551008","updatedDateTime":"1789240551008"},"cardList":[{"id":1,"deckId":1,"ordinal":0,"question":"What is the capital of France?","questionImage":"","questionVoice":"","answer":"Paris","answerImage":"","answerVoice":"","isReversibleQA":false,"isReversed":false}]}]
```

## Gotchas checklist

1. **Single line for old releases.** Releases up to and including 2.0.0 parse
   only the first line of `Decks.json` (`ExportImportCmd.java`,
   `getDeckModelsFromJson`, `readLine()`), so pretty-printed JSON fails there
   with `Unterminated array at character 1 of [`. Use `scripts/build_deck.py fix`
   to collapse a pretty-printed file for those versions (the fix relaxing this
   lands in the next release).
2. **Entry name is exact and case-sensitive.** `Decks.json`, at the ZIP root.
   If it is missing (or mis-cased), the importer does not error — it silently
   imports 0 decks.
3. **Plain ZIP bytes, not gzip.** Deflate compression is fine; a gzip stream is
   not.
4. **Ids don't survive import.** The app reassigns deck/card ids and re-links
   cards to the newly assigned deck id (`DeckCardRepository.importDecks`
   discards both values), so any positive unique numbers are fine. Matching
   `card.deckId` to the enclosing `deck.id` is not enforced by the importer
   but keeps files self-consistent.
5. **Timestamps are strings of epoch milliseconds**, not JSON numbers and not
   ISO dates.
6. **Media fields are file names, not paths**, and `""` means "no media". The
   referenced files must exist inside the ZIP under `media/image|voice/question|answer/`.

## In-app delimited text import/export

Since the paste-cards feature (issue #45), the app can import and export
plain delimited text directly — no helper script and no native-format file
needed. This is the quickest way to move plain question/answer content.

### In-app import (Paste cards)

Home → **Paste cards** accepts text pasted into the box, or a
`.csv`/`.tsv`/`.txt` file picked through the file chooser (delimited-text
files there are routed to the paste-cards page) or any file handed to the app
through the system "Open with" dialog. The rules below are implemented by
`DelimitedTextParser` (base module) and mirrored by `scripts/build_deck.py`:

- Encoding is UTF-8; a leading BOM is tolerated.
- One card per line; blank lines are skipped and counted.
- Field separator: Tab, Comma, Semicolon or Pipe — auto-detected, selectable
  in the UI, or dictated by a leading `#separator:` line (see below).
- Fields may be wrapped in double quotes per RFC-4180: `""` inside a quoted
  field is a literal quote, and quoted fields may contain the separator and
  line breaks.
- Cells are trimmed.
- Each row needs a question and an answer; an optional third column holds
  `reversible` (`true`/`false`, case-insensitive).
- Rows whose trimmed question + answer exactly duplicate an earlier row of
  the same input are skipped.
- The first data row is auto-detected as a header row when it names the
  columns (`question`, `answer`, optional `reversible`; case-insensitive;
  unknown columns are ignored); the "first row is a header row" toggle in the
  UI overrides the detection. Without a header row, columns are mapped
  positionally.
- Leading Anki-style `#` lines are honored or skipped: `#separator:Comma`
  (also `Semicolon`, `Tab`, `Space`, `Pipe`, `Colon`, case-insensitive, or
  any single character) selects the delimiter for the whole file, while other
  `#` lines such as `#html:` or `#tags column:` are simply ignored — the app
  has no tags or notetypes. `#` lines after the first data line are parsed
  as data, never honored.
- Rows with problems (no separator found, empty question/answer, invalid
  reversible value) are listed per line in the preview before anything is
  imported, so nothing half-broken gets in.

### In-app CSV export

Deck selection → **Export CSV** writes a UTF-8 `.csv` file:

```
#separator:Comma
#html:false
#columns:question,answer,reversible
question,answer,reversible
<question>,<answer>,<true|false>
```

Fields containing a comma, a double quote or a line break are quoted per
RFC-4180. The leading `#` headers make the file importable by Anki Desktop
as-is, and by this app's own paste-cards import (the `#separator:Comma` line
selects the right delimiter). Media (images/voice) is **not** included in a
CSV export — use the native export for that.

### When to still use `build_deck.py`

- **Bundling media** (images/voice recordings): CSV/text cannot carry media
  files; `build` packages referenced local files into the native ZIP.
- **Authoring JSON**: several decks with explicit settings in one file.
- **Old app versions**: releases up to and including 2.0.0 only import the
  native format with single-line JSON.
- **Headerless CSV**: `build --no-header` maps column 0 to question,
  column 1 to answer and an optional column 2 to reversible (true/false).
- **Forcing a delimiter**: `build --delimiter comma|tab|semicolon|pipe`
  bypasses auto-detection (and wins over a `#separator:` line).

## Usage

`scripts/build_deck.py` needs only Python 3.9+ (no third-party packages).

Build from a CSV (header row with `question`, `answer`; optional `reversible`
(true/false) and media path columns `questionImage`, `questionVoice`,
`answerImage`, `answerVoice`). Leading Anki-style `#` lines are consumed and
a `#separator:<value>` line overrides delimiter sniffing, so plain text
exports from Anki Desktop and this app's own CSV export build directly:

```bash
python scripts/build_deck.py build --input cards.csv --name "Spanish vocab" --output Decks.zip
```

For a CSV without a header row, map the columns positionally with
`--no-header` (column 0 = question, column 1 = answer, optional column 2 =
reversible true/false), and force a delimiter with
`--delimiter comma|tab|semicolon|pipe` (skips auto-detection):

```bash
python scripts/build_deck.py build --input raw-cards.txt --no-header --delimiter comma --output Decks.zip
```

Build from an authoring JSON file (one or more decks):

```bash
python scripts/build_deck.py build --input my-decks.json --output Decks.zip
```

Authoring JSON format:

```json
[
  {
    "name": "Deck name",
    "cards": [
      {
        "question": "front",
        "answer": "back",
        "isReversibleQA": false,
        "questionImage": "C:/pictures/local-image.png"
      }
    ]
  }
]
```

Media fields in the authoring format are **local file paths**; `build` bundles
them into the ZIP and rewrites the fields to the stored file names. Already
deck-format JSON (objects with a `deck` key) is detected automatically — it is
just minified and packaged unchanged.

Fix a pretty-printed deck file (also works for a ZIP whose `Decks.json` is
pretty-printed; media entries are carried over to a `.zip` output):

```bash
python scripts/build_deck.py fix --input Decks-pretty.json --output Decks.json
python scripts/build_deck.py fix --input Decks-broken.zip --output Decks.zip --verbose
```

Both subcommands accept `--verbose` to print a summary (decks, cards, media
count, output path, output sha256).
