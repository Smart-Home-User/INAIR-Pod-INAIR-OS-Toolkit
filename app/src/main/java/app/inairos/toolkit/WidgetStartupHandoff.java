package app.inairos.toolkit;

/** Host boundary shared by the ordinary boot Activity and the ready controller service. */
final class WidgetStartupHandoff {
    interface Host {
        boolean eligible();
        int page();
        boolean begin();
        void complete(boolean opened);
    }
    private WidgetStartupHandoff(){}
}
