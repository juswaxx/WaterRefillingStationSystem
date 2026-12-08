package com.example.waterrefillingstationsystem;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.google.firebase.FirebaseApp;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

@RunWith(AndroidJUnit4.class)
public class StartupTest {
    @Test
    public void launcherStaysInMainActivity() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean missingFirebase = FirebaseApp.getApps(context).isEmpty();

        Intent launcher = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        assertNotNull(launcher);
        assertEquals(new ComponentName(context, MainActivity.class), launcher.getComponent());

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launcher)) {
            scenario.onActivity(activity -> {
                assertEquals(View.VISIBLE, activity.findViewById(R.id.toolbar).getVisibility());
                if (missingFirebase) {
                    TextView message = activity.findViewById(R.id.profile_message);
                    assertEquals(View.VISIBLE, activity.findViewById(R.id.welcome_title).getVisibility());
                    assertEquals(View.VISIBLE, message.getVisibility());
                    assertEquals(activity.getString(R.string.firebase_setup_needed), message.getText().toString());
                    assertEquals(View.GONE, activity.findViewById(R.id.welcome_sign_in).getVisibility());
                    assertEquals(View.GONE, activity.findViewById(R.id.content).getVisibility());
                }
            });
        }
    }
}
