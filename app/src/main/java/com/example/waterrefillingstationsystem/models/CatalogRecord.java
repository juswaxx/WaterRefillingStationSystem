package com.example.waterrefillingstationsystem.models;

import androidx.annotation.NonNull;

import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Date;

/** A read-only view of a directory document. Its stable ID is the Firestore document ID. */
public final class CatalogRecord {
    private final DocumentSnapshot document;

    public CatalogRecord(@NonNull DocumentSnapshot document) {
        this.document = document;
    }

    public String id() {
        return document.getId();
    }

    public String name() {
        return text("name");
    }

    public boolean active() {
        return Boolean.TRUE.equals(document.getBoolean("active"));
    }

    public String text(String field) {
        String text = document.getString(field);
        return text == null ? "" : text;
    }

    public long number(String field) {
        Long value = document.getLong(field);
        return value == null ? 0 : value;
    }

    public Date date(String field) {
        return document.getDate(field);
    }

    public boolean sameData(CatalogRecord other) {
        return document.equals(other.document);
    }
}
