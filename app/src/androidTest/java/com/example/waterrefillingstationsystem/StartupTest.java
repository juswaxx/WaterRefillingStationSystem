package com.example.waterrefillingstationsystem;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.waterrefillingstationsystem.activities.LoginActivity;
import com.google.firebase.FirebaseApp;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class StartupTest {
    @Test
    public void missingFirebaseConfigurationShowsSetupMessage() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue(FirebaseApp.getApps(context).isEmpty());

        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(activity -> {
                TextView message = activity.findViewById(R.id.message);
                assertEquals(View.VISIBLE, message.getVisibility());
                assertEquals(activity.getString(R.string.firebase_setup_needed), message.getText().toString());
                assertEquals(View.GONE, activity.findViewById(R.id.form).getVisibility());
            });
        }
    }
}
