package com.example.waterrefillingstationsystem;

import android.app.Application;

import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;

public final class WaterRefillApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (!FirebaseApp.getApps(this).isEmpty()) {
            // Keep operational data out of persistent storage on shared station devices.
            FirebaseFirestore.getInstance().setFirestoreSettings(
                    new FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                            .build());
        }
    }
}
