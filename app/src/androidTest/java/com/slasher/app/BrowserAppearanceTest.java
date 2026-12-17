// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class BrowserAppearanceTest {
    @Test public void navigationAndMediaActionsFitTheWindow() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent launch = new Intent(context, BrowserActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("url", "https://example.invalid/");
        try (ActivityScenario<BrowserActivity> scenario = ActivityScenario.launch(launch)) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                View content = activity.findViewById(android.R.id.content);
                ArrayList<View> targets = new ArrayList<>();
                content.findViewsWithText(targets, "Endereço do site", View.FIND_VIEWS_WITH_TEXT);
                // EditText does not report hints on every WebView/API combination.
                if (targets.isEmpty()) {
                    for (View view : content.getFocusables(View.FOCUS_FORWARD))
                        if (view instanceof EditText) targets.add(view);
                }
                assertEquals(1, targets.size());
                assertTrue(targets.get(0) instanceof EditText);
                content.findViewsWithText(targets, activity.getString(R.string.browser_use_page),
                        View.FIND_VIEWS_WITH_TEXT);
                assertEquals(2, targets.size());
                assertTrue(targets.get(1) instanceof Button);
                for (String label : new String[]{"Fechar navegador", "Página anterior",
                        "Próxima página", "Atualizar página"}) {
                    content.findViewsWithText(targets, label, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                }
                assertEquals(6, targets.size());
                int minimum = PlaybackDesign.dp(activity, 44) - 1;
                for (View control : targets) {
                    Rect bounds = new Rect();
                    assertTrue(control.getGlobalVisibleRect(bounds));
                    assertTrue(bounds.width() >= minimum);
                    assertTrue(bounds.height() >= minimum);
                    assertTrue(control.isClickable());
                }
            });
        }
    }
}
