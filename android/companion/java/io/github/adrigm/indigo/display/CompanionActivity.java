// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/** Hosts Android views in the game process without creating an SDL activity. */
public final class CompanionActivity extends Activity {
    private final PanelInput input = new PanelInput();
    private GameDisplays owner;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner = GameDisplays.connect(this);
        if (owner == null) {
            finishAndRemoveTask();
            return;
        }
        View view = owner.createContents(this, false);
        setContentView(view);
        GameDisplays.immerse(getWindow());
        owner.attach(this, view);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        checkDisplay();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        checkDisplay();
    }

    @Override protected void onResume() {
        super.onResume();
        checkDisplay();
    }

    private void checkDisplay() {
        GameDisplays current = GameDisplays.connect(this);
        if (current == null || current != owner) {
            if (owner != null)
                owner.queueRefresh();
            finishAndRemoveTask();
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (owner != null && owner.dispatchPanelKey(event))
            return true;
        if (owner != null && owner.canForwardInput(this) && input.dispatchKey(event))
            return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (owner != null && owner.dispatchPanelMotion(event))
            return true;
        if (owner != null && owner.canForwardInput(this) && input.dispatchMotion(event))
            return true;
        return super.dispatchGenericMotionEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused)
            GameDisplays.immerse(getWindow());
        else {
            input.releaseAll();
            if (owner != null)
                owner.releasePanelFocus();
        }
    }

    @Override protected void onPause() {
        input.releaseAll();
        if (owner != null)
            owner.releasePanelFocus();
        super.onPause();
    }

    void releaseForwardedInput() {
        input.releaseAll();
    }

    @Override protected void onDestroy() {
        if (owner != null)
            owner.detach(this);
        super.onDestroy();
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() {
        if (owner != null)
            owner.closeFromPanel();
        else
            super.onBackPressed();
    }
}
