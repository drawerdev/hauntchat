package io.github.drawerdev.aichat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Brings the app back to the front after the sign-in page, from the "Return to HauntChat" link
 * and from the app itself when the code arrives. It ignores whatever the intent carries and never
 * opens a second chat screen: opening this activity in the app's task already brings that task to
 * the front, and closing it shows the chat screen underneath.
 */
public final class ReturnActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            if ((getIntent().getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) == 0) {
                // Opened inside the browser's own task: open again in the app's task.
                startActivity(bringToFrontIntent(this));
            } else if (isTaskRoot()) {
                // The app's task was gone. Start the chat screen in a task of its own, because
                // this one is left out of the recent apps.
                Intent i = new Intent(this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
                startActivity(i);
            }
            // Otherwise the chat screen is right under this one, and closing is enough.
        } catch (Exception ignored) {
            // Nothing else to do; the app is already where the user left it.
        }
        finish();
    }

    /** Brings the app's task to the front, as it was, without making a second chat screen. */
    public static Intent bringToFrontIntent(Context context) {
        Intent i = new Intent(context, ReturnActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }
}
