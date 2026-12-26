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

package m.co.rh.id.a_flash_deck.app.ui.page;

import android.app.Activity;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.subjects.PublishSubject;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.provider.command.ImportTextCmd;
import m.co.rh.id.a_flash_deck.base.constants.Routes;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.provider.IStatefulViewProvider;
import m.co.rh.id.a_flash_deck.base.provider.navigator.CommonNavConfig;
import m.co.rh.id.a_flash_deck.base.rx.RxDisposer;
import m.co.rh.id.a_flash_deck.base.ui.component.common.AppBarSV;
import m.co.rh.id.a_flash_deck.base.util.DelimitedTextParser;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.anavigator.NavRoute;
import m.co.rh.id.anavigator.StatefulView;
import m.co.rh.id.anavigator.annotation.NavInject;
import m.co.rh.id.anavigator.component.INavigator;
import m.co.rh.id.anavigator.component.RequireComponent;
import m.co.rh.id.aprovider.Provider;

/**
 * Paste-cards page: parses delimited text (tab/comma/semicolon/pipe) pasted
 * inline or routed from a .csv/.tsv/.txt file, previews the parsed cards and
 * imports them into a new or existing deck via {@link ImportTextCmd}.
 */
public class PasteCardsPage extends StatefulView<Activity> implements RequireComponent<Provider>, View.OnClickListener, Toolbar.OnMenuItemClickListener {
    private static final String TAG = PasteCardsPage.class.getName();

    private static final long PREVIEW_DEBOUNCE_MILLIS = 300;
    private static final int MAX_SHOWN_PROBLEMS = 5;

    @NavInject
    private transient INavigator mNavigator;
    @NavInject
    private transient NavRoute mNavRoute;
    @NavInject
    private AppBarSV mAppBarSV;

    private transient Provider mSvProvider;
    private transient ILogger mLogger;
    private transient RxDisposer mRxDisposer;
    private transient ImportTextCmd mImportTextCmd;
    private transient ExecutorService mExecutorService;
    private transient CommonNavConfig mCommonNavConfig;
    private transient PublishSubject<String> mPreviewTrigger;

    // user-intent flags: once touched, auto detection no longer overrides
    private transient boolean mUserTouchedSeparator;
    private transient boolean mHeaderTouchedByUser;
    // raw paste text, transient on purpose: a large paste must never end up in
    // the serialized page state (TransactionTooLargeException); it is re-read
    // from the temp file after process death and lost for the inline flow
    private transient String mPasteText;
    private transient String mDeckNameText;
    private transient String mSelectedDeckName;
    private transient Long mSelectedDeckId;
    private transient DelimitedTextParser.ParseResult mLastParseResult;
    private transient TextWatcher mPasteTextWatcher;

    private transient TextInputEditText mEditTextPaste;
    private transient RadioGroup mRadioGroupSeparator;
    private transient MaterialCheckBox mCheckHeader;
    private transient RadioGroup mRadioGroupDeckSource;
    private transient RadioButton mRadioDeckNew;
    private transient RadioButton mRadioDeckExisting;
    private transient TextInputEditText mEditTextDeckName;
    private transient MaterialButton mButtonSelectDeck;
    private transient MaterialTextView mTextPreviewSummary;
    private transient MaterialTextView mTextPreviewProblems;
    private transient RecyclerView mRecyclerPreview;
    private transient MaterialButton mButtonImport;
    private transient PastePreviewAdapter mPreviewAdapter;

    public PasteCardsPage() {
        mAppBarSV = new AppBarSV(R.menu.menu_paste_cards);
    }

    @Override
    public void provideComponent(Provider provider) {
        mSvProvider = provider.get(IStatefulViewProvider.class);
        mLogger = mSvProvider.get(ILogger.class);
        mRxDisposer = mSvProvider.get(RxDisposer.class);
        mImportTextCmd = mSvProvider.get(ImportTextCmd.class);
        mExecutorService = mSvProvider.get(ExecutorService.class);
        mCommonNavConfig = mSvProvider.get(CommonNavConfig.class);
        if (mPreviewTrigger == null) {
            mPreviewTrigger = PublishSubject.create();
        }
    }

