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

package m.co.rh.id.a_flash_deck.base.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalTime;
import java.util.Calendar;

public class NotificationTimeWindowTest {

    private static final String SAME_DAY_FORMAT = "Notification time ( %1$s ~ %2$s )";
    private static final String OVERNIGHT_FORMAT = "Notification time ( %1$s ~ %2$s, next day )";
    private static final String ALL_DAY_TITLE = "Notification time ( All day )";

    @Test
    public void isWithin_sameDayWindow() {
        LocalTime start = LocalTime.of(6, 0);
        LocalTime end = LocalTime.of(21, 0);

        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(5, 59), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(6, 0), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(12, 30), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(21, 0), start, end));
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(21, 1), start, end));
    }

    @Test
    public void isWithin_overnightWindow() {
        LocalTime start = LocalTime.of(22, 0);
        LocalTime end = LocalTime.of(6, 0);

        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(21, 59), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(22, 0), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(5, 59), start, end));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(6, 0), start, end));
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(6, 1), start, end));
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(12, 0), start, end));
    }

    @Test
    public void isWithin_midnightEndingOvernightAndFullDay() {
        LocalTime start20 = LocalTime.of(20, 0);
        LocalTime midnight = LocalTime.of(0, 0);
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(19, 59), start20, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(20, 0), start20, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), start20, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), start20, midnight));
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(0, 1), start20, midnight));

        LocalTime start2359 = LocalTime.of(23, 59);
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(23, 58), start2359, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), start2359, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), start2359, midnight));
        assertFalse(NotificationTimeWindow.isWithin(LocalTime.of(0, 1), start2359, midnight));

        LocalTime end2359 = LocalTime.of(23, 59);
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), midnight, end2359));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(12, 0), midnight, end2359));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), midnight, end2359));
    }

    @Test
    public void isWithin_equalTimes_alwaysTrue() {
        LocalTime midnight = LocalTime.of(0, 0);
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), midnight, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(12, 0), midnight, midnight));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), midnight, midnight));
        assertTrue(NotificationTimeWindow.isAllDay(midnight, midnight));
        assertFalse(NotificationTimeWindow.isOvernight(midnight, midnight));

        LocalTime eightAm = LocalTime.of(8, 0);
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(0, 0), eightAm, eightAm));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(7, 59), eightAm, eightAm));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(8, 0), eightAm, eightAm));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(8, 1), eightAm, eightAm));
        assertTrue(NotificationTimeWindow.isWithin(LocalTime.of(23, 59), eightAm, eightAm));
        assertTrue(NotificationTimeWindow.isAllDay(eightAm, eightAm));
        assertFalse(NotificationTimeWindow.isOvernight(eightAm, eightAm));
    }

    @Test
    public void isOvernight_and_isAllDay_allCategories() {
        // Same-day
        assertFalse(NotificationTimeWindow.isOvernight(LocalTime.of(6, 0), LocalTime.of(21, 0)));
        assertFalse(NotificationTimeWindow.isAllDay(LocalTime.of(6, 0), LocalTime.of(21, 0)));

        // Overnight
        assertTrue(NotificationTimeWindow.isOvernight(LocalTime.of(22, 0), LocalTime.of(6, 0)));
        assertFalse(NotificationTimeWindow.isAllDay(LocalTime.of(22, 0), LocalTime.of(6, 0)));

        // All-day (equal)
        assertFalse(NotificationTimeWindow.isOvernight(LocalTime.of(9, 30), LocalTime.of(9, 30)));
        assertTrue(NotificationTimeWindow.isAllDay(LocalTime.of(9, 30), LocalTime.of(9, 30)));
    }

    @Test
    public void toLocalTime_extractsHourAndMinute() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 22);
        calendar.set(Calendar.MINUTE, 45);
        calendar.set(Calendar.SECOND, 30);
        calendar.set(Calendar.MILLISECOND, 500);

        assertEquals(LocalTime.of(22, 45), NotificationTimeWindow.toLocalTime(calendar.getTime()));
    }

    @Test
    public void formatTitle_sameDay() {
        String title = NotificationTimeWindow.formatTitle(
                LocalTime.of(6, 0),
                LocalTime.of(21, 0),
                "06:00",
                "21:00",
                SAME_DAY_FORMAT,
                OVERNIGHT_FORMAT,
                ALL_DAY_TITLE);

        assertEquals("Notification time ( 06:00 ~ 21:00 )", title);
    }

    @Test
    public void formatTitle_overnight() {
        String title = NotificationTimeWindow.formatTitle(
                LocalTime.of(22, 0),
                LocalTime.of(6, 0),
                "22:00",
                "06:00",
                SAME_DAY_FORMAT,
                OVERNIGHT_FORMAT,
                ALL_DAY_TITLE);

        assertEquals("Notification time ( 22:00 ~ 06:00, next day )", title);
    }

    @Test
    public void formatTitle_allDay() {
        String title = NotificationTimeWindow.formatTitle(
                LocalTime.of(8, 0),
                LocalTime.of(8, 0),
                "08:00",
                "08:00",
                SAME_DAY_FORMAT,
                OVERNIGHT_FORMAT,
                ALL_DAY_TITLE);

        assertEquals("Notification time ( All day )", title);
    }
}
