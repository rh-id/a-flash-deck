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

package m.co.rh.id.a_flash_deck.app.ui.component.settings;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.provider.IStatefulViewProvider;
import m.co.rh.id.anavigator.StatefulView;
import m.co.rh.id.anavigator.component.RequireComponent;
import m.co.rh.id.aprovider.Provider;

/**
 * Settings menu for the global study defaults: the daily new-card and
 * review limits pre-filled when the user creates a new deck. 0 = unlimited;
 * existing decks are never changed by these defaults.
 */
public class StudyDefaultsMenuSV extends StatefulView<Activity> implements RequireComponent<Provider>, TextWatcher {

    private transient Provider mSvProvider;
    private transient AppSharedPreferences mAppSharedPreferences;
    private transient EditText mEditTextNewCardsPerDay;
    private transient EditText mEditTextMaxReviewsPerDay;
    // guards the text listeners: the current values are applied BEFORE the
    // listeners are attached so initialization does not write back to the
    // shared preferences
    private transient boolean mIsInitializing;

    @Override
    public void provideComponent(Provider provider) {
        mSvProvider = provider.get(IStatefulViewProvider.class);
        mAppSharedPreferences = mSvProvider.get(AppSharedPreferences.class);
    }

    @Override
    protected View createView(Activity activity, ViewGroup container) {
        View view = activity.getLayoutInflater()
                .inflate(R.layout.menu_study_defaults, container, false);
        mEditTextNewCardsPerDay = view.findViewById(R.id.edit_text_new_cards_per_day);
        mEditTextMaxReviewsPerDay = view.findViewById(R.id.edit_text_max_reviews_per_day);
        mIsInitializing = true;
        mEditTextNewCardsPerDay.setText(
                String.valueOf(mAppSharedPreferences.getNewCardsPerDay()));
        mEditTextMaxReviewsPerDay.setText(
                String.valueOf(mAppSharedPreferences.getMaxReviewsPerDay()));
        mIsInitializing = false;
        mEditTextNewCardsPerDay.addTextChangedListener(this);
        mEditTextMaxReviewsPerDay.addTextChangedListener(this);
        return view;
    }

    @Override
    public void afterTextChanged(Editable editable) {
        if (mIsInitializing || mSvProvider == null
                || mEditTextNewCardsPerDay == null || mEditTextMaxReviewsPerDay == null) {
            return;
        }
        if (editable == mEditTextNewCardsPerDay.getText()) {
            mAppSharedPreferences.setNewCardsPerDay(parseLimit(editable.toString()));
        } else if (editable == mEditTextMaxReviewsPerDay.getText()) {
            mAppSharedPreferences.setMaxReviewsPerDay(parseLimit(editable.toString()));
        }
    }

    /**
     * Parses a numeric limit input; a cleared field counts as 0 = unlimited
     * and unparsable intermediate input falls back to 0 (inputType is
     * number, so this is only the briefly-cleared state). Negative values
     * are clamped to 0 by the preference setters.
     */
    private static int parseLimit(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException numberFormatException) {
            return 0;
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
    public void dispose(Activity activity) {
        super.dispose(activity);
        if (mSvProvider != null) {
            mSvProvider.dispose();
            mSvProvider = null;
        }
        mAppSharedPreferences = null;
        mEditTextNewCardsPerDay = null;
        mEditTextMaxReviewsPerDay = null;
    }
}