    @Override
    protected View createView(Activity activity, ViewGroup container) {
        ViewGroup rootLayout = (ViewGroup)
                activity.getLayoutInflater().inflate(
                        R.layout.page_paste_cards, container, false);
        mAppBarSV.setTitle(activity.getString(R.string.title_paste_cards));
        mAppBarSV.setMenuItemClick(this);
        ViewGroup containerAppBar = rootLayout.findViewById(R.id.container_app_bar);
        containerAppBar.addView(mAppBarSV.buildView(activity, rootLayout));

        mEditTextPaste = rootLayout.findViewById(R.id.edit_text_paste);
        mRadioGroupSeparator = rootLayout.findViewById(R.id.radio_group_separator);
        mCheckHeader = rootLayout.findViewById(R.id.check_header);
        mRadioGroupDeckSource = rootLayout.findViewById(R.id.radio_group_deck_source);
        mRadioDeckNew = rootLayout.findViewById(R.id.radio_deck_new);
        mRadioDeckExisting = rootLayout.findViewById(R.id.radio_deck_existing);
        mEditTextDeckName = rootLayout.findViewById(R.id.edit_deck_name);
        mButtonSelectDeck = rootLayout.findViewById(R.id.button_select_deck);
        mTextPreviewSummary = rootLayout.findViewById(R.id.text_preview_summary);
        mTextPreviewProblems = rootLayout.findViewById(R.id.text_preview_problems);
        mRecyclerPreview = rootLayout.findViewById(R.id.recycler_preview);
        mButtonImport = rootLayout.findViewById(R.id.button_import);

        Args args = getArgs();
        // pre-fill the deck name from the imported file name (file entry only)
        if (mEditTextDeckName.getText() == null || mEditTextDeckName.getText().length() == 0) {
            if (args != null && args.suggestedDeckName != null) {
                mEditTextDeckName.setText(args.suggestedDeckName);
            }
            mDeckNameText = mEditTextDeckName.getText() == null
                    ? "" : mEditTextDeckName.getText().toString();
        }
        // decided header flag from the file prefill (null = not determined)
        if (args != null && args.headerDetected != null) {
            mCheckHeader.setChecked(args.headerDetected);
        }

        // set initial text BEFORE binding the watcher to avoid a spurious
        // preview parse triggered by the programmatic set
        if (mPasteText != null) {
            mEditTextPaste.setText(mPasteText);
            mEditTextPaste.setSelection(mEditTextPaste.getText().length());
        }

        mPasteTextWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                mPasteText = editable.toString();
                schedulePreview();
            }
        };
        mEditTextPaste.addTextChangedListener(mPasteTextWatcher);

        mRadioGroupSeparator.setOnCheckedChangeListener(this::onSeparatorCheckedChanged);
        mRadioGroupDeckSource.setOnCheckedChangeListener(this::onDeckSourceCheckedChanged);
        mCheckHeader.setOnCheckedChangeListener(this::onHeaderCheckedChanged);
        mEditTextDeckName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                mDeckNameText = editable.toString();
                updateImportButton();
            }
        });
        mButtonSelectDeck.setOnClickListener(this);
        mButtonImport.setOnClickListener(this);
        updateDeckSourceVisibility();

        mRecyclerPreview.setLayoutManager(new LinearLayoutManager(activity));
        mRecyclerPreview.setNestedScrollingEnabled(false);
        mPreviewAdapter = new PastePreviewAdapter();
        mRecyclerPreview.setAdapter(mPreviewAdapter);

        // debounced live preview: triggers are coalesced, the parse runs on the
        // shared executor and the render lands back on the main thread; the
        // keyed parse disposable replaces any in-flight stale parse
        mRxDisposer.add("createView_previewFlow",
                mPreviewTrigger
                        .debounce(PREVIEW_DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(this::requestParse,
                                throwable -> mLogger.e(TAG, "Preview flow failed", throwable)));

        // file entry: load the temp file copy once, the SAF uri grant is dead
        // by now (do NOT re-read the original uri). Guarded by mPasteText so a
        // view rebuild (config change) keeps the current in-memory text.
        if (mPasteText == null && args != null && args.tempFilePath != null) {
            String tempFilePath = args.tempFilePath;
            mRxDisposer.add("createView_readTempFile",
                    Single.fromCallable(() -> DelimitedTextParser.readFile(new File(tempFilePath)))
                            .subscribeOn(Schedulers.from(mExecutorService))
                            .observeOn(AndroidSchedulers.mainThread())
                            .subscribe(text -> {
                                mPasteText = text;
                                if (mEditTextPaste != null) {
                                    setPasteTextQuietly(text);
                                }
                                if (!mUserTouchedSeparator) {
                                    showSuggestedSeparator(text);
                                }
                            }, throwable ->
                                    mLogger.e(TAG, activity.getString(
                                            R.string.error_failed_to_open_file), throwable)));
        }

        schedulePreview();
        return rootLayout;
    }

    private void onSeparatorCheckedChanged(RadioGroup radioGroup, int checkedId) {
        mUserTouchedSeparator = true;
        schedulePreview();
    }

    private void onDeckSourceCheckedChanged(RadioGroup radioGroup, int checkedId) {
        updateDeckSourceVisibility();
    }

    private void onHeaderCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        mHeaderTouchedByUser = true;
        schedulePreview();
    }

    private void schedulePreview() {
        if (mPreviewTrigger != null) {
            // PublishSubject rejects null, empty text is a valid emission
            mPreviewTrigger.onNext(mPasteText == null ? "" : mPasteText);
        }
    }

    /**
     * Parses the current text and renders the preview. The delimiter
     * precedence: an embedded Anki {@code #separator:} directive wins until
     * the user picks a radio (then the leading {@code #} lines are stripped
     * so the user's choice cannot be overridden).
     */
    private void requestParse(String rawText) {
        if (mSvProvider == null) {
            return;
        }
        if (rawText == null || rawText.trim().isEmpty()) {
            mLastParseResult = null;
            renderClearedPreview();
            return;
        }
        char delimiter = currentDelimiter(rawText);
        String parseText = mUserTouchedSeparator
                ? DelimitedTextParser.stripAnkiHeaderLines(rawText) : rawText;
        if (isHeaderUndecided()) {
            setHeaderCheckedQuietly(DelimitedTextParser.looksLikeHeader(
                    firstLineOf(parseText), delimiter));
        }
        boolean hasHeader = mCheckHeader.isChecked();
        mRxDisposer.add("previewParse",
                Single.fromCallable(
                                () -> new DelimitedTextParser().parse(parseText, delimiter, hasHeader))
                        .subscribeOn(Schedulers.from(mExecutorService))
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(this::renderPreview,
                                throwable -> mLogger.e(TAG,
                                        "Failed to parse paste text", throwable)));
    }

    private void renderPreview(DelimitedTextParser.ParseResult parseResult) {
        if (mSvProvider == null || mTextPreviewSummary == null) {
            return;
        }
        mLastParseResult = parseResult;
        Context context = mSvProvider.getContext();
        mTextPreviewSummary.setText(context.getString(R.string.preview_summary,
                parseResult.rows.size(), parseResult.problemCount, parseResult.warningCount));
        renderProblemLines(context, parseResult);
        if (mPreviewAdapter != null) {
            mPreviewAdapter.setRows(parseResult.rows);
        }
        updateImportButton();
    }

    private void renderClearedPreview() {
        if (mTextPreviewSummary != null) {
            mTextPreviewSummary.setText("");
        }
        if (mTextPreviewProblems != null) {
            mTextPreviewProblems.setVisibility(View.GONE);
        }
        if (mPreviewAdapter != null) {
            mPreviewAdapter.setRows(new ArrayList<>());
        }
        updateImportButton();
    }

    private void renderProblemLines(Context context,
                                    DelimitedTextParser.ParseResult parseResult) {
        if (parseResult.problemCount <= 0) {
            mTextPreviewProblems.setVisibility(View.GONE);
            return;
        }
        StringBuilder builder = new StringBuilder();
        int shown = Math.min(parseResult.problems.size(), MAX_SHOWN_PROBLEMS);
        for (int i = 0; i < shown; i++) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(problemText(context, parseResult.problems.get(i)));
        }
        int notShown = parseResult.problemCount - shown;
        if (notShown > 0) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(context.getString(R.string.paste_problem_more, notShown));
        }
        mTextPreviewProblems.setText(builder.toString());
        mTextPreviewProblems.setVisibility(View.VISIBLE);
    }

    private static String problemText(Context context, DelimitedTextParser.Problem problem) {
        switch (problem.code) {
            case NO_SEPARATOR:
                return context.getString(R.string.paste_problem_no_separator, problem.sourceLine);
            case MISSING_QUESTION:
                return context.getString(R.string.paste_problem_missing_question, problem.sourceLine);
            case MISSING_ANSWER:
                return context.getString(R.string.paste_problem_missing_answer, problem.sourceLine);
            case INVALID_REVERSIBLE:
                return context.getString(R.string.paste_problem_invalid_reversible, problem.sourceLine);
            case INPUT_TOO_LARGE:
                return context.getString(R.string.paste_problem_input_too_large);
            case EMPTY_INPUT:
                return context.getString(R.string.paste_problem_empty_input);
            default:
                return "";
        }
    }

    /**
     * Updates the deck source dependent views and the import button state.
     */
    private void updateDeckSourceVisibility() {
        if (mRadioDeckNew == null || mEditTextDeckName == null || mButtonSelectDeck == null) {
            return;
        }
        boolean isNewDeck = mRadioDeckNew.isChecked();
        mEditTextDeckName.setVisibility(isNewDeck ? View.VISIBLE : View.GONE);
        mButtonSelectDeck.setVisibility(isNewDeck ? View.GONE : View.VISIBLE);
        updateImportButton();
    }

    private void updateImportButton() {
        if (mButtonImport == null) {
            return;
        }
        boolean hasRows = mLastParseResult != null && !mLastParseResult.rows.isEmpty();
        boolean deckTargetValid;
        if (mRadioDeckExisting != null && mRadioDeckExisting.isChecked()) {
            deckTargetValid = mSelectedDeckId != null;
        } else {
            deckTargetValid = mDeckNameText != null && !mDeckNameText.trim().isEmpty();
        }
        mButtonImport.setEnabled(hasRows && deckTargetValid);
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        if (id == R.id.button_select_deck) {
            selectDeck();
        } else if (id == R.id.button_import) {
            importCards();
        }
    }

    private void selectDeck() {
        mNavigator.push(Routes.DECK_SELECT_PAGE, DeckSelectPage.Args.selectMode(),
                (navigator, navRoute, activity, currentView) -> {
                    // this page is disposed (fields nulled) only after it was
                    // popped itself, in which case a stale result must not
                    // resurrect state: bail out like the import callback does
                    if (mNavigator == null) {
                        return;
                    }
                    DeckSelectPage.Result result = DeckSelectPage.Result.of(navRoute);
                    if (result != null && !result.getSelectedDeck().isEmpty()) {
                        Deck deck = result.getSelectedDeck().get(0);
                        mSelectedDeckId = deck.id;
                        mSelectedDeckName = deck.name;
                        if (mButtonSelectDeck != null) {
                            mButtonSelectDeck.setText(deck.name);
                        }
                        updateImportButton();
                    }
                });
    }

    private void importCards() {
        if (mLastParseResult == null || mLastParseResult.rows.isEmpty()) {
            return;
        }
        String newDeckName = null;
        Long existingDeckId = null;
        if (mRadioDeckExisting.isChecked()) {
            if (mSelectedDeckId == null) {
                return;
            }
            existingDeckId = mSelectedDeckId;
        } else {
            newDeckName = mDeckNameText == null ? "" : mDeckNameText.trim();
            if (newDeckName.isEmpty()) {
                return;
            }
        }
        List<Card> cards = buildCards(mLastParseResult);
        mRxDisposer.add("onClick_importCards",
                mImportTextCmd.importCards(newDeckName, existingDeckId, cards)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe((result, throwable) -> {
                            // capture everything this callback needs as locals
                            // BEFORE any navigation: pop() below synchronously
                            // disposes this page (Navigator.popStack calls
                            // StatefulView.dispose) which nulls the fields,
                            // while this callback continuation keeps running
                            INavigator navigator = mNavigator;
                            CommonNavConfig commonNavConfig = mCommonNavConfig;
                            ILogger logger = mLogger;
                            if (mSvProvider == null || navigator == null
                                    || commonNavConfig == null) {
                                return;
                            }
                            Context context = mSvProvider.getContext();
                            if (throwable != null) {
                                Throwable cause = throwable.getCause() != null
                                        ? throwable.getCause() : throwable;
                                if (cause instanceof ValidationException) {
                                    navigator.push(Routes.COMMON_MESSAGE_DIALOG,
                                            commonNavConfig.args_commonMessageDialog(
                                                    context.getString(R.string.error),
                                                    cause.getMessage()));
                                } else if (logger != null) {
                                    logger.e(TAG, cause.getMessage(), throwable);
                                }
                                return;
                            }
                            String summaryMessage = result.buildSummaryMessage(context);
                            if (logger != null) {
                                logger.i(TAG, summaryMessage);
                            }
                            // build the summary dialog args BEFORE pop: after
                            // pop() this page is disposed and its fields nulled
                            Serializable dialogArgs = commonNavConfig.args_commonMessageDialog(
                                    context.getString(R.string.title_import_summary),
                                    summaryMessage);
                            // pop first: pop() removes the current top route
                            // (this page), pushing the summary before popping
                            // would make the pop discard the dialog instead of
                            // this page; the push after pop lands on top of
                            // HomePage (it is queued in the navigator's pending
                            // routes if the pop navigation is still in flight)
                            navigator.pop();
                            navigator.push(Routes.COMMON_MESSAGE_DIALOG, dialogArgs);
                        }));
    }

    private List<Card> buildCards(DelimitedTextParser.ParseResult parseResult) {
        List<Card> cards = new ArrayList<>(parseResult.rows.size());
        for (DelimitedTextParser.Row row : parseResult.rows) {
            Card card = new Card();
            card.question = row.question;
            card.answer = row.answer;
            card.isReversibleQA = row.reversible;
            cards.add(card);
        }
        return cards;
    }

    @Override
    public boolean onMenuItemClick(MenuItem menuItem) {
        int id = menuItem.getItemId();
        if (id == R.id.menu_format_help) {
            if (mSvProvider != null && mNavigator != null) {
                Context context = mSvProvider.getContext();
                mNavigator.push(Routes.COMMON_MESSAGE_DIALOG,
                        mCommonNavConfig.args_commonMessageDialog(
                                context.getString(R.string.title_format_help),
                                context.getString(R.string.message_format_help)));
            }
            return true;
        }
        return false;
    }

    private char currentDelimiter(String rawText) {
        if (mUserTouchedSeparator) {
            return selectedDelimiter();
        }
        return DelimitedTextParser.suggestDelimiter(rawText, fileName());
    }

    private char selectedDelimiter() {
        int checkedId = mRadioGroupSeparator.getCheckedRadioButtonId();
        if (checkedId == R.id.radio_separator_comma) {
            return ',';
        } else if (checkedId == R.id.radio_separator_semicolon) {
            return ';';
        } else if (checkedId == R.id.radio_separator_pipe) {
            return '|';
        }
        return '\t';
    }

    /**
     * Reflects the suggested delimiter on the radio group without registering
     * as a user touch (the embedded {@code #separator:} directive may still
     * override it inside parse).
     */
    private void showSuggestedSeparator(String text) {
        if (mRadioGroupSeparator == null) {
            return;
        }
        char delimiter = DelimitedTextParser.suggestDelimiter(text, fileName());
        int radioId;
        switch (delimiter) {
            case ',':
                radioId = R.id.radio_separator_comma;
                break;
            case ';':
                radioId = R.id.radio_separator_semicolon;
                break;
            case '|':
                radioId = R.id.radio_separator_pipe;
                break;
            default:
                radioId = R.id.radio_separator_tab;
                break;
        }
        mRadioGroupSeparator.setOnCheckedChangeListener(null);
        mRadioGroupSeparator.check(radioId);
        mRadioGroupSeparator.setOnCheckedChangeListener(this::onSeparatorCheckedChanged);
    }

    /**
     * True while neither the file prefill nor the user decided the header
     * flag, so auto detection from the current text is allowed.
     */
    private boolean isHeaderUndecided() {
        Args args = getArgs();
        return (args == null || args.headerDetected == null) && !mHeaderTouchedByUser;
    }

    private void setHeaderCheckedQuietly(boolean checked) {
        if (mCheckHeader == null) {
            return;
        }
        mCheckHeader.setOnCheckedChangeListener(null);
        mCheckHeader.setChecked(checked);
        mCheckHeader.setOnCheckedChangeListener(this::onHeaderCheckedChanged);
    }

    /**
     * Sets the paste box text without triggering the text watcher (the
     * watcher is detached for the programmatic set), then refreshes the
     * preview.
     */
    private void setPasteTextQuietly(String text) {
        if (mEditTextPaste == null) {
            return;
        }
        if (mPasteTextWatcher != null) {
            mEditTextPaste.removeTextChangedListener(mPasteTextWatcher);
        }
        mEditTextPaste.setText(text);
        mEditTextPaste.setSelection(mEditTextPaste.getText().length());
        if (mPasteTextWatcher != null) {
            mEditTextPaste.addTextChangedListener(mPasteTextWatcher);
        }
        schedulePreview();
    }

    private String fileName() {
        Args args = getArgs();
        if (args != null && args.tempFilePath != null) {
            return new File(args.tempFilePath).getName();
        }
        return null;
    }

    private static String firstLineOf(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int nl = text.indexOf('\n');
        int cr = text.indexOf('\r');
        int end;
        if (nl < 0 && cr < 0) {
            end = text.length();
        } else if (nl < 0) {
            end = cr;
        } else if (cr < 0) {
            end = nl;
        } else {
            end = Math.min(nl, cr);
        }
        return text.substring(0, end);
    }

    private Args getArgs() {
        return Args.of(mNavRoute);
    }

    @Override
    public void dispose(Activity activity) {
        super.dispose(activity);
        if (mAppBarSV != null) {
            mAppBarSV.dispose(activity);
            mAppBarSV = null;
        }
        if (mSvProvider != null) {
            mSvProvider.dispose();
            mSvProvider = null;
        }
        mNavigator = null;
        mNavRoute = null;
        mLogger = null;
        mRxDisposer = null;
        mImportTextCmd = null;
        mExecutorService = null;
        mCommonNavConfig = null;
        mPreviewTrigger = null;
        mPasteTextWatcher = null;
        mPasteText = null;
        mDeckNameText = null;
        mSelectedDeckName = null;
        mSelectedDeckId = null;
        mLastParseResult = null;
        mEditTextPaste = null;
        mRadioGroupSeparator = null;
        mCheckHeader = null;
        mRadioGroupDeckSource = null;
        mRadioDeckNew = null;
        mRadioDeckExisting = null;
        mEditTextDeckName = null;
        mButtonSelectDeck = null;
        mTextPreviewSummary = null;
        mTextPreviewProblems = null;
        mRecyclerPreview = null;
        mButtonImport = null;
        mPreviewAdapter = null;
    }

    /**
     * Minimal preview adapter: shows up to {@link #MAX_PREVIEW_ROWS} parsed
     * rows (question | answer), no diffing needed for a capped list.
     */
    private static class PastePreviewAdapter
            extends RecyclerView.Adapter<PastePreviewAdapter.RowViewHolder> {
        private static final int MAX_PREVIEW_ROWS = 20;

        private final List<DelimitedTextParser.Row> mRows = new ArrayList<>();

        void setRows(List<DelimitedTextParser.Row> rows) {
            mRows.clear();
            if (rows != null) {
                int limit = Math.min(rows.size(), MAX_PREVIEW_ROWS);
                for (int i = 0; i < limit; i++) {
                    mRows.add(rows.get(i));
                }
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public RowViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_paste_preview_row, parent, false);
            return new RowViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RowViewHolder holder, int position) {
            DelimitedTextParser.Row row = mRows.get(position);
            holder.textQuestion.setText(row.question);
            holder.textAnswer.setText(row.answer);
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }

        static class RowViewHolder extends RecyclerView.ViewHolder {
            final TextView textQuestion;
            final TextView textAnswer;

            RowViewHolder(View itemView) {
                super(itemView);
                textQuestion = itemView.findViewById(R.id.text_preview_question);
                textAnswer = itemView.findViewById(R.id.text_preview_answer);
            }
        }
    }

    /**
     * Argument for this SV.
     */
    public static class Args implements Serializable {
        public String tempFilePath;    // absolute path of temp file copy (file entry) — may be null
        public String suggestedDeckName;
        public Boolean headerDetected; // null = not determined

        public static Args forBlank() {
            return new Args();
        }

        public static Args forFile(File tempFile, String suggestedDeckName,
                                   boolean headerDetected) {
            Args args = new Args();
            args.tempFilePath = tempFile.getAbsolutePath();
            args.suggestedDeckName = suggestedDeckName;
            args.headerDetected = headerDetected;
            return args;
        }

        public static Args of(NavRoute navRoute) {
            if (navRoute != null) {
                return of(navRoute.getRouteArgs());
            }
            return null;
        }

        public static Args of(Serializable serializable) {
            if (serializable instanceof Args) {
                return (Args) serializable;
            }
            return null;
        }
    }
}
