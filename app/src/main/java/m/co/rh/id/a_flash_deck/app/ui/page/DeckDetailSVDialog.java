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
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import co.rh.id.lib.rx3_utils.subject.SerialBehaviorSubject;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.provider.command.NewDeckCmd;
import m.co.rh.id.a_flash_deck.app.provider.command.UpdateDeckCmd;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.component.AudioService;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.provider.IStatefulViewProvider;
import m.co.rh.id.a_flash_deck.base.rx.RxDisposer;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.anavigator.NavRoute;
import m.co.rh.id.anavigator.StatefulViewDialog;
import m.co.rh.id.anavigator.annotation.NavInject;
import m.co.rh.id.anavigator.component.RequireComponent;
import m.co.rh.id.aprovider.Provider;

public class DeckDetailSVDialog extends StatefulViewDialog<Activity> implements RequireComponent<Provider>, View.OnClickListener, TextWatcher, AdapterView.OnItemSelectedListener {
    private static String TAG = DeckDetailSVDialog.class.getName();

    @NavInject
    private transient NavRoute mNavRoute;
    private transient Provider mSvProvider;
    private transient AppSharedPreferences mAppSharedPreferences;
    private transient RxDisposer mRxDisposer;
    private transient NewDeckCmd mNewDeckCmd;
    private transient ILogger mLogger;
    private transient AudioService mAudioService;
    private Deck mDeck;
    private String mTitle;
    // non-transient so the latest title/name survive process death via serialization
    private SerialBehaviorSubject<String> mTitleSubject;
    private SerialBehaviorSubject<String> mNameSubject;
    private transient EditText mEditTextNewCardsPerDay;
    private transient EditText mEditTextMaxReviewsPerDay;
    private transient View mTtsLanguageContainer;
    private transient Spinner mTtsLanguageSpinner;
    private transient ArrayAdapter<String> mTtsLanguageAdapter;
    private List<Locale> mTtsLocales;
    private boolean mTtsLanguageAvailable;

    public DeckDetailSVDialog() {
        // no need navigator as this will be used as main route and will not be re-used as other SV component
        super(null);
    }

    @Override
    public void provideComponent(Provider provider) {
        mSvProvider = provider.get(IStatefulViewProvider.class);
        mAppSharedPreferences = mSvProvider.get(AppSharedPreferences.class);
        mRxDisposer = mSvProvider.get(RxDisposer.class);
        if (isUpdate()) {
            mNewDeckCmd = mSvProvider.get(UpdateDeckCmd.class);
        } else {
            mNewDeckCmd = mSvProvider.get(NewDeckCmd.class);
        }
        mLogger = mSvProvider.get(ILogger.class);
        mAudioService = mSvProvider.get(AudioService.class);
    }

    @Override
    protected void initState(Activity activity) {
        super.initState(activity);
        mDeck = new Deck();
        mDeck.name = "";
        if (isUpdate()) {
            mDeck = getArgs().getDeck();
        } else {
            // pre-fill the daily study limits of a NEW deck from the global
            // defaults. Stamped ONLY in this create branch on purpose: the
            // update branch shares this state with UpdateDeckCmd, stamping
            // there would reset an existing deck's limits on every edit.
            mDeck.newCardsPerDay = mAppSharedPreferences.getNewCardsPerDay();
            mDeck.maxReviewsPerDay = mAppSharedPreferences.getMaxReviewsPerDay();
        }
        if(isUpdate()){
            mTitle = activity.getString(R.string.title_edit_deck);
        }else{
            mTitle = activity.getString(R.string.title_add_deck);
        }
    }

    @Override
    protected View createView(Activity activity, ViewGroup container) {
        View view = activity.getLayoutInflater().inflate(R.layout.dialog_deck_detail, container, false);
        mTitleSubject = seedSubject(mTitleSubject, mTitle);
        mNameSubject = seedSubject(mNameSubject, mDeck.name);
        TextView textViewTitle = view.findViewById(R.id.text_title);
        EditText editTextName = view.findViewById(R.id.edit_text_name);
        editTextName.addTextChangedListener(this);
        // apply the deck's current limits before attaching the listeners so
        // initialization does not write back
        EditText editTextNewCardsPerDay = view.findViewById(R.id.edit_text_new_cards_per_day);
        editTextNewCardsPerDay.setText(String.valueOf(mDeck.newCardsPerDay));
        editTextNewCardsPerDay.addTextChangedListener(this);
        mEditTextNewCardsPerDay = editTextNewCardsPerDay;
        EditText editTextMaxReviewsPerDay = view.findViewById(R.id.edit_text_max_reviews_per_day);
        editTextMaxReviewsPerDay.setText(String.valueOf(mDeck.maxReviewsPerDay));
        editTextMaxReviewsPerDay.addTextChangedListener(this);
        mEditTextMaxReviewsPerDay = editTextMaxReviewsPerDay;
        Button buttonCancel = view.findViewById(R.id.button_cancel);
        buttonCancel.setOnClickListener(this);
        Button buttonSave = view.findViewById(R.id.button_save);
        buttonSave.setOnClickListener(this);
        mRxDisposer.add("titleChanged", mTitleSubject.getSubject()
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(textViewTitle::setText));
        mRxDisposer.add("nameChanged", mNameSubject.getSubject()
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(editTextName::setText));
        mRxDisposer.add("nameValid",
                mNewDeckCmd.getNameValidation()
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(s -> {
                            if (s.isEmpty()) {
                                editTextName.setError(null);
                            } else {
                                editTextName.setError(s);
                            }
                        }));
        setupTtsLanguageSpinner(activity, view);
        return view;
    }

