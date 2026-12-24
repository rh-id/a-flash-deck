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

package m.co.rh.id.a_flash_deck.app.provider.command;

import android.content.Context;

import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.core.BackpressureStrategy;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.subjects.BehaviorSubject;
import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.base.dao.DeckDao;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.provider.notifier.DeckChangeNotifier;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.aprovider.Provider;

public class NewDeckCmd {
    protected Context mAppContext;
    protected ExecutorService mExecutorService;
    protected DeckChangeNotifier mDeckChangeNotifier;
    protected ILogger mLogger;
    protected DeckDao mDeckDao;
    protected final BehaviorSubject<String> mNameValidationSubject;

    public NewDeckCmd(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mDeckChangeNotifier = provider.get(DeckChangeNotifier.class);
        mExecutorService = provider.get(ExecutorService.class);
        mLogger = provider.get(ILogger.class);
        mDeckDao = provider.get(DeckDao.class);
        mNameValidationSubject = BehaviorSubject.create();
    }

    public boolean valid(Deck deck) {
        boolean valid = false;
        if (deck != null) {
            if (deck.name == null || deck.name.isEmpty() || deck.name.trim().isEmpty()) {
                mNameValidationSubject.onNext(mAppContext.getString(R.string.name_is_required));
            } else if (deck.newCardsPerDay < 0 || deck.maxReviewsPerDay < 0) {
                mNameValidationSubject.onNext(mAppContext.getString(R.string.error_invalid_card_limit));
            } else {
                valid = true;
                mNameValidationSubject.onNext("");
            }
        }
        return valid;
    }

    public Single<Deck> execute(Deck deck) {
        return Single.fromCallable(() -> {
                    mDeckDao.insertDeck(deck);
                    mDeckChangeNotifier.deckAdded(deck);
                    return deck;
                })
                .subscribeOn(Schedulers.from(mExecutorService));
    }

    // validation message
    public Flowable<String> getNameValidation() {
        return Flowable.fromObservable(mNameValidationSubject, BackpressureStrategy.BUFFER);
    }
}
