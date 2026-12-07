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

package m.co.rh.id.a_flash_deck.app.provider.component;

import android.content.res.Configuration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * JVM-level check of the night-mode text color picking for the timer
 * notification's custom view: RemoteViews cannot resolve theme attributes,
 * so the helper must return a readable light-shade color for anything that
 * is not explicitly night and the dark-shade color only for
 * {@code UI_MODE_NIGHT_YES}.
 */
public class AppNotificationHandlerTest {

    @Test
    public void pickNotificationTextColor_followsNightMode() {
        int lightColor = AppNotificationHandler.pickNotificationTextColor(
                Configuration.UI_MODE_NIGHT_NO);
        int darkColor = AppNotificationHandler.pickNotificationTextColor(
                Configuration.UI_MODE_NIGHT_YES);
        assertNotEquals(lightColor, darkColor);

        // not explicitly night (light mode, unspecified) -> light shade color
        assertEquals(lightColor, AppNotificationHandler.pickNotificationTextColor(
                Configuration.UI_MODE_NIGHT_UNDEFINED));
        assertEquals(lightColor, AppNotificationHandler.pickNotificationTextColor(
                Configuration.UI_MODE_NIGHT_NO));

        // night bit set among unrelated uiMode bits still picks the dark
        // shade color (the helper must mask before comparing)
        assertEquals(darkColor, AppNotificationHandler.pickNotificationTextColor(
                Configuration.UI_MODE_NIGHT_YES | 0x1));
    }
}
