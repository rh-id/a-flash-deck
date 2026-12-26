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

package m.co.rh.id.a_flash_deck.app.provider;

import android.app.Application;

import m.co.rh.id.a_flash_deck.app.provider.component.AnkiExporter;
import m.co.rh.id.a_flash_deck.app.provider.component.AnkiImporter;
import m.co.rh.id.a_flash_deck.app.provider.component.AppNotificationHandler;
import m.co.rh.id.a_flash_deck.app.provider.component.AppShortcutHandler;
import m.co.rh.id.a_flash_deck.app.provider.component.ExportImportService;
import m.co.rh.id.a_flash_deck.app.provider.component.LinkOpener;
import m.co.rh.id.a_flash_deck.app.provider.component.PasteImportQueue;
import m.co.rh.id.a_flash_deck.app.provider.coordinator.ExportImportCoordinator;
import m.co.rh.id.a_flash_deck.app.provider.coordinator.TestWorkflowCoordinator;
import m.co.rh.id.a_flash_deck.app.provider.component.TestService;
import m.co.rh.id.a_flash_deck.app.widget.WidgetUpdateScheduler;
import m.co.rh.id.a_flash_deck.ai.provider.AiProviderModule;
import m.co.rh.id.a_flash_deck.base.provider.BaseProviderModule;
import m.co.rh.id.a_flash_deck.base.provider.IStatefulViewProvider;
import m.co.rh.id.a_flash_deck.base.provider.RxProviderModule;
import m.co.rh.id.a_flash_deck.bot.provider.BotProviderModule;
import m.co.rh.id.aprovider.Provider;
import m.co.rh.id.aprovider.ProviderModule;
import m.co.rh.id.aprovider.ProviderRegistry;

public class AppProviderModule implements ProviderModule {

    private Application mApplication;

    public AppProviderModule(Application application) {
        mApplication = application;
    }

    @Override
    public void provides(ProviderRegistry providerRegistry, Provider provider) {
        providerRegistry.registerModule(new BaseProviderModule());
        providerRegistry.registerModule(new CommandProviderModule());
        providerRegistry.registerModule(new RxProviderModule());
        providerRegistry.registerModule(new BotProviderModule());
        providerRegistry.registerModule(new AiProviderModule());

        providerRegistry.registerPool(IStatefulViewProvider.class, () -> new StatefulViewProvider(provider));
        providerRegistry.registerLazy(TestService.class, () -> new TestService(provider));
        // eager (registerAsync), and right after construction the handler
        // kicks off reconcileStaleNotifications(): stale android_notification
        // rows are swept once at app start, before any timer notification can
        // be posted. The sweep runs on the shared executor under the handler's
        // own lock, which makes it mutually exclusive with post/grade and thus
        // closes the insert-before-notify race; nothing blocks construction.
        providerRegistry.registerAsync(AppNotificationHandler.class, () -> {
            AppNotificationHandler appNotificationHandler = new AppNotificationHandler(provider);
            appNotificationHandler.reconcileStaleNotifications();
            return appNotificationHandler;
        });
        providerRegistry.registerAsync(AppShortcutHandler.class, () -> new AppShortcutHandler(provider));
        providerRegistry.registerLazy(AnkiImporter.class, () -> new AnkiImporter(provider));
        providerRegistry.registerLazy(AnkiExporter.class, () -> new AnkiExporter(provider));
        providerRegistry.registerLazy(ExportImportService.class, () -> new ExportImportService(provider));
        // app-scoped: coordinator flows (including ones that wait for user
        // interaction mid-flow) must outlive the page or dialog that started
        // them; dispose only happens at app teardown
        providerRegistry.registerLazy(ExportImportCoordinator.class,
                () -> new ExportImportCoordinator(provider));
        providerRegistry.registerLazy(TestWorkflowCoordinator.class,
                () -> new TestWorkflowCoordinator(provider));
        // holds paste-cards ACTION_VIEW requests until HomePage subscribes
        // (cold-start deferral, see PasteImportQueue)
        providerRegistry.registerLazy(PasteImportQueue.class, PasteImportQueue::new);
        // eager (registerAsync): the scheduler's notifier subscriptions must be
        // live without anyone calling get() first, so every deck/card/test
        // change refreshes the due-count widget even with no UI open
        providerRegistry.registerAsync(WidgetUpdateScheduler.class, () -> new WidgetUpdateScheduler(provider));
        providerRegistry.registerLazy(LinkOpener.class, () -> new LinkOpener(provider));

        // it is safer to register navigator last in case it needs dependency from all above, provider can be passed here
        providerRegistry.register(NavigatorProvider.class, () -> new NavigatorProvider(mApplication, provider));
    }
}
