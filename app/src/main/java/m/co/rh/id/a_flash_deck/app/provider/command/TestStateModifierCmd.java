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

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import m.co.rh.id.a_flash_deck.app.model.GradeResult;
import m.co.rh.id.a_flash_deck.app.model.StartTestResult;
import m.co.rh.id.a_flash_deck.app.provider.component.TestService;
import m.co.rh.id.a_flash_deck.base.entity.Card;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.model.TestState;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderValue;

/**
 * Reactive facade over {@link TestService}: every method wraps the
 * synchronous service call in a {@link Single} subscribed on the shared
 * executor, keeping the exact signatures consumers already use
 * (TestPage, OngoingTestBannerSV, ...). The blocking logic itself lives in
 * the service.
 */
public class TestStateModifierCmd {
    private final ProviderValue<ExecutorService> mExecutorService;
    private final TestService mTestService;

    public TestStateModifierCmd(Provider provider) {
        mExecutorService = provider.lazyGet(ExecutorService.class);
        mTestService = provider.get(TestService.class);
    }

    public Single<TestState> previousCard(TestState testState) {
        return Single.fromCallable(() -> mTestService.previousCard(testState))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    public Single<TestState> nextCard(TestState testState) {
        return Single.fromCallable(() -> mTestService.nextCard(testState))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * Applies the given grade to the current card and records the answer in
     * the test state, a card graded AGAIN is requeued to the end of the test.
     *
     * @return the updated test state, sessionComplete is true when the last
     * card was graded
     */
    public Single<GradeResult> gradeCurrentCard(TestState testState, int grade) {
        return Single.fromCallable(() -> mTestService.gradeCurrentCard(testState, grade))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    public Single<Optional<TestState>> stopActiveTest() {
        return Single.fromCallable(() -> mTestService.stopActiveTest())
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    public Single<TestState> stopTest(TestState testState) {
        return Single.fromCallable(() -> mTestService.stopTest(testState))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * @return any test that is currently running
     */
    public Single<Optional<TestState>> getActiveTest() {
        return Single.fromCallable(() -> mTestService.getActiveTest())
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * Starts a new test with the cards of the given decks.
     * Suspended cards are excluded from the test and the number of excluded
     * cards is reported via {@link StartTestResult#skippedSuspendedCount}.
     *
     * @param testMode the test mode to run, normalized via {@link m.co.rh.id.a_flash_deck.base.util.TestMode#normalize(int)}
     * @return the newly started test state with the excluded suspended count
     * @throws m.co.rh.id.a_flash_deck.base.exception.ValidationException when the deck list is empty or no selectable cards remain
     */
    public Single<StartTestResult> startTest(List<Deck> deckList, int testMode) {
        return Single.fromCallable(() -> mTestService.startTest(deckList, testMode))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * Starts a new test with all due or new cards across all decks, within
     * the per-deck daily study limits.
     *
     * @return the newly started test state
     * @throws m.co.rh.id.a_flash_deck.base.exception.ValidationException if no cards are selectable for study; when
     * selectable cards were held back by the daily limits, the error is
     * error_daily_limit_reached, otherwise error_no_due_cards
     */
    public Single<TestState> startAllDueTest() {
        return Single.fromCallable(() -> mTestService.startAllDueTest())
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * Starts a new test with the due or new cards of the given decks,
     * within the per-deck daily study limits.
     *
     * @return the newly started test state
     * @throws m.co.rh.id.a_flash_deck.base.exception.ValidationException when the deck list is empty or no cards are
     * selectable for study; when selectable cards were held back by the
     * daily limits, the error is error_daily_limit_reached, otherwise
     * error_no_due_cards
     */
    public Single<TestState> startDueTestForDecks(List<Deck> deckList) {
        return Single.fromCallable(() -> mTestService.startDueTestForDecks(deckList))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    /**
     * Starts a new test with the cards of the given ids.
     * Suspended cards are silently excluded from the test.
     *
     * @return the newly started test state
     * @throws m.co.rh.id.a_flash_deck.base.exception.ValidationException when the id list is empty or no selectable cards remain
     */
    public Single<TestState> startTestWithCardIds(List<Long> cardIds) {
        return Single.fromCallable(() -> mTestService.startTestWithCardIds(cardIds))
                .subscribeOn(Schedulers.from(mExecutorService.get()));
    }

    @NonNull
    public TestState prepareTest(List<Card> cardList, int testMode) throws IOException {
        return mTestService.prepareTest(cardList, testMode);
    }

    @NonNull
    public TestState prepareTest(List<Card> dueCards, List<Card> newCards, int testMode) throws IOException {
        return mTestService.prepareTest(dueCards, newCards, testMode);
    }
}