    @Override
    protected Dialog createDialog(Activity activity) {
        MaterialAlertDialogBuilder materialAlertDialogBuilder = new MaterialAlertDialogBuilder(activity);
        materialAlertDialogBuilder.setCancelable(true);
        materialAlertDialogBuilder.setView(buildView(activity, null));
        return materialAlertDialogBuilder.create();
    }

    @Override
    protected void onCancelDialog(DialogInterface dialog) {
        // intentionally empty: cancel must not touch state; a queued main-thread
        // emission would re-enter afterTextChanged after dispose() released the fields
    }

    @Override
    public void dispose(Activity activity) {
        super.dispose(activity);
        if (mSvProvider != null) {
            mSvProvider.dispose();
            mSvProvider = null;
        }
        mAppSharedPreferences = null;
        mRxDisposer = null;
        mNewDeckCmd = null;
        mNavRoute = null;
        mDeck = null;
        mTitle = null;
        if (mTitleSubject != null) {
            mTitleSubject.getSubject().onComplete();
            mTitleSubject = null;
        }
        if (mNameSubject != null) {
            mNameSubject.getSubject().onComplete();
            mNameSubject = null;
        }
        mEditTextNewCardsPerDay = null;
        mEditTextMaxReviewsPerDay = null;
        mTtsLanguageContainer = null;
        mTtsLanguageSpinner = null;
        mTtsLanguageAdapter = null;
        mTtsLocales = null;
        mTtsLanguageAvailable = false;
    }

    private Args getArgs() {
        return Args.of(mNavRoute);
    }

    private boolean isUpdate() {
        Args args = getArgs();
        return args != null && args.isUpdate();
    }

    private <E extends Serializable> SerialBehaviorSubject<E> seedSubject(
            SerialBehaviorSubject<E> subject, E value) {
        if (subject == null) {
            return new SerialBehaviorSubject<>(value);
        }
        subject.onNext(value);
        return subject;
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        if (id == R.id.button_save) {
            if (mNewDeckCmd.valid(mDeck)) {
                mRxDisposer
                        .add("newDeck", mNewDeckCmd.execute(mDeck)
                                .observeOn(AndroidSchedulers.mainThread())
                                .subscribe((deck, throwable) -> {
                                    Context context = mSvProvider.getContext();
                                    String errorMessage;
                                    String successMessage;
                                    Args args = Args.of(mNavRoute);
                                    if (args != null && args.isUpdate()) {
                                        errorMessage = context.getString(R.string.error_updating_deck);
                                        successMessage = context.getString(R.string.success_updating_deck, deck.name);
                                    } else {
                                        errorMessage = context.getString(R.string.error_adding_new_deck);
                                        successMessage = context.getString(R.string.success_adding_new_deck, deck.name);
                                    }
                                    if (throwable != null) {
                                        mLogger
                                                .e(TAG, errorMessage, throwable);
                                    } else {
                                        mLogger
                                                .i(TAG, successMessage);
                                    }
                                    getNavigator().pop(Result.newResult(deck)); // use pop to dismiss current dialog
                                }));
            }
        } else if (id == R.id.button_cancel) {
            getNavigator().pop();
        }
    }

