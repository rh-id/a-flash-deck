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

import java.time.LocalTime;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public final class NotificationTimeWindow {
    private NotificationTimeWindow() {
    }

    public static boolean isWithin(LocalTime current, LocalTime start, LocalTime end) {
        if (start.equals(end)) {
            return true;
        }
        if (start.isBefore(end)) {
            return !current.isBefore(start) && !current.isAfter(end);
        }
        return !current.isBefore(start) || !current.isAfter(end);
    }

    public static boolean isOvernight(LocalTime start, LocalTime end) {
        return start.isAfter(end);
    }

    public static boolean isAllDay(LocalTime start, LocalTime end) {
        return start.equals(end);
    }

    public static LocalTime toLocalTime(Date date) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(date);
        return LocalTime.of(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE));
    }

    public static String formatTitle(
            LocalTime start,
            LocalTime end,
            String startText,
            String endText,
            String sameDayFormat,
            String overnightFormat,
            String allDayTitle) {
        if (isAllDay(start, end)) {
            return allDayTitle;
        }
        if (isOvernight(start, end)) {
            return String.format(Locale.getDefault(), overnightFormat, startText, endText);
        }
        return String.format(Locale.getDefault(), sameDayFormat, startText, endText);
    }
}
