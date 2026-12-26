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

package m.co.rh.id.a_flash_deck.app.util;

import org.junit.Test;

import m.co.rh.id.a_flash_deck.base.component.AppSharedPreferences;

import static org.junit.Assert.assertEquals;

/**
 * Unit tests for OpenLinkPolicy covering both "Open links in" modes
 * with a Custom Tabs-capable browser available or not, plus the defensive
 * fallbacks for an empty package name and an unknown stored mode.
 */
public class OpenLinkPolicyTest {

    private static final String A_CUSTOM_TABS_BROWSER = "com.example.customtabs.browser";

    @Test
    public void testDefaultBrowserModeAlwaysOpensPlainBrowser() {
        // mode preference wins even when a supporting browser IS installed
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(AppSharedPreferences.MODE_DEFAULT_BROWSER,
                        A_CUSTOM_TABS_BROWSER));
        // and of course without one
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(AppSharedPreferences.MODE_DEFAULT_BROWSER, null));
    }

    @Test
    public void testCustomTabsModeOpensCustomTabsWhenProviderAvailable() {
        assertEquals(OpenLinkPolicy.Decision.OPEN_CUSTOM_TAB,
                OpenLinkPolicy.decide(AppSharedPreferences.MODE_CUSTOM_TABS,
                        A_CUSTOM_TABS_BROWSER));
    }

    @Test
    public void testCustomTabsModeFallsBackWhenNoProviderAvailable() {
        // CustomTabsClient.getPackageName returns null when no installed browser
        // declares Custom Tabs support: fall back unconditionally, never fail
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(AppSharedPreferences.MODE_CUSTOM_TABS, null));
        // defensive: treat an empty package name the same as none
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(AppSharedPreferences.MODE_CUSTOM_TABS, ""));
    }

    @Test
    public void testUnknownModeFallsBackToDefaultBrowser() {
        // a corrupt or future pref value must never make links unopenable
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(-1, A_CUSTOM_TABS_BROWSER));
        assertEquals(OpenLinkPolicy.Decision.OPEN_DEFAULT_BROWSER,
                OpenLinkPolicy.decide(99, A_CUSTOM_TABS_BROWSER));
    }
}
