package com.company.catalogsync.model;

/** Mutable counters of one run. */
public final class RunCounts {
    public int total;
    public int valid;
    public int rejected;
    public int inserted;
    public int updated;
    public int unchanged;
    public int deactivated;
}
