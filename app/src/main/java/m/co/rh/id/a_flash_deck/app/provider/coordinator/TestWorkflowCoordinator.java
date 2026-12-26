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

package m.co.rh.id.a_flash_deck.app.provider.coordinator;

import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.app.model.StartTestResult;
import m.co.rh.id.a_flash_deck.app.provider.component.TestService;
import m.co.rh.id.a_flash_deck.app.ui.page.DeckSelectPage;
import m.co.rh.id.a_flash_deck.app.ui.page.TestModeSelectPage;
import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;
import m.co.rh.id.a_flash_deck.base.constants.Routes;
import m.co.rh.id.a_flash_deck.base.entity.Deck;
import m.co.rh.id.a_flash_deck.base.exception.ValidationException;
import m.co.rh.id.a_flash_deck.base.model.TestState;
import m.co.rh.id.a_flash_deck.bot.entity.SuggestedCard;
import m.co.rh.id.a_flash_deck.bot.provider.command.DeleteSuggestedCardCmd;
import m.co.rh.id.a_flash_deck.bot.provider.notifier.SuggestedCardChangeNotifier;
import m.co.rh.id.anavigator.component.INavigator;
import m.co.rh.id.aprovider.Provider;

/**
 * Coordinator for test-related workflows.
 * Rx-free: blocking test-state work runs on the shared ExecutorService via
 * {@link BaseCoordinator#submit(Callable)}, UI actions are posted back
 * through the main-looper Handler. Plain Java class (NOT a StatefulView).
 * Registered in StatefulViewProviderModule so each page/dialog provider
 * gets its own instance that is disposed together with the page/dialog.
 */
public class TestWorkflowCoordinator extends BaseCoordinator {
    private static final String TAG = TestWorkflowCoordinator.class.getName();

    private final TestService mTestService;
    private final AppSharedPreferences mAppSharedPreferences;
    private final SuggestedCardChangeNotifier mSuggestedCardChangeNotifier;
    private final DeleteSuggestedCardCmd mDeleteSuggestedCardCmd;

    public TestWorkflowCoordinator(Provider provider) {
        super(provider);
        mTestService = provider.get(TestService.class);
        mAppSharedPreferences = provider.get(AppSharedPreferences.class);
        mSuggestedCardChangeNotifier = provider.get(SuggestedCardChangeNotifier.class);
        mDeleteSuggestedCardCmd = provider.get(DeleteSuggestedCardCmd.class);
    }

    /**
     * Continuation of a test-start flow; the framework hands the callback's
     * navigator to the confirmed branches, so the continuation always
     * receives the navigator it should keep pushing on.
     */
    private interface FlowContinuation {
        void run(INavigator navigator);
    }

    /**
     * Starts the test flow with deck selection.
     */
    public void startTestFlow(INavigator navigator) {
        confirmNoActiveTestThen(navigator,
                navigator1 -> stopActiveTestThen(navigator1,
                        TestWorkflowCoordinator.this::startDeckSelectTestFlow),
                this::startDeckSelectTestFlow);
    }

    /**
     * Starts a new test with all due (and new) cards across all decks, without deck selection.
     */
    public void startDueTestFlow(INavigator navigator) {
        confirmNoActiveTestThen(navigator,
                navigator1 -> stopActiveTestThen(navigator1,
                        TestWorkflowCoordinator.this::startDirectDueTestFlow),
                this::startDirectDueTestFlow);
    }

    /**
     * Starts a new test with the due (and new) cards of the given decks, without deck selection.
     */
    public void startDueTestForDecksFlow(INavigator navigator, List<Deck> decks) {
        confirmNoActiveTestThen(navigator,
                navigator1 -> stopActiveTestThen(navigator1,
                        navigator2 -> startDirectDueTestForDecksFlow(navigator2, decks)),
                navigator1 -> startDirectDueTestForDecksFlow(navigator1, decks));
    }

    /**
     * Starts a new test with the given held-back card ids, the
     * "Study more (N held back)" action of the test summary dialog. The ids
     * were captured at summary-open time from the limited study selection
     * and are never re-queried on click. Same active-test confirm guard as
     * the other flows.
     */
    public void startHeldBackTestFlow(INavigator navigator, List<Long> cardIds) {
        confirmNoActiveTestThen(navigator,
                navigator1 -> startHeldBackTestAfterStop(navigator1, cardIds),
                navigator1 -> startHeldBackTestDirectFlow(navigator1, cardIds));
    }

