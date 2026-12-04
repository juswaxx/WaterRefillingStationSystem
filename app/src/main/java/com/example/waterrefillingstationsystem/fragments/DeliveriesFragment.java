package com.example.waterrefillingstationsystem.fragments;

/** Delivery queue and history, scoped by assignee for delivery personnel. */
public final class DeliveriesFragment extends WorkflowListFragment {
    @Override
    protected boolean deliveryScreen() {
        return true;
    }
}
