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

import android.content.Context;
import android.os.Handler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import m.co.rh.id.a_flash_deck.R;
import m.co.rh.id.a_flash_deck.base.constants.Routes;
import m.co.rh.id.a_flash_deck.base.provider.navigator.CommonNavConfig;
import m.co.rh.id.alogger.ILogger;
import m.co.rh.id.anavigator.component.INavigator;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderDisposable;

/**
 * Base class for app-scoped coordinators: resolves the shared dependencies
 * (app context, logger, common navigation config, executor, main-looper
 * handler) from the provider and tracks in-flight background work.
 * <p>
 * Coordinators are registered app-scoped (AppProviderModule), so their
 * flows — including ones that wait for user interaction mid-flow — always
 * outlive the page or dialog that started them. Subclasses run background
 * work through {@link #submit(Callable)}: the callable computes and returns
 * a main-thread action (or null for none), which is posted through the
 * main-looper handler. Accepted work always runs to completion and delivers
 * its main action; {@link #dispose(Context)} (app teardown) rejects new
 * submissions and cancels whatever is still in flight.
 */
public abstract class BaseCoordinator implements ProviderDisposable {

    protected final Context mAppContext;
    protected final ILogger mLogger;
    protected final CommonNavConfig mCommonNavConfig;
    protected final ExecutorService mExecutorService;
    protected final Handler mHandler;
    // app teardown state: submissions are rejected once dispose starts
    private final AtomicBoolean mDisposed = new AtomicBoolean(false);
    // background tasks whose results have not landed on main yet
    private final List<Future<?>> mPendingFutures =
            Collections.synchronizedList(new ArrayList<>());

    protected BaseCoordinator(Provider provider) {
        mAppContext = provider.getContext().getApplicationContext();
        mLogger = provider.get(ILogger.class);
        mCommonNavConfig = provider.get(CommonNavConfig.class);
        mExecutorService = provider.get(ExecutorService.class);
        // main-looper handler, registered in BaseProviderModule
        mHandler = provider.get(Handler.class);
    }

    protected boolean isDisposed() {
        return mDisposed.get();
    }

    protected String getString(int resId) {
        return mAppContext.getString(resId);
    }

    protected String getString(int resId, Object... formatArgs) {
        return mAppContext.getString(resId, formatArgs);
    }

    /**
     * Pushes the common message dialog with the error title.
     */
    protected void showErrorDialog(INavigator navigator, String message) {
        showErrorDialog(navigator, R.string.error, message);
    }

    /**
     * Pushes the common message dialog with the given title resource.
     */
    protected void showErrorDialog(INavigator navigator, int titleResId, String message) {
        navigator.push(Routes.COMMON_MESSAGE_DIALOG,
                mCommonNavConfig.args_commonMessageDialog(getString(titleResId), message));
    }

    /**
     * Runs background work on the executor and posts the callable's returned
     * main-thread action through the main-looper handler. The callable must
     * catch its own exceptions and return the matching UI action (success or
     * error dialog); anything that still escapes is only logged.
     * Submissions after {@link #dispose(Context)} (app teardown) are
     * rejected; accepted tasks always run and their main action is always
     * delivered.
     */
    protected void submit(Callable<Runnable> background) {
        if (isDisposed()) {
            return;
        }
        // prune futures that already finished so the pending list stays tiny
        synchronized (mPendingFutures) {
            mPendingFutures.removeIf(Future::isDone);
        }
        try {
            AtomicReference<Future<?>> futureRef = new AtomicReference<>();
            Future<?> future = mExecutorService.submit(() -> {
                try {
                    Runnable mainAction = null;
                    try {
                        mainAction = background.call();
                    } catch (Exception e) {
                        // last-resort guard, unexpected errors are only logged
                        mLogger.e(getClass().getName(), e.getMessage(), e);
                    }
                    Runnable actionToPost = mainAction;
                    // always deliver: once accepted, the result lands on main
                    // even when dispose began meanwhile
                    if (actionToPost != null) {
                        mHandler.post(actionToPost::run);
                    }
                } finally {
                    Future<?> self = futureRef.get();
                    if (self != null) {
                        mPendingFutures.remove(self);
                    }
                }
            });
            futureRef.set(future);
            mPendingFutures.add(future);
        } catch (RejectedExecutionException e) {
            mLogger.e(getClass().getName(), "Failed to submit coordinator work", e);
        }
    }

    /**
     * App teardown: rejects new submissions and cancels whatever is still in
     * flight. App-scoped coordinators only reach this at app teardown, so
     * normal page/dialog lifecycles never cancel their flows.
     */
    @Override
    public void dispose(Context context) {
        mDisposed.set(true);
        synchronized (mPendingFutures) {
            for (Future<?> future : mPendingFutures) {
                future.cancel(false);
            }
            mPendingFutures.clear();
        }
    }
}