    /**
     * Stops the active test and starts the held-back card test with the
     * given ids in one background step (the old stop + flatMap chain).
     * Errors are only logged (error_starting_test), no dialog.
     */
    private void startHeldBackTestAfterStop(INavigator navigator, List<Long> cardIds) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.stopActiveTest();
                mTestService.startTestWithCardIds(cardIds);
                mainAction = () -> navigator.push(Routes.TEST);
            } catch (Exception e) {
                Throwable cause1 = e.getCause() != null ? e.getCause() : e;
                String errorMessage = getString(R.string.error_starting_test);
                mainAction = () -> mLogger.e(TAG, errorMessage, cause1);
            }
            return mainAction;
        });
    }

    /**
     * Starts the held-back card test directly (no active test running).
     */
    private void startHeldBackTestDirectFlow(INavigator navigator, List<Long> cardIds) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.startTestWithCardIds(cardIds);
                mainAction = () -> navigator.push(Routes.TEST);
            } catch (Exception e) {
                Throwable cause1 = e.getCause() != null ? e.getCause() : e;
                String errorMessage = getString(R.string.error_starting_test);
                mainAction = () -> mLogger.e(TAG, errorMessage, cause1);
            }
            return mainAction;
        });
    }

    /**
     * Starts the test flow with suggested cards (flash bot).
     */
    public void startTestWithSuggestionsFlow(INavigator navigator) {
        confirmNoActiveTestThen(navigator,
                this::startSuggestedTestAfterStop,
                this::startSuggestedTestDirectFlow);
    }

    /**
     * Stops the active test, then collects the suggested card ids and starts
     * a test with them in one background step. On success the test page is
     * pushed and all suggested cards are deleted.
     */
    private void startSuggestedTestAfterStop(INavigator navigator) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.stopActiveTest();
                List<Long> cardIds = buildSuggestedCardIds();
                mTestService.startTestWithCardIds(cardIds);
                mainAction = () -> {
                    navigator.push(Routes.TEST);
                    mDeleteSuggestedCardCmd.executeDeleteAll();
                };
            } catch (Exception e) {
                Throwable cause1 = e.getCause() != null ? e.getCause() : e;
                String errorMessage = getString(R.string.error_starting_test);
                mainAction = () -> mLogger.e(TAG, errorMessage, cause1);
            }
            return mainAction;
        });
    }

    /**
     * Starts a test with the suggested cards directly (no active test
     * running). On success the test page is pushed and all suggested cards
     * are deleted.
     */
    private void startSuggestedTestDirectFlow(INavigator navigator) {
        submit(() -> {
            Runnable mainAction;
            try {
                List<Long> cardIds = buildSuggestedCardIds();
                mTestService.startTestWithCardIds(cardIds);
                mainAction = () -> {
                    navigator.push(Routes.TEST);
                    mDeleteSuggestedCardCmd.executeDeleteAll();
                };
            } catch (Exception e) {
                Throwable cause1 = e.getCause() != null ? e.getCause() : e;
                String errorMessage = getString(R.string.error_starting_test);
                mainAction = () -> mLogger.e(TAG, errorMessage, cause1);
            }
            return mainAction;
        });
    }

    /**
     * Collects the card ids of the current suggested cards (flash bot).
     */
    private List<Long> buildSuggestedCardIds() {
        List<SuggestedCard> suggestedCardList = mSuggestedCardChangeNotifier.getSuggestedCard();
        List<Long> cardIds = new ArrayList<>();
        if (!suggestedCardList.isEmpty()) {
            for (SuggestedCard suggestedCard : suggestedCardList) {
                cardIds.add(suggestedCard.cardId);
            }
        }
        return cardIds;
    }

    /**
     * Shared active-test guard: checks for a running test in the background,
     * shows the error dialog + logs when the check fails, pushes the confirm
     * boolean dialog when a test is running (the confirmed flow runs only on
     * a positive answer) and continues directly otherwise.
     */
    private void confirmNoActiveTestThen(INavigator navigator,
                                         FlowContinuation confirmedFlow,
                                         FlowContinuation directFlow) {
        submit(() -> {
            Runnable mainAction;
            try {
                Optional<TestState> activeTestOpt = mTestService.getActiveTest();
                mainAction = () -> {
                    if (activeTestOpt.isPresent()) {
                        pushActiveTestConfirmDialog(navigator, confirmedFlow);
                    } else {
                        directFlow.run(navigator);
                    }
                };
            } catch (Exception e) {
                Throwable throwable = e;
                mainAction = () -> showErrorAndLog(navigator, throwable);
            }
            return mainAction;
        });
    }

    /**
     * Pushes the "a test is running, start a new one?" boolean dialog; on
     * confirmation the given flow continues with the dialog callback's
     * navigator.
     */
    private void pushActiveTestConfirmDialog(INavigator navigator,
                                             FlowContinuation confirmedFlow) {
        String title = getString(R.string.title_confirm);
        String content = getString(R.string.test_session_exist_confirm_start_new);
        navigator.push(Routes.COMMON_BOOLEAN_DIALOG,
                mCommonNavConfig.args_commonBooleanDialog(title, content),
                (navigator1, navRoute, activity, currentView) -> {
                    if (mCommonNavConfig.result_commonBooleanDialog(navRoute)) {
                        confirmedFlow.run(navigator1);
                    }
                });
    }

    /**
     * Stops the active test in the background, then continues with the given
     * flow on the main thread; errors show the error dialog and are logged.
     */
    private void stopActiveTestThen(INavigator navigator, FlowContinuation continuation) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.stopActiveTest();
                mainAction = () -> continuation.run(navigator);
            } catch (Exception e) {
                Throwable throwable = e;
                mainAction = () -> showErrorAndLog(navigator, throwable);
            }
            return mainAction;
        });
    }

    /**
     * Shows the error dialog (same title as the old Rx branches) and logs
     * the throwable, both on the main thread.
     */
    private void showErrorAndLog(INavigator navigator, Throwable throwable) {
        showErrorDialog(navigator, R.string.title_error, throwable.getMessage());
        mLogger.e(TAG, throwable.getMessage(), throwable);
    }

    /**
     * Internal method to handle deck selection and test mode selection
     * before starting the test.
     */
    private void startDeckSelectTestFlow(INavigator navigator) {
        navigator.push(Routes.DECK_SELECT_PAGE, DeckSelectPage.Args.multiSelectMode(),
                (navigator1, navRoute, activity, currentView) -> {
                    DeckSelectPage.Result result = DeckSelectPage.Result.of(navRoute.getRouteResult());
                    if (result != null) {
                        navigator1.push(Routes.TEST_MODE_SELECT_PAGE,
                                (navigator2, navRoute1, activity1, currentView1) -> {
                                    TestModeSelectPage.Result testModeResult =
                                            TestModeSelectPage.Result.of(navRoute1.getRouteResult());
                                    if (testModeResult != null) {
                                        int testMode = testModeResult.getTestMode();
                                        // remember the choice for the direct due-test flows
                                        mAppSharedPreferences.setLastTestMode(testMode);
                                        startDeckTest(navigator2,
                                                result.getSelectedDeck(), testMode);
                                    }
                                });
                    }
                });
    }

    /**
     * Starts the test with the selected decks using the chosen test mode.
     * A ValidationException re-prompts the deck selection exactly as before,
     * other errors are logged and a skipped-suspended toast is shown on
     * success.
     */
    private void startDeckTest(INavigator navigator,
                               ArrayList<Deck> deckArrayList, int testMode) {
        submit(() -> {
            Runnable mainAction;
            try {
                StartTestResult startTestResult =
                        mTestService.startTest(deckArrayList, testMode);
                mainAction = () -> {
                    if (startTestResult.skippedSuspendedCount > 0) {
                        Toast.makeText(mAppContext,
                                getString(R.string.test_suspended_cards_skipped, startTestResult.skippedSuspendedCount),
                                Toast.LENGTH_SHORT).show();
                    }
                    navigator.push(Routes.TEST);
                };
            } catch (Exception e) {
                Throwable cause = e.getCause();
                if (cause == null) {
                    cause = e;
                }
                if (cause instanceof ValidationException) {
                    String message = cause.getMessage();
                    mainAction = () -> navigator.push(Routes.COMMON_MESSAGE_DIALOG,
                            mCommonNavConfig.args_commonMessageDialog(
                                    getString(R.string.title_error), message),
                            (navigator2, navRoute1, activity1, currentView1) ->
                                    startDeckSelectTestFlow(navigator2));
                } else {
                    String errorMessage = getString(R.string.error_starting_test);
                    mainAction = () -> mLogger.e(TAG, errorMessage, e);
                }
            }
            return mainAction;
        });
    }

    /**
     * Starts a new test directly with the due (and new) cards of the given decks, without deck selection.
     */
    private void startDirectDueTestForDecksFlow(INavigator navigator, List<Deck> decks) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.startDueTestForDecks(decks);
                mainAction = () -> navigator.push(Routes.TEST);
            } catch (Exception e) {
                Throwable cause = e.getCause();
                if (cause == null) {
                    cause = e;
                }
                if (cause instanceof ValidationException) {
                    String message = cause.getMessage();
                    mainAction = () -> showErrorDialog(navigator, R.string.title_error, message);
                } else {
                    String errorMessage = getString(R.string.error_starting_test);
                    mainAction = () -> mLogger.e(TAG, errorMessage, e);
                }
            }
            return mainAction;
        });
    }

    /**
     * Starts a new test directly with all due (and new) cards across all decks, without deck selection.
     */
    private void startDirectDueTestFlow(INavigator navigator) {
        submit(() -> {
            Runnable mainAction;
            try {
                mTestService.startAllDueTest();
                mainAction = () -> navigator.push(Routes.TEST);
            } catch (Exception e) {
                Throwable cause = e.getCause();
                if (cause == null) {
                    cause = e;
                }
                if (cause instanceof ValidationException) {
                    String message = cause.getMessage();
                    mainAction = () -> showErrorDialog(navigator, R.string.title_error, message);
                } else {
                    String errorMessage = getString(R.string.error_starting_test);
                    mainAction = () -> mLogger.e(TAG, errorMessage, e);
                }
            }
            return mainAction;
        });
    }
}
