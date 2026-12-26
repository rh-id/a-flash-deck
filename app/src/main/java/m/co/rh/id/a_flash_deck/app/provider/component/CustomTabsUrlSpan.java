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

import android.app.Activity;
import android.text.style.URLSpan;
import android.view.View;

import m.co.rh.id.a_flash_deck.base.util.UiUtils;

/**
 * A {@link URLSpan} that routes taps through {@link LinkOpener#openLink(Activity, String)}
 * so links inside HTML text and Linkified text views honor the
 * "Open links in" preference instead of firing a raw ACTION_VIEW.
 * <p>
 * Subclassing URLSpan (rather than swapping in a generic ClickableSpan) keeps the
 * platform link semantics: TalkBack still announces the text as a link and
 * activates it with the standard double-tap.
 */
public class CustomTabsUrlSpan extends URLSpan {

    private final LinkOpener mLinkOpener;

    public CustomTabsUrlSpan(String url, LinkOpener linkOpener) {
        super(url);
        mLinkOpener = linkOpener;
    }

    @Override
    public void onClick(View widget) {
        Activity activity = UiUtils.getActivity(widget);
        if (activity != null) {
            // the preference is read inside openLink at CLICK time, never when
            // the span was attached, so a settings change applies immediately
            mLinkOpener.openLink(activity, getURL());
        } else {
            // no activity behind the view (defensive): keep the platform behavior
            super.onClick(widget);
        }
    }
}