    @Override
    public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
        // Leave blank
    }

    @Override
    public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
        // Leave blank
    }

    @Override
    public void afterTextChanged(Editable editable) {
        if (mDeck == null || mNewDeckCmd == null) {
            // post-dispose delivery: a queued main-thread emission can
            // invoke this TextWatcher after dispose() released the fields
            return;
        }
        if (mEditTextNewCardsPerDay != null && editable == mEditTextNewCardsPerDay.getText()) {
            mDeck.newCardsPerDay = parseCardLimit(editable.toString());
        } else if (mEditTextMaxReviewsPerDay != null && editable == mEditTextMaxReviewsPerDay.getText()) {
            mDeck.maxReviewsPerDay = parseCardLimit(editable.toString());
        } else {
            mDeck.name = editable.toString();
        }
        mNewDeckCmd.valid(mDeck);
    }

    /**
     * Parses a numeric daily-limit input; a cleared field counts as
     * 0 = unlimited and unparsable intermediate input falls back to 0
     * (inputType is number, so this is only the briefly-cleared state)
     */
    private static int parseCardLimit(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException numberFormatException) {
            return 0;
        }
    }

    @Override
    public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
        if (mDeck == null || !mTtsLanguageAvailable) {
            return;
        }
        if (i == 0) {
            mDeck.ttsLanguage = null;
        } else {
            mDeck.ttsLanguage = mTtsLocales.get(i).toLanguageTag();
        }
    }

    @Override
    public void onNothingSelected(AdapterView<?> adapterView) {
        // Leave blank
    }

    private void setupTtsLanguageSpinner(Activity activity, View view) {
        mTtsLocales = new ArrayList<>();
        mTtsLanguageAdapter = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_item);
        mTtsLanguageAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        mTtsLanguageSpinner = view.findViewById(R.id.spinner_tts_language);
        mTtsLanguageSpinner.setAdapter(mTtsLanguageAdapter);
        mTtsLanguageSpinner.setOnItemSelectedListener(this);
        mTtsLanguageContainer = view.findViewById(R.id.container_tts_language);
        // keep the row hidden until the engine reports itself available
        mTtsLanguageContainer.setVisibility(View.GONE);
        // trigger the lazy engine init, the subscription below populates
        // the spinner once the engine is ready
        mAudioService.getAvailableLanguages();
        mRxDisposer.add("ttsLanguageAvailability",
                mAudioService.getSpeechAvailabilitySubject()
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(this::handleTtsLanguageAvailability));
    }

    private void handleTtsLanguageAvailability(Boolean available) {
        if (mTtsLanguageContainer == null) {
            return;
        }
        if (available) {
            mTtsLanguageAvailable = true;
            updateTtsLanguageEntries();
            mTtsLanguageContainer.setVisibility(View.VISIBLE);
        } else {
            mTtsLanguageAvailable = false;
            mTtsLanguageContainer.setVisibility(View.GONE);
        }
    }

    private void updateTtsLanguageEntries() {
        Context context = mSvProvider.getContext();
        List<Locale> availableLocales = new ArrayList<>(
                mAudioService.getAvailableLanguages());
        Collections.sort(availableLocales, (left, right) ->
                left.getDisplayName().compareToIgnoreCase(right.getDisplayName()));
        mTtsLocales.clear();
        List<String> entries = new ArrayList<>();
        // first entry is always the system default
        mTtsLocales.add(null);
        entries.add(context.getString(R.string.tts_language_system_default));
        for (Locale locale : availableLocales) {
            mTtsLocales.add(locale);
            entries.add(locale.getDisplayName());
        }
        int selectedPosition = 0;
        String savedTtsLanguage = mDeck.ttsLanguage;
        if (savedTtsLanguage != null && !savedTtsLanguage.isEmpty()) {
            selectedPosition = findTtsLanguageIndex(savedTtsLanguage);
            if (selectedPosition < 0) {
                // keep a saved language selectable even when the engine no
                // longer lists it, so the value is not silently lost
                Locale savedLocale = Locale.forLanguageTag(savedTtsLanguage);
                mTtsLocales.add(savedLocale);
                entries.add(savedLocale.getDisplayName());
                selectedPosition = mTtsLocales.size() - 1;
            }
        }
        mTtsLanguageAdapter.clear();
        mTtsLanguageAdapter.addAll(entries);
        mTtsLanguageSpinner.setSelection(selectedPosition, false);
    }

    private int findTtsLanguageIndex(String ttsLanguage) {
        if (ttsLanguage != null) {
            for (int i = 0; i < mTtsLocales.size(); i++) {
                Locale locale = mTtsLocales.get(i);
                if (locale != null && ttsLanguage.equals(locale.toLanguageTag())) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Argument for this Dialog
     */
    public static class Args implements Serializable {
        public static Args forUpdate(Deck deck) {
            Args args = new Args();
            args.mDeck = deck;
            args.mOperation = 1;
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

        private Deck mDeck;
        private byte mOperation;

        private Args() {
        }

        public Deck getDeck() {
            return mDeck;
        }

        public boolean isUpdate() {
            return mOperation == 1;
        }
    }

    /**
     * Result for this dialog
     */
    public static class Result implements Serializable {
        public static Result of(Serializable serializable) {
            if (serializable instanceof Result) {
                return (Result) serializable;
            }
            return null;
        }

        public static Result newResult(Deck deck) {
            Result result = new Result();
            result.mDeck = deck;
            return result;
        }

        private Deck mDeck;

        private Result() {
        }

        public Deck getDeck() {
            return mDeck;
        }
    }
}
