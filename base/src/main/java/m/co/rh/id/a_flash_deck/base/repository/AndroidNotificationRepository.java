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

package m.co.rh.id.a_flash_deck.base.repository;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import m.co.rh.id.a_flash_deck.base.dao.AndroidNotificationDao;
import m.co.rh.id.a_flash_deck.base.entity.AndroidNotification;

public class AndroidNotificationRepository {
    private static final String SHARED_PREFERENCES_NAME = "AndroidNotificationRepo";

    private SharedPreferences mSharedPreferences;
    private AndroidNotificationDao mAndroidNotificationDao;

    private AtomicInteger mRequestId;
    private String mRequestIdKey;

    public AndroidNotificationRepository(Context context,
                                         AndroidNotificationDao androidNotificationDao) {
        mSharedPreferences = context.getSharedPreferences(
                SHARED_PREFERENCES_NAME, Context.MODE_PRIVATE);
        mAndroidNotificationDao = androidNotificationDao;

        mRequestIdKey = SHARED_PREFERENCES_NAME
                + ".requestId";
        // requestId starts at 1, never 0: the timer group summary posts at
        // GROUP_SUMMARY_ID_NOTIFICATION_TIMER (0) under the same tag
        // GROUP_KEY_NOTIFICATION_TIMER, so a child posted at requestId 0 is
        // replaced by that summary and never shows its body or grade actions
        mRequestId = new AtomicInteger(mSharedPreferences.getInt(mRequestIdKey, 1));
    }

    public synchronized AndroidNotification findByRequestId(int requestId) {
        return mAndroidNotificationDao.findByRequestId(requestId);
    }

    public synchronized AndroidNotification findByGroupTagAndRefId(String groupKey, Long refId) {
        return mAndroidNotificationDao.findByGroupTagAndRefId(groupKey, refId);
    }

    public synchronized List<AndroidNotification> getAll() {
        return mAndroidNotificationDao.getAll();
    }

    public synchronized long countByGroupKey(String groupKey) {
        return mAndroidNotificationDao.countByGroupKey(groupKey);
    }

    public synchronized void insertNotification(AndroidNotification androidNotification) {
        int requestId = mRequestId.getAndIncrement();
        if (requestId == 0) {
            // pre-fix installs can still have 0 stored (fresh counter, no
            // post yet): skip the colliding id; the bumped counter is
            // persisted below so 0 never comes back
            requestId = mRequestId.getAndIncrement();
        }
        androidNotification.requestId = requestId;
        androidNotification.id = mAndroidNotificationDao.insert(androidNotification);
        mSharedPreferences.edit().putInt(mRequestIdKey, mRequestId.get())
                .commit();
    }

    public synchronized void deleteNotificationByRequestId(int requestId) {
        mAndroidNotificationDao.deleteByRequestId(requestId);
    }

    public synchronized void deleteNotification(AndroidNotification androidNotification) {
        mAndroidNotificationDao.delete(androidNotification);
    }
}
