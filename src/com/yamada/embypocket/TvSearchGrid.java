package com.yamada.embypocket;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.GridView;

/**
 * GridView with focusable result cards. AbsListView normally treats its items as
 * selection rows, which can move the selector while the D-pad focus stays on a
 * card that is about to scroll away. This grid moves focus itself, so every
 * directional press lands on the neighbouring card and keeps the focused card
 * visible.
 */
final class TvSearchGrid extends GridView {
    private View upTarget;

    TvSearchGrid(Context context) {
        super(context);
    }

    void setUpTarget(View target) {
        upTarget = target;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                View focus = getFocusedChild();
                if (focus != null) {
                    int position = getPositionForView(focus);
                    if (position >= 0 && move(position, code)) return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean move(int position, int code) {
        int columns = Math.max(1, getNumColumns());
        int target;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int column = position % columns;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && column == 0) return true;
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && column == columns - 1) return true;
            target = position + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
        } else {
            target = position + (code == KeyEvent.KEYCODE_DPAD_DOWN ? columns : -columns);
            if (target < 0) {
                if (upTarget != null) upTarget.requestFocus();
                return true;
            }
        }
        if (target < 0 || target >= getCount()) return true;
        focusPosition(target);
        return true;
    }

    private void focusPosition(final int position) {
        setSelection(position);
        final ViewTreeObserver observer = getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                if (!isAttachedToWindow()) return true;
                View child = getChildAt(position - getFirstVisiblePosition());
                if (child != null && child.isFocusable()) child.requestFocus();
                return true;
            }
        });
    }
}
