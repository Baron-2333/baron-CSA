package b23.csa.client;

/** One server-player target. A failed use cannot replace it, and only its exact menu can consume it. */
public final class AuditMenuTarget<M, T> {
    private M menu;
    private T target;

    public void opened(M before, M after, T openedTarget) {
        if (before == after) return;
        menu = openedTarget == null ? null : after;
        target = openedTarget;
    }

    public T closed(M closing) {
        T matched = closing == menu ? target : null;
        menu = null;
        target = null;
        return matched;
    }
}
